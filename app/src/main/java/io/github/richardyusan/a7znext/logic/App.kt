package io.github.richardyusan.a7znext.logic

import android.app.Application
import android.content.Context
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.os.Process
import android.os.storage.StorageManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.richardyusan.a7znext.OperationService
import io.github.richardyusan.a7znext.engine.E_ABORT
import io.github.richardyusan.a7znext.engine.Engine
import io.github.richardyusan.a7znext.engine.EngineException
import io.github.richardyusan.a7znext.engine.Native
import io.github.richardyusan.a7znext.lang.APP_NAME
import io.github.richardyusan.a7znext.lang.Ids
import io.github.richardyusan.a7znext.lang.Lang
import io.github.richardyusan.a7znext.lang.tr
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.Locale

/** Archive format */
class ArcFormat(
    val name: String, val exts: List<String>, val addExts: List<String>,
    val flags: Int, val timeFlags: Int, val canUpdate: Boolean,
) {
    val mainExt get() = exts.firstOrNull() ?: ""
    fun has(flag: Int) = flags and flag != 0
    val is7z get() = name.equals("7z", true)
    val isZip get() = name.equals("zip", true)
    val isTar get() = name.equals("tar", true)
    val isXz get() = name.equals("xz", true)
    val isGZip get() = name.equals("gzip", true)
    val isHash get() = has(HASH)
    val keepName get() = has(KEEP_NAME)
    val timePrecFlags get() = timeFlags and ((1 shl 26) - 1)
    val defaultTimePrec get() = timeFlags ushr 27

    companion object {
        const val KEEP_NAME = 1 shl 0
        const val SYM_LINKS = 1 shl 10
        const val HARD_LINKS = 1 shl 11
        const val HASH = 1 shl 13
        const val CTIME = 1 shl 14
        const val CTIME_DEFAULT = 1 shl 15
        const val ATIME = 1 shl 16
        const val ATIME_DEFAULT = 1 shl 17
        const val MTIME = 1 shl 18
        const val MTIME_DEFAULT = 1 shl 19
    }
}

enum class PlaceKind { STORAGE, SD_CARD, FOLDER, DOWNLOAD, PICTURES, DOCUMENTS, MUSIC, MOVIES, SYSTEM, ROOT, ARCHIVE }

class Place(val name: String, val path: String, val kind: PlaceKind, val level: Int = 0, val isRoot: Boolean = false)

