package io.github.richardyusan.a7znext.ui

import android.graphics.Bitmap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.richardyusan.a7znext.engine.ItemFlags
import io.github.richardyusan.a7znext.lang.Ids
import io.github.richardyusan.a7znext.lang.Lang
import io.github.richardyusan.a7znext.lang.tr
import io.github.richardyusan.a7znext.logic.App
import io.github.richardyusan.a7znext.logic.FileTypes
import io.github.richardyusan.a7znext.logic.Panel
import io.github.richardyusan.a7znext.logic.Place
import io.github.richardyusan.a7znext.logic.PlaceKind
import io.github.richardyusan.a7znext.logic.ViewMode
import io.github.richardyusan.a7znext.logic.create
import io.github.richardyusan.a7znext.logic.goUp
import io.github.richardyusan.a7znext.logic.openItem
import io.github.richardyusan.a7znext.logic.openPath
import io.github.richardyusan.a7znext.view.ImageLoader
import java.util.Locale

fun iconOf(place: Place): ImageVector = when (place.kind) {
    PlaceKind.STORAGE -> Icons.Phone
    PlaceKind.SD_CARD -> Icons.SdCard
    PlaceKind.SYSTEM -> Icons.Device
    PlaceKind.ROOT -> Icons.Root
    PlaceKind.DOWNLOAD -> Icons.FolderDownload
    PlaceKind.PICTURES -> Icons.FolderImage
    PlaceKind.DOCUMENTS -> Icons.FolderText
    PlaceKind.MUSIC -> Icons.FolderMusic
    PlaceKind.MOVIES -> Icons.FolderVideo
    PlaceKind.FOLDER -> Icons.Folder
    PlaceKind.ARCHIVE -> Icons.Archive
}

// ---------- icons of files ----------

private fun iconFor(name: String): ImageVector {
    val ext = FileTypes.ext(name)
    return when {
        ext == "apk" || ext == "apks" || ext == "xapk" || ext == "apkm" -> Icons.AppFile
        FileTypes.isArchive(name) -> Icons.Archive
        FileTypes.isImage(name) -> Icons.ImageFile
        FileTypes.isAudio(name) -> Icons.AudioFile
        FileTypes.isVideo(name) -> Icons.VideoFile
        ext == "pdf" -> Icons.PdfFile
        ext in CODE -> Icons.CodeFile
        FileTypes.isText(name) || ext in setOf("doc", "docx", "odt", "rtf", "epub") -> Icons.TextFile
        else -> Icons.File
    }
}

private val CODE = "c h cc cpp cxx hpp java kt kts cs js ts jsx tsx mjs go rs swift dart php py rb pl lua sh bash bat cmd ps1 sql html htm css scss xml json yaml yml toml gradle smali".split(' ').toSet()

/** Icon of file with type of archive, or a small copy of image */
@Composable
fun FileIcon(name: String, isDir: Boolean, modifier: Modifier = Modifier, isLink: Boolean = false, imagePath: String? = null, imageKey: String = "", pixels: Int = 128) {
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val side = maxWidth
        if (imagePath != null) {
            val b by produceState<Bitmap?>(ImageLoader.cached(imageKey), imageKey) { if (value == null) value = ImageLoader.thumbnail(imagePath, imageKey, pixels) }
            b?.let {
                Image(it.asImageBitmap(), null, Modifier.size(side * .92f).clip(RoundedCornerShape(side / 9)), contentScale = ContentScale.Crop)
                return@BoxWithConstraints
            }
        }
        val icon = if (isDir) Icons.Folder else remember(name) { iconFor(name) }
        Icon(icon, null, Modifier.fillMaxSize(), tint = Color.Unspecified)
        val label = if (isDir) "" else if (icon === Icons.Archive) FileTypes.ext(name) else if (icon === Icons.PdfFile) "pdf" else ""
        if (label.isNotEmpty() && side >= 24.dp) Text(
            label.uppercase(Locale.ROOT).take(4),
            Modifier.align(if (icon === Icons.PdfFile) Alignment.Center else Alignment.BottomEnd)
                .padding(end = if (icon === Icons.PdfFile) 0.dp else side * .11f, bottom = if (icon === Icons.PdfFile) 0.dp else side * .15f, top = if (icon === Icons.PdfFile) side * .19f else 0.dp),
            color = if (icon === Icons.PdfFile) Color.White else Color(0xFF1B2140),
            fontSize = with(LocalDensity.current) { (side * if (label.length > 3) .22f else .27f).toSp() },
            lineHeight = with(LocalDensity.current) { (side * .3f).toSp() },
            fontWeight = FontWeight.Black, maxLines = 1, softWrap = false, overflow = TextOverflow.Visible,
        )
        if (isLink) Icon(Icons.OpenIn, null, Modifier.align(Alignment.BottomStart).size(side * .42f).background(look.field, RoundedCornerShape(3.dp)), tint = look.accent)
    }
}

