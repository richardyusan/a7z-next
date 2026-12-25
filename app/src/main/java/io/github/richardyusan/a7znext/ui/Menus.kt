package io.github.richardyusan.a7znext.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import io.github.richardyusan.a7znext.engine.ItemFlags
import io.github.richardyusan.a7znext.lang.APP_NAME
import io.github.richardyusan.a7znext.lang.Ids
import io.github.richardyusan.a7znext.lang.Lang
import io.github.richardyusan.a7znext.lang.tr
import io.github.richardyusan.a7znext.logic.AboutDialog
import io.github.richardyusan.a7znext.logic.App
import io.github.richardyusan.a7znext.logic.ArchiveName
import io.github.richardyusan.a7znext.logic.BenchmarkDialog
import io.github.richardyusan.a7znext.logic.FileTypes
import io.github.richardyusan.a7znext.logic.HASH_METHODS
import io.github.richardyusan.a7znext.logic.HASH_NAMES
import io.github.richardyusan.a7znext.logic.HelpScreen
import io.github.richardyusan.a7znext.logic.OpenMode
import io.github.richardyusan.a7znext.logic.OptionsDialog
import io.github.richardyusan.a7znext.logic.Panel
import io.github.richardyusan.a7znext.logic.TempFilesDialog
import io.github.richardyusan.a7znext.logic.ViewMode
import io.github.richardyusan.a7znext.logic.addShortcut
import io.github.richardyusan.a7znext.logic.addToArchive
import io.github.richardyusan.a7znext.logic.calcFolderSizes
import io.github.richardyusan.a7znext.logic.combine
import io.github.richardyusan.a7znext.logic.comment
import io.github.richardyusan.a7znext.logic.compressTo
import io.github.richardyusan.a7znext.logic.copyText
import io.github.richardyusan.a7znext.logic.copyTo
import io.github.richardyusan.a7znext.logic.create
import io.github.richardyusan.a7znext.logic.delete
import io.github.richardyusan.a7znext.logic.extract
import io.github.richardyusan.a7znext.logic.extractFast
import io.github.richardyusan.a7znext.logic.foldersHistory
import io.github.richardyusan.a7znext.logic.goUp
import io.github.richardyusan.a7znext.logic.hash
import io.github.richardyusan.a7znext.logic.link
import io.github.richardyusan.a7znext.logic.openItem
import io.github.richardyusan.a7znext.logic.openPath
import io.github.richardyusan.a7znext.logic.openRootFolder
import io.github.richardyusan.a7znext.logic.paste
import io.github.richardyusan.a7znext.logic.permissions
import io.github.richardyusan.a7znext.logic.properties
import io.github.richardyusan.a7znext.logic.remount
import io.github.richardyusan.a7znext.logic.rename
import io.github.richardyusan.a7znext.logic.selectByMask
import io.github.richardyusan.a7znext.logic.selectByType
import io.github.richardyusan.a7znext.logic.setClipboard
import io.github.richardyusan.a7znext.logic.setFavorite
import io.github.richardyusan.a7znext.logic.setFlat
import io.github.richardyusan.a7znext.logic.setViewMode
import io.github.richardyusan.a7znext.logic.share
import io.github.richardyusan.a7znext.logic.split
import io.github.richardyusan.a7znext.logic.switchRoot
import io.github.richardyusan.a7znext.logic.test

/** Item of menu. null in a list is a separator. */
class MenuItem(
    val text: String, val icon: ImageVector? = null, val checked: Boolean? = null, val enabled: Boolean = true,
    val children: List<MenuItem?>? = null, val colored: Boolean = false, val bold: Boolean = false, val action: () -> Unit = {},
)

/** Menu in a popup. Submenus are opened in place, because it's easier for touch. */
@Composable
fun PopupMenu(expanded: Boolean, onDismiss: () -> Unit, items: () -> List<MenuItem?>) {
    DropdownMenu(expanded, onDismiss) {
        if (expanded) {
            val list = remember { items() }
            MenuItems(list, 0, onDismiss)
        }
    }
}

@Composable
private fun MenuItems(items: List<MenuItem?>, level: Int, onDismiss: () -> Unit) {
    var open by remember { mutableStateOf<MenuItem?>(null) }
    for ((i, m) in items.withIndex()) {
        if (m == null) {
            if (i > 0 && i < items.size - 1 && items[i - 1] != null) HorizontalDivider(color = look.gridLine)
            continue
        }
        if (m.children != null) Column {
            MenuRow(m.text, m.checked, m.icon, !m.colored, m.enabled, level, if (open == m) Icons.ChevronDown else Icons.ChevronRight) { open = if (open == m) null else m }
            if (open == m) MenuItems(m.children, level + 1, onDismiss)
        } else MenuRow(m.text, m.checked, m.icon, !m.colored, m.enabled, level, bold = m.bold) {
            onDismiss()
            m.action()
        }
    }
}

