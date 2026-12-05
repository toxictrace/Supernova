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
        private val parentsByChild: Map<String, List<String>>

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
            val parents = HashMap<String, MutableList<String>>()
            folders.forEach { child ->
                parentsByMember[keyOf(child.id)]?.forEach { parentId ->
                    children.getOrPut(parentId) { mutableListOf() }.add(child)
                    parents.getOrPut(child.id) { mutableListOf() }.add(parentId)
                }
            }
            childrenByParent = children
            parentsByChild = parents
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

        // Every folder containing this folder, directly or through another folder.
        // The reverse index makes one traversal reusable for all candidate containers.
        fun ancestorIds(folder: DrawerGroup): Set<String> {
            val seen = mutableSetOf(folder.id)
            val pending = ArrayDeque<String>()
            pending.addAll(parentsByChild[folder.id].orEmpty())
            while (pending.isNotEmpty()) {
                val parentId = pending.removeFirst()
                if (seen.add(parentId)) pending.addAll(parentsByChild[parentId].orEmpty())
            }
            seen.remove(folder.id)
            return seen
        }

        fun canHold(parent: DrawerGroup, child: DrawerGroup): Boolean =
            parent.id != child.id && child.id !in ancestorIds(parent)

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

        // All folders that can reach apps through nested folders, computed in one reverse traversal.
        fun contentFolderIds(hasApps: (DrawerGroup) -> Boolean): Set<String> {
            val content = mutableSetOf<String>()
            val pending = ArrayDeque<String>()
            folders.forEach { folder ->
                if (hasApps(folder) && content.add(folder.id)) pending.addLast(folder.id)
            }
            while (pending.isNotEmpty()) {
                val childId = pending.removeFirst()
                parentsByChild[childId].orEmpty().forEach { parentId ->
                    if (content.add(parentId)) pending.addLast(parentId)
                }
            }
            return content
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
        val blockedFolders = index.nestedIds(folder) + folder.id
        return groups.filter {
            it.type == DrawerGroupType.TAB || it.id !in blockedFolders
        }.sortedBy { it.type != DrawerGroupType.TAB }
    }

    // One index serves every path label in a place-picker dialog.
    class Index(groups: List<DrawerGroup>) {
        private val parentsByChild: Map<String, List<DrawerGroup>> = run {
            val indexed = HashMap<String, MutableList<DrawerGroup>>()
            groups.forEach { parent ->
                parent.members.forEach { member ->
                    if (TabFolders.idOf(member) != null) {
                        indexed.getOrPut(member) { mutableListOf() }.add(parent)
                    }
                }
            }
            indexed.mapValues { (member, parents) ->
                val childId = TabFolders.idOf(member)
                parents.asSequence()
                    .filter { it.id != childId }
                    .sortedBy { it.type != DrawerGroupType.TAB }
                    .toList()
            }
        }

        // Where a folder sits (#285), outermost first. A parent held in
        // several places shows its first; loops stop at an already seen folder.
        fun paths(folder: DrawerGroup): List<String> =
            parents(folder).map { pathTo(it, mutableSetOf(folder.id)) }

        private fun parents(folder: DrawerGroup): List<DrawerGroup> =
            parentsByChild[TabFolders.keyOf(folder.id)].orEmpty()

        private fun pathTo(group: DrawerGroup, seen: MutableSet<String>): String {
            val names = mutableListOf<String>()
            var current = group
            while (true) {
                names.add(current.name)
                if (current.type == DrawerGroupType.TAB || !seen.add(current.id)) break
                val outer = parents(current).firstOrNull { it.id !in seen } ?: break
                current = outer
            }
            return buildString {
                for (index in names.lastIndex downTo 0) {
                    if (index != names.lastIndex) append(STEP)
                    append(names[index])
                }
            }
        }
    }

    fun paths(folder: DrawerGroup, groups: List<DrawerGroup>): List<String> =
        Index(groups).paths(folder)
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
