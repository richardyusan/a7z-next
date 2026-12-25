package io.github.richardyusan.a7znext.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.richardyusan.a7znext.lang.Ids
import io.github.richardyusan.a7znext.lang.Lang
import io.github.richardyusan.a7znext.lang.tr
import io.github.richardyusan.a7znext.logic.App
import io.github.richardyusan.a7znext.logic.BrowseDialog
import io.github.richardyusan.a7znext.logic.ChoiceDialog
import io.github.richardyusan.a7znext.logic.HistoryDialog
import io.github.richardyusan.a7znext.logic.InputDialog
import io.github.richardyusan.a7znext.logic.LinkDialog
import io.github.richardyusan.a7znext.logic.MemoryDialog
import io.github.richardyusan.a7znext.logic.MessageDialog
import io.github.richardyusan.a7znext.logic.MessageKind
import io.github.richardyusan.a7znext.logic.OverwriteDialog
import io.github.richardyusan.a7znext.logic.Panel
import io.github.richardyusan.a7znext.logic.PasswordDialog
import io.github.richardyusan.a7znext.logic.PermissionsDialog
import io.github.richardyusan.a7znext.logic.ProgressDialog
import io.github.richardyusan.a7znext.logic.PropertiesDialog
import io.github.richardyusan.a7znext.logic.SplitDialog
import io.github.richardyusan.a7znext.logic.TextDialog
import io.github.richardyusan.a7znext.logic.VolumeSizes
import io.github.richardyusan.a7znext.logic.copyText
import io.github.richardyusan.a7znext.logic.modeText

@Composable
fun MessageUi(d: MessageDialog) {
    val (icon, color) = when (d.kind) {
        MessageKind.ERROR -> Icons.Close to Color(0xFFD91C15)
        MessageKind.WARNING -> Icons.InfoLine to Color(0xFFF59E0B)
        MessageKind.QUESTION -> Icons.Question to Color(0xFF1E78D6)
        MessageKind.INFO -> Icons.Check to Color(0xFF12A52E)
    }
    DialogFrame(d.title, null, 420.dp, buttons = {
        // the main button is the last on Android
        d.buttons.indices.reversed().forEach { i -> if (i == 0) MainButton(d.buttons[i]) { d.close(i) } else SimpleButton(d.buttons[i]) { d.close(i) } }
    }) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(36.dp).clip(androidx.compose.foundation.shape.CircleShape).background(color), contentAlignment = Alignment.Center) {
                Icon(icon, null, Modifier.size(22.dp), tint = Color.White)
            }
            SelectionContainer(Modifier.weight(1f)) { Text(d.text, Modifier.padding(top = 6.dp), color = look.text, fontSize = 15.sp, lineHeight = 20.sp) }
        }
    }
}

/** It opens the keyboard for the first field */
@Composable
private fun rememberFocus(): FocusRequester {
    val f = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { f.requestFocus() } }
    return f
}

@Composable
fun BrowseButton(onClick: () -> Unit) = SimpleButton("...", Modifier.width(56.dp), onClick = onClick)

/** It shows the window with folders. The result is null, if the user canceled that. */
suspend fun App.browse(title: String, start: String, folders: Boolean = true, name: String = "", asRoot: Boolean = false): String? {
    val p = Panel(this, 0, isBrowser = true)
    try {
        val e = if (asRoot) rootEngine else null
        if (e != null) runCatching {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { io.github.richardyusan.a7znext.logic.FolderRef(e, e.folderOpenFs(start.trimEnd('/') + "/")) }
                .let { p.setFolder(it, emptyList()) }
        }
        if (p.folder == null) openExistingParent(p, start)
        return show(BrowseDialog(title, p, folders, name))
    } finally {
        p.release()
    }
}

