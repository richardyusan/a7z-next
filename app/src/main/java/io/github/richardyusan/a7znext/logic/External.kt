package io.github.richardyusan.a7znext.logic

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.system.Os
import androidx.core.content.FileProvider
import io.github.richardyusan.a7znext.R
import io.github.richardyusan.a7znext.lang.APP_NAME
import io.github.richardyusan.a7znext.lang.Ids
import io.github.richardyusan.a7znext.lang.Lang
import io.github.richardyusan.a7znext.lang.tr
import io.github.richardyusan.a7znext.view.Notepad
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

// Work with other apps: open file in another app, share, files from other apps

private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }

/** The file was extracted to temporary folder and it was opened in another app */
class WatchedFile(val panel: Panel, val folder: FolderRef, val index: Int, val name: String, val file: File) {
    private var time = file.lastModified()
    private var size = file.length()

    fun wasChanged(): Boolean {
        val t = file.lastModified()
        val n = file.length()
        if (t == time && n == size || t == 0L) return false
        time = t
        size = n
        return true
    }
}

fun App.uriFor(path: String): Uri = FileProvider.getUriForFile(context, context.packageName + ".files", File(path))

private fun App.start(intent: Intent, chooserTitle: String? = null) {
    val i = if (chooserTitle == null) intent else Intent.createChooser(intent, chooserTitle)
    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(i)
}

/** Files that another app can read. Items of archives and files of root are copied to temporary folder. */
private suspend fun App.readableFile(p: Panel, i: Int, watch: Boolean): String? {
    val f = p.folder ?: return null
    val path = p.fullPath(i)
    if (p.isFs && (!p.isRoot || io { File(path).canRead() })) return path
    val (file, _) = extractToTemp(f, i) ?: return null
    if (watch && !f.isReadOnly) watched += WatchedFile(p, f.retain(), i, p.items.names[i], File(file))
    return file
}

suspend fun App.openOutside(p: Panel, i: Int) {
    if (i < 0 || p.items.isDir(i)) return
    val name = p.items.names[i]
    val path = readableFile(p, i, true) ?: return
    startViewer(path, name)
}

suspend fun App.startViewer(path: String, name: String) {
    val intent = Intent(Intent.ACTION_VIEW)
        .setDataAndType(uriFor(path), FileTypes.mime(name))
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
    try {
        start(intent, name)
    } catch (_: ActivityNotFoundException) {
        error(tr("There is no app for files of this type") + "\n" + name)
    }
}

suspend fun App.share(p: Panel) {
    val list = p.operated().filter { !p.items.isDir(it) }
    if (list.isEmpty()) return error(tr("Folders cannot be shared. Compress them to an archive before that."))
    val paths = list.map { readableFile(p, it, false) ?: return }
    val uris = ArrayList(paths.map { uriFor(it) })
    val intent = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
    else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
    intent.type = FileTypes.commonMime(list.map { p.items.names[it] })
    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    intent.clipData = ClipData.newRawUri("", uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
    start(intent, tr("Share"))
}

fun App.copyText(text: String) {
    val c = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    c.setPrimaryClip(ClipData.newPlainText(APP_NAME, text))
    toast = tr("Copied")
}

/** The user returned to 7-Zip: the files from archives could be changed in another app */
suspend fun App.checkWatchedFiles() {
    for (w in watched.toList()) {
        if (w !in watched || !w.wasChanged()) continue
        updateWatched(w)
    }
}

private suspend fun App.updateWatched(w: WatchedFile) {
    if (!w.folder.isFs) {
        updateInArchive(w.panel, w.folder, w.index, w.file.path)
        return
    }
    // the file of root explorer
    if (!confirm(APP_NAME, Lang.format(Ids.IDS_WANT_UPDATE_MODIFIED_FILE, w.name))) return
    val path = w.folder.path + w.name
    val errno = io { if (w.file.length() > Notepad.MAX_SIZE) 27 else w.folder.engine.fileWrite(path, w.file.readBytes()) }
    if (errno != 0) errno(errno, Lang.format(Ids.IDS_CANNOT_UPDATE_FILE, path))
    if (w.panel.folder === w.folder) w.panel.refresh()
}

/** The archive will be closed */
suspend fun App.forgetWatched(f: FolderRef) {
    for (w in watched.filter { it.folder === f }) {
        if (w.wasChanged()) updateWatched(w)
        watched -= w
        w.folder.release()
    }
}

// ---------- intents ----------

suspend fun App.handleIntent(intent: Intent) {
    val uris = ArrayList<Uri>()
    @Suppress("DEPRECATION")
    when (intent.action) {
        Intent.ACTION_VIEW, Intent.ACTION_EDIT -> intent.data?.let { uris += it }
        Intent.ACTION_SEND -> (intent.getParcelableExtra(Intent.EXTRA_STREAM) as Uri?)?.let { uris += it }
        Intent.ACTION_SEND_MULTIPLE -> intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)?.let { uris += it }
        ACTION_OPEN_FOLDER -> intent.getStringExtra("path")?.let { waitStart(); openPath(panel, it, false) }
    }
    if (uris.isEmpty()) return
    waitStart()
    if (!isReady) return
    val busy = BusyDialog(tr("Reading of file..."))
    val job = open(busy)
    val paths = try {
        val dir = lazy { newTempDir("7zE") }
        uris.map { u -> resolveUri(u) { dir.value } }
    } catch (e: Exception) {
        busy.close(Unit)
        throw if (e is SecurityException || e is IOException) IOException(tr("Cannot read the file") + "\n" + (e.message ?: ""), e) else e
    } finally {
        busy.close(Unit)
        job.join()
    }
    val isTemp = paths[0].startsWith(tempRoot.path)
    if (intent.action == Intent.ACTION_SEND || intent.action == Intent.ACTION_SEND_MULTIPLE) {
        val dir = if (isTemp) panel.takeIf { it.isFs && !it.isRoot }?.path ?: places.firstOrNull()?.path?.plus("/") ?: "/"
        else paths[0].substringBeforeLast('/') + "/"
        compress(paths, dir, io { File(paths[0]).isDirectory })
        return
    }
    openPath(panel, paths[0], false)
}

