package com.supernova.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Test

class ItemRemovalTest {
    private fun dockItem(rank: Int) = LauncherItem(
        id = "dock-$rank",
        itemType = ItemType.APP,
        container = ContainerType.DOCK,
        rank = rank
    )

    @Test
    fun removingDockItemCompactsRanksWhenSpreadIsEnabled() {
        val model = LauncherModel(items = (0..6).map(::dockItem))

        val result = ItemRemoval.removed(model, "dock-3", compactDockRanks = true)

        assertEquals(
            listOf(0, 1, 2, 3, 4, 5),
            result.items.filter { it.container == ContainerType.DOCK }.sortedBy { it.rank }.map { it.rank }
        )
        assertEquals(
            listOf("dock-0", "dock-1", "dock-2", "dock-4", "dock-5", "dock-6"),
            result.items.filter { it.container == ContainerType.DOCK }.sortedBy { it.rank }.map { it.id }
        )
    }

    @Test
    fun removingDockItemKeepsExistingRanksWhenSpreadIsDisabled() {
        val model = LauncherModel(items = (0..6).map(::dockItem))

        val result = ItemRemoval.removed(model, "dock-3", compactDockRanks = false)

        assertEquals(
            listOf(0, 1, 2, 4, 5, 6),
            result.items.filter { it.container == ContainerType.DOCK }.sortedBy { it.rank }.map { it.rank }
        )
    }

    @Test
    fun removingWorkspaceItemDoesNotCompactDockRanks() {
        val dock = (0..2).map(::dockItem)
        val workspace = LauncherItem(id = "workspace", itemType = ItemType.APP)
        val model = LauncherModel(items = dock + workspace)

        val result = ItemRemoval.removed(model, "workspace", compactDockRanks = true)

        assertEquals(dock, result.items.filter { it.container == ContainerType.DOCK })
    }
}
