package com.supernova.launcher.notification

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Icon
import android.os.UserHandle
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.supernova.launcher.data.LauncherPreferences
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

// One notification line for the item popup menu: title/text plus the tap
// intent. Bounded to PREVIEWS_PER_APP entries per app key.
data class NotificationPreview(
    val key: String,
    val title: String,
    val text: String,
    val contentIntent: PendingIntent?,
    val postTime: Long
)

// What a Dynamic badge shows for an app: its newest badged notification's
// sender (a chat's MessagingStyle person), else its large icon (a contact
// photo, album art), else its conversation shortcut, else its small icon on
// the notification's color. Two faces are equal when they are the same
// notification at the same post time, so a refresh that re-reads unchanged
// notifications redraws nothing.
data class BadgeFace(
    val id: String,
    val postTime: Long,
    val packageName: String,
    val user: UserHandle,
    val picture: Icon?,
    val shortcutId: String?,
    val smallIcon: Icon?,
    val color: Int
) {
    override fun equals(other: Any?): Boolean =
        other is BadgeFace && other.id == id && other.postTime == postTime

    override fun hashCode(): Int = id.hashCode() * 31 + postTime.hashCode()
}

// Every app's badge count, and what its Dynamic badge shows, keyed
// "$userHash/$packageName".
data class BadgeState(
    val counts: Map<String, Int> = emptyMap(),
    val faces: Map<String, BadgeFace> = emptyMap(),
    val shortcutCounts: Map<BadgeTarget, Int> = emptyMap(),
    val shortcutFaces: Map<BadgeTarget, BadgeFace> = emptyMap()
) {
    fun count(target: BadgeTarget): Int =
        if (target.shortcutId == null) counts[target.appKey] ?: 0 else shortcutCounts[target] ?: 0

    fun face(target: BadgeTarget): BadgeFace? =
        if (target.shortcutId == null) faces[target.appKey] else shortcutFaces[target]

    fun sum(targets: List<BadgeTarget>): Int {
        val (apps, shortcuts) = targets.partition { it.shortcutId == null }
        val appKeys = apps.mapTo(HashSet()) { it.appKey }
        return apps.sumOf(::count) + shortcuts.distinct().filter { it.appKey !in appKeys }.sumOf(::count)
    }
}

// Notification dots are entirely the launcher's job on Android: the platform
// exposes nothing unless we host a listener ourselves.
class SupernovaNotificationListener : NotificationListenerService() {
    private val prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var badgePrefsJob: Job? = null
    @Volatile
    private var includeSilentNotifications = false

    override fun onListenerConnected() {
        super.onListenerConnected()
        service = this
        connected = true
        badgePrefsJob?.cancel()
        badgePrefsJob = prefsScope.launch {
            LauncherPreferences(this@SupernovaNotificationListener).flow
                .map { it.badgeSilentNotifications }
                .distinctUntilChanged()
                .collect {
                    includeSilentNotifications = it
                    scheduleRefresh()
                }
        }
        handler.removeCallbacks(refreshRunnable)
        handler.post(refreshRunnable)
    }

    override fun onListenerDisconnected() {
        badgePrefsJob?.cancel()
        badgePrefsJob = null
        if (service === this) service = null
        connected = false
        handler.removeCallbacks(refreshRunnable)
        state.value = BadgeState()
        seen = emptyList()
        previews = emptyMap()
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) = scheduleRefresh()

    override fun onNotificationRemoved(sbn: StatusBarNotification?) = scheduleRefresh()

    // Whether a notification may badge lives in its ranking, and the system
    // "App icon badges" switch or a channel's badge toggle changes only that:
    // no post or removal follows, so without this the counts kept the old
    // verdict until the next notification arrived.
    override fun onNotificationRankingUpdate(rankingMap: RankingMap?) = scheduleRefresh()

    // Each refresh reads every active notification back over binder, so a
    // burst of posts (a group and its children, a sync) is read once, a
    // moment after it settles, instead of once per notification. On a thread
    // of its own: on the main thread a stream of updates (a download, a
    // timer) took its time from the launcher's frames and touches.
    private val handler = android.os.Handler(refreshThread.looper)
    private val refreshRunnable = Runnable { refresh() }

    private fun scheduleRefresh() {
        handler.removeCallbacks(refreshRunnable)
        handler.postDelayed(refreshRunnable, REFRESH_DELAY_MS)
    }

