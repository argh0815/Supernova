package com.supernova.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

// A home folder linked to its drawer folder: what changes on either side
// changes on the other.
class LinkedFoldersTest {

    private var next = 0
    private val newId = { "new${next++}" }

    private fun key(name: String) = "0/p.$name/c.$name"

    private fun group(name: String, vararg holds: String, order: List<String> = emptyList()) = DrawerGroup(
        name, holds.mapTo(linkedSetOf()) { if (it.startsWith("/")) TabFolders.keyOf(it.drop(1)) else key(it) },
        type = DrawerGroupType.FOLDER, memberOrder = order.map(::key)
    )

    // The drawer with these groups; apps in `away` aren't listed by the phone,
    // those in `hidden` are listed but not shown.
    private fun drawer(
        groups: List<DrawerGroup>,
        away: Set<String> = emptySet(),
        hidden: Set<String> = emptySet()
    ): LinkedFolders.Drawer {
        val apps = groups.flatMap { it.members }.filter { TabFolders.idOf(it) == null }.distinct()
            .map { it.substringAfterLast("c.") }.filter { it !in away }
        val shown: (DrawerGroup) -> List<GroupPick> = { group ->
            val picks = TabFolders.heldBy(group, groups).map { GroupPick.Folder(it) } +
                apps.filter { key(it) in group.members && it !in hidden }
                    .map { GroupPick.App(LaunchableApp("p.$it", "c.$it", it)) }
            DrawerGroupOrder.orderedMembers(group, picks) {
                when (it) {
                    is GroupPick.App -> key(it.app.label)
                    is GroupPick.Folder -> TabFolders.keyOf(it.group.id)
                }
            }
        }
        return LinkedFolders.Drawer(
            groups, groups.associate { it.id to FolderFromDrawer.contents(it, shown) }, apps.mapTo(HashSet(), ::key)
        )
    }

    private fun folder(id: String, group: String?, holder: String? = null) = LauncherItem(
        id = id, itemType = ItemType.FOLDER, label = group ?: id, drawerGroupId = group, page = 1, cellX = 2,
        container = if (holder == null) ContainerType.WORKSPACE else ContainerType.FOLDER, folderId = holder
    )

    private fun app(name: String, holder: String? = null, rank: Int = 0) = LauncherItem(
        id = name, itemType = ItemType.APP, label = name, packageName = "p.$name", className = "c.$name",
        container = if (holder == null) ContainerType.WORKSPACE else ContainerType.FOLDER,
        folderId = holder, rank = rank
    )

    private fun model(vararg items: LauncherItem) = LauncherModel(pageCount = 2, items = items.toList())

    private val placed = model(folder("F", "G"), app("a", "F", 0), app("b", "F", 1))

    private fun LauncherModel.inside(id: String) =
        NestedFolders.members(items, id).sortedBy { it.rank }.map { it.label }

    private fun LauncherModel.item(id: String) = items.first { it.id == id }

    private fun synced(model: LauncherModel, vararg groups: DrawerGroup) =
        LinkedFolders.synced(model, drawer(groups.toList()), newId)

    // ---- Drawer to home ----

    @Test
    fun anAppAddedInTheDrawerComesInAndOneTakenOutGoes() {
        val own = placed.copy(items = placed.items.map { if (it.id == "b") it.copy(swipeAction = "x/y") else it })
        val after = synced(own, group("G", "b", "c"))
        assertEquals(listOf("b", "c"), after.inside("F"))
        // The app that stays is the same item, with what is its own.
        assertEquals("x/y", after.item("b").swipeAction)
        assertEquals(1 to 2, after.item("F").run { page to cellX })
    }

    @Test
    fun nothingChangesWhenTheTwoAreTheSame() {
        assertEquals(placed, synced(placed, group("G", "a", "b")))
        assertEquals(0, next)
    }

    @Test
    fun theDrawersOrderNameAndIconFollow() {
        val renamed = group("New", "a", "b", order = listOf("b", "a"))
            .copy(id = "G", iconPack = "pack", iconName = "star", iconRaw = true)
        val after = synced(placed, renamed)
        assertEquals(listOf("b", "a"), after.inside("F"))
        assertEquals("New", after.item("F").label)
        assertEquals("star" to true, after.item("F").run { customIconName to iconRaw })
        val plain = synced(after, renamed.copy(iconPack = null, iconName = null, iconRaw = false))
        assertNull(plain.item("F").customIconName)
        assertEquals(false, plain.item("F").iconRaw)
    }

    @Test
    fun aHiddenAppGoesAndOneOutOfReachStays() {
        val groups = listOf(group("G", "a", "b"))
        val hidden = LinkedFolders.synced(placed, drawer(groups, hidden = setOf("a")), newId)
        assertEquals(listOf("b"), hidden.inside("F"))
        val away = LinkedFolders.synced(placed, drawer(groups, away = setOf("a")), newId)
        assertEquals(setOf("a", "b"), away.inside("F").toSet())
    }

    @Test
    fun anUnlinkedFolderAndOneWhoseDrawerFolderIsGoneStayAsTheyAre() {
        val own = model(folder("F", null), app("a", "F"), app("b", "F", 1))
        assertSame(own, synced(own, group("G", "c")))
        assertSame(placed, synced(placed, group("Other", "c")))
        // Back again, it is followed again.
        assertEquals(listOf("c"), synced(placed, group("G", "c")).inside("F"))
    }