/** All commands of the main menu. The order is same as in resource.rc of 7-Zip. */
class Commands(private val app: App, private val exit: () -> Unit) {
    private val p: Panel get() = app.panel

    private fun item(
        id: Int, icon: ImageVector? = null, checked: Boolean? = null, enabled: Boolean = true, colored: Boolean = false, block: suspend () -> Unit,
    ) = MenuItem(Lang[id], icon, checked, enabled, colored = colored) { app.launch(block) }

    private fun item(
        text: String, icon: ImageVector? = null, checked: Boolean? = null, enabled: Boolean = true, colored: Boolean = false, block: suspend () -> Unit,
    ) = MenuItem(text, icon, checked, enabled, colored = colored) { app.launch(block) }

    fun open(p: Panel, mode: OpenMode) = app.launch { p.operated().singleOrNull()?.let { app.openItem(p, it, mode) } }

    // ---------- File ----------

    /** commands for selected items */
    private fun fileItems(): List<MenuItem?> {
        val sel = p.operated()
        val any = sel.isNotEmpty()
        val one = sel.singleOrNull()
        val file = one != null && !p.items.isDir(one)
        fun op(id: Int, mode: OpenMode, enabled: Boolean, end: String = "") = MenuItem(Lang[id] + end, enabled = enabled) { open(p, mode) }
        return listOf(
            op(Ids.IDM_OPEN, OpenMode.AUTO, one != null),
            op(Ids.IDM_OPEN_INSIDE, OpenMode.INSIDE, one != null),
            op(Ids.IDM_OPEN_INSIDE, OpenMode.INSIDE_ONE, file, " *"),
            op(Ids.IDM_OPEN_INSIDE, OpenMode.INSIDE_PARSER, file, " #"),
            op(Ids.IDM_OPEN_OUTSIDE, OpenMode.OUTSIDE, file),
            op(Ids.IDM_FILE_VIEW, OpenMode.VIEW, file),
            op(Ids.IDM_FILE_EDIT, OpenMode.EDIT, file),
            null,
            item(Ids.IDM_RENAME, enabled = one != null) { app.rename(p) },
            item(Ids.IDM_COPY_TO, enabled = any) { app.copyTo(p, false) },
            item(Ids.IDM_MOVE_TO, enabled = any) { app.copyTo(p, true) },
            item(Ids.IDM_DELETE, enabled = any) { app.delete(p) },
            item(tr("Share"), enabled = any) { app.share(p) },
            null,
            item(Ids.IDM_SPLIT, enabled = file && p.isFs) { app.split(p) },
            item(Ids.IDM_COMBINE, enabled = file && p.isFs) { app.combine(p) },
            null,
            item(Ids.IDM_PROPERTIES) { app.properties(p) },
            item(Ids.IDM_COMMENT, enabled = one != null && !p.isFs) { app.comment(p) },
            crcMenu(any),
            item(tr("Calculate size of folders"), enabled = sel.any { p.items.isDir(it) }) { app.calcFolderSizes(p) },
        )
    }

    private fun crcMenu(enabled: Boolean) = MenuItem(
        "CRC SHA", enabled = enabled,
        children = HASH_METHODS.indices.map { i -> item(HASH_NAMES[i]) { app.hash(p, HASH_METHODS[i]) } },
    )

    fun file(): List<MenuItem?> = fileItems() + listOf(
        null,
        item(Ids.IDM_CREATE_FOLDER) { app.create(p, true) },
        item(Ids.IDM_CREATE_FILE) { app.create(p, false) },
        null,
        item(Ids.IDM_LINK, enabled = p.isFs && p.selected.size == 1) { app.link(p) },
        item(tr("Permissions") + "...", enabled = p.isFs && p.selected.isNotEmpty()) { app.permissions(p) },
        null,
        MenuItem(tr("Exit"), action = exit),
    )

    // ---------- Edit ----------