@Composable
private fun ItemIcon(app: App, p: Panel, i: Int, size: Dp, pixels: Int) {
    if (i == Panel.PARENT) { Icon(Icons.FolderUp, null, Modifier.size(size), tint = Color.Unspecified); return }
    val items = p.items
    if (i >= items.size) return
    val name = items.names[i]
    val image = app.settings.thumbnails && p.isFs && !p.isRoot && !items.isDir(i) && FileTypes.isImage(name) && FileTypes.ext(name) != "svg"
    val path = p.fullPath(i)
    FileIcon(
        name, items.isDir(i), Modifier.size(size).alpha(if (items.has(i, ItemFlags.HIDDEN)) .55f else 1f), items.has(i, ItemFlags.LINK),
        if (image) path else null, if (image) "$path:${items.sizes[i]}:$pixels" else "", pixels,
    )
}

// ---------- address bar ----------

@Composable
fun AddressBar(app: App, p: Panel, browser: Boolean = false, onFocus: () -> Unit = {}) {
    val l = look
    var edit by remember { mutableStateOf<TextFieldValue?>(null) }
    var menu by remember { mutableStateOf(false) }
    val accent = if (p.isRoot) l.rootAccent else l.accent
    fun go(path: String, asRoot: Boolean = p.isRoot) = app.launch { onFocus(); app.openPath(p, path, asRoot) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        SmallIconButton(Icons.Up, Lang[Ids.IDM_OPEN_PARENT_FOLDER], tint = accent) { app.launch { onFocus(); app.goUp(p) } }
        Box(Modifier.weight(1f)) {
            Row(
                Modifier.fillMaxWidth().height(42.dp).clip(l.smallShape).background(l.field).border(1.dp, if (p.isRoot) l.rootAccent else l.border, l.smallShape),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    if (p.isRoot) Icons.Root else if (p.isArc) Icons.Archive else Icons.Folder, null,
                    Modifier.padding(start = 10.dp).size(24.dp), tint = Color.Unspecified,
                )
                val e = edit
                if (e == null) Box(
                    Modifier.weight(1f).fillMaxHeight().clickable(onClickLabel = tr("Edit path")) { onFocus(); edit = TextFieldValue(p.path, TextRange(p.path.length)) },
                    contentAlignment = Alignment.CenterStart,
                ) { CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) { ScrollText(p.path, Modifier.padding(horizontal = 8.dp), size = 15) } }
                else {
                    val focus = remember { FocusRequester() }
                    LaunchedEffect(Unit) { focus.requestFocus() }
                    BasicTextField(
                        e, { edit = it }, Modifier.weight(1f).padding(horizontal = 8.dp).focusRequester(focus), singleLine = true,
                        textStyle = TextStyle(color = l.text, fontSize = 15.sp), cursorBrush = SolidColor(l.focus),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go, autoCorrectEnabled = false),
                        keyboardActions = KeyboardActions(onGo = { edit = null; go(e.text) }),
                    )
                    SmallIconButton(Icons.Close, Lang[Ids.CANCEL], size = 38.dp) { edit = null }
                }
                SmallIconButton(Icons.ChevronDown, tr("Folders"), size = 42.dp) { onFocus(); menu = true }
            }
            DropdownMenu(menu, { menu = false }) {
                if (menu) {
                    // the folders from "/" to the current folder, as in the original program
                    val parts = p.path.trimEnd('/').split('/')
                    var path = ""
                    val storage = app.places.firstOrNull()?.path ?: "/"
                    var level = 0
                    for ((k, s) in parts.withIndex()) {
                        path += "$s/"
                        val target = path
                        // the levels above the storage aren't interesting for usual mode
                        if (!p.isRoot && storage.startsWith(target.trimEnd('/')) && target.trimEnd('/') != storage) continue
                        val isArc = k == parts.size - 1 && p.isArc && p.levels.isNotEmpty()
                        MenuRow(
                            if (k == 0) "/" else if (target.trimEnd('/') == storage) app.places[0].name else s,
                            icon = if (target.trimEnd('/') == storage) Icons.Phone else if (isArc) Icons.Archive else Icons.Folder,
                            tintIcon = false, level = minOf(level, 6), bold = k == parts.size - 1,
                        ) { menu = false; go(target) }
                        level++
                    }
                    HorizontalDivider(color = l.gridLine)
                    for (x in app.places) MenuRow(x.name, icon = iconOf(x), tintIcon = false, level = x.level) { menu = false; go(x.path, x.isRoot) }
                }
            }
        }
    }
}

