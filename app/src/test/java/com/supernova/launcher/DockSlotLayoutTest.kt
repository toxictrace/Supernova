package com.supernova.launcher

import com.supernova.launcher.data.ContainerType
import com.supernova.launcher.data.ItemType
import com.supernova.launcher.data.LauncherItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DockSlotLayoutTest {
    private fun item(rank: Int) = LauncherItem(
        id = "item-$rank",
        itemType = ItemType.APP,
        container = ContainerType.DOCK,
        rank = rank
    )

    @Test
    fun oneIconIsCenteredAndAllRanksRemainDropTargets() {
        val slots = DockSlotLayout.placements(listOf(item(2)), 0, 7, spread = true)

        assertEquals(2, slots[3].rank)
        assertEquals(0f, slots[3].offsetFraction, 0f)
        assertEquals((0..6).toSet(), slots.map { it.rank }.toSet())
    }

    @Test
    fun twoIconsAreEvenlySpacedAwayFromEdges() {
        val slots = DockSlotLayout.placements(listOf(item(1), item(4)), 0, 7, spread = true)

        assertEquals(1, slots[1].rank)
        assertEquals(4, slots[5].rank)
        assertEquals(0f, slots[1].offsetFraction, 0f)
        assertEquals(0f, slots[5].offsetFraction, 0f)
        assertEquals((0..6).toSet(), slots.map { it.rank }.toSet())
    }

    @Test
    fun threeIconsAreEvenlySpaced() {
        val slots = DockSlotLayout.placements(listOf(item(0), item(3), item(5)), 0, 7, spread = true)

        assertEquals(listOf(0, 3, 5), listOf(slots[0].rank, slots[3].rank, slots[6].rank))
    }

    @Test
    fun maximumCountUsesEverySlot() {
        val slots = DockSlotLayout.placements((0..6).map(::item), 0, 7, spread = true)

        assertEquals((0..6).toList(), slots.map { it.rank })
        assertTrue(slots.all { it.offsetFraction == 0f })
    }

    @Test
    fun disabledSpreadKeepsStoredSlotPositions() {
        val slots = DockSlotLayout.placements(listOf(item(1), item(5)), 0, 7, spread = false)

        assertEquals((0..6).toList(), slots.map { it.rank })
        assertTrue(slots.all { it.offsetFraction == 0f })
    }

    @Test
    fun evenCapacityCentersOneIconBetweenTheMiddleSlots() {
        val slots = DockSlotLayout.placements(listOf(item(8)), 7, 12, spread = true)

        assertEquals(8, slots[6].rank)
        assertEquals(-0.5f, slots[6].offsetFraction, 0f)
    }

    @Test
    fun pagesAreArrangedIndependently() {
        val slots = DockSlotLayout.placements(listOf(item(7), item(13)), 7, 7, spread = true)

        assertEquals(7, slots[1].rank)
        assertEquals(13, slots[5].rank)
        assertEquals((7..13).toSet(), slots.map { it.rank }.toSet())
    }
}
