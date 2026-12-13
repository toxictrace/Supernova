package com.supernova.launcher.notification

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BadgeCountingTest {
    private val chat = BadgeCounting.Candidate(
        appKey = "0/com.chat", number = 0, isGroupSummary = false,
        canShowBadge = true, ongoing = false, defaultChannel = false,
        hasContent = true, groupKey = "g1"
    )

    @Test fun eachNotificationCountsOnce() {
        assertEquals(mapOf("0/com.chat" to 2), BadgeCounting.counts(listOf(chat, chat)))
    }

    @Test fun groupSummaryIsNotCountedOnTopOfItsChildren() {
        assertEquals(mapOf("0/com.chat" to 2), BadgeCounting.counts(listOf(chat.copy(isGroupSummary = true), chat, chat)))
    }

    @Test fun aSummaryPostedAloneStillCounts() {
        assertEquals(mapOf("0/com.chat" to 1), BadgeCounting.counts(listOf(chat.copy(isGroupSummary = true))))
    }

    @Test fun childCountsEvenWhenAndroidDisallowsItsSystemBadge() {
        val summary = chat.copy(isGroupSummary = true)
        val child = chat.copy(canShowBadge = false)
        assertEquals(listOf(child), BadgeCounting.badged(listOf(summary, child)))
    }

    @Test fun systemBadgeRestrictionDoesNotBlockLauncherBadge() {
        val restricted = chat.copy(canShowBadge = false)
        assertEquals(listOf(restricted), BadgeCounting.badged(listOf(restricted)))
        assertEquals(mapOf("0/com.chat" to 1), BadgeCounting.counts(listOf(restricted)))
    }

    @Test fun aSummaryCountsWhenItsChildrenAreSilentAndSilentBadgesAreDisabled() {
        val summary = chat.copy(isGroupSummary = true)
        val child = chat.copy(hasSound = false)
        assertEquals(listOf(summary), BadgeCounting.badged(listOf(summary, child), includeSilent = false))
    }

    @Test fun anUngroupedNotificationDoesNotSuppressAGroupSummary() {
        val summary = chat.copy(isGroupSummary = true, groupKey = "")
        val unrelated = chat.copy(appKey = "0/com.mail", groupKey = "")
        assertEquals(listOf(summary, unrelated), BadgeCounting.badged(listOf(summary, unrelated)))
    }

    @Test fun theAppsOwnNumberIsTheCount() {
        assertEquals(mapOf("0/com.mail" to 5), BadgeCounting.counts(listOf(chat.copy(appKey = "0/com.mail", number = 5))))
    }

    @Test fun ongoingOnDefaultChannelAndEmptyNotificationsAreLeftOut() {
        val left = listOf(chat.copy(ongoing = true, defaultChannel = true), chat.copy(hasContent = false))
        assertTrue(BadgeCounting.badged(left).isEmpty())
        assertFalse(BadgeCounting.badged(listOf(chat)).isEmpty())
    }

    @Test fun ongoingOnItsOwnChannelCounts() {
        assertEquals(mapOf("0/com.chat" to 1), BadgeCounting.counts(listOf(chat.copy(ongoing = true))))
    }

    @Test fun silentOngoingOnDefaultChannelCountsWhenSilentBadgesAreEnabled() {
        val silent = chat.copy(ongoing = true, defaultChannel = true, hasSound = false)
        assertEquals(mapOf("0/com.chat" to 1), BadgeCounting.counts(listOf(silent), includeSilent = true))
        assertEquals(mapOf("0/com.chat" to 1), BadgeCounting.counts(listOf(silent), includeSilent = false))
    }

    @Test fun audibleOngoingOnDefaultChannelRemainsExcluded() {
        val audible = chat.copy(ongoing = true, defaultChannel = true, hasSound = true)
        assertTrue(BadgeCounting.badged(listOf(audible), includeSilent = true).isEmpty())
    }

    @Test fun silentNotificationsAreExcludedOnlyWhenTheSettingIsOff() {
        val silent = chat.copy(hasSound = false)
        assertTrue(BadgeCounting.badged(listOf(silent), includeSilent = false).isEmpty())
        assertEquals(listOf(silent), BadgeCounting.badged(listOf(silent), includeSilent = true))
    }

    @Test fun silentNotificationsDoNotAffectShortcutCountsWhenDisabled() {
        val silent = chat.copy(hasSound = false, shortcutId = "ann")
        assertTrue(BadgeCounting.shortcutCounts(listOf(silent), includeSilent = false).isEmpty())
        assertEquals(1, BadgeCounting.shortcutCounts(listOf(silent), includeSilent = true)[ann])
    }

    private val ann = BadgeTarget("0/com.chat", "ann")
    private val bob = BadgeTarget("0/com.chat", "bob")
    private val app = BadgeTarget("0/com.chat")

    private fun state(candidates: List<BadgeCounting.Candidate>) = BadgeState(
        counts = BadgeCounting.counts(candidates),
        shortcutCounts = BadgeCounting.shortcutCounts(candidates)
    )

    @Test fun shortcutsCountOnlyNotificationsThatNameThem() {
        val badges = state(listOf(chat.copy(shortcutId = "ann", number = 4), chat.copy(shortcutId = "bob"), chat))
        assertEquals(4, badges.count(ann))
        assertEquals(1, badges.count(bob))
        assertEquals(0, badges.count(BadgeTarget("0/com.chat", "missing")))
        assertEquals(6, badges.count(app))
    }

    @Test fun foldersCountEachNotificationOnce() {
        val badges = state(listOf(chat.copy(shortcutId = "ann"), chat.copy(shortcutId = "bob"), chat))
        assertEquals(2, badges.sum(listOf(ann, bob)))
        assertEquals(1, badges.sum(listOf(ann, ann)))
        assertEquals(3, badges.sum(listOf(ann, app, bob)))
        assertEquals(0, badges.sum(emptyList()))
    }
}