/** State of the app. All functions are called from the main thread. */
class App(
    val context: Application,
    val scope: CoroutineScope,
    val engine: Engine = Native,
) {
    val settings = Settings(context.getSharedPreferences("settings", Context.MODE_PRIVATE))
    val panels = listOf(Panel(this, 0), Panel(this, 1))
    var focusedIndex by mutableIntStateOf(0)
    val panel get() = panels[if (settings.twoPanels) focusedIndex else 0]
    val otherPanel get() = panels[1 - focusedIndex]

    val dialogs = mutableStateListOf<Dialog<*>>()
    val operations = mutableStateListOf<Operation>()

    var formats: List<ArcFormat> = emptyList()
        private set
    var ramGB = 1
        private set
    var ramSize = 0L
        private set
    var isReady by mutableStateOf(false)
        private set
    var startError by mutableStateOf<String?>(null)
        private set
    var toast by mutableStateOf<String?>(null)
    var places by mutableStateOf(emptyList<Place>())
        private set

    /** false, if the app must ask for access to files */
    var hasStorageAccess by mutableStateOf(true)
    var isForeground = false

    /** The activity shows the system window with permissions */
    var requestStorageAccess: () -> Unit = {}

    var clipboard by mutableStateOf<Clipboard?>(null)
    val watched = ArrayList<WatchedFile>()

    var exitRequested by mutableStateOf(false)

    val tempRoot: File get() = File(context.cacheDir, "temp")
    val sfxModule: String get() = File(context.applicationInfo.nativeLibraryDir, "lib7zsfx.so").path

    private val root = RootAccess(context) { scope.launch { rootLost() } }
    val rootEngine: Engine? get() = root.engine
    val isRootAvailable by lazy { RootAccess.findSu() != null }
    var isRootConnected by mutableStateOf(false)
        private set

    private var startJob: Job? = null

    // ---------- start ----------

    fun start() {
        if (startJob != null) return
        startJob = scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    Lang.load(context.assets, settings.language, systemLocale())
                    engine.init()
                    initEngine(engine)
                    formats = engine.formats().toList().chunked(6).map { f ->
                        fun exts(s: String) = s.split(' ').filter { it.isNotEmpty() }
                        ArcFormat(f[0], exts(f[1]), exts(f[2]).map { if (it == "*") "" else it }, f[3].toLong().toInt(), f[4].toLong().toInt(), f[5] == "1")
                    }
                    ramSize = engine.ramSize()
                    ramGB = ((ramSize + (1L shl 29)) shr 30).toInt().coerceAtLeast(1)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                startError = e.message ?: e.toString()
                return@launch
            }
            updatePlaces()
            isReady = true
            for (p in panels) {
                val view = settings.panelView(p.index)
                p.viewMode = ViewMode.entries.getOrElse(view.optInt("mode", ViewMode.DETAILS.ordinal)) { ViewMode.DETAILS }
                p.flatFs = view.optBoolean("flatFs")
                p.flatArc = view.optBoolean("flatArc")
            }
            openStartFolders()
            scope.launch(Dispatchers.IO) { deleteOldTempFolders() }
            autoRefreshLoop()
        }
    }

    suspend fun waitStart() { startJob?.let { while (!isReady && startError == null) delay(20) } }

    private fun initEngine(e: Engine) {
        tempRoot.mkdirs()
        e.setTempDir(tempRoot.path + "/")
        e.setMemoryLimit(settings.memoryLimitGB)
        e.setTimeFormat(settings.timeLevel, settings.timeUtc)
        e.setWorkDir(settings.workDirMode, settings.workDirPath)
        Lang.send(e)
    }

    /** Settings that are used by the engine were changed */
    fun updateEngines() = launch {
        withContext(Dispatchers.IO) { for (e in listOfNotNull(engine, rootEngine)) initEngine(e) }
        for (p in activePanels()) p.refresh()
    }

    fun setLanguage(code: String) = launch {
        settings.language = code
        withContext(Dispatchers.IO) { Lang.load(context.assets, code, systemLocale()) }
        updatePlaces()
        updateEngines()
    }

    private fun systemLocale(): Locale = context.resources.configuration.locales[0] ?: Locale.getDefault()

    fun activePanels() = if (settings.twoPanels) panels else panels.take(1)

    private suspend fun openStartFolders() {
        for (p in activePanels()) if (p.folder == null) openStartFolder(p)
    }

    private suspend fun openStartFolder(p: Panel) {
        val saved = settings.panelPath(p.index).ifEmpty { places.firstOrNull()?.path ?: "/" }
        openExistingParent(p, saved)
    }

    /** It opens the folder or nearest existing folder */
    suspend fun openExistingParent(p: Panel, path: String) {
        var s = path.trimEnd('/')
        val e = p.folder?.engine ?: engine
        while (true) {
            val dir = "$s/"
            val ok = runCatching {
                val ref = withContext(Dispatchers.IO) {
                    if (e.fileStat(dir, true) == null) throw IOException()
                    FolderRef(e, e.folderOpenFs(dir))
                }
                p.setFolder(ref, emptyList())
            }
            ok.exceptionOrNull()?.let { if (it is CancellationException) throw it }
            if (ok.isSuccess) return
            if (s.isEmpty()) break
            s = s.substringBeforeLast('/', "")
        }
        // folder "/" can't be read in new versions of Android
        for (place in places + Place("", context.filesDir.path, PlaceKind.FOLDER)) {
            val ok = runCatching { p.setFolder(withContext(Dispatchers.IO) { FolderRef(engine, engine.folderOpenFs(place.path.trimEnd('/') + "/")) }, emptyList()) }
            if (ok.isSuccess) return
        }
    }

    fun storageAccessChanged(granted: Boolean) {
        if (hasStorageAccess == granted) return
        hasStorageAccess = granted
        if (isReady && granted) launch {
            updatePlaces()
            for (p in activePanels()) openStartFolder(p)
        }
    }

    fun setTwoPanels(value: Boolean) {
        settings.twoPanels = value
        if (!value) focusedIndex = 0
        if (value && panels[1].folder == null) launch { openStartFolder(panels[1]) }
    }

    fun panelChanged(p: Panel) {
        val fsPath = if (p.isFs) p.path else p.levels.firstOrNull()?.parent?.path ?: ""
        val view = org.json.JSONObject().put("mode", p.viewMode.ordinal).put("flatFs", p.flatFs).put("flatArc", p.flatArc)
        settings.savePanel(p.index, if (p.isRoot) "" else fsPath, view)
        if (p.path.isNotEmpty()) settings.folderHistory = settings.addToHistory(settings.folderHistory, p.path, 100)
    }

    // ---------- storages ----------

    fun updatePlaces() {
        val list = ArrayList<Place>()
        val main = Environment.getExternalStorageDirectory()
        list += Place(tr("Internal storage"), main.path, PlaceKind.STORAGE)
        fun sub(dir: String, id: Int, text: String, kind: PlaceKind) {
            val f = File(main, dir)
            if (f.isDirectory) list += Place(if (id != 0) Lang[id] else tr(text), f.path, kind, 1)
        }
        sub(Environment.DIRECTORY_DOWNLOADS, 0, "Download", PlaceKind.DOWNLOAD)
        sub(Environment.DIRECTORY_DOCUMENTS, Ids.IDS_DOCUMENTS, "", PlaceKind.DOCUMENTS)
        sub(Environment.DIRECTORY_DCIM, 0, "Camera", PlaceKind.PICTURES)
        sub(Environment.DIRECTORY_PICTURES, 0, "Pictures", PlaceKind.PICTURES)
        sub(Environment.DIRECTORY_MUSIC, 0, "Music", PlaceKind.MUSIC)
        sub(Environment.DIRECTORY_MOVIES, 0, "Movies", PlaceKind.MOVIES)
        for ((name, path) in removableStorages()) if (path != main.path) list += Place(name, path, PlaceKind.SD_CARD)
        list += Place(Lang[Ids.IDS_COMPUTER], "/", PlaceKind.SYSTEM)
        if (settings.rootMode) list += Place(tr("Root access"), "/", PlaceKind.ROOT, isRoot = true)
        places = list
    }

    private fun removableStorages(): List<Pair<String, String>> = runCatching {
        val sm = context.getSystemService(Context.STORAGE_SERVICE) as StorageManager
        sm.storageVolumes.filter { !it.isPrimary && it.state.startsWith("mounted") }.mapNotNull { v ->
            val path = if (Build.VERSION.SDK_INT >= 30) v.directory?.path
            else runCatching { v.javaClass.getMethod("getPath").invoke(v) as String }.getOrNull()
            path?.let { (v.getDescription(context) ?: it.substringAfterLast('/')) to it }
        }
    }.getOrDefault(emptyList())

    // ---------- root access ----------

    suspend fun connectRoot(): Engine? {
        rootEngine?.let { return it }
        if (!settings.rootWarningShown) {
            val res = show(
                MessageDialog(
                    tr("Root access"),
                    tr("A7z-next will work with root access. It can change and delete system files. Wrong changes can damage the system, and the device can stop starting.\n\nDo you want to continue?"),
                    MessageKind.WARNING, listOf(Lang[Ids.IDS_CONTINUE], Lang[Ids.CANCEL]),
                ),
            )
            if (res != 0) return null
            settings.rootWarningShown = true
        }
        val e = try {
            withContext(Dispatchers.IO) { root.connect().also(::initEngine) }
        } catch (x: CancellationException) {
            throw x
        } catch (x: Exception) {
            message(
                tr("Root access"),
                tr("Cannot get root access. The device must have Magisk, KernelSU, APatch or a similar program, and it must allow access for A7z-next.") +
                    "\n\n" + (x.message ?: x.toString()),
                MessageKind.ERROR,
            )
            return null
        }
        isRootConnected = true
        return e
    }

    fun disconnectRoot() = launch {
        root.close()
    }

    private suspend fun rootLost() {
        if (!isRootConnected) return
        isRootConnected = false
        for (p in panels) if (p.isRoot) {
            val path = if (p.isFs) p.path else p.levels.firstOrNull()?.parent?.path ?: "/"
            p.release()
            openExistingParent(p, path)
        }
    }

    /** The engine for operation with files of these panels */
    fun engineFor(vararg list: Panel): Engine = list.firstOrNull { it.isRoot }?.engine ?: engine

    // ---------- dialogs ----------

    /** @param level the dialog is placed below the dialogs that were opened after that level */
    suspend fun <T> show(d: Dialog<T>, level: Int = Int.MAX_VALUE): T? = withContext(Dispatchers.Main) {
        dialogs.add(minOf(level, dialogs.size), d)
        try {
            d.result.await()
        } finally {
            dialogs.remove(d)
        }
    }

    fun open(d: Dialog<*>) = launch { show(d) }

    suspend fun message(title: String, text: String, kind: MessageKind = MessageKind.ERROR) {
        show(MessageDialog(title, text, kind, listOf(Lang[Ids.OK])))
    }

    suspend fun error(text: String) = message(APP_NAME, text)
    suspend fun error(id: Int) = error(Lang[id])
    suspend fun error(code: Int, caption: String = APP_NAME, prefix: String = "") {
        if (code != E_ABORT) message(caption, (if (prefix.isEmpty()) "" else prefix + "\n") + errorText(code))
    }
    suspend fun errno(errno: Int, prefix: String = "") = error(io.github.richardyusan.a7znext.engine.errnoToResult(errno), prefix = prefix)
    suspend fun unsupported() = error(Ids.IDS_OPERATION_IS_NOT_SUPPORTED)

    suspend fun confirm(title: String, text: String, kind: MessageKind = MessageKind.QUESTION): Boolean =
        show(MessageDialog(title, text, kind, listOf(Lang[Ids.YES], Lang[Ids.NO]))) == 0

    fun errorText(code: Int): String = runCatching { engine.errorMessage(code) }.getOrNull()?.ifEmpty { null } ?: "0x%08X".format(code)

    suspend fun askPassword(): String? = show(PasswordDialog(settings.showPassword))

    fun formatTime(millis: Long, level: Int): String = runCatching { engine.formatTime(millis, level) }.getOrDefault("")

    /** Action of the user */
    fun launch(block: suspend () -> Unit): Job = scope.launch {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: EngineException) {
            if (e.code != E_ABORT) error(e.message?.ifEmpty { null } ?: errorText(e.code))
        } catch (e: Throwable) {
            error(e.message ?: e.toString())
        }
    }

    // ---------- operations ----------

    fun operationStarted(op: Operation) { operations.add(op) }

    fun operationProgress(op: Operation) {
        if (op.info.elapsed > 700) OperationService.update(context, this)
    }

    fun operationFinished(op: Operation, res: OperationResult) {
        operations.remove(op)
        OperationService.finished(context, this, op, res)
    }

    fun notifyQuestion(op: Operation) = OperationService.question(context, this, op)

    /** Other apps must see new files */
    fun scanMedia(vararg paths: String) {
        val list = paths.filter { it.startsWith("/storage/") || it.startsWith("/sdcard") }
        if (list.isNotEmpty()) scope.launch(Dispatchers.IO) {
            val files = ArrayList<String>()
            for (p in list) File(p).walkTopDown().maxDepth(6).take(2000).filter { it.isFile }.mapTo(files) { it.path }
            files += list.filter { !File(it).exists() }
            runCatching { MediaScannerConnection.scanFile(context, files.toTypedArray(), null, null) }
        }
    }

    // ---------- temporary files ----------

    private var tempCounter = 0

    /** Folder for files that are opened from archives. "7zO" and "7zE" are the prefixes that are used by 7-Zip */
    fun newTempDir(prefix: String = "7zO"): String {
        while (true) {
            val f = File(tempRoot, prefix + "%08X".format((System.nanoTime() xor (++tempCounter).toLong() shl 20).toInt()))
            tempRoot.mkdirs()
            if (f.mkdir()) return f.path + "/"
            if (!tempRoot.isDirectory) throw IOException(tempRoot.path)
        }
    }

    suspend fun deleteTemp(dir: String, e: Engine = engine) = withContext(Dispatchers.IO) {
        if (!dir.startsWith(tempRoot.path + "/")) return@withContext
        e.fileDelete(dir.trimEnd('/'))
        Unit
    }

    /** The process with root access creates files that belong to root. The app must be able to read them. */
    fun takeOwnership(dir: String, e: Engine) {
        if (e !== engine) e.fileChown(dir.trimEnd('/'), Process.myUid(), Process.myUid(), true)
    }

    private fun deleteOldTempFolders() {
        val limit = System.currentTimeMillis() - 24 * 3600 * 1000
        tempRoot.listFiles()?.filter { it.lastModified() < limit }?.forEach { runCatching { engine.fileDelete(it.path) } }
    }

    // ---------- refresh ----------

    private fun autoRefreshLoop() = scope.launch {
        while (isActive) {
            delay(1500)
            if (!settings.autoRefresh || !isForeground || dialogs.isNotEmpty() || operations.isNotEmpty()) continue
            for (p in activePanels()) {
                val f = p.folder ?: continue
                if (!f.isFs || p.isLoading) continue
                f.retain()
                val changed = withContext(Dispatchers.IO) {
                    try { f.engine.folderWasChanged(f.handle) } catch (_: EngineException) { false } finally { f.release() }
                }
                if (changed && p.folder === f && dialogs.isEmpty()) runCatching { p.refresh() }.onFailure { if (it is CancellationException) throw it }
            }
        }
    }

    suspend fun refreshAll() { for (p in activePanels()) p.refresh() }

    fun close() {
        root.close()
        panels.forEach { it.release() }
    }
}