    fun edit(): List<MenuItem?> {
        val any = p.selected.isNotEmpty()
        val canPaste = app.clipboard != null
        return listOf(
            MenuItem(tr("Cut"), enabled = any && p.folder?.isReadOnly != true) { app.setClipboard(p, true) },
            MenuItem(tr("Copy"), enabled = any) { app.setClipboard(p, false) },
            item(tr("Paste"), enabled = canPaste) { app.paste(p) },
            null,
            MenuItem(Lang[Ids.IDM_SELECT_ALL]) { p.selectAll(true) },
            MenuItem(Lang[Ids.IDM_DESELECT_ALL]) { p.selectAll(false) },
            MenuItem(Lang[Ids.IDM_INVERT_SELECTION]) { p.invertSelection() },
            item(Ids.IDM_SELECT) { app.selectByMask(p, true) },
            item(Ids.IDM_DESELECT) { app.selectByMask(p, false) },
            null,
            MenuItem(Lang[Ids.IDM_SELECT_BY_TYPE], enabled = p.focused >= 0) { app.selectByType(p, true) },
            MenuItem(Lang[Ids.IDM_DESELECT_BY_TYPE], enabled = p.focused >= 0) { app.selectByType(p, false) },
        )
    }

    // ---------- View ----------

    private fun <T> radio(current: T, vararg items: Pair<Int, T>, set: suspend (T) -> Unit) =
        items.map { (id, v) -> item(id, checked = current == v) { set(v) } }

    fun view(): List<MenuItem?> {
        val s = app.settings
        val list = ArrayList<MenuItem?>()
        list += radio(
            p.viewMode, Ids.IDM_VIEW_LARGE_ICONS to ViewMode.LARGE_ICONS, Ids.IDM_VIEW_SMALL_ICONS to ViewMode.SMALL_ICONS,
            Ids.IDM_VIEW_LIST to ViewMode.LIST, Ids.IDM_VIEW_DETAILS to ViewMode.DETAILS,
        ) { app.setViewMode(p, it) }
        list += null
        list += radio(
            p.sortId, Ids.IDS_PROP_NAME to Panel.PROP_NAME, Ids.IDS_PROP_FILE_TYPE to Panel.PROP_EXTENSION,
            Ids.IDS_PROP_MTIME to Panel.PROP_MTIME, Ids.IDS_PROP_SIZE to Panel.PROP_SIZE, Ids.IDM_VIEW_ARANGE_NO_SORT to 0,
        ) { p.sort(it) }
        list += null
        list += item(Ids.IDM_VIEW_FLAT_VIEW, checked = p.isFlat) { app.setFlat(p, !p.isFlat) }
        list += MenuItem(Lang[Ids.IDM_VIEW_TWO_PANELS], checked = s.twoPanels) { app.setTwoPanels(!s.twoPanels) }
        val levels = listOf(-3, -1, 0, 7, 9)
        val now = System.currentTimeMillis()
        list += MenuItem(
            app.formatTime(now, s.timeLevel), checked = false,
            children = levels.map { l -> MenuItem(app.formatTime(now, l), checked = s.timeLevel == l) { s.timeLevel = l; app.updateEngines() } } +
                listOf(null, MenuItem("UTC", checked = s.timeUtc) { s.timeUtc = !s.timeUtc; app.updateEngines() }),
        )
        list += MenuItem(
            Lang[Ids.IDM_VIEW_TOOLBARS], checked = false,
            children = listOf(
                MenuItem(Lang[Ids.IDM_VIEW_ARCHIVE_TOOLBAR], checked = s.archiveToolbar) { s.archiveToolbar = !s.archiveToolbar },
                MenuItem(Lang[Ids.IDM_VIEW_STANDARD_TOOLBAR], checked = s.standardToolbar) { s.standardToolbar = !s.standardToolbar },
                null,
                MenuItem(Lang[Ids.IDM_VIEW_TOOLBARS_LARGE_BUTTONS], checked = s.largeButtons) { s.largeButtons = !s.largeButtons },
                MenuItem(Lang[Ids.IDM_VIEW_TOOLBARS_SHOW_BUTTONS_TEXT], checked = s.buttonsText) { s.buttonsText = !s.buttonsText },
            ),
        )
        list += MenuItem(tr("Hidden files"), checked = s.showHidden) {
            s.showHidden = !s.showHidden
            app.launch { app.activePanels().forEach { it.updateRows() } }
        }
        list += null
        list += item(Ids.IDM_OPEN_ROOT_FOLDER, checked = false) { app.openRootFolder(p) }
        list += item(Ids.IDM_OPEN_PARENT_FOLDER, checked = false) { app.goUp(p) }
        list += item(Ids.IDM_FOLDERS_HISTORY, checked = false) { app.foldersHistory(p) }
        list += item(Ids.IDM_VIEW_REFRESH, checked = false) { p.refresh() }
        list += MenuItem(Lang[Ids.IDM_VIEW_AUTO_REFRESH], checked = s.autoRefresh) { s.autoRefresh = !s.autoRefresh }
        return list
    }

