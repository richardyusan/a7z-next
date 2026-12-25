package io.github.richardyusan.a7znext.ui

import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import io.github.richardyusan.a7znext.BuildConfig
import io.github.richardyusan.a7znext.lang.Ids
import io.github.richardyusan.a7znext.lang.Lang
import io.github.richardyusan.a7znext.lang.tr
import io.github.richardyusan.a7znext.logic.AboutDialog
import io.github.richardyusan.a7znext.logic.App
import io.github.richardyusan.a7znext.logic.BenchmarkDialog
import io.github.richardyusan.a7znext.logic.CompressDialog
import io.github.richardyusan.a7znext.logic.CompressOptionsDialog
import io.github.richardyusan.a7znext.logic.ExtractDialog
import io.github.richardyusan.a7znext.logic.HelpScreen
import io.github.richardyusan.a7znext.logic.TempFilesDialog
import io.github.richardyusan.a7znext.logic.TextDialog
import io.github.richardyusan.a7znext.logic.VolumeSizes
import io.github.richardyusan.a7znext.logic.sizeInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun HelpButton(app: App, topic: String) = SimpleButton(Lang[Ids.HELP]) { app.open(HelpScreen(topic)) }

/** One column on phones, two columns on wide screens as in the original dialog */
@Composable
private fun TwoColumns(first: @Composable ColumnScope.() -> Unit, second: @Composable ColumnScope.() -> Unit) = BoxWithConstraints {
    if (maxWidth >= 580.dp) Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        Column(Modifier.weight(1f), Arrangement.spacedBy(8.dp), content = first)
        Column(Modifier.weight(1f), Arrangement.spacedBy(8.dp), content = second)
    } else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { first(); second() }
}

// ---------- Add to Archive ----------