    private fun refresh() {
        val active = runCatching { activeNotifications }.getOrNull() ?: return
        val ranking = runCatching { currentRanking }.getOrNull()
        val scratch = NotificationListenerService.Ranking()
        val candidates = active.map { candidateOf(it, ranking, scratch) }
        val includeSilent = includeSilentNotifications
        val counted = BadgeCounting.badged(candidates, includeSilent).toHashSet()
        val badged = active.filterIndexed { index, _ -> candidates[index] in counted }
        // Popup previews keep their existing behavior; this switch affects badges only.
        val allBadged = BadgeCounting.badged(candidates)
        val previewEligible = active.filterIndexed { index, _ -> candidates[index] in allBadged }
        seen = active.mapIndexed { index, sbn ->
            val ranked = ranking?.getRanking(sbn.key, scratch) == true
            val notification = sbn.notification
            val extras = notification.extras
            BadgeReport.Seen(
                packageName = sbn.packageName,
                userId = sbn.user.hashCode(),
                candidate = candidates[index],
                counted = candidates[index] in counted,
                ranked = ranked,
                dndHidesBadge = ranked &&
                    (scratch.suppressedVisualEffects and NotificationManager.Policy.SUPPRESSED_EFFECT_BADGE) != 0,
                notificationFlags = notification.flags,
                clearable = sbn.isClearable,
                channelId = notification.channelId,
                importance = scratch.importance.takeIf { ranked },
                channelHasSound = (scratch.channel?.sound != null).takeIf { ranked },
                rankingCanShowBadge = scratch.canShowBadge().takeIf { ranked },
                channelCanShowBadge = scratch.channel?.canShowBadge(),
                hasTitle = !extras.getCharSequence(Notification.EXTRA_TITLE).isNullOrBlank(),
                hasText = !extras.getCharSequence(Notification.EXTRA_TEXT).isNullOrBlank()
            )
        }
        refreshedAt = android.os.SystemClock.elapsedRealtime()
        // Counts and faces land together, so one redraw sees both.
        state.value = BadgeState(
            counts = BadgeCounting.counts(candidates, includeSilent),
            faces = badged
                .groupBy(::appKey)
                .mapValues { (_, group) -> faceOf(group.maxBy { it.postTime }) },
            shortcutCounts = BadgeCounting.shortcutCounts(candidates, includeSilent),
            shortcutFaces = badged
                .filter { it.notification.shortcutId != null }
                .groupBy { BadgeTarget(appKey(it), it.notification.shortcutId) }
                .mapValues { (_, group) -> faceOf(group.maxBy { it.postTime }) }
        )
        // Latest title/text per app for the popup menu's preview lines; kept
        // small (2 per app) and rebuilt wholesale so removals never leak.
        // The same notifications as the badge: the preview shows the content
        // of an app "with a badge".
        previews = previewEligible
            .groupBy(::appKey)
            .mapValues { (_, group) ->
                group.sortedByDescending { it.postTime }
                    .mapNotNull(::previewOf)
            }
            .filterValues { it.isNotEmpty() }
    }

    private fun appKey(sbn: StatusBarNotification): String = "${sbn.user.hashCode()}/${sbn.packageName}"

