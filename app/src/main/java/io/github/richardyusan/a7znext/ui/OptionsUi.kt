package io.github.richardyusan.a7znext.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.richardyusan.a7znext.lang.APP_NAME
import io.github.richardyusan.a7znext.lang.Ids
import io.github.richardyusan.a7znext.lang.Lang
import io.github.richardyusan.a7znext.lang.tr
import io.github.richardyusan.a7znext.logic.App
import io.github.richardyusan.a7znext.logic.OptionsDialog
import io.github.richardyusan.a7znext.logic.Settings

/** Options: the pages are same as in 7-Zip. Changes work immediately. */
@Composable
fun OptionsUi(app: App, d: OptionsDialog) {
    var page by remember { mutableIntStateOf(d.page) }
    val l = look
    val names = listOf(Lang[Ids.IDD_SYSTEM], APP_NAME, Lang[Ids.IDD_FOLDERS], Lang[Ids.IDD_EDIT], Lang[Ids.IDD_SETTINGS], tr("Root"), Lang[Ids.IDD_LANG])
    DialogFrame(Lang[Ids.IDS_OPTIONS], d::back, 620.dp, scroll = false, buttons = {
        HelpButton(app, "fm/options.htm")
        MainButton(Lang[Ids.OK]) { d.close(Unit) }
    }) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            names.forEachIndexed { i, s ->
                val selected = i == page
                val view = remember { BringIntoViewRequester() }
                LaunchedEffect(selected) { if (selected) view.bringIntoView() }
                Box(
                    Modifier.bringIntoViewRequester(view).height(40.dp).clip(l.smallShape).background(if (selected) l.accent else l.window).clickable { page = i }.padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center,
                ) { Text(s, color = if (selected) l.onAccent else l.text, fontSize = 14.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, maxLines = 1) }
            }
        }
        if (page == 6) LanguagePage(app)
        else Column(Modifier.fillMaxWidth().heightIn(min = 340.dp).verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
            when (page) {
                0 -> SystemPage(app)
                1 -> MenuPage(app)
                2 -> FoldersPage(app)
                3 -> EditorPage(app)
                4 -> SettingsPage(app)
                5 -> RootPage(app)
            }
        }
    }
}

@Composable
private fun ColumnScope.SystemPage(app: App) {
    val l = look
    Label(tr("A7z-next can open files of these types from other programs. Android asks for the program, when you open a file."), maxLines = 6)
    Row(Modifier.clip(l.smallShape).background(l.window).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (app.hasStorageAccess) Icons.Check else Icons.Close, null, Modifier.size(22.dp), tint = if (app.hasStorageAccess) Color(0xFF12A52E) else l.rootAccent)
        Label(tr("Access to all files"), Modifier.weight(1f).padding(horizontal = 10.dp))
        SimpleButton(tr("Change")) { app.requestStorageAccess() }
    }
    Column(Modifier.fillMaxWidth().clip(l.smallShape).border(1.dp, l.border, l.smallShape)) {
        app.formats.filter { it.exts.isNotEmpty() && !it.isHash }.forEachIndexed { i, f ->
            if (i > 0) HorizontalDivider(color = l.gridLine)
            Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                FileIcon("a." + f.mainExt, false, Modifier.size(30.dp))
                Text(f.name, Modifier.weight(.35f).padding(start = 10.dp), color = l.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text(f.exts.joinToString(" "), Modifier.weight(.65f), color = l.dimText, fontSize = 13.sp, lineHeight = 16.sp)
            }
        }
    }
}

