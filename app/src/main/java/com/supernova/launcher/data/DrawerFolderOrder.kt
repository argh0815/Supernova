package com.supernova.launcher.data

import androidx.datastore.preferences.core.MutablePreferences
import com.supernova.launcher.ui.DrawerFolderSort

// The Drawer groups page's folder sort, applied to the folders' stored order.
internal object DrawerFolderOrder {

    // While the folders sort alphabetically, every edit to the groups keeps
    // their stored order sorted, so a new folder lands in place. Manual, and
    // an unset setting, leave the order as it is.
    fun applied(prefs: MutablePreferences, groups: List<DrawerGroup>): List<DrawerGroup> =
        when (prefs[Pref.drawerFolderSort.key]?.let(DrawerFolderSort.Names::parse)) {
            DrawerFolderSort.ALPHA -> sorted(groups, descending = false)
            DrawerFolderSort.ALPHA_REVERSE -> sorted(groups, descending = true)
            DrawerFolderSort.MANUAL, null -> groups
        }

    private fun sorted(groups: List<DrawerGroup>, descending: Boolean): List<DrawerGroup> {
        val folders = groups.filter { it.type == DrawerGroupType.FOLDER }
        val ids = LabelOrder.sorted(folders, descending) { it.name }.map { it.id }
        return DrawerGroupOrder.reordered(groups, DrawerGroupType.FOLDER, ids)
    }
}
