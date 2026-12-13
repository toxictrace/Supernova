package com.supernova.launcher.notification

// The badge report the Test notification badge writes to the crash log
// (#344): per app, how many notifications the listener saw and why the ones
// that don't badge were dropped. Package names and counts only, no content.
object BadgeReport {

    data class Seen(
        val packageName: String,
        val userId: Int,
        val candidate: BadgeCounting.Candidate,
        val counted: Boolean,
        // Whether the system's ranking knew the notification at all.
        val ranked: Boolean,
        // Do Not Disturb set to hide badges, and this one was caught by it.
        val dndHidesBadge: Boolean,
        val notificationFlags: Int = 0,
        val clearable: Boolean = true,
        val channelId: String? = null,
        val importance: Int? = null,
        val channelHasSound: Boolean? = null,
        val rankingCanShowBadge: Boolean? = null,
        val channelCanShowBadge: Boolean? = null,
        val hasTitle: Boolean = false,
        val hasText: Boolean = false
    )

    private const val MAX_APPS = 30

    fun format(
        enabled: Boolean,
        connected: Boolean,
        systemBadging: Int,
        refreshedAgoMs: Long,
        seen: List<Seen>
    ): String =
        buildString {
            append("access ").append(if (enabled) "on" else "off")
            append(", listener ").append(if (connected) "connected" else "not connected")
            append(", system badging ").append(
                when (systemBadging) {
                    -1 -> "unset"
                    0 -> "off"
                    else -> "on"
                }
            )
            append(", last read ").append(if (refreshedAgoMs < 0) "never" else "${refreshedAgoMs / MS_PER_S}s ago")
            append(", ").append(seen.size).append(" notifications\n")
            seen.groupBy { "${it.userId}/${it.packageName}" }.entries.take(MAX_APPS).forEach { (key, list) ->
                append("  ").append(key).append(": ").append(list.size).append(" seen, ")
                append(list.count { it.counted }).append(" badged")
                val reasons = list.filterNot { it.counted }.flatMap(::reasons)
                if (reasons.isNotEmpty()) {
                    append(" (")
                    append(reasons.groupingBy { it }.eachCount().entries.joinToString { "${it.key} ${it.value}" })
                    append(")")
                }
                append('\n')
                list.take(MAX_DETAILS_PER_APP).forEach { item ->
                    val c = item.candidate
                    append("    flags=").append(flagNames(item.notificationFlags))
                    append(" clearable=").append(item.clearable)
                    append(" channel=").append(item.channelId ?: "none")
                    append(" importance=").append(item.importance?.toString() ?: "unknown")
                    append(" sound=").append(item.channelHasSound?.toString() ?: "unknown")
                    append(" rankingCanBadge=").append(item.rankingCanShowBadge?.toString() ?: "unknown")
                    append(" channelCanBadge=").append(item.channelCanShowBadge?.toString() ?: "unknown")
                    append(" canBadge=").append(c.canShowBadge)
                    append(" title=").append(item.hasTitle)
                    append(" text=").append(item.hasText)
                    append(" ranked=").append(item.ranked)
                    append(" counted=").append(item.counted)
                    append('\n')
                }
                if (list.size > MAX_DETAILS_PER_APP) {
                    append("    ... ").append(list.size - MAX_DETAILS_PER_APP).append(" more notifications\n")
                }
            }
        }

    // Every rule a dropped notification failed; a group summary with
    // children is the one left when none did.
    internal fun reasons(seen: Seen): List<String> {
        val c = seen.candidate
        val out = mutableListOf<String>()
        if (!c.canShowBadge) out += if (seen.dndHidesBadge) "dnd hides badge" else "system says no badge"
        if (c.ongoing && c.defaultChannel && c.hasSound) out += "ongoing, no channel"
        if (!c.hasContent) out += "no title/text"
        if (out.isEmpty()) out += if (c.isGroupSummary) "group summary" else "other"
        if (!seen.ranked) out += "unranked"
        return out
    }

    private fun flagNames(flags: Int): String {
        val names = buildList {
            if (flags and android.app.Notification.FLAG_ONGOING_EVENT != 0) add("ongoing")
            if (flags and android.app.Notification.FLAG_NO_CLEAR != 0) add("no_clear")
            if (flags and android.app.Notification.FLAG_GROUP_SUMMARY != 0) add("group_summary")
        }
        return "0x${flags.toString(16)}" + if (names.isEmpty()) "" else "[${names.joinToString(",")}]"
    }

    private const val MAX_DETAILS_PER_APP = 8
    private const val MS_PER_S = 1000
}