@Composable
fun CompressUi(app: App, d: CompressDialog) = DialogFrame(Lang[Ids.IDD_COMPRESS], d::back, 780.dp, Icons.Archive, buttons = {
    HelpButton(app, "fm/plugins/7-zip/add.htm")
    OkCancel(d::back) { app.launch { d.ok() } }
}) {
    val l = look
    Column {
        Label(Lang[Ids.IDT_COMPRESS_ARCHIVE])
        ScrollText(d.dirPrefix, Modifier.padding(vertical = 4.dp), l.dimText, 13)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Field(
                d.name, { d.name = it }, Modifier.weight(1f), history = app.settings.archiveHistory,
                onHistory = { d.pathChanged(it) }, onDone = { d.nameChanged() },
            )
            BrowseButton {
                app.launch { app.browse(Lang[Ids.IDS_COMPRESS_SET_ARCHIVE_BROWSE], d.dirPrefix, folders = false, name = d.name)?.let(d::pathChanged) }
            }
        }
    }
    TwoColumns({
        LabeledCombo(Lang[Ids.IDT_COMPRESS_FORMAT], d.formats.map { it.name }, d.formats.indexOf(d.format), onSelect = d::selectFormat)
        @Composable
        fun <T> combo(id: Int, c: io.github.richardyusan.a7znext.logic.Combo<T>, onSelect: (Int) -> Unit) =
            LabeledCombo(Lang[id], c.items.map { it.text }, c.index, onSelect = onSelect)
        combo(Ids.IDT_COMPRESS_LEVEL, d.level, d::selectLevel)
        combo(Ids.IDT_COMPRESS_METHOD, d.method, d::selectMethod)
        combo(Ids.IDT_COMPRESS_DICTIONARY, d.dict, d::selectDict)
        combo(Ids.IDT_COMPRESS_ORDER, d.order, d::selectOrder)
        combo(Ids.IDT_COMPRESS_SOLID, d.solid, d::selectSolid)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Label(Lang[Ids.IDT_COMPRESS_THREADS], Modifier.weight(1f).padding(end = 8.dp), d.threads.items.size > 1)
            ComboBox(d.threads, Modifier.width(112.dp), Lang[Ids.IDT_COMPRESS_THREADS], d::selectThreads)
            Label(d.hardwareThreadsText, Modifier.width(56.dp).padding(start = 8.dp))
        }
        if (d.hasMemory) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 8.dp)) {
                    Label(Lang[Ids.IDT_COMPRESS_MEMORY])
                    Text(d.memoryText, color = l.dimText, fontSize = 13.sp)
                }
                ComboBox(d.memUse, Modifier.width(120.dp), Lang[Ids.IDT_COMPRESS_MEMORY], d::selectMemUse)
            }
            Row {
                Label(Lang[Ids.IDT_COMPRESS_MEMORY_DE], Modifier.weight(1f))
                Text(d.memoryDecompressText, color = l.dimText, fontSize = 13.sp)
            }
        }
        Label(Lang[Ids.IDT_SPLIT_TO_VOLUMES])
        Field(d.volume, { d.volume = it }, Modifier.fillMaxWidth(), history = VolumeSizes.PRESETS)
        Label(Lang[Ids.IDT_COMPRESS_PARAMETERS])
        Field(d.parameters, { d.parameters = it }, Modifier.fillMaxWidth())
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SimpleButton(Lang[Ids.IDB_COMPRESS_OPTIONS]) { app.open(CompressOptionsDialog(d)) }
            Text(d.optionsText, color = l.dimText, fontSize = 13.sp)
        }
    }, {
        LabeledCombo(
            Lang[Ids.IDT_COMPRESS_UPDATE_MODE],
            listOf(Ids.IDS_COMPRESS_UPDATE_MODE_ADD, Ids.IDS_COMPRESS_UPDATE_MODE_UPDATE, Ids.IDS_COMPRESS_UPDATE_MODE_FRESH, Ids.IDS_COMPRESS_UPDATE_MODE_SYNC).map { Lang[it] },
            d.updateMode, fieldWidth = 200.dp,
        ) { d.updateMode = it }
        LabeledCombo(
            Lang[Ids.IDT_COMPRESS_PATH_MODE],
            listOf(Ids.IDS_PATH_MODE_RELAT, Ids.IDS_EXTRACT_PATHS_FULL, Ids.IDS_EXTRACT_PATHS_ABS).map { Lang[it] }, d.pathMode, fieldWidth = 200.dp,
        ) { d.pathMode = it }
        Group(Lang[Ids.IDG_COMPRESS_OPTIONS]) {
            CheckBox(Lang[Ids.IDX_COMPRESS_SFX], d.sfx, enabled = d.canSfx) { d.changeSfx(it) }
            CheckBox(Lang[Ids.IDX_COMPRESS_SHARED], d.shared) { d.shared = it }
            CheckBox(Lang[Ids.IDX_COMPRESS_DEL], d.deleteAfter) { d.deleteAfter = it }
        }
        if (d.canEncrypt) Group(Lang[Ids.IDG_COMPRESS_ENCRYPTION]) {
            Label(Lang[Ids.IDT_PASSWORD_ENTER])
            PasswordField(d.password, { d.password = it }, d.showPassword)
            if (!d.showPassword) {
                Label(Lang[Ids.IDT_PASSWORD_REENTER])
                PasswordField(d.password2, { d.password2 = it }, false)
            }
            CheckBox(Lang[Ids.IDX_PASSWORD_SHOW], d.showPassword) { d.showPassword = it }
            LabeledCombo(Lang[Ids.IDT_COMPRESS_ENCRYPTION_METHOD], d.encryption.items.map { it.text }, d.encryption.index, fieldWidth = 130.dp, onSelect = d::selectEncryption)
            if (d.canEncryptNames) CheckBox(Lang[Ids.IDX_COMPRESS_ENCRYPT_FILE_NAMES], d.encryptNames) { d.encryptNames = it }
        }
    })
}