@Composable
private fun ColumnScope.MenuPage(app: App) {
    val s = app.settings
    CheckBox(Lang[Ids.IDX_SYSTEM_CASCADED_MENU], s.menuCascaded) { s.menuCascaded = it }
    CheckBox(Lang[Ids.IDX_SYSTEM_ICON_IN_MENU], s.menuIcons) { s.menuIcons = it }
    Label(Lang[Ids.IDT_SYSTEM_CONTEXT_MENU_ITEMS])
    val items = listOf(
        "open" to Lang[Ids.IDS_CONTEXT_OPEN], "extract" to Lang[Ids.IDS_CONTEXT_EXTRACT], "extractHere" to Lang[Ids.IDS_CONTEXT_EXTRACT_HERE],
        "extractTo" to Lang.format(Ids.IDS_CONTEXT_EXTRACT_TO, "<" + tr("Folder") + ">"), "test" to Lang[Ids.IDS_CONTEXT_TEST], "compress" to Lang[Ids.IDS_CONTEXT_COMPRESS],
        "compress.7z" to Lang.format(Ids.IDS_CONTEXT_COMPRESS_TO, "<" + tr("Archive") + ">.7z"),
        "compress.zip" to Lang.format(Ids.IDS_CONTEXT_COMPRESS_TO, "<" + tr("Archive") + ">.zip"), "crc" to "CRC SHA",
    )
    Column(Modifier.fillMaxWidth().clip(look.smallShape).border(1.dp, look.border, look.smallShape).padding(horizontal = 4.dp)) {
        for ((key, name) in items) CheckBox(name, key !in s.menuHidden) { s.menuHidden = if (it) s.menuHidden - key else s.menuHidden + key }
    }
}

@Composable
private fun ColumnScope.FoldersPage(app: App) {
    val s = app.settings
    fun set(mode: Int) { s.workDirMode = mode; app.updateEngines() }
    Group(Lang[Ids.IDT_FOLDERS_WORKING_FOLDER]) {
        Radio(Lang[Ids.IDR_FOLDERS_WORK_SYSTEM], s.workDirMode == 0) { set(0) }
        Radio(Lang[Ids.IDR_FOLDERS_WORK_CURRENT], s.workDirMode == 1) { set(1) }
        Radio(Lang[Ids.IDR_FOLDERS_WORK_SPECIFIED], s.workDirMode == 2) { set(2) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Field(s.workDirPath, { s.workDirPath = it }, Modifier.weight(1f), enabled = s.workDirMode == 2, onDone = { app.updateEngines() })
            BrowseButton {
                app.launch {
                    app.browse(Lang[Ids.IDS_FOLDERS_SET_WORK_PATH_TITLE], s.workDirPath.ifEmpty { app.places[0].path })?.let { s.workDirPath = it; set(2) }
                }
            }
        }
    }
    Label(tr("System temp folder") + ":")
    ScrollText(app.tempRoot.path, color = look.dimText, size = 13)
}

@Composable
private fun ColumnScope.EditorPage(app: App) {
    val s = app.settings
    CheckBox(tr("Use built-in notepad for text files"), s.internalEditor) { s.internalEditor = it }
    CheckBox(tr("Use built-in viewer for images"), s.internalViewer) { s.internalViewer = it }
    HorizontalDivider(color = look.gridLine)
    CheckBox(tr("Word wrap"), s.editorWordWrap) { s.editorWordWrap = it }
    val sizes = listOf(10, 11, 12, 13, 14, 15, 16, 18, 20, 22, 24, 28, 32)
    LabeledCombo(tr("Font size"), sizes.map { "$it" }, sizes.indexOf(s.editorFontSize), fieldWidth = 110.dp) { s.editorFontSize = sizes[it] }
    val tabs = listOf(2, 3, 4, 8)
    LabeledCombo(tr("Tab size"), tabs.map { "$it" }, tabs.indexOf(s.editorTabSize), fieldWidth = 110.dp) { s.editorTabSize = tabs[it] }
    Text(
        "fun main() {\n" + " ".repeat(s.editorTabSize) + "println(\"$APP_NAME\")\n}",
        Modifier.fillMaxWidth().clip(look.smallShape).background(look.window).padding(12.dp), color = look.text, fontFamily = FontFamily.Monospace,
        fontSize = s.editorFontSize.sp, lineHeight = (s.editorFontSize * 1.35f).sp,
    )
}

