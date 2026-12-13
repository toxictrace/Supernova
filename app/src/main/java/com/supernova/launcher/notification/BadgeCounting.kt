package com.supernova.launcher.notification

// What a badge counts for: an app ("$userHash/$packageName"), or one of its shortcuts.
data class BadgeTarget(val appKey: String, val shortcutId: String? = null)

// Which notifications count toward an app's badge, and how much each adds.
// Audible ongoing notifications on the default channel do not count.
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
        val shortcutId: String? = null,
        val hasSound: Boolean = true
    )

    fun badged(candidates: List<Candidate>, includeSilent: Boolean = true): List<Candidate> {
        val eligible = candidates.filter { eligible(it, includeSilent) }
        val groupsWithEligibleChildren = eligible.asSequence()
            .filter { !it.isGroupSummary && it.groupKey.isNotEmpty() }
            .mapTo(HashSet()) { it.groupKey }
        return eligible.filter {
            !it.isGroupSummary || it.groupKey.isEmpty() || it.groupKey !in groupsWithEligibleChildren
        }
    }

    fun counts(candidates: List<Candidate>, includeSilent: Boolean = true): Map<String, Int> {
        val counts = HashMap<String, Int>()
        for (candidate in badged(candidates, includeSilent)) {
            counts[candidate.appKey] = (counts[candidate.appKey] ?: 0) + candidate.number.coerceAtLeast(1)
        }
        return counts
    }

    fun shortcutCounts(candidates: List<Candidate>, includeSilent: Boolean = true): Map<BadgeTarget, Int> {
        val counts = HashMap<BadgeTarget, Int>()
        for (candidate in badged(candidates, includeSilent)) {
            val id = candidate.shortcutId ?: continue
            counts.merge(BadgeTarget(candidate.appKey, id), candidate.number.coerceAtLeast(1), Int::plus)
        }
        return counts
    }

    private fun eligible(candidate: Candidate, includeSilent: Boolean): Boolean =
        candidate.canShowBadge && (includeSilent || candidate.hasSound || candidate.ongoing) &&
            !(candidate.ongoing && candidate.defaultChannel && candidate.hasSound) &&
            (candidate.hasContent || candidate.ongoing)
}