@Composable
fun CompressOptionsUi(d: CompressOptionsDialog) = DialogFrame(Lang[Ids.IDB_COMPRESS_OPTIONS] + " : " + d.main.format.name, d::back, 480.dp, buttons = { OkCancel(d::back, onOk = d::ok) }) {
    if (d.canSymLinks) CheckBox(Lang[Ids.IDX_COMPRESS_NT_SYM_LINKS], d.symLinks) { d.symLinks = it }
    if (d.canHardLinks) CheckBox(Lang[Ids.IDX_COMPRESS_NT_HARD_LINKS], d.hardLinks) { d.hardLinks = it }
    Group(Lang[Ids.IDG_COMPRESS_TIME]) {
        if (d.precisions.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.material3.Checkbox(d.isPrecSet, d::changePrecSet)
            LabeledCombo(
                Lang[Ids.IDT_COMPRESS_TIME_PREC], d.precisions.map { it.text }, d.precisions.indexOfFirst { it.value == d.prec },
                enabled = d.isPrecSet && d.precisions.size > 1, fieldWidth = 160.dp,
            ) { d.prec = d.precisions[it].value }
        }
        @Composable
        fun time(id: Int, b: CompressOptionsDialog.TimeBox, canSet: Boolean) = Row(verticalAlignment = Alignment.CenterVertically) {
            // the first box: the value isn't default
            androidx.compose.material3.Checkbox(b.isSet, b::changeSet, enabled = canSet)
            CheckBox((if (b.isSet) "" else "*  ") + Lang[id], b.value, Modifier.weight(1f), enabled = canSet && b.isSet) { b.value = it }
        }
        time(Ids.IDX_COMPRESS_MTIME, d.mTime, d.canStoreMTime && d.canChangeMTime)
        time(Ids.IDX_COMPRESS_CTIME, d.cTime, d.canStoreCTime)
        time(Ids.IDX_COMPRESS_ATIME, d.aTime, d.canStoreATime)
        time(Ids.IDX_COMPRESS_ZTIME, d.zTime, true)
    }
    CheckBox(Lang[Ids.IDX_COMPRESS_PRESERVE_ATIME], d.preserveATime) { d.preserveATime = it }
}

// ---------- Extract ----------

@Composable
fun ExtractUi(app: App, d: ExtractDialog) = DialogFrame(d.title, d::back, 640.dp, Icons.Archive, buttons = {
    HelpButton(app, "fm/plugins/7-zip/extract.htm")
    OkCancel(d::back) { d.close(Unit) }
}) {
    Label(Lang[Ids.IDT_EXTRACT_EXTRACT_TO])
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Field(d.path, { d.path = it }, Modifier.weight(1f), history = d.history)
        BrowseButton { app.launch { app.browse(Lang[Ids.IDS_EXTRACT_SET_FOLDER], d.path, asRoot = app.panel.isRoot)?.let { d.path = it } } }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.material3.Checkbox(d.splitDest, { d.splitDest = it })
        Field(d.subFolder, { d.subFolder = it }, Modifier.weight(1f), enabled = d.splitDest)
    }
    LabeledCombo(
        Lang[Ids.IDT_EXTRACT_PATH_MODE], listOf(Ids.IDS_EXTRACT_PATHS_FULL, Ids.IDS_EXTRACT_PATHS_NO, Ids.IDS_EXTRACT_PATHS_ABS).map { Lang[it] },
        d.pathMode, fieldWidth = 200.dp,
    ) { d.pathMode = it }
    LabeledCombo(
        Lang[Ids.IDT_EXTRACT_OVERWRITE_MODE],
        listOf(
            Ids.IDS_EXTRACT_OVERWRITE_ASK, Ids.IDS_EXTRACT_OVERWRITE_WITHOUT_PROMPT, Ids.IDS_EXTRACT_OVERWRITE_SKIP_EXISTING,
            Ids.IDS_EXTRACT_OVERWRITE_RENAME, Ids.IDS_EXTRACT_OVERWRITE_RENAME_EXISTING,
        ).map { Lang[it] },
        d.overwriteMode, fieldWidth = 200.dp,
    ) { d.overwriteMode = it }
    CheckBox(Lang[Ids.IDX_EXTRACT_ELIM_DUP], d.elimDup) { d.elimDup = it }
    Group(Lang[Ids.IDG_PASSWORD]) {
        PasswordField(d.password, { d.password = it }, d.showPassword) { d.close(Unit) }
        CheckBox(Lang[Ids.IDX_PASSWORD_SHOW], d.showPassword) { d.showPassword = it }
    }
}

// ---------- Benchmark ----------

