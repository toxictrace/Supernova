package com.supernova.launcher.data

// Drawer folders inside drawer tabs. A tab holds a folder the way it holds
// an app: by a key among its members. An app's key is "serial/package/class";
// a folder's is "folder:" and its id (DrawerGroup.id: the name, for a group
// from before ids). Members are stored comma-separated, so the id's ',' (and
// the '%' that escapes it) are escaped; an id never holds a '|'.
//
// A tab shows the folders it holds. The main (All or Personal) list shows
// every other folder, and a held one too while the tab keeps its apps in the
// main tab: the folder's key leaves the main list as an app's does. A drawer
// folder holds folders the same way (#229), shown in its card instead.
object TabFolders {
    private const val PREFIX = "folder:"
    private const val ESCAPED_PERCENT = "%25"
    private const val ESCAPED_COMMA = "%2C"

    fun keyOf(id: String): String =
        PREFIX + id.replace("%", ESCAPED_PERCENT).replace(",", ESCAPED_COMMA)

    // The folder id a member key names, or null for an app's key.
    fun idOf(key: String): String? {
        if (!key.startsWith(PREFIX)) return null
        val escaped = key.substring(PREFIX.length)
        return buildString {
            var i = 0
            while (i < escaped.length) {
                when {
                    escaped.startsWith(ESCAPED_COMMA, i) -> {
                        append(',')
                        i += ESCAPED_COMMA.length
                    }
                    escaped.startsWith(ESCAPED_PERCENT, i) -> {
                        append('%')
                        i += ESCAPED_PERCENT.length
                    }
                    else -> {
                        append(escaped[i])
                        i++
                    }
                }
            }
        }
    }

    // The folders a tab shows, in the order given (the drawer's).
    fun inTab(tab: DrawerGroup, folders: List<DrawerGroup>): List<DrawerGroup> =
        folders.filter { keyOf(it.id) in tab.members }

    // The folders the main list shows: all but those a tab took out of it
    // (isolated = the member keys of every tab that takes its apps out).
    fun onMainList(folders: List<DrawerGroup>, isolated: Set<String>): List<DrawerGroup> =
        if (isolated.isEmpty()) folders else folders.filterNot { keyOf(it.id) in isolated }

    // An index of folder membership. Children retain the source folder order.
    // Build once per operation so nested traversal does not rescan every folder.
    class Index(private val folders: List<DrawerGroup>) {
        private val childrenByParent: Map<String, List<DrawerGroup>>

        init {
            val parentsByMember = HashMap<String, MutableList<String>>()
            folders.forEach { parent ->
                parent.members.forEach { member ->
                    if (idOf(member) != null) {
                        parentsByMember.getOrPut(member) { mutableListOf() }.add(parent.id)
                    }
                }
            }
            val children = HashMap<String, MutableList<DrawerGroup>>()
            folders.forEach { child ->
                parentsByMember[keyOf(child.id)]?.forEach { parentId ->
                    children.getOrPut(parentId) { mutableListOf() }.add(child)
                }
            }
            childrenByParent = children
        }

        fun heldBy(folder: DrawerGroup): List<DrawerGroup> =
            childrenByParent[folder.id].orEmpty().filter { it.id != folder.id }

        fun nestedIds(folder: DrawerGroup): Set<String> {
            val seen = mutableSetOf<String>()
            val pending = ArrayDeque(heldBy(folder))
            while (pending.isNotEmpty()) {
                val next = pending.removeFirst()
                if (next.id == folder.id || !seen.add(next.id)) continue
                pending.addAll(heldBy(next))
            }
            return seen
        }

        fun canHold(parent: DrawerGroup, child: DrawerGroup): Boolean =
            parent.id != child.id && parent.id !in nestedIds(child)