    private fun candidateOf(
        sbn: StatusBarNotification,
        ranking: NotificationListenerService.RankingMap?,
        scratch: NotificationListenerService.Ranking
    ): BadgeCounting.Candidate {
        val notification = sbn.notification
        val extras = notification.extras
        val hasRanking = ranking?.getRanking(sbn.key, scratch) == true
        val canShowBadge = !hasRanking || scratch.canShowBadge()
        // Missing ranking data does not prove that a notification is audible.
        // Treat sound as unknown/false rather than excluding persistent notifications.
        val hasSound = hasRanking &&
            scratch.importance >= NotificationManager.IMPORTANCE_DEFAULT &&
            scratch.channel?.sound != null
        return BadgeCounting.Candidate(
            appKey = appKey(sbn),
            number = notification.number,
            isGroupSummary = (notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0,
            canShowBadge = canShowBadge,
            // A notification can be persistent without FLAG_ONGOING_EVENT.
            // FLAG_NO_CLEAR also marks notifications that must remain in the shade.
            ongoing = sbn.isOngoing || (notification.flags and Notification.FLAG_NO_CLEAR) != 0,
            defaultChannel = notification.channelId == NotificationChannel.DEFAULT_CHANNEL_ID,
            hasContent = !extras.getCharSequence(Notification.EXTRA_TITLE).isNullOrBlank() ||
                !extras.getCharSequence(Notification.EXTRA_TEXT).isNullOrBlank(),
            groupKey = sbn.groupKey.orEmpty(),
            shortcutId = notification.shortcutId,
            hasSound = hasSound
        )
    }

    private fun faceOf(sbn: StatusBarNotification): BadgeFace {
        val notification = sbn.notification
        // The last message's sender: in a group chat that's who wrote, where
        // the large icon is often the group's picture.
        val sender = runCatching {
            NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(notification)
                ?.messages?.lastOrNull()?.person?.icon?.toIcon(this)
        }.getOrNull()
        return BadgeFace(
            id = sbn.key,
            postTime = sbn.postTime,
            packageName = sbn.packageName,
            user = sbn.user,
            picture = sender ?: notification.getLargeIcon(),
            shortcutId = notification.shortcutId,
            smallIcon = notification.smallIcon,
            color = notification.color
        )
    }

    private fun previewOf(sbn: StatusBarNotification): NotificationPreview? {
        val extras = sbn.notification.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        if (title.isBlank() && text.isBlank()) return null
        return NotificationPreview(
            key = sbn.key,
            title = title,
            text = text,
            contentIntent = sbn.notification.contentIntent,
            postTime = sbn.postTime
        )
    }

    companion object {
        private const val REFRESH_DELAY_MS = 100L

        @Volatile
        private var service: SupernovaNotificationListener? = null

        @Volatile
        private var connected = false

        // What the latest refresh read, for the badge report (#344).
        @Volatile
        private var seen: List<BadgeReport.Seen> = emptyList()

        @Volatile
        private var refreshedAt = 0L

        @Volatile
        private var rebindAsked = false

        // Access granted but no connection: some systems drop the binding
        // after an update or a kill and never bring it back on their own.
        // Asked once a process, on a launcher start.
        fun rebindIfDropped(context: Context) {
            if (connected || rebindAsked || !isEnabled(context)) return
            rebindAsked = true
            com.supernova.launcher.runLogged("rebind notification listener") {
                requestRebind(ComponentName(context, SupernovaNotificationListener::class.java))
            }
            com.supernova.launcher.Diagnostics.note(
                "badges: listener not connected",
                "access on, no connection at launcher start; rebind asked"
            )
        }

        // Why each app's notifications badge or not, for the crash log.
        fun report(context: Context): String = BadgeReport.format(
            enabled = isEnabled(context),
            connected = connected,
            systemBadging = Settings.Secure.getInt(context.contentResolver, "notification_badging", -1),
            refreshedAgoMs = if (refreshedAt == 0L) -1 else android.os.SystemClock.elapsedRealtime() - refreshedAt,
            seen = seen
        )

        // One for the process: the system may rebind the service.
        private val refreshThread by lazy {
            android.os.HandlerThread("notification-badges").apply { start() }
        }

        private val state = MutableStateFlow(BadgeState())
        val badgeState: StateFlow<BadgeState> = state

        @Volatile
        private var previews: Map<String, List<NotificationPreview>> = emptyMap()

        fun isEnabled(context: Context): Boolean {
            val flat = Settings.Secure.getString(
                context.contentResolver,
                "enabled_notification_listeners"
            ).orEmpty()
            val expected = ComponentName(context, SupernovaNotificationListener::class.java)
            return flat.split(':').any {
                ComponentName.unflattenFromString(it)?.packageName == expected.packageName
            }
        }

        fun countFor(packageName: String, userHash: Int): Int =
            state.value.counts["$userHash/$packageName"] ?: 0

        fun faceFor(packageName: String, userHash: Int): BadgeFace? =
            state.value.faces["$userHash/$packageName"]

        fun previewsFor(packageName: String, userHash: Int): List<NotificationPreview> =
            previews["$userHash/$packageName"].orEmpty()

        fun dismissNotification(key: String): Boolean {
            val listener = service ?: return false
            return runCatching {
                listener.cancelNotification(key)
                true
            }.getOrDefault(false)
        }
    }
}