@Composable
fun InputUi(app: App, d: InputDialog) {
    val focus = rememberFocus()
    DialogFrame(d.title, d::back, buttons = { OkCancel(d::back, d.okLabel ?: Lang[Ids.OK]) { d.close(d.text) } }) {
        Label(d.label)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Field(
                d.text, { d.text = it }, Modifier.weight(1f).focusRequester(focus), history = d.history, onDone = { d.close(d.text) },
                singleLine = !d.multiline, minLines = if (d.multiline) 4 else 1, selectTo = d.selectionEnd,
            )
            if (d.browseFolder) BrowseButton {
                app.launch { app.browse(Lang[Ids.IDS_SET_FOLDER], d.text.ifEmpty { "/" }, asRoot = app.panel.isRoot)?.let { d.text = it } }
            }
        }
        if (d.info.isNotEmpty()) SelectionContainer { Text(d.info, color = look.dimText, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 24) }
    }
}

@Composable
fun PasswordUi(app: App, d: PasswordDialog) {
    val focus = rememberFocus()
    fun ok() {
        app.settings.showPassword = d.show
        d.close(d.text)
    }
    DialogFrame(Lang[Ids.IDD_PASSWORD], d::back, 400.dp, buttons = { OkCancel(d::back, onOk = ::ok) }) {
        Label(Lang[Ids.IDT_PASSWORD_ENTER])
        PasswordField(d.text, { d.text = it }, d.show, Modifier.focusRequester(focus), ::ok)
        CheckBox(Lang[Ids.IDX_PASSWORD_SHOW], d.show) { d.show = it }
    }
}

@Composable
fun OverwriteUi(d: OverwriteDialog) {
    val l = look
    @Composable
    fun file(path: String, size: Long, time: String) {
        Row(
            Modifier.fillMaxWidth().clip(l.smallShape).background(l.window).padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            FileIcon(path.trimEnd('/').substringAfterLast('/'), path.endsWith("/"), Modifier.size(40.dp))
            Column {
                Text(path, color = l.text, fontSize = 14.sp, lineHeight = 18.sp)
                if (size >= 0) Text(Lang.format(Ids.IDS_FILE_SIZE, Panel.formatSize(size)), color = l.dimText, fontSize = 13.sp)
                if (time.isNotEmpty()) Text(Lang[Ids.IDS_PROP_MTIME] + ": " + time, color = l.dimText, fontSize = 13.sp)
            }
        }
    }
    DialogFrame(Lang[Ids.IDD_OVERWRITE], { d.close(5) }, 480.dp) {
        Label(Lang[Ids.IDT_OVERWRITE_HEADER])
        Label(Lang[Ids.IDT_OVERWRITE_QUESTION_BEGIN])
        file(d.oldPath, d.oldSize, d.oldTime)
        Label(Lang[Ids.IDT_OVERWRITE_QUESTION_END])
        file(d.newPath, d.newSize, d.newTime)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MainButton(Lang[Ids.YES], Modifier.weight(1f)) { d.close(0) }
            SimpleButton(Lang[Ids.IDB_YES_TO_ALL], Modifier.weight(1f)) { d.close(1) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SimpleButton(Lang[Ids.NO], Modifier.weight(1f)) { d.close(2) }
            SimpleButton(Lang[Ids.IDB_NO_TO_ALL], Modifier.weight(1f)) { d.close(3) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SimpleButton(Lang[Ids.IDB_AUTO_RENAME], Modifier.weight(1f)) { d.close(4) }
            SimpleButton(Lang[Ids.CANCEL], Modifier.weight(1f)) { d.close(5) }
        }
    }
}

@Composable
fun MemoryUi(d: MemoryDialog) = DialogFrame(Lang[Ids.IDD_MEM], { d.close(-1) }, buttons = { OkCancel({ d.close(-1) }, onOk = d::ok) }) {
    val s = StringBuilder(Lang[Ids.IDS_MEM_REQUIRES_BIG_MEM])
    fun size(gb: Int, id: Int) = s.append("\n\n").append(gb).append(" GB : ").append(Lang[id])
    size(d.requiredGB, Ids.IDS_MEM_REQUIRED_MEM_SIZE)
    if (d.limitGB > 0) size(d.limitGB, Ids.IDS_MEM_CURRENT_MEM_LIMIT)
    size(d.ramGB, Ids.IDS_MEM_RAM_SIZE)
    if (d.arcPath.isNotEmpty()) s.append("\n\n").append(d.arcPath)
    if (d.filePath.isNotEmpty()) s.append("\n").append(Lang[if (d.testMode) Ids.IDS_PROGRESS_TESTING else Ids.IDS_PROGRESS_EXTRACTING]).append(": ").append(d.filePath)
    Text(s.toString(), color = look.text, fontSize = 14.sp, lineHeight = 19.sp)
    Group(Lang[Ids.IDG_MEM_ACTION]) {
        Radio(Lang[Ids.IDR_MEM_ACTION_ALLOW], d.allow) { d.allow = true }
        Radio(Lang[Ids.IDR_MEM_ACTION_SKIP_ARC], !d.allow) { d.allow = false }
    }
    CheckBox(Lang[Ids.IDX_MEM_SAVE_LIMIT], d.save, enabled = d.allow) { d.save = it }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Field(d.limit.toString(), { t -> d.limit = t.filter { it.isDigit() }.take(4).toIntOrNull() ?: 0 }, Modifier.width(110.dp), enabled = d.allow && d.save, keyboard = KeyboardType.Number)
        Label("GB")
    }
    if (d.showRemember) CheckBox(Lang[Ids.IDX_MEM_REMEMBER], d.remember) { d.remember = it }
}