// ---------- list ----------

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Modifier.itemClick(p: Panel, i: Int, onOpen: (Int) -> Unit, onMenu: (Int) -> Unit, onFocus: () -> Unit): Modifier =
    combinedClickable(
        onClick = {
            onFocus()
            if (p.selectMode && i != Panel.PARENT) p.toggle(i) else onOpen(i)
        },
        onLongClick = {
            onFocus()
            if (i == Panel.PARENT) return@combinedClickable
            if (i in p.selected && p.selectMode) onMenu(i)
            else {
                p.selected = if (p.selectMode) p.selected + i else setOf(i)
                p.focused = i
                p.selectMode = true
            }
        },
        onLongClickLabel = Lang[Ids.IDS_SELECT],
    ).semantics { selected = i in p.selected }

@Composable
fun FileList(app: App, p: Panel, onFocus: () -> Unit = {}, onMenu: (Int) -> Unit = {}, onOpen: (Int) -> Unit = { i -> app.launch { app.openItem(p, i) } }) {
    // the values are read here, so the list is updated after changes
    val rows = p.rows
    when (p.viewMode) {
        ViewMode.DETAILS -> DetailsList(app, p, rows, onFocus, onMenu, onOpen)
        else -> {
            val large = p.viewMode == ViewMode.LARGE_ICONS
            LazyVerticalGrid(
                if (large) GridCells.Adaptive(96.dp) else GridCells.Adaptive(if (p.viewMode == ViewMode.LIST) 150.dp else 210.dp),
                Modifier.fillMaxSize(), p.gridState,
            ) {
                items(rows.size, key = { rows.getOrElse(it) { -100 - it } }) { row ->
                    val i = rows.getOrElse(row) { return@items }
                    val sel = i in p.selected
                    val base = Modifier.padding(2.dp).clip(look.smallShape).background(if (sel) look.selection else Color.Transparent)
                        .then(if (i == p.focused) Modifier.border(1.dp, look.focus, look.smallShape) else Modifier).itemClick(p, i, onOpen, onMenu, onFocus)
                    if (large) Column(base.fillMaxWidth().height(116.dp).padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box { ItemIcon(app, p, i, 62.dp, 200); if (sel) SelectedMark(Modifier.align(Alignment.BottomEnd)) }
                        Text(p.name(i), Modifier.padding(top = 4.dp), color = look.text, fontSize = 13.sp, lineHeight = 15.sp, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.MiddleEllipsis)
                    } else Row(base.fillMaxWidth().height(44.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        SelectIcon(app, p, i, if (p.viewMode == ViewMode.LIST) 24.dp else 32.dp, onFocus)
                        Text(p.name(i), Modifier.padding(start = 8.dp), color = look.text, fontSize = 14.sp, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun SelectedMark(modifier: Modifier = Modifier) = Box(
    modifier.size(18.dp).background(look.accent, RoundedCornerShape(9.dp)), contentAlignment = Alignment.Center,
) { Icon(Icons.Check, null, Modifier.size(14.dp), tint = look.onAccent) }

/** Tap on the icon selects the item */
@Composable
private fun SelectIcon(app: App, p: Panel, i: Int, size: Dp, onFocus: () -> Unit) = Box(
    Modifier.then(
        if (i == Panel.PARENT) Modifier else Modifier.clickable(onClickLabel = Lang[Ids.IDS_SELECT]) {
            onFocus()
            if (!p.selectMode) { p.selectMode = true; p.selected = emptySet() }
            p.toggle(i)
        },
    ).padding(vertical = 4.dp),
) {
    ItemIcon(app, p, i, size, 96)
    if (i in p.selected) SelectedMark(Modifier.align(Alignment.BottomEnd))
}

private val SIZE_WIDTH = 80.dp
private val DATE_WIDTH = 122.dp

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DetailsList(app: App, p: Panel, rows: IntArray, onFocus: () -> Unit, onMenu: (Int) -> Unit, onOpen: (Int) -> Unit) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val l = look
    val columns = p.visibleColumns
    val viewport = maxWidth
    val nameWidth = maxOf(150.dp, viewport - SIZE_WIDTH - DATE_WIDTH)
    fun width(c: io.github.richardyusan.a7znext.logic.Column) = when {
        c.width > 0 && c.width != 88 && c.width != 128 -> c.width.dp
        c.id == Panel.PROP_NAME -> nameWidth
        c.id in Panel.DATE_PROPS -> DATE_WIDTH + app.settings.timeLevel.let { (if (it < 0) 0 else if (it == 0) 18 else 24 + it * 7).dp }
        c.width == 88 -> SIZE_WIDTH
        else -> c.width.dp
    }
    val widths = columns.map { width(it) }
    val total = maxOf(viewport, widths.fold(0.dp) { a, b -> a + b })
    val density = LocalDensity.current
    val sel = p.selected
    val textVersion = p.textVersion
    Column(Modifier.fillMaxHeight().horizontalScroll(p.headerScroll).width(total)) {
        // header
        var menu by remember { mutableStateOf(false) }
        Row(Modifier.fillMaxWidth().height(36.dp).background(l.window), verticalAlignment = Alignment.CenterVertically) {
            columns.forEachIndexed { k, c ->
                val w by rememberUpdatedState(widths[k])
                Box(Modifier.width(widths[k]).fillMaxHeight()) {
                    Row(
                        Modifier.fillMaxSize().combinedClickable(onLongClick = { menu = true }) { onFocus(); app.launch { p.sort(c.id) } }.padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = if (c.isNumber) Arrangement.End else Arrangement.Start,
                    ) {
                        Text(c.name, Modifier.weight(1f, false), color = l.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (p.sortId == c.id) Icon(if (p.sortAscending) Icons.SortUp else Icons.SortDown, null, Modifier.size(16.dp), tint = l.accent)
                    }
                    // the border of column: drag changes the width
                    Box(
                        Modifier.align(Alignment.CenterEnd).width(14.dp).fillMaxHeight().pointerInput(c.id) {
                            var start = 0f
                            var sum = 0f
                            detectHorizontalDragGestures(onDragStart = { start = w.value; sum = 0f }, onDragEnd = { p.saveColumns() }) { change, d ->
                                change.consume()
                                sum += d
                                c.width = (start + sum / density.density).toInt().coerceIn(40, 900).let { if (it == 88 || it == 128) it + 1 else it }
                            }
                        },
                        contentAlignment = Alignment.CenterEnd,
                    ) { Box(Modifier.width(1.dp).fillMaxHeight(.6f).background(l.border)) }
                }
            }
            DropdownMenu(menu, { menu = false }) {
                for (c in p.columns) MenuRow(c.name, checked = c.visible, enabled = c.id != Panel.PROP_NAME) { p.showColumn(c, !c.visible) }
            }
        }
        HorizontalDivider(color = l.border)
        LazyColumn(Modifier.fillMaxWidth().weight(1f), p.listState) {
            items(rows.size, key = { rows.getOrElse(it) { -100 - it } }) { row ->
                val i = rows.getOrElse(row) { return@items }
                val selected = i in sel
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 46.dp).background(if (selected) l.selection else Color.Transparent)
                        .then(if (i == p.focused) Modifier.border(1.dp, l.focus.copy(alpha = .7f), l.smallShape) else Modifier)
                        .itemClick(p, i, onOpen, onMenu, onFocus),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val texts = remember(textVersion, i, row) { p.rowTexts(row) }
                    columns.forEachIndexed { k, c ->
                        if (c.id == Panel.PROP_NAME) Row(Modifier.width(widths[k]).padding(start = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            SelectIcon(app, p, i, 32.dp, onFocus)
                            Column(Modifier.padding(start = 8.dp)) {
                                val prefix = if (i >= 0 && i < p.items.size) p.items.prefix(i) else ""
                                Text(p.name(i), color = l.text, fontSize = 14.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.MiddleEllipsis)
                                if (prefix.isNotEmpty()) Text(prefix, color = l.dimText, fontSize = 11.sp, lineHeight = 13.sp, maxLines = 1, overflow = TextOverflow.StartEllipsis)
                            }
                        } else Text(
                            texts.getOrElse(k) { "" }, Modifier.width(widths[k]).padding(horizontal = 6.dp), color = l.dimText, fontSize = 13.sp, lineHeight = 15.sp,
                            textAlign = if (c.isNumber) TextAlign.End else TextAlign.Start, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = if (c.isNumber || c.id in Panel.DATE_PROPS) LocalTextStyle.current.copy(textDirection = TextDirection.Ltr) else LocalTextStyle.current,
                        )
                    }
                }
                if (app.settings.gridLines) HorizontalDivider(color = l.gridLine)
            }
        }
    }
}

/** List of folders and files for "..." windows */
@Composable
fun BrowserList(app: App, p: Panel, onFile: (Int) -> Unit) {
    val rows = p.rows
    LazyColumn(Modifier.fillMaxSize(), p.listState) {
        items(rows.size) { row ->
            val i = rows.getOrElse(row) { return@items }
            val isDir = p.isDir(i)
            Row(
                Modifier.fillMaxWidth().clickable { if (isDir) app.launch { app.openItem(p, i) } else { p.focused = i; onFile(i) } }
                    .background(if (i == p.focused && i >= 0) look.selection else Color.Transparent).heightIn(min = 46.dp).padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ItemIcon(app, p, i, 30.dp, 96)
                Text(p.name(i), Modifier.weight(1f).padding(horizontal = 10.dp), color = look.text, fontSize = 15.sp, lineHeight = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (!isDir) Text(Panel.formatSize(maxOf(0, p.items.sizes[i])), color = look.dimText, fontSize = 13.sp)
            }
        }
    }
}

suspend fun App.createInBrowser(p: Panel) = create(p, true)

// ---------- panel ----------

@Composable
fun PanelView(app: App, p: Panel, modifier: Modifier, commands: Commands) {
    val l = look
    val focused = app.settings.twoPanels && app.focusedIndex == p.index
    fun focus() { if (app.settings.twoPanels) app.focusedIndex = p.index }
    Column(modifier.padding(horizontal = 6.dp)) {
        AddressBar(app, p, onFocus = ::focus)
        Column(
            Modifier.fillMaxWidth().weight(1f).padding(top = 6.dp).clip(l.shape).background(l.field)
                .border(if (focused) 1.5.dp else 1.dp, if (focused) (if (p.isRoot) l.rootAccent else l.focus) else l.border, l.shape),
        ) {
            Box(Modifier.fillMaxWidth().height(2.dp)) { if (p.isLoading) LinearProgressIndicator(Modifier.fillMaxWidth(), l.accent, Color.Transparent) }
            Box(Modifier.fillMaxWidth().weight(1f)) {
                var menu by remember { mutableStateOf(false) }
                FileList(app, p, ::focus, onMenu = { menu = true })
                Box(Modifier.align(Alignment.Center)) { PopupMenu(menu, { menu = false }) { commands.context() } }
                if (!app.hasStorageAccess && !p.isRoot && p.index == 0) AccessCard(app, Modifier.align(Alignment.Center))
                else if (p.folder != null && p.items.size == 0 && !p.isLoading) Text(tr("Folder is empty"), Modifier.align(Alignment.Center), color = l.dimText, fontSize = 15.sp)
            }
            HorizontalDivider(color = l.border)
            StatusBar(app, p, commands, ::focus)
        }
    }
}

@Composable
private fun AccessCard(app: App, modifier: Modifier) {
    val l = look
    Column(
        modifier.padding(20.dp).clip(l.shape).background(l.card).border(1.dp, l.border, l.shape).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Icons.FolderUp, null, Modifier.size(56.dp), tint = Color.Unspecified)
        Text(tr("A7z-next needs access to files"), color = l.text, fontSize = 17.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Text(tr("Allow access to all files, so A7z-next can show folders, create and extract archives."), color = l.dimText, fontSize = 14.sp, lineHeight = 19.sp, textAlign = TextAlign.Center)
        MainButton(tr("Allow access")) { app.requestStorageAccess() }
    }
}

/** 4 fields as in 7-Zip. In selection mode it has buttons for the selection. */
@Composable
private fun StatusBar(app: App, p: Panel, commands: Commands, onFocus: () -> Unit) {
    val l = look
    val texts = remember(p.selected, p.focused, p.items, p.textVersion) { p.statusTexts() }
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().background(l.window.copy(alpha = .6f)).heightIn(min = if (p.selectMode) 44.dp else 34.dp), verticalAlignment = Alignment.CenterVertically) {
        if (p.selectMode) {
            SmallIconButton(Icons.Close, Lang[Ids.IDM_DESELECT_ALL]) { onFocus(); p.selectAll(false) }
            SmallIconButton(Icons.SelectAll, Lang[Ids.IDM_SELECT_ALL]) { onFocus(); p.selectAll(true) }
        }
        Row(Modifier.weight(1f).horizontalScroll(remember { androidx.compose.foundation.ScrollState(0) }).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            texts.forEachIndexed { i, s ->
                if (s.isNotEmpty()) Text(s, color = if (i == 0) l.text else l.dimText, fontSize = 13.sp, maxLines = 1, fontWeight = if (i == 0 && p.selected.isNotEmpty()) FontWeight.SemiBold else null)
            }
        }
        if (p.selectMode) Box {
            SmallIconButton(Icons.More, tr("Menu")) { onFocus(); menu = true }
            PopupMenu(menu, { menu = false }) { commands.context() }
        }
    }
}
