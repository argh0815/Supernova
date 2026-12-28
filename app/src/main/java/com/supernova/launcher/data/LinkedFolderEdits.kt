package com.supernova.launcher.data

import com.supernova.launcher.data.LinkedFolders.isLinked
import com.supernova.launcher.data.LinkedFolders.keyOf
import com.supernova.launcher.data.LinkedFolders.members

// An edit the user makes in a linked home or dock folder (LinkedFolders), made
// to its drawer folder as well.
object LinkedFolderEdits {

    // An app taken out of a linked folder (dragged out, or its Add to Home)
    // leaves its place filled, as one taken out of the drawer's folder does:
    // only Remove and Select apps take an app out of the folder itself.
    fun withAppsKept(
        before: LauncherModel,
        after: LauncherModel,
        groups: List<DrawerGroup>,
        newId: () -> String
    ): LauncherModel {
        val left = after.items.associateBy { it.id }
        val kept = linkedPairs(before, after, groups).flatMap { (_, now) ->
            val keys = members(after, now.id).mapTo(HashSet()) { keyOf(it) }
            members(before, now.id).filter { member ->
                member.itemType == ItemType.APP && member.id in left && keyOf(member) !in keys
            }.map { it.copy(id = newId()) }
        }
        return if (kept.isEmpty()) after else after.copy(items = after.items + kept)
    }

    // The drawer groups once an edit of the home screen is made to them too.
    // Any of it makes a smart folder the user's, as the drawer's own edits do.
    fun groupsAfter(groups: List<DrawerGroup>, before: LauncherModel, after: LauncherModel): List<DrawerGroup> =
        linkedPairs(before, after, groups).fold(groups) { current, (was, now) ->
            val group = current.first { it.id == now.drawerGroupId }
            val edited = withMembersOf(withLookFrom(group, was, now), current, before to after, now.id)
            if (edited == group) current else current.map { if (it.id == group.id) edited.copy(smart = false) else it }
        }

    // The linked folders on both sides of an edit, as they were and as they are.
    private fun linkedPairs(
        before: LauncherModel,
        after: LauncherModel,
        groups: List<DrawerGroup>
    ): List<Pair<LauncherItem, LauncherItem>> {
        val ids = groups.mapTo(HashSet()) { it.id }
        val were = before.items.filter { isLinked(it) && it.drawerGroupId in ids }.associateBy { it.id }
        if (were.isEmpty()) return emptyList()
        return after.items.mapNotNull { now -> were[now.id]?.let { it to now } }
    }

    // A home folder's name can be cleared, a drawer folder's can't: it keeps
    // the one it has, and the home folder gets it back.
    private fun withLookFrom(group: DrawerGroup, was: LauncherItem, now: LauncherItem): DrawerGroup {
        val name = if (now.label == was.label) group.name else FolderToDrawer.groupName(now.label, group.name)
        val named = group.copy(name = name)
        if (iconOf(was) == iconOf(now)) return named
        return named.copy(
            iconPack = now.customIconPack, iconName = now.customIconName,
            iconBase64 = now.iconBase64, iconRaw = now.iconRaw
        )
    }

    private fun iconOf(folder: LauncherItem): List<Any?> =
        listOf(folder.customIconPack, folder.customIconName, folder.iconBase64, folder.iconRaw)

    private fun withMembersOf(
        group: DrawerGroup,
        groups: List<DrawerGroup>,
        edit: Pair<LauncherModel, LauncherModel>,
        folderId: String
    ): DrawerGroup {
        val (before, after) = edit
        val were = members(before, folderId).filter { keyOf(it) != null }
        val keysBefore = were.mapNotNull { keyOf(it) }.distinct()
        val keysNow = members(after, folderId).mapNotNull { keyOf(it) }.distinct()
        val left = after.items.mapTo(HashSet()) { it.id }
        // Gone from the home screen altogether, not moved elsewhere on it.
        val removed = were.filter { it.id !in left }.mapNotNullTo(HashSet()) { keyOf(it) } - keysNow.toSet()
        val added = keysNow.filter { it !in keysBefore && canHold(group, it, groups) }
        return when {
            removed.isNotEmpty() || added.isNotEmpty() -> group.copy(members = group.members - removed + added)
            keysNow != keysBefore && keysNow.toSet() == keysBefore.toSet() ->
                DrawerGroupOrder.reorderMembers(group, keysNow)
            else -> group
        }
    }

    // An app always; a folder unless that would make a loop.
    private fun canHold(group: DrawerGroup, key: String, groups: List<DrawerGroup>): Boolean {
        val id = TabFolders.idOf(key) ?: return true
        val folders = groups.filter { it.type == DrawerGroupType.FOLDER }
        return folders.firstOrNull { it.id == id }?.let { TabFolders.canHold(group, it, folders) } == true
    }
}