    // ---------- Favorites ----------

    fun favorites(): List<MenuItem?> {
        val saved = app.settings.favorites
        fun name(i: Int) = Lang[Ids.IDS_BOOKMARK] + " ${(i + 1) % 10}"
        val add = MenuItem(
            Lang[Ids.IDM_ADD_TO_FAVORITES], Icons.Star,
            children = List(10) { i ->
                MenuItem(name(i) + (saved.getOrNull(i)?.takeIf { it.isNotEmpty() }?.let { "  $it" } ?: "")) { app.setFavorite(i, p.path) }
            },
        )
        val list = ArrayList<MenuItem?>()
        list += add
        list += MenuItem(tr("Add to Home screen"), Icons.OpenIn, enabled = p.isFs && !p.isRoot) { app.addShortcut(p.path) }
        list += null
        for (i in 0 until 10) {
            val path = saved.getOrNull(i) ?: ""
            if (path.isEmpty()) list += MenuItem(name(i), enabled = false)
            else list += item(path, Icons.Folder, colored = true) { app.openPath(p, path) }
        }
        return list
    }

    // ---------- Tools, Help ----------

    fun tools(): List<MenuItem?> {
        val list = arrayListOf<MenuItem?>(
            MenuItem(Lang[Ids.IDM_OPTIONS]) { app.open(OptionsDialog()) },
            null,
            MenuItem(Lang[Ids.IDM_BENCHMARK]) { app.open(BenchmarkDialog(app)) },
            MenuItem(Lang[Ids.IDM_BENCHMARK] + " *") { app.open(BenchmarkDialog(app, true)) },
            null,
            MenuItem(Lang[Ids.IDM_TEMP_DIR]) { app.open(TempFilesDialog()) },
            null,
            item(tr("Root explorer"), Icons.Root, checked = p.isRoot, colored = true) {
                if (!app.settings.rootMode) {
                    app.settings.rootMode = true
                    app.updatePlaces()
                }
                app.switchRoot(p, !p.isRoot)
            },
        )
        if (p.isRoot && p.isFs) list += item(tr("Mount for writing") + " / " + tr("read only")) { app.remount(p) }
        if (app.isRootConnected) list += MenuItem(tr("Disconnect root access")) { app.disconnectRoot() }
        return list
    }

    fun help(): List<MenuItem?> = listOf(
        MenuItem(Lang[Ids.IDM_HELP_CONTENTS]) { app.open(HelpScreen("start.htm")) },
        null,
        MenuItem(Lang[Ids.IDM_ABOUT]) { app.open(AboutDialog()) },
    )

    // ---------- context menu ----------

    /** Items of 7-Zip in the context menu: the key is saved in the settings */
    fun zipItems(p: Panel): List<Pair<String, MenuItem>> {
        val sel = p.operated()
        if (sel.isEmpty() || !p.isFs) return emptyList()
        val files = sel.filter { !p.items.isDir(it) }
        val one = files.singleOrNull()?.takeIf { sel.size == 1 }
        val list = ArrayList<Pair<String, MenuItem>>()
        val names = files.map { p.items.names[it] }
        // as in 7-Zip: commands for archives aren't shown for files that are not archives
        val canBeArchive = files.size == sel.size && names.all { !FileTypes.isAlwaysStart(it) || FileTypes.isArchive(it) || FileTypes.ext(it) in setOf("exe", "docx", "xlsx", "pptx", "odt", "ods", "epub", "jar", "msi", "chm") } &&
            names.any { !FileTypes.isText(it) && !FileTypes.isImage(it) && !FileTypes.isAudio(it) && !FileTypes.isVideo(it) }
        fun short(s: String) = if (s.length <= 40) s else s.take(18) + " ... " + s.takeLast(18)
        if (canBeArchive) {
            if (one != null) list += "open" to item(Ids.IDS_CONTEXT_OPEN, Icons.Archive, colored = true) { app.openItem(p, one, OpenMode.INSIDE) }
            list += "extract" to item(Ids.IDS_CONTEXT_EXTRACT, Icons.Extract, colored = true) { app.extract(p) }
            list += "extractHere" to item(Ids.IDS_CONTEXT_EXTRACT_HERE, Icons.Extract, colored = true) { app.extractFast(p, false) }
            val folder = (if (one != null) ArchiveName.subFolder(names[0]) else "*") + "/"
            list += "extractTo" to item(Lang.format(Ids.IDS_CONTEXT_EXTRACT_TO, "\"" + short(folder) + "\""), Icons.Extract, colored = true) { app.extractFast(p, true) }
            list += "test" to item(Ids.IDS_CONTEXT_TEST, Icons.Test, colored = true) { app.test(p) }
        }
        list += "compress" to item(Ids.IDS_CONTEXT_COMPRESS, Icons.Add, colored = true) { app.addToArchive(p) }
        val paths = sel.map { p.fullPath(it) }
        val name = ArchiveName.create(paths, p.engine, sel.size == 1 && p.items.isDir(sel[0]))
        for (type in listOf("7z", "zip"))
            list += "compress." + type to item(Lang.format(Ids.IDS_CONTEXT_COMPRESS_TO, "\"" + short("$name.$type") + "\""), Icons.Add, colored = true) { app.compressTo(p, type) }
        list += "crc" to crcMenu(true)
        return list
    }