        fun hasContent(folder: DrawerGroup, hasApps: (DrawerGroup) -> Boolean): Boolean {
            if (hasApps(folder)) return true
            val seen = mutableSetOf(folder.id)
            val pending = ArrayDeque(heldBy(folder))
            while (pending.isNotEmpty()) {
                val next = pending.removeFirst()
                if (!seen.add(next.id)) continue
                if (hasApps(next)) return true
                pending.addAll(heldBy(next))
            }
            return false
        }

        fun nestedKeys(leavesMainList: (DrawerGroup) -> Boolean): Set<String> =
            folders.filter(leavesMainList).flatMapTo(mutableSetOf()) { parent ->
                heldBy(parent).map { keyOf(it.id) }
            }
    }

    fun heldBy(folder: DrawerGroup, folders: List<DrawerGroup>): List<DrawerGroup> =
        Index(folders).heldBy(folder)

    fun nestedIds(folder: DrawerGroup, folders: List<DrawerGroup>): Set<String> =
        Index(folders).nestedIds(folder)

    fun canHold(parent: DrawerGroup, child: DrawerGroup, folders: List<DrawerGroup>): Boolean =
        Index(folders).canHold(parent, child)

    fun hasContent(folder: DrawerGroup, folders: List<DrawerGroup>, hasApps: (DrawerGroup) -> Boolean): Boolean =
        Index(folders).hasContent(folder, hasApps)

    fun nestedKeys(folders: List<DrawerGroup>, leavesMainList: (DrawerGroup) -> Boolean): Set<String> =
        Index(folders).nestedKeys(leavesMainList)

    // A group deleted: no tab holds it any more, so a later folder with the
    // same id (a group from before ids, put back) doesn't turn up in its tabs.
    fun forgotten(groups: List<DrawerGroup>, id: String): List<DrawerGroup> {
        val key = keyOf(id)
        return groups.map { group -> if (key in group.members) group.copy(members = group.members - key) else group }
    }
}

// Where a drawer folder can be put from its own page (#238): any tab, and
// any other folder that can hold it (TabFolders.canHold); tabs first, each
// kind in the order given.
object FolderPlaces {
    private const val STEP = " › "

    fun of(folder: DrawerGroup, groups: List<DrawerGroup>): List<DrawerGroup> {
        val folders = groups.filter { it.type == DrawerGroupType.FOLDER }
        val index = TabFolders.Index(folders)
        return groups.filter { it.type == DrawerGroupType.TAB || index.canHold(it, folder) }
            .sortedBy { it.type != DrawerGroupType.TAB }
    }

    // Where a folder sits (#285), so folders with the same name can be told
    // apart: one path per tab or folder holding it, outermost first ("Other",
    // "Other › Google"). A parent folder held in several places shows its
    // first; empty for a folder no tab or folder holds.
    fun paths(folder: DrawerGroup, groups: List<DrawerGroup>): List<String> =
        parents(folder, groups).map { pathTo(it, groups, mutableSetOf(folder.id)) }

    private fun parents(folder: DrawerGroup, groups: List<DrawerGroup>): List<DrawerGroup> {
        val key = TabFolders.keyOf(folder.id)
        return groups.filter { it.id != folder.id && key in it.members }
            .sortedBy { it.type != DrawerGroupType.TAB }
    }

    // A loop a backup brought in stops at a folder already on the path.
    private fun pathTo(group: DrawerGroup, groups: List<DrawerGroup>, seen: MutableSet<String>): String {
        val outer = if (group.type == DrawerGroupType.TAB || !seen.add(group.id)) {
            null
        } else {
            parents(group, groups).firstOrNull { it.id !in seen }
        }
        return if (outer == null) group.name else pathTo(outer, groups, seen) + STEP + group.name
    }
}

// A row in a drawer group's Select apps: an app, or a drawer folder a tab
// or another folder can hold. Also a drawer folder's contents, in its card.
sealed interface GroupPick {
    val label: String

    data class App(val app: LaunchableApp) : GroupPick {
        override val label: String get() = app.label
    }

    data class Folder(val group: DrawerGroup) : GroupPick {
        override val label: String get() = group.name
    }
}
