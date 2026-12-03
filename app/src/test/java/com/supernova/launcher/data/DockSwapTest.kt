package com.supernova.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class DockInsertTest {
    private fun app(id: String, container: ContainerType, page: Int = 0, x: Int = 0, y: Int = 0, rank: Int = 0, folder: String? = null) =
        LauncherItem(
            id = id, itemType = ItemType.APP, container = container, page = page, cellX = x, cellY = y,
            rank = rank, folderId = folder, packageName = "p.$id", className = "c.$id"
        )

    private fun LauncherModel.item(id: String) = items.first { it.id == id }

    @Test
    fun dockToDockInsertsBetweenItemsAndPreservesTheirOrder() {
        val model = LauncherModel(items = listOf(
            app("a", ContainerType.DOCK, rank = 0),
            app("b", ContainerType.DOCK, rank = 1),
            app("c", ContainerType.DOCK, rank = 2)
        ))
        val moved = LauncherRepository.movedToDock(model, "a", 1, maxDockSlots = 3)
        assertEquals(0, moved.item("b").rank)
        assertEquals(1, moved.item("a").rank)
        assertEquals(2, moved.item("c").rank)
    }

    @Test
    fun workspaceItemInsertsWithoutSendingDockItemToWorkspace() {
        val model = LauncherModel(items = listOf(
            app("w", ContainerType.WORKSPACE, page = 1, x = 2, y = 3),
            app("a", ContainerType.DOCK, rank = 0),
            app("b", ContainerType.DOCK, rank = 1)
        ), pageCount = 2)
        val moved = LauncherRepository.movedToDock(model, "w", 1, maxDockSlots = 4)
        assertEquals(ContainerType.DOCK, moved.item("w").container)
        assertEquals(1, moved.item("w").rank)
        assertEquals(0, moved.item("a").rank)
        assertEquals(2, moved.item("b").rank)
    }

    @Test
    fun folderMemberInsertsWithoutDisplacingDockItem() {
        val folder = LauncherItem(id = "f", itemType = ItemType.FOLDER, page = 0, cellX = 1, cellY = 1, label = "F")
        val model = LauncherModel(items = listOf(
            folder,
            app("m", ContainerType.FOLDER, rank = 2, folder = "f"),
            app("d", ContainerType.DOCK, rank = 0)
        ))
        val moved = LauncherRepository.movedToDock(model, "m", 0, maxDockSlots = 3)
        assertEquals(ContainerType.DOCK, moved.item("m").container)
        assertEquals(0, moved.item("m").rank)
        assertEquals(ContainerType.DOCK, moved.item("d").container)
        assertEquals(1, moved.item("d").rank)
        assertEquals(false, moved.items.any { it.id == "f" })
    }

    @Test
    fun dockedFolderMemberCanBeInsertedWithoutNesting() {
        val folder = LauncherItem(id = "f", itemType = ItemType.FOLDER, label = "F")
        val model = LauncherModel(items = listOf(
            folder,
            app("m", ContainerType.FOLDER, rank = 0, folder = "f"),
            LauncherItem(id = "g", itemType = ItemType.FOLDER, container = ContainerType.DOCK, rank = 0, label = "G")
        ))
        val moved = LauncherRepository.movedToDock(model, "m", 0, maxDockSlots = 3)
        assertEquals(ContainerType.DOCK, moved.item("m").container)
        assertEquals(0, moved.item("m").rank)
        assertEquals(ContainerType.DOCK, moved.item("g").container)
        assertEquals(1, moved.item("g").rank)
    }

    @Test
    fun insertionAtEndKeepsExistingDockItemsInOrder() {
        val model = LauncherModel(items = listOf(
            app("w", ContainerType.WORKSPACE, x = 1),
            app("d", ContainerType.DOCK, rank = 0)
        ))
        val moved = LauncherRepository.movedToDock(model, "w", 9, maxDockSlots = 3)
        assertEquals(0, moved.item("d").rank)
        assertEquals(1, moved.item("w").rank)
    }

    @Test
    fun fullDockRejectsExternalItemWithoutMovingAnything() {
        val model = LauncherModel(items = listOf(
            app("w", ContainerType.WORKSPACE),
            app("a", ContainerType.DOCK, rank = 0),
            app("b", ContainerType.DOCK, rank = 1)
        ))
        assertSame(model, LauncherRepository.movedToDock(model, "w", 1, maxDockSlots = 2))
    }

    @Test
    fun fullDockStillAllowsReorderingItsOwnItems() {
        val model = LauncherModel(items = listOf(
            app("a", ContainerType.DOCK, rank = 0),
            app("b", ContainerType.DOCK, rank = 1)
        ))
        val moved = LauncherRepository.movedToDock(model, "a", 1, maxDockSlots = 2)
        assertEquals(0, moved.item("b").rank)
        assertEquals(1, moved.item("a").rank)
    }

    @Test
    fun newDrawerAppInsertsBetweenDockItems() {
        val model = LauncherModel(items = listOf(
            app("a", ContainerType.DOCK, rank = 0),
            app("b", ContainerType.DOCK, rank = 1),
            app("c", ContainerType.DOCK, rank = 2),
            app("w", ContainerType.WORKSPACE, page = 1, x = 2, y = 3)
        ))
        val added = LauncherRepository.withNewAppInDock(model, app("new", ContainerType.DOCK), 1, 4)
        val dock = added.items.filter { it.container == ContainerType.DOCK }.sortedBy { it.rank }
        assertEquals(listOf("a", "new", "b", "c"), dock.map { it.id })
        assertEquals(listOf(0, 1, 2, 3), dock.map { it.rank })
        assertEquals(ContainerType.WORKSPACE, added.item("w").container)
        assertEquals(1, added.item("w").page)
        assertEquals(2, added.item("w").cellX)
        assertEquals(3, added.item("w").cellY)
    }

    @Test
    fun newDrawerAppAtEndKeepsExistingDockOrder() {
        val model = LauncherModel(items = listOf(
            app("a", ContainerType.DOCK, rank = 0),
            app("b", ContainerType.DOCK, rank = 1)
        ))
        val added = LauncherRepository.withNewAppInDock(model, app("new", ContainerType.DOCK), 99, 3)
        assertEquals(listOf("a", "b", "new"), added.items
            .filter { it.container == ContainerType.DOCK }
            .sortedBy { it.rank }
            .map { it.id })
    }

    @Test
    fun newDrawerAppIsRejectedWhenDockIsFull() {
        val model = LauncherModel(items = listOf(
            app("a", ContainerType.DOCK, rank = 0),
            app("b", ContainerType.DOCK, rank = 1)
        ))
        assertSame(model, LauncherRepository.withNewAppInDock(
            model,
            app("new", ContainerType.DOCK),
            1,
            maxDockSlots = 2
        ))
    }

    @Test
    fun widgetsStayOffTheDock() {
        val model = LauncherModel(items = listOf(
            LauncherItem(id = "x", itemType = ItemType.WIDGET, appWidgetId = 5, spanX = 2, spanY = 2)
        ))
        assertSame(model, LauncherRepository.movedToDock(model, "x", 0, maxDockSlots = 5))
    }
}
