package com.supernova.launcher.data

// A home item's removal and the Undo that takes it back, pure for tests.
object ItemRemoval {

    // A folder goes with its apps. An app removed from a folder can leave it
    // with one app, which then takes the folder's place (#345); the Undo of
    // that brings the folder back through replaced().
    fun removed(current: LauncherModel, itemId: String, compactDockRanks: Boolean = false): LauncherModel {
        val removedItem = current.items.firstOrNull { it.id == itemId }
        val removeIds = mutableSetOf(itemId)
        if (removedItem?.itemType == ItemType.FOLDER) {
            NestedFolders.contents(current.items, itemId).forEach { removeIds.add(it.id) }
        }
        val next = current.copy(items = current.items.filterNot { it.id in removeIds })
        val afterFolder = if (removedItem?.container == ContainerType.FOLDER) {
            LauncherRepository.withSparseFolderDissolved(next, removedItem.folderId)
        } else {
            next
        }
        if (!compactDockRanks || removedItem?.container != ContainerType.DOCK) return afterFolder

        return compactDockRanks(afterFolder)
    }

    fun compactDockRanks(current: LauncherModel): LauncherModel {
        val dockRanks = current.items
            .filter { it.container == ContainerType.DOCK }
            .sortedBy { it.rank }
            .mapIndexed { rank, item -> item.id to rank }
            .toMap()
        if (current.items.none { item ->
                item.container == ContainerType.DOCK && dockRanks[item.id] != item.rank
            }) return current
        return current.copy(items = current.items.map { item ->
            dockRanks[item.id]?.let { rank -> item.copy(rank = rank) } ?: item
        })
    }

    // The captured items replace whatever now has their ids, then go back
    // as LauncherRepository.restored() puts them.
    fun replaced(
        current: LauncherModel,
        items: List<LauncherItem>,
        cols: Int,
        rows: Int,
        dockSlots: Int
    ): LauncherModel {
        val ids = items.mapTo(mutableSetOf()) { it.id }
        val without = current.copy(items = current.items.filterNot { it.id in ids })
        return LauncherRepository.restored(without, items, cols, rows, dockSlots)
    }
}
