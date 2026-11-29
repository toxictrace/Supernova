package com.supernova.launcher.notification

// What a badge counts for: an app ("$userHash/$packageName"), or one of its shortcuts.
data class BadgeTarget(val appKey: String, val shortcutId: String? = null)

// Which notifications count toward an app's badge, and how much each adds.
// Ongoing notifications count on app-created channels, but not the default channel.
object BadgeCounting {
    data class Candidate(
        val appKey: String,
        val number: Int,
        val isGroupSummary: Boolean,
        val canShowBadge: Boolean,
        val ongoing: Boolean,
        val defaultChannel: Boolean,
        val hasContent: Boolean,
        val groupKey: String = "",
        val shortcutId: String? = null
    )

    fun badged(candidates: List<Candidate>): List<Candidate> {
        val groupsWithChildren = candidates.filterNot { it.isGroupSummary }.mapTo(HashSet()) { it.groupKey }
        return candidates.filter { eligible(it) && (!it.isGroupSummary || it.groupKey !in groupsWithChildren) }
    }

    fun counts(candidates: List<Candidate>): Map<String, Int> {
        val counts = HashMap<String, Int>()
        for (candidate in badged(candidates)) {
            counts[candidate.appKey] = (counts[candidate.appKey] ?: 0) + candidate.number.coerceAtLeast(1)
        }
        return counts
    }

    fun shortcutCounts(candidates: List<Candidate>): Map<BadgeTarget, Int> {
        val counts = HashMap<BadgeTarget, Int>()
        for (candidate in badged(candidates)) {
            val id = candidate.shortcutId ?: continue
            counts.merge(BadgeTarget(candidate.appKey, id), candidate.number.coerceAtLeast(1), Int::plus)
        }
        return counts
    }

    private fun eligible(candidate: Candidate): Boolean =
        candidate.canShowBadge && !(candidate.ongoing && candidate.defaultChannel) && candidate.hasContent
}
