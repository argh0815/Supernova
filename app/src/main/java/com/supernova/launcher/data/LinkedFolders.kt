package com.supernova.launcher.data

// Home and dock folders linked to the drawer folder (or tab) they were placed
// from: LauncherItem.drawerGroupId names it. The link goes both ways. What
// changes in the drawer - its apps and folders, their order, its name and
// icon - is brought to every linked folder (synced), and the same edits made
// in a linked folder are made to the drawer's (LinkedFolderEdits), so there is only
// ever one folder to keep up. Where it sits, its size, hidden label and swipe
// actions are the home screen's own.
//
// The members stay real items, as in any other folder, so everything that
// draws, badges, searches or backs up a folder needs to know nothing of links.
//
// A folder whose drawer folder is gone keeps what it holds and works as a
// plain one; should the drawer folder come back (Undo, Smart folders turned on
// again), it follows it again.
object LinkedFolders {

    // The drawer as it shows now. contents: what each linked group's card
    // holds (FolderFromDrawer.contents), by group id. listed: the key of every
    // app the phone lists, hidden ones too. An app missing from it is out of
    // reach for now (disabled, or on a card taken out), or was uninstalled,
    // which takes its icons away by itself (PackageRemoval).
    class Drawer(
        val groups: List<DrawerGroup>,
        val contents: Map<String, List<FolderCopy>>,
        val listed: Set<String>
    )

    fun isLinked(item: LauncherItem): Boolean = item.itemType == ItemType.FOLDER && item.drawerGroupId != null

    // The groups the model's folders are linked to.
    fun groupIds(model: LauncherModel): Set<String> =
        model.items.filter(::isLinked).mapNotNullTo(linkedSetOf()) { it.drawerGroupId }

    // The key a group knows a folder's member by. Null for what no group can
    // hold: a shortcut, or a home folder that isn't linked. Those can still sit
    // in a linked folder, after its apps, on the home screen only.
    internal fun keyOf(item: LauncherItem): String? = when (item.itemType) {
        ItemType.APP -> AppItemEdits.appKey(item)
        ItemType.FOLDER -> item.drawerGroupId?.let(TabFolders::keyOf)
        else -> null
    }

    private fun keyOf(copy: FolderCopy): String = when (copy) {
        is FolderCopy.App -> "${copy.app.userSerial}/${copy.app.packageName}/${copy.app.className}"
        is FolderCopy.Folder -> TabFolders.keyOf(copy.group.id)
    }

    internal fun members(model: LauncherModel, folderId: String): List<LauncherItem> =
        NestedFolders.members(model.items, folderId).sortedBy { it.rank }

    // Every linked folder brought up to date. Members the drawer still shows
    // keep their items, and with them their own edits and swipe actions.
    fun synced(model: LauncherModel, drawer: Drawer, newId: () -> String): LauncherModel {
        val groups = drawer.groups.associateBy { it.id }
        val live = model.items.filter { isLinked(it) && it.drawerGroupId in groups }
        val liveIds = live.mapTo(HashSet()) { it.id }
        // One inside another linked folder is updated along with that one.
        return live.filterNot { it.container == ContainerType.FOLDER && it.folderId in liveIds }
            .fold(model) { current, folder ->
                val group = groups.getValue(folder.drawerGroupId.orEmpty())
                val contents = drawer.contents[group.id] ?: return@fold current
                updated(current, folder.id, FolderCopy.Folder(group, contents), drawer.listed, newId)
            }
    }

    private fun updated(
        model: LauncherModel,
        folderId: String,
        shown: FolderCopy.Folder,
        listed: Set<String>,
        newId: () -> String
    ): LauncherModel {
        val members = members(model, folderId)
        val byKey = members.filter { keyOf(it) != null }.groupBy(::keyOf)
        val order = ArrayList<String>()
        val inside = ArrayList<Pair<String, FolderCopy.Folder>>()
        val added = ArrayList<LauncherItem>()
        for (copy in shown.contents) {
            val existing = byKey[keyOf(copy)]?.first()
            if (existing == null) {
                val items = FolderFromDrawer.items(folderId, listOf(copy), newId)
                added += items
                order += items.first().id
            } else {
                order += existing.id
                if (copy is FolderCopy.Folder) inside += existing.id to copy
            }
        }
        val placed = order.toSet()
        order += members.filter { it.id !in placed && staysUnshown(it, shown.group, listed) }.map { it.id }

        val ranks = order.withIndex().associate { (index, id) -> id to index }
        val gone = members.filter { it.id !in ranks }
            .flatMapTo(HashSet()) { item -> NestedFolders.contents(model.items, item.id).map { it.id } + item.id }
        val next = model.copy(
            items = (model.items.filterNot { it.id in gone } + added).map { item ->
                when {
                    item.id == folderId -> withLookOf(item, shown.group)
                    else -> ranks[item.id]?.let { item.copy(rank = it) } ?: item
                }
            }
        )
        return inside.fold(next) { current, (id, copy) -> updated(current, id, copy, listed, newId) }
    }

    // A member the drawer's folder doesn't show, but that stays: one no group
    // can hold, or one of its apps that is out of reach for now.
    private fun staysUnshown(item: LauncherItem, group: DrawerGroup, listed: Set<String>): Boolean {
        val key = keyOf(item) ?: return true
        return item.itemType == ItemType.APP && key in group.members && key !in listed
    }

    private fun withLookOf(folder: LauncherItem, group: DrawerGroup): LauncherItem = group.withIconOn(
        folder.copy(
            label = group.name, customIconPack = null, customIconName = null, iconBase64 = null, iconRaw = false
        )
    )
}