@Composable
private fun ColumnScope.SettingsPage(app: App) {
    val s = app.settings
    fun rows() { app.launch { app.activePanels().forEach { it.updateRows() } } }
    CheckBox(Lang[Ids.IDX_SETTINGS_SHOW_DOTS], s.showDots) { s.showDots = it; rows() }
    CheckBox(tr("Show small copies of images"), s.thumbnails) { s.thumbnails = it }
    CheckBox(Lang[Ids.IDX_SETTINGS_SHOW_GRID], s.gridLines) { s.gridLines = it }
    CheckBox(tr("Show hidden files"), s.showHidden) { s.showHidden = it; rows() }
    HorizontalDivider(color = look.gridLine)
    LabeledCombo(tr("Theme"), listOf(tr("ZIP colors"), tr("Colors of wallpaper"), tr("Classic")), s.theme, fieldWidth = 190.dp) { s.theme = it }
    LabeledCombo(tr("Dark mode"), listOf(tr("As in the system"), tr("Off"), tr("On")), s.darkMode, fieldWidth = 190.dp) { s.darkMode = it }
    HorizontalDivider(color = look.gridLine)
    Label(tr("Maximum amount of RAM memory usage allowed to unpack archives") + ":", maxLines = 4)
    var text by remember { mutableStateOf(if (s.memoryLimitGB > 0) "${s.memoryLimitGB}" else "${maxOf(1, minOf(4, app.ramGB / 2))}") }
    fun apply(on: Boolean) { s.memoryLimitGB = if (on) text.toIntOrNull()?.coerceIn(1, 0xFFFF) ?: 4 else 0; app.updateEngines() }
    Row(verticalAlignment = Alignment.CenterVertically) {
        CheckBox("", s.memoryLimitGB > 0, Modifier.width(48.dp)) { apply(it) }
        Field(text, { t -> text = t.filter { it.isDigit() }.take(4); if (text.isNotEmpty()) apply(true) }, Modifier.width(96.dp), enabled = s.memoryLimitGB > 0, keyboard = KeyboardType.Number)
        Label("GB / ${app.ramGB} GB", Modifier.padding(start = 10.dp))
    }
}

@Composable
private fun ColumnScope.RootPage(app: App) {
    val s = app.settings
    val l = look
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Root, null, Modifier.size(44.dp), tint = Color.Unspecified)
        Column {
            Text(tr("Root explorer"), color = l.text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Text(
                if (app.isRootConnected) tr("Root access is connected") else if (app.isRootAvailable) tr("The program su was found") else tr("The program su wasn't found"),
                color = if (app.isRootConnected) Color(0xFF12A52E) else l.dimText, fontSize = 13.sp,
            )
        }
    }
    CheckBox(tr("Use root access for folders that Android protects"), s.rootMode) { s.rootMode = it; app.updatePlaces() }
    Label(
        tr("With root access A7z-next shows all folders, for example /data, /system, /vendor. All commands work there: copy, move, delete, rename, edit, permissions, owner, archives. The device must have Magisk, KernelSU, APatch or a similar program."),
        maxLines = 20,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SimpleButton(if (app.isRootConnected) tr("Disconnect") else tr("Check access")) {
            if (app.isRootConnected) app.disconnectRoot()
            else app.launch { if (app.connectRoot() != null) { s.rootMode = true; app.updatePlaces() } }
        }
    }
}

@Composable
private fun ColumnScope.LanguagePage(app: App) {
    val s = app.settings
    val l = look
    val list = remember { listOf<io.github.richardyusan.a7znext.lang.LangInfo?>(null) + Lang.languages }
    val state = rememberLazyListState()
    LaunchedEffect(Unit) { list.indexOfFirst { it?.code == s.language }.takeIf { it > 3 }?.let { state.scrollToItem(it - 2) } }
    LazyColumn(Modifier.fillMaxWidth().weight(1f, false).height(420.dp).clip(l.smallShape).border(1.dp, l.border, l.smallShape), state) {
        items(list) { x ->
            val code = x?.code ?: ""
            Row(
                Modifier.fillMaxWidth().clickable { app.setLanguage(code) }.background(if (code == s.language) l.selection else Color.Transparent).heightIn(min = 44.dp).padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(code == s.language, null)
                Text(x?.englishName ?: tr("As in the system"), Modifier.weight(1f).padding(horizontal = 10.dp), color = l.text, fontSize = 15.sp)
                if (x != null && x.nativeName != x.englishName) Text(x.nativeName, color = l.dimText, fontSize = 14.sp)
            }
        }
    }
}