@Composable
fun BenchmarkUi(app: App, d: BenchmarkDialog) {
    LaunchedEffect(Unit) { d.restart() }
    val l = look
    DialogFrame(Lang[Ids.IDD_BENCH], d::back, 760.dp, buttons = {
        HelpButton(app, "fm/benchmark.htm")
        SimpleButton(Lang[Ids.IDB_STOP], enabled = d.isRunning, onClick = d::stop)
        MainButton(Lang[Ids.IDB_RESTART], onClick = d::restart)
    }) {
        TwoColumns({
            LabeledCombo(Lang[Ids.IDT_BENCH_DICTIONARY], d.dictItems.map(::dictName), d.dictItems.indexOf(d.dict), fieldWidth = 130.dp) { d.selectDict(d.dictItems[it]) }
            LabeledCombo(Lang[Ids.IDT_BENCH_NUM_THREADS] + "  " + d.info.getOrElse(0) { "" }, d.threadItems.map { "$it" }, d.threadItems.indexOf(d.threads), fieldWidth = 130.dp) { d.selectThreads(d.threadItems[it]) }
            Row { Label(Lang[Ids.IDT_BENCH_MEMORY], Modifier.weight(1f)); Text(d.memoryText, color = l.dimText, fontSize = 13.sp) }
        }, {
            LabeledCombo(Lang[Ids.IDT_BENCH_PASSES], d.passItems.map { "$it" }, d.passItems.indexOf(d.passes), fieldWidth = 130.dp) { d.selectPasses(d.passItems[it]) }
            Row { Label(Lang[Ids.IDT_BENCH_ELAPSED], Modifier.weight(1f)); Text("${d.elapsed / 1000} s", color = l.dimText, fontSize = 13.sp) }
            Row { Label(Lang[Ids.IDT_BENCH_PASSES], Modifier.weight(1f)); Text("${d.values.getOrElse(0) { "0" }} / ${d.passes}", color = l.dimText, fontSize = 13.sp) }
        })
        // the engine returns: usage, speed, rating / usage, rating, size
        fun values(row: Int) = listOf(4, 1, 0, 2, 3).map { d.values.getOrElse(1 + row * 5 + it) { "" } }
        val heads = listOf(Ids.IDT_BENCH_SIZE, Ids.IDT_BENCH_SPEED, Ids.IDT_BENCH_USAGE_LABEL, Ids.IDT_BENCH_RPU_LABEL, Ids.IDT_BENCH_RATING_LABEL).map { Lang.label(it) }
        @Composable
        fun line(name: String, v: List<String>, bold: Boolean = false, dim: Boolean = false) = Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(name, Modifier.weight(1.1f), color = l.dimText, fontSize = 12.sp, lineHeight = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            for (s in v) Text(
                s, Modifier.weight(1f), color = if (dim) l.dimText else l.text, fontSize = 12.sp, lineHeight = 14.sp, textAlign = TextAlign.End, maxLines = 2,
                fontWeight = if (bold) FontWeight.Bold else null,
            )
        }
        line("", heads, dim = true)
        Group(Lang[Ids.IDG_BENCH_COMPRESSING]) {
            line(Lang[Ids.IDT_BENCH_CURRENT], values(0))
            line(Lang[Ids.IDT_BENCH_RESULTING], values(1), true)
        }
        Group(Lang[Ids.IDG_BENCH_DECOMPRESSING]) {
            line(Lang[Ids.IDT_BENCH_CURRENT], values(2))
            line(Lang[Ids.IDT_BENCH_RESULTING], values(3), true)
        }
        Group(Lang[Ids.IDG_BENCH_TOTAL_RATING]) {
            line("", listOf("", "") + values(4).drop(2), true)
        }
        if (d.error.isNotEmpty()) Text(d.error, color = l.rootAccent, fontSize = 14.sp)
        Text(d.info.drop(1).filter { it.isNotBlank() }.joinToString("\n"), color = l.dimText, fontSize = 12.sp, lineHeight = 16.sp)
        val log = d.values.getOrElse(26) { "" }
        if (log.isNotEmpty()) Text(
            log, Modifier.fillMaxWidth().clip(l.smallShape).background(l.window).horizontalScroll(rememberScrollState()).padding(10.dp),
            color = l.text, fontSize = 11.sp, lineHeight = 14.sp, fontFamily = FontFamily.Monospace, softWrap = false,
        )
    }
}