    @Test
    fun foldersInsideAreFollowedToAnyDepth() {
        val groups = arrayOf(group("G", "/M", "a"), group("M", "/D", "m"), group("D", "d"))
        val first = synced(model(folder("F", "G")), *groups)
        assertEquals(listOf("M", "a"), first.inside("F"))
        val m = first.items.single { it.label == "M" }
        assertEquals("M", m.drawerGroupId)
        assertEquals(first, synced(first, *groups))
        val after = synced(first, groups[0], groups[1], group("D", "d", "e"))
        assertEquals(listOf("d", "e"), after.inside(after.items.single { it.label == "D" }.id))
        assertEquals(m.id, after.items.single { it.label == "M" }.id)
        // Taken out of the drawer folder, it goes with everything in it.
        val without = synced(after, group("G", "a"), groups[1], groups[2])
        assertEquals(setOf("F", "a"), without.items.map { it.label.replace("G", "F") }.toSet())
    }

    @Test
    fun whatNoDrawerFolderCanHoldStaysAfterTheApps() {
        val shortcut = LauncherItem(
            id = "s", itemType = ItemType.SHORTCUT, container = ContainerType.FOLDER, folderId = "F", label = "s",
            packageName = "p.a", className = "c.a", shortcutId = "1"
        )
        val after = synced(placed.copy(items = placed.items + shortcut), group("G", "a", "b", "c"))
        assertEquals(listOf("a", "b", "c", "s"), after.inside("F"))
    }

    @Test
    fun aLinkedFolderWithOneAppOrNoneStays() {
        val one = model(folder("F", "G"), app("a", "F"))
        assertSame(one, LauncherRepository.withSparseFolderDissolved(one, "F"))
        assertEquals(listOf("F"), ItemRemoval.removed(one, "a").items.map { it.id })
        assertEquals(1, NestedFolders.withEmptyFoldersRemoved(listOf(folder("F", "G"), folder("E", null))).size)
    }

    // ---- Home to drawer ----

    private fun after(before: LauncherModel, after: LauncherModel, vararg groups: DrawerGroup) =
        LinkedFolderEdits.groupsAfter(groups.toList(), before, after)

    @Test
    fun selectAppsAndRemoveChangeTheDrawersFolder() {
        val group = group("G", "a", "b").copy(smart = true)
        val picked = FolderChecklist.applied(placed, "F", listOf(LaunchableApp("p.c", "c.c", "c") to "c"), setOf("a"))
        val edited = after(placed, picked, group, group("Other", "a")).first()
        assertEquals(setOf(key("b"), key("c")), edited.members)
        assertEquals(false, edited.smart)
        val removed = after(placed, ItemRemoval.removed(placed, "a"), group).single()
        assertEquals(setOf(key("b")), removed.members)
        // The folder itself removed is only the link gone.
        assertEquals(listOf(group), after(placed, ItemRemoval.removed(placed, "F"), group))
    }

    @Test
    fun anAppDraggedOutStaysInTheFolderToo() {
        val group = group("G", "a", "b")
        val moved = placed.copy(
            items = placed.items.map {
                if (it.id == "a") it.copy(container = ContainerType.WORKSPACE, folderId = null, rank = 0) else it
            }
        )
        val kept = LinkedFolderEdits.withAppsKept(placed, moved, listOf(group), newId)
        assertEquals(listOf("a", "b"), kept.inside("F"))
        assertEquals(ContainerType.WORKSPACE, kept.item("a").container)
        assertEquals(listOf(group), after(placed, kept, group))
        assertEquals(kept, synced(kept, group))
        // With its drawer folder gone, the folder is the home screen's own.
        assertSame(moved, LinkedFolderEdits.withAppsKept(placed, moved, emptyList(), newId))
    }

    @Test
    fun orderNameAndIconGoToTheDrawer() {
        val group = group("G", "a", "b")
        val sorted = FolderSort.reordered(placed, "F", listOf("b", "a"))
        assertEquals(listOf(key("b"), key("a")), after(placed, sorted, group).single().memberOrder)
        fun look(change: (LauncherItem) -> LauncherItem): DrawerGroup {
            val changed = placed.items.map { if (it.id == "F") change(it) else it }
            return after(placed, placed.copy(items = changed), group).single()
        }
        assertEquals("A/B", look { it.copy(label = "A|B") }.name)
        assertEquals("G", look { it.copy(label = "") }.name)
        assertEquals("photo", look { it.copy(iconBase64 = "photo") }.iconBase64)
        // Its hidden label and swipes are the home screen's own.
        assertEquals(group, look { it.copy(hideLabel = true, swipeToOpen = true) })
    }

    @Test
    fun aLinkedFolderDroppedIntoAnotherGoesIntoItInTheDrawerButNeverIntoALoop() {
        val before = placed.copy(items = placed.items + folder("M", "H") + app("m", "M"))
        val moved = before.copy(
            items = before.items.map {
                if (it.id == "M") it.copy(container = ContainerType.FOLDER, folderId = "F", rank = 2) else it
            }
        )
        val held = after(before, moved, group("G", "a", "b"), group("H", "m")).first()
        assertTrue(TabFolders.keyOf("H") in held.members)
        val loop = after(before, moved, group("G", "a", "b"), group("H", "m", "/G")).first()
        assertEquals(setOf(key("a"), key("b")), loop.members)
    }
}