@Composable
fun PropertiesUi(app: App, d: PropertiesDialog) {
    val l = look
    DialogFrame(d.title, d::back, 560.dp, scroll = false, buttons = {
        SimpleButton(tr("Copy")) { app.copyText(d.pairs.joinToString("\n") { (a, b) -> if (a.isEmpty() && b.isEmpty()) "" else "$a: $b" }) }
        MainButton(Lang[Ids.OK]) { d.close(Unit) }
    }) {
        LazyColumn(Modifier.fillMaxWidth().clip(l.smallShape).border(1.dp, l.border, l.smallShape).background(l.field)) {
            itemsIndexed(d.pairs) { i, (name, value) ->
                if (name.isEmpty() && value.isEmpty()) Spacer(Modifier.fillMaxWidth().height(10.dp).background(l.window))
                else {
                    if (i > 0) HorizontalDivider(color = l.gridLine)
                    // long values, for example checksums, are below the name
                    if (value.length > 40 || name.length > 28) Column(Modifier.fillMaxWidth().copyOnHold(app, value).padding(horizontal = 12.dp, vertical = 7.dp)) {
                        Text(name, color = l.dimText, fontSize = 13.sp)
                        Text(value, color = l.text, fontSize = 14.sp, lineHeight = 18.sp, fontFamily = if (' ' in value.trim()) null else FontFamily.Monospace)
                    } else Row(Modifier.fillMaxWidth().copyOnHold(app, value).padding(horizontal = 12.dp, vertical = 7.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(name, Modifier.weight(.42f), color = l.dimText, fontSize = 14.sp, lineHeight = 18.sp)
                        Text(value, Modifier.weight(.58f), color = l.text, fontSize = 14.sp, lineHeight = 18.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun Modifier.copyOnHold(app: App, text: String) = combinedClickable(onLongClickLabel = tr("Copy"), onLongClick = { app.copyText(text) }, onClick = {})

@Composable
fun HistoryUi(d: HistoryDialog) {
    val l = look
    DialogFrame(d.title, d::back, 560.dp, scroll = false, buttons = { SimpleButton(Lang[Ids.CANCEL], onClick = d::back) }) {
        LazyColumn(Modifier.fillMaxWidth().clip(l.smallShape).border(1.dp, l.border, l.smallShape).background(l.field)) {
            itemsIndexed(d.items, key = { _, s -> s }) { i, s ->
                if (i > 0) HorizontalDivider(color = l.gridLine)
                Row(Modifier.fillMaxWidth().clickable { d.close(s) }.heightIn(min = 46.dp).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Folder, null, Modifier.size(24.dp), tint = Color.Unspecified)
                    Text(s, Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 6.dp), color = l.text, fontSize = 14.sp, lineHeight = 18.sp)
                    SmallIconButton(Icons.Close, Lang[Ids.IDM_DELETE], size = 40.dp) { d.onDelete(s); d.items -= s }
                }
            }
        }
        if (d.items.isEmpty()) Label("0")
    }
}

@Composable
fun TextUi(app: App, d: TextDialog) = DialogFrame(d.title, d::back, 640.dp, buttons = {
    SimpleButton(tr("Copy")) { app.copyText(d.text) }
    MainButton(Lang[Ids.OK]) { d.close(Unit) }
}) { SelectionContainer { Text(d.text, color = look.text, fontSize = 13.sp, lineHeight = 18.sp) } }

@Composable
fun ChoiceUi(d: ChoiceDialog) = DialogFrame(d.title, d::back, 400.dp, buttons = { SimpleButton(Lang[Ids.CANCEL], onClick = d::back) }) {
    if (d.text.isNotEmpty()) Label(d.text, maxLines = 12)
    for ((i, s) in d.items.withIndex()) SimpleButton(s, Modifier.fillMaxWidth()) { d.close(i) }
}

@Composable
fun BrowseUi(app: App, d: BrowseDialog) {
    val p = d.panel
    val l = look
    fun ok() {
        val name = d.name.trim()
        if (d.folders) d.close(p.path) else if (name.isNotEmpty()) d.close(if (name.startsWith("/")) name else p.path + name)
    }
    DialogFrame(d.title, d::back, 640.dp, scroll = false, buttons = {
        SimpleButton(Lang[Ids.IDS_CREATE_FOLDER]) { app.launch { app.createInBrowser(p) } }
        SimpleButton(Lang[Ids.CANCEL], onClick = d::back)
        MainButton(Lang[Ids.OK], enabled = d.folders || d.name.isNotBlank(), onClick = ::ok)
    }) {
        AddressBar(app, p, browser = true)
        Box(Modifier.weight(1f, false).fillMaxWidth().height(420.dp).clip(l.smallShape).border(1.dp, l.border, l.smallShape).background(l.field)) {
            BrowserList(app, p, onFile = { i -> if (!d.folders) d.name = p.items.names[i] })
        }
        if (!d.folders) Field(d.name, { d.name = it }, Modifier.fillMaxWidth(), onDone = ::ok)
    }
}

@Composable
fun LinkUi(app: App, d: LinkDialog) = DialogFrame(Lang[Ids.IDD_LINK], d::back, 520.dp, buttons = {
    SimpleButton(Lang[Ids.CANCEL], onClick = d::back)
    MainButton(Lang[Ids.IDB_LINK_LINK]) { d.close(Unit) }
}) {
    Label(Lang[Ids.IDT_LINK_PATH_FROM])
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Field(d.from, { d.from = it }, Modifier.weight(1f), history = d.history)
        BrowseButton {
            app.launch {
                app.browse(Lang[Ids.IDS_SET_FOLDER], d.from.substringBeforeLast('/'), asRoot = d.engine !== app.engine)?.let { d.from = it + d.from.substringAfterLast('/') }
            }
        }
    }
    Label(Lang[Ids.IDT_LINK_PATH_TO])
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Field(d.to, { d.to = it }, Modifier.weight(1f))
        BrowseButton {
            app.launch {
                app.browse(Lang[Ids.IDT_LINK_PATH_TO], d.to.substringBeforeLast('/', "/"), folders = d.type == 2, name = d.to.substringAfterLast('/'), asRoot = d.engine !== app.engine)
                    ?.let { d.to = it.trimEnd('/') }
            }
        }
    }
    if (d.currentTarget.isNotEmpty()) Text(d.currentTarget, color = look.dimText, fontSize = 13.sp)
    Group(Lang[Ids.IDG_LINK_TYPE]) {
        Radio(Lang[Ids.IDR_LINK_TYPE_HARD], d.type == 0) { d.type = 0 }
        Radio(tr("Symbolic Link"), d.type == 1) { d.type = 1 }
    }
}

@Composable
fun PermissionsUi(d: PermissionsDialog) = DialogFrame(tr("Permissions"), d::back, 460.dp, buttons = { OkCancel(d::back) { d.close(Unit) } }) {
    val l = look
    Text(if (d.paths.size == 1) d.paths[0] else Lang.format(Ids.IDS_N_SELECTED_ITEMS, d.paths.size), color = l.dimText, fontSize = 13.sp)
    Column(Modifier.fillMaxWidth().clip(l.smallShape).border(1.dp, l.border, l.smallShape).padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.weight(1.3f))
            for (s in listOf(tr("Read"), tr("Write"), tr("Execute"))) Text(s, Modifier.weight(1f), color = l.dimText, fontSize = 12.sp, textAlign = TextAlign.Center, maxLines = 1)
        }
        for ((k, name) in listOf(tr("Owner"), tr("Group"), tr("Others")).withIndex()) Row(verticalAlignment = Alignment.CenterVertically) {
            Text(name, Modifier.weight(1.3f).padding(start = 12.dp), color = l.text, fontSize = 14.sp)
            for (b in 0..2) {
                val bit = 1 shl ((2 - k) * 3 + 2 - b)
                Box(Modifier.weight(1f).height(42.dp).clickable { d.toggle(bit) }, contentAlignment = Alignment.Center) {
                    androidx.compose.material3.Checkbox(d.mode and bit != 0, null)
                }
            }
        }
        HorizontalDivider(color = l.gridLine)
        Row(Modifier.padding(horizontal = 4.dp)) {
            for ((bit, s) in listOf(0x800 to "SetUID", 0x400 to "SetGID", 0x200 to "Sticky")) CheckBox(s, d.mode and bit != 0, Modifier.weight(1f)) { d.toggle(bit) }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Field(d.octal, d::enterOctal, Modifier.width(100.dp), keyboard = KeyboardType.Number)
        Text(modeText(d.mode).drop(1), color = l.text, fontSize = 17.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold)
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.weight(1f)) { Label("UID"); Field(d.uid, { s -> d.uid = s.filter { it.isDigit() } }, enabled = d.isRoot, keyboard = KeyboardType.Number) }
        Column(Modifier.weight(1f)) { Label("GID"); Field(d.gid, { s -> d.gid = s.filter { it.isDigit() } }, enabled = d.isRoot, keyboard = KeyboardType.Number) }
    }
    if (d.hasFolder) CheckBox(tr("Apply to files in folders"), d.recursive) { d.recursive = it }
    if (d.context.isNotEmpty()) Text("SELinux: " + d.context, color = l.dimText, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
}

@Composable
fun SplitUi(app: App, d: SplitDialog) = DialogFrame(Lang[Ids.IDD_SPLIT] + " : " + d.filePath.substringAfterLast('/'), d::back, 480.dp, buttons = { OkCancel(d::back) { d.close(Unit) } }) {
    Label(Lang[Ids.IDT_SPLIT_PATH])
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Field(d.path, { d.path = it }, Modifier.weight(1f), history = app.settings.copyHistory)
        BrowseButton { app.launch { app.browse(Lang[Ids.IDS_SET_FOLDER], d.path, asRoot = app.panel.isRoot)?.let { d.path = it } } }
    }
    Label(Lang[Ids.IDT_SPLIT_TO_VOLUMES])
    Field(d.volume, { d.volume = it }, Modifier.fillMaxWidth(), history = VolumeSizes.PRESETS, onDone = { d.close(Unit) })
}

// ---------- progress ----------

private fun time(ms: Long): String {
    if (ms < 0) return ""
    val s = ms / 1000
    return "%02d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60)
}

private fun shortSize(v: Long): String = when {
    v < 0 -> ""
    v >= 10000L shl 20 -> Panel.formatSize(v shr 30) + " GB"
    v >= 10000L shl 10 -> Panel.formatSize(v shr 20) + " MB"
    v >= 10000L -> Panel.formatSize(v shr 10) + " KB"
    else -> "$v B"
}

@Composable
fun ProgressUi(app: App, d: ProgressDialog) {
    val op = d.operation
    val i = op.info
    val l = look
    val title = buildString {
        if (op.isPaused) append(Lang[Ids.IDS_PROGRESS_PAUSED]).append(' ')
        if (i.percent >= 0 && !op.isFinished) append(i.percent).append("% ")
        append(op.title)
        if (i.titleName.isNotEmpty()) append(' ').append(i.titleName)
    }
    DialogFrame(title, null, 520.dp, scroll = false, buttons = {
        if (op.isFinished) {
            if (op.messages.isNotEmpty()) SimpleButton(tr("Copy")) { app.copyText(op.messages.joinToString("\n")) }
            MainButton(Lang[Ids.IDS_CLOSE]) { d.close(Unit) }
        } else {
            SimpleButton(Lang[Ids.IDB_PROGRESS_BACKGROUND]) { op.isInBackground = true }
            SimpleButton(if (op.isPaused) Lang[Ids.IDS_CONTINUE] else Lang[Ids.IDB_PAUSE]) { op.pause(!op.isPaused) }
            MainButton(Lang[Ids.CANCEL], enabled = !op.isStopping) { d.askCancel = true }
        }
    }) {
        @Composable
        fun row(id1: Int, v1: String, id2: Int, v2: String, bad: Boolean = false) = Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            @Composable
            fun cell(id: Int, v: String, modifier: Modifier, red: Boolean = false) = Row(modifier, horizontalArrangement = Arrangement.SpaceBetween) {
                Text(if (id == 0) "" else Lang.label(id), Modifier.weight(1f), color = l.dimText, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(v, color = if (red) l.rootAccent else l.text, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            }
            cell(id1, v1, Modifier.weight(1f), bad)
            cell(id2, v2, Modifier.weight(1.1f))
        }
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            row(Ids.IDT_PROGRESS_ELAPSED, time(i.elapsed), Ids.IDT_PROGRESS_TOTAL, shortSize(i.total))
            row(Ids.IDT_PROGRESS_REMAINING, time(i.remaining), Ids.IDT_PROGRESS_SPEED, if (i.speed < 0) "" else shortSize(i.speed) + "/s")
            row(Ids.IDT_PROGRESS_FILES, if (i.totalFiles > 0) "${i.files} / ${i.totalFiles}" else "${i.files}", Ids.IDT_PROGRESS_PROCESSED, shortSize(if (i.inSize >= 0) i.inSize else i.completed))
            row(Ids.IDT_PROGRESS_ERRORS, "${op.messages.size}", Ids.IDT_PROGRESS_PACKED, shortSize(i.outSize), op.messages.isNotEmpty())
            row(0, "", Ids.IDT_PROGRESS_RATIO, if (i.outSize >= 0 && i.inSize > 0) "${i.outSize * 100 / i.inSize}%" else "")
        }
        if (!op.isFinished) {
            if (i.status.isNotEmpty()) Text(i.status, color = l.text, fontSize = 14.sp, maxLines = 1)
            Column(Modifier.fillMaxWidth().height(36.dp)) {
                // folder and name are in separate lines, as in 7-Zip
                val k = i.filePath.trimEnd('/').lastIndexOf('/') + 1
                for (t in listOf(i.filePath.substring(0, k), i.filePath.substring(k))) {
                    if (t.isNotEmpty()) Text(t, color = l.text, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                }
            }
            val modifier = Modifier.fillMaxWidth().height(10.dp).clip(l.smallShape)
            val color = if (op.isPaused) Color(0xFFF5B800) else Color(0xFF12A52E)
            if (i.fraction >= 0) LinearProgressIndicator({ i.fraction }, modifier, color, l.gridLine, gapSize = 0.dp, drawStopIndicator = {})
            else LinearProgressIndicator(modifier, color, l.gridLine, gapSize = 0.dp)
        }
        if (op.messages.isNotEmpty()) LazyColumn(
            Modifier.weight(1f, false).fillMaxWidth().heightIn(max = 260.dp).clip(l.smallShape).border(1.dp, l.border, l.smallShape).background(l.field).padding(8.dp),
        ) {
            itemsIndexed(op.messages) { k, s -> Text("${k + 1}  $s", Modifier.padding(vertical = 3.dp), color = l.text, fontSize = 13.sp, lineHeight = 17.sp) }
        }
        if (d.askCancel && !op.isFinished) Row(
            Modifier.fillMaxWidth().clip(l.smallShape).background(l.selection).padding(10.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Label(Lang[Ids.IDS_PROGRESS_ASK_CANCEL], Modifier.weight(1f))
            SimpleButton(Lang[Ids.NO]) { d.askCancel = false }
            MainButton(Lang[Ids.YES]) { d.askCancel = false; op.stop() }
        }
    }
}