    fun context(): List<MenuItem?> {
        val s = app.settings
        val sel = p.operated()
        val one = sel.singleOrNull()
        val file = one != null && !p.items.isDir(one)
        var zip: List<MenuItem?> = zipItems(p).filter { it.first !in s.menuHidden }.map { it.second }
        if (!s.menuIcons) zip = zip.map { m -> m?.let { MenuItem(it.text, null, it.checked, it.enabled, it.children, action = it.action) } }
        if (s.menuCascaded && zip.isNotEmpty()) zip = listOf(MenuItem(APP_NAME, Icons.Archive, children = zip, colored = true))
        val writable = p.folder?.isReadOnly != true
        val list = ArrayList<MenuItem?>()
        if (one != null) list += MenuItem(Lang[Ids.IDM_OPEN], Icons.OpenIn, bold = true) { open(p, OpenMode.AUTO) }
        if (file) list += MenuItem(tr("Open with..."), Icons.OpenIn) { open(p, OpenMode.OUTSIDE) }
        if (file) list += MenuItem(Lang[Ids.IDM_FILE_EDIT], Icons.Edit) { open(p, OpenMode.EDIT) }
        list += null
        list += zip
        if (!p.isFs) {
            list += item(Ids.IDS_EXTRACT, Icons.Extract, colored = true) { app.copyTo(p, false) }
            list += item(Ids.IDS_TEST, Icons.Test, colored = true) { app.test(p) }
        }
        list += null
        list += MenuItem(tr("Cut"), Icons.Move, enabled = writable, colored = true) { app.setClipboard(p, true) }
        list += MenuItem(tr("Copy"), Icons.Copy, colored = true) { app.setClipboard(p, false) }
        list += item(Ids.IDM_COPY_TO, Icons.Copy, colored = true) { app.copyTo(p, false) }
        list += item(Ids.IDM_MOVE_TO, Icons.Move, enabled = writable, colored = true) { app.copyTo(p, true) }
        if (one != null) list += item(Ids.IDM_RENAME, Icons.Edit, enabled = writable) { app.rename(p) }
        list += item(Ids.IDM_DELETE, Icons.Delete, enabled = writable, colored = true) { app.delete(p) }
        if (sel.any { !p.items.isDir(it) }) list += item(tr("Share"), Icons.Share) { app.share(p) }
        list += null
        if (one != null) list += MenuItem(tr("Copy path"), Icons.Paste) { app.copyText(p.fullPath(one)) }
        if (p.isFs && (p.isRoot || one != null && p.items.has(one, ItemFlags.LINK))) list += item(tr("Permissions") + "...", Icons.Lock) { app.permissions(p) }
        if (!p.isFs && one != null) list += item(Ids.IDM_COMMENT, Icons.Edit, enabled = writable) { app.comment(p) }
        list += item(Ids.IDM_PROPERTIES, Icons.Info, colored = true) { app.properties(p) }
        return list
    }

    // ---------- toolbar ----------

    fun add() = app.launch { app.addToArchive(p) }
    fun extract() = app.launch { app.extract(p) }
    fun test() = app.launch { app.test(p) }
    fun copy() = app.launch { app.copyTo(p, false) }
    fun move() = app.launch { app.copyTo(p, true) }
    fun delete() = app.launch { app.delete(p) }
    fun info() = app.launch { app.properties(p) }
}