const val ACTION_OPEN_FOLDER = "io.github.richardyusan.a7znext.OPEN_FOLDER"

/** Real path of file, or path of the copy in temporary folder, if the file isn't accessible */
private suspend fun App.resolveUri(uri: Uri, tempDir: () -> String): String = io {
    if (uri.scheme == "file") return@io uri.path ?: throw IOException(uri.toString())
    val r = context.contentResolver
    val real = runCatching {
        r.openFileDescriptor(uri, "r")?.use { fd ->
            var s = Os.readlink("/proc/self/fd/" + fd.fd)
            // "/mnt/user/0/emulated/0/..." is the real path of "/storage/emulated/0/..."
            Regex("^/mnt/(?:user|pass_through|media_rw)/(?:\\d+/)?(.*)").matchEntire(s)?.let { s = "/storage/" + it.groupValues[1] }
            s.takeIf { it.startsWith("/storage/") && File(it).canRead() }
        }
    }.getOrNull()
    if (real != null) return@io real
    var name = runCatching {
        r.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull() ?: uri.lastPathSegment ?: "file"
    name = engine.correctName(name.substringAfterLast('/')).ifEmpty { "file" }
    var out = File(tempDir(), name)
    var k = 2
    while (out.exists()) out = File(out.parentFile, "${k++}_$name")
    (r.openInputStream(uri) ?: throw IOException(uri.toString())).use { input -> out.outputStream().use { input.copyTo(it, 1 shl 16) } }
    out.path
}

/** Shortcut of folder for launcher */
fun App.addShortcut(path: String) {
    // ShortcutManager is new in Android 7.1, and Android 8 can pin shortcuts
    val m = if (android.os.Build.VERSION.SDK_INT >= 26) context.getSystemService(android.content.pm.ShortcutManager::class.java) else null
    if (android.os.Build.VERSION.SDK_INT < 26 || m == null || !m.isRequestPinShortcutSupported) { toast = Lang[Ids.IDS_OPERATION_IS_NOT_SUPPORTED]; return }
    val name = path.trimEnd('/').substringAfterLast('/').ifEmpty { "/" }
    val info = android.content.pm.ShortcutInfo.Builder(context, "folder:$path")
        .setShortLabel(name).setIcon(android.graphics.drawable.Icon.createWithResource(context, R.drawable.ic_shortcut))
        .setIntent(Intent(ACTION_OPEN_FOLDER).setClassName(context, "io.github.richardyusan.a7znext.MainActivity").putExtra("path", path))
        .build()
    m.requestPinShortcut(info, null)
}