private fun dictName(v: Long) = if (v >= 1L shl 31) "${v shr 30} GB" else if (v >= 1L shl 21) "${v shr 20} MB" else "${v shr 10} KB"

// ---------- Delete Temporary Files ----------

@Composable
fun TempFilesUi(app: App, d: TempFilesDialog) {
    var files by remember { mutableStateOf<List<Triple<File, Long, Int>>?>(null) }
    var checked by remember { mutableStateOf(emptySet<String>()) }
    suspend fun load() {
        files = withContext(Dispatchers.IO) {
            app.tempRoot.listFiles().orEmpty().sortedBy { it.name }.map { f -> Triple(f, f.walk().filter { it.isFile }.sumOf { it.length() }, f.walk().count { it.isFile }) }
        }
        checked = files.orEmpty().map { it.first.name }.toSet()
    }
    LaunchedEffect(Unit) { load() }
    val l = look
    DialogFrame(Lang[Ids.IDM_TEMP_DIR].trimEnd('.', '…'), d::back, 520.dp, buttons = {
        SimpleButton(Lang[Ids.IDS_CLOSE], onClick = d::back)
        MainButton(Lang[Ids.IDM_DELETE], enabled = checked.isNotEmpty()) {
            app.launch {
                for (n in checked) app.deleteTemp(File(app.tempRoot, n).path + "/")
                load()
            }
        }
    }) {
        ScrollText(app.tempRoot.path, color = l.dimText, size = 13)
        val list = files ?: return@DialogFrame
        if (list.isEmpty()) Label(tr("There are no temporary files"))
        else Text(sizeInfo(list.sumOf { it.second }), color = l.text, fontSize = 14.sp)
        for ((f, size, count) in list) CheckBox("${f.name}   ${Lang.label(Ids.IDS_PROP_FILES)}: $count   ${sizeInfo(size)}", f.name in checked) {
            checked = if (it) checked + f.name else checked - f.name
        }
    }
}

// ---------- About ----------

const val PROJECT_URL = "https://github.com/richardyusan/a7z-next"
private const val HOME_URL = "https://www.7-zip.org/"

fun App.openUrl(url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure { toast = url }
}

@Composable
fun AboutUi(app: App, d: AboutDialog) = DialogFrame(Lang[Ids.IDD_ABOUT], d::back, 440.dp, buttons = {
    SimpleButton(tr("Licenses")) {
        app.launch { app.show(TextDialog(tr("Licenses"), withContext(Dispatchers.IO) { app.context.assets.open("licenses.txt").bufferedReader().readText() })) }
    }
    MainButton(Lang[Ids.OK]) { d.close(Unit) }
}) {
    val l = look
    val version = remember { runCatching { app.engine.version() }.getOrDefault("26.06") }
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        AppLogo(64.dp)
        Column {
            Text("A7z-next", color = l.text, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
            Text("${BuildConfig.VERSION_NAME}  ·  $version", color = l.dimText, fontSize = 13.sp)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text("A7z-next: port of 7-Zip File Manager for Android", color = l.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Text("Copyright (C) 2026 richardyusan", color = l.text, fontSize = 14.sp)
        Link("github.com/richardyusan/a7z-next") { app.openUrl(PROJECT_URL) }
    }
    HorizontalDivider(color = l.border)
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text("7-Zip : Copyright (C) 1999-2026 Igor Pavlov", color = l.text, fontSize = 14.sp)
        Text(Lang[Ids.IDT_ABOUT_INFO], color = l.dimText, fontSize = 14.sp)
        Link("www.7-zip.org") { app.openUrl(HOME_URL) }
    }
    Text(tr("A7z-next is an unofficial port. It isn't made or supported by the author of 7-Zip."), color = l.dimText, fontSize = 12.sp, lineHeight = 16.sp)
}

@Composable
fun Link(text: String, onClick: () -> Unit) = Text(
    text, Modifier.clip(look.smallShape).clickable(onClick = onClick).padding(vertical = 6.dp), color = look.accent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
)
