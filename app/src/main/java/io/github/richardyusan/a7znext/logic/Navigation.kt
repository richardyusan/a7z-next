package io.github.richardyusan.a7znext.logic

import io.github.richardyusan.a7znext.engine.E_ABORT
import io.github.richardyusan.a7znext.engine.E_ACCESS_DENIED
import io.github.richardyusan.a7znext.engine.E_NOT_PERMITTED
import io.github.richardyusan.a7znext.engine.EngineException
import io.github.richardyusan.a7znext.engine.Engine
import io.github.richardyusan.a7znext.engine.FolderOp
import io.github.richardyusan.a7znext.engine.S_FALSE
import io.github.richardyusan.a7znext.engine.S_OK
import io.github.richardyusan.a7znext.lang.APP_NAME
import io.github.richardyusan.a7znext.lang.Ids
import io.github.richardyusan.a7znext.lang.Lang
import io.github.richardyusan.a7znext.lang.tr
import io.github.richardyusan.a7znext.view.ImageSource
import io.github.richardyusan.a7znext.view.ImageViewer
import io.github.richardyusan.a7znext.view.Notepad
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

// Opening of folders, archives and files. The code is based on PanelItemOpen.cpp and PanelFolderChange.cpp

enum class OpenMode { AUTO, INSIDE, INSIDE_ONE, INSIDE_PARSER, OUTSIDE, VIEW, EDIT }

private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }

private fun isAccessDenied(code: Int) = code == E_ACCESS_DENIED || code == E_NOT_PERMITTED

suspend fun App.openItem(p: Panel, i: Int, mode: OpenMode = OpenMode.AUTO) {
    if (i == Panel.PARENT) return goUp(p)
    if (i < 0 || i >= p.items.size) return
    val f = p.folder ?: return
    p.focused = i
    if (p.items.isDir(i)) {
        if (mode == OpenMode.VIEW || mode == OpenMode.EDIT) return
        return openSubFolder(p, f, i)
    }
    val name = p.items.names[i]
    if (!p.isFs && isVirusName(name)) return error(Ids.IDS_VIRUS)
    when (mode) {
        OpenMode.AUTO -> {
            when {
                settings.internalViewer && FileTypes.isImage(name) && FileTypes.ext(name) != "svg" -> viewImage(p, i)
                settings.internalEditor && FileTypes.isText(name) -> editText(p, i, false)
                FileTypes.isAlwaysStart(name) -> openOutside(p, i)
                else -> {
                    val code = openArchive(p, i, "", showErrors = false)
                    if (code != S_OK && code != E_ABORT) openUnknown(p, i)
                }
            }
        }
        OpenMode.INSIDE -> openArchive(p, i, "")
        OpenMode.INSIDE_ONE -> openArchive(p, i, "*")
        OpenMode.INSIDE_PARSER -> openArchive(p, i, "#")
        OpenMode.OUTSIDE -> openOutside(p, i)
        OpenMode.VIEW -> when {
            FileTypes.isImage(name) && FileTypes.ext(name) != "svg" -> viewImage(p, i)
            else -> editText(p, i, true)
        }
        OpenMode.EDIT -> editText(p, i, false)
    }
}

/** Long spaces hide the real extension of file */
private fun isVirusName(name: String) = name.contains("     ")

private suspend fun App.openSubFolder(p: Panel, f: FolderRef, i: Int) {
    try {
        p.setFolder(io { FolderRef(f.engine, f.engine.folderBind(f.handle, i)) })
    } catch (e: EngineException) {
        if (f.isFs && !p.isRoot && isAccessDenied(e.code) && offerRoot()) openPath(p, p.fullPath(i), true) else throw e
    }
}

/** The app has no access to the folder. */
private suspend fun App.offerRoot(): Boolean {
    if (!settings.rootMode) return false
    return confirm(tr("Root access"), tr("A7z-next has no access to this folder. Do you want to open it with root access?"))
}

/** File isn't an archive and its type isn't known */
private suspend fun App.openUnknown(p: Panel, i: Int) {
    val name = p.items.names[i]
    val res = show(
        ChoiceDialog(
            name, Lang.format(Ids.IDS_CANT_OPEN_ARCHIVE, name),
            listOf(tr("Open as text"), tr("Open as image"), Lang[Ids.IDM_OPEN_OUTSIDE]),
        ),
    )
    when (res) {
        0 -> editText(p, i, false)
        1 -> viewImage(p, i)
        2 -> openOutside(p, i)
    }
}

/** It opens file as archive. @return result code: E_ABORT, if the error was shown already */
suspend fun App.openArchive(p: Panel, i: Int, type: String, showErrors: Boolean = true): Int {
    val f = p.folder ?: return E_ABORT
    val name = p.items.relPath(i)
    val path = p.path + name
    val tempDir = if (p.isFs) "" else newTempDir()
    val position = ListPosition(p.listState.firstVisibleItemIndex, p.listState.firstVisibleItemScrollOffset)
    var handle = 0L
    var encrypted = false
    var message = ""
    val res = run(f.engine, Lang[Ids.IDS_OPENNING], showErrors = false) { op ->
        val a = f.engine.opOpen(op.handle, if (p.isFs) 0 else f.handle, i, path, type, tempDir)
        val v = a[0] as LongArray
        handle = v[0]
        encrypted = v[2] != 0L
        message = a[1] as String? ?: ""
        v[1].toInt()
    }
    if (res.code != S_OK || handle == 0L) {
        if (tempDir.isNotEmpty()) deleteTemp(tempDir, f.engine)
        // the user entered a password, so it's an archive in any case
        val show = showErrors || encrypted
        if (show && res.code != E_ABORT) when {
            res.code == S_FALSE || encrypted -> error(
                Lang.format(if (encrypted) Ids.IDS_CANT_OPEN_ENCRYPTED_ARCHIVE else Ids.IDS_CANT_OPEN_ARCHIVE, path) +
                    if (message.isEmpty()) "" else "\n\n" + message,
            )
            else -> error(res.errorText.ifEmpty { errorText(res.code) })
        }
        return if (show) E_ABORT else if (res.code == S_OK) S_FALSE else res.code
    }
    val ref = io { FolderRef(f.engine, handle) }
    val level = ArcLevel(f.retain(), i, name, tempDir.ifEmpty { null }, position)
    try {
        p.setFolder(ref, p.levels + level)
    } catch (e: Exception) {
        f.release()
        throw e
    }
    // 7-Zip shows warnings: type of archive is different from the extension
    if (message.isNotEmpty()) message(APP_NAME, message, MessageKind.WARNING)
    return S_OK
}

suspend fun App.goUp(p: Panel) {
    val f = p.folder ?: return
    if (f.isFs) {
        val path = f.path.trimEnd('/')
        if (path.isEmpty()) return
        val parent = path.substringBeforeLast('/', "") + "/"
        val name = path.substringAfterLast('/')
        try {
            return p.setFolder(io { FolderRef(f.engine, f.engine.folderOpenFs(parent)) }, emptyList(), name)
        } catch (e: EngineException) {
            if (p.isRoot || !isAccessDenied(e.code)) throw e
            if (offerRoot()) { openPath(p, parent, true); return }
            throw e
        }
    }
    val name = f.path.trimEnd('/').substringAfterLast('/')
    val parent = io { f.engine.folderParent(f.handle) }
    if (parent != 0L) p.setFolder(io { FolderRef(f.engine, parent) }, focusName = name) else closeArchive(p)
}

/** It returns from archive to the folder that contains the archive */
suspend fun App.closeArchive(p: Panel): Boolean {
    val f = p.folder ?: return false
    val level = p.levels.lastOrNull() ?: return false
    forgetWatched(f)
    // the archive that is in another archive was changed: CPanel::CloseOneLevel()
    if (level.tempDir != null && io { f.engine.folderArcWasChanged(f.handle) }) {
        val file = io { f.engine.folderArcFile(f.handle) }
        if (file != null && confirm(APP_NAME, Lang.format(Ids.IDS_WANT_UPDATE_MODIFIED_FILE, level.itemName))) {
            val parent = level.parent
            val res = run(parent.engine, Lang[Ids.IDS_PROGRESS_COMPRESSING], showErrors = false) { op ->
                parent.engine.opFolder(op.handle, parent.handle, FolderOp.UPDATE_FILE, intArrayOf(level.itemIndex), file)
            }
            if (!res.isOk) {
                error(Lang.format(Ids.IDS_CANNOT_UPDATE_FILE, file) + "\n" + res.errorText)
                if (!confirm(APP_NAME, tr("Do you want to close the archive without saving the changes?"), MessageKind.WARNING)) return false
            }
        }
    }
    val parent = level.parent.retain()
    p.setFolder(parent, p.levels.dropLast(1), level.itemName, level.parentState)
    level.parent.release()
    level.tempDir?.let { deleteTemp(it, parent.engine) }
    return true
}

/** It closes all archives in panel. It returns false, if the user canceled that. */
suspend fun App.leaveArchives(p: Panel): Boolean {
    while (p.levels.isNotEmpty()) if (!closeArchive(p)) return false
    return true
}

/** Path from address bar, favorites or history: folder, archive or folder in archive */
suspend fun App.openPath(p: Panel, path: String, asRoot: Boolean = p.isRoot): Boolean {
    var s = path.trim()
    if (s.startsWith("file://")) s = android.net.Uri.decode(s.substring(7))
    if (!s.startsWith("/")) s = p.path + s
    if (s == p.path && asRoot == p.isRoot) { p.refresh(); return true }
    val e: Engine = if (asRoot) connectRoot() ?: return false else engine
    if (!leaveArchives(p)) return false

    // the longest existing part of path
    val parts = s.split('/').filter { it.isNotEmpty() && it != "." }.toMutableList()
    var k = 0
    while (k < parts.size) if (parts[k] == "..") { parts.removeAt(k); if (k > 0) parts.removeAt(--k) } else k++
    val isDir = 0x4000
    fun mode(n: Int): Int? = e.fileStat("/" + parts.take(n).joinToString("/"), true)?.get(0)?.toInt()
    val (count, mode) = io {
        var n = parts.size
        var m = mode(n)
        while (m == null && n > 0) m = mode(--n)
        n to (m ?: isDir)
    }
    val dir = "/" + parts.take(count).joinToString("/")
    try {
        if (mode and 0xF000 == isDir) {
            if (count != parts.size) {
                if (!e.isUsable(dir) && !asRoot && offerRoot()) return openPath(p, path, true)
                error(tr("Cannot find folder '{0}'", s))
                return false
            }
            p.setFolder(io { FolderRef(e, e.folderOpenFs(if (dir == "/") dir else "$dir/")) }, emptyList())
            return true
        }
        // file
        val parent = "/" + parts.take(count - 1).joinToString("/") + if (count > 1) "/" else ""
        p.setFolder(io { FolderRef(e, e.folderOpenFs(parent)) }, emptyList(), parts[count - 1])
    } catch (x: EngineException) {
        if (!asRoot && isAccessDenied(x.code) && offerRoot()) return openPath(p, path, true)
        throw x
    }
    var i = p.items.names.indexOf(parts[count - 1])
    if (i < 0) return false
    if (count == parts.size) { openItem(p, i); return true }
    for (n in count until parts.size) {
        val f = p.folder ?: return false
        if (n == count && openArchive(p, i, "") != S_OK) return false
        val cur = if (n == count) p.folder ?: return false else f
        i = p.items.names.indexOf(parts[n])
        if (i < 0) return false
        if (p.items.isDir(i)) p.setFolder(io { FolderRef(cur.engine, cur.engine.folderBind(cur.handle, i)) })
        else if (openArchive(p, i, "") != S_OK) return false
    }
    return true
}

private fun Engine.isUsable(dir: String) = runCatching { folderFree(folderOpenFs(if (dir == "/") dir else "$dir/")) }.isSuccess

/** It opens the archive or folder that was sent by another app */
suspend fun App.openFile(path: String) {
    waitStart()
    openPath(panel, path, false)
}

// ---------- files ----------

/** It extracts one file to temporary folder and returns the path of file */
suspend fun App.extractToTemp(f: FolderRef, i: Int): Pair<String, String>? {
    val dir = newTempDir()
    val res = run(f.engine, Lang[Ids.IDS_PROGRESS_EXTRACTING]) { op ->
        f.engine.opCopyTo(op.handle, f.handle, intArrayOf(i), dir, move = false, test = false, streamMode = false, hashMethods = emptyArray())
    }
    val file = io {
        takeOwnership(dir, f.engine)
        File(dir).listFiles()?.firstOrNull { it.isFile }
    }
    if (res.code != S_OK || file == null) {
        deleteTemp(dir, f.engine)
        return null
    }
    return file.path to dir
}

suspend fun App.viewImage(p: Panel, i: Int) {
    val f = p.folder ?: return
    // the viewer shows all images of folder in the order of panel
    var list = p.rows.filter { it >= 0 && !p.items.isDir(it) && FileTypes.isImage(p.items.names[it]) && FileTypes.ext(p.items.names[it]) != "svg" }
    if (i !in list) list = listOf(i)
    val source = ImageSource(this, f.retain(), list, list.map { p.items.relPath(it) }, p.path)
    try {
        show(ImageViewer(this, source, list.indexOf(i)))
        val last = source.current
        if (p.folder === f && last >= 0) {
            p.focused = list[last]
            p.listState.requestScrollToItem(maxOf(0, p.rows.indexOf(list[last]) - 3))
        }
        if (source.wasChanged && p.folder === f) p.refresh()
    } finally {
        source.close()
        f.release()
    }
}

suspend fun App.editText(p: Panel, i: Int, readOnly: Boolean) {
    val f = p.folder ?: return
    val name = p.items.names[i]
    if (p.isFs) {
        val pad = Notepad(this, f.engine, p.fullPath(i), name, readOnly)
        if (pad.load()) show(pad)
        if (pad.wasSaved) {
            scanMedia(p.fullPath(i))
            if (p.folder === f) p.refresh()
        }
        return
    }
    val (file, dir) = extractToTemp(f, i) ?: return
    f.retain()
    try {
        val pad = Notepad(this, engine, file, name, readOnly || f.isReadOnly)
        if (pad.load()) show(pad)
        if (pad.wasSaved) updateInArchive(p, f, i, file)
    } finally {
        f.release()
        deleteTemp(dir)
    }
}

/** The file from archive was changed: CPanel::OnOpenItemChanged() */
suspend fun App.updateInArchive(p: Panel, f: FolderRef, i: Int, file: String): Boolean {
    val name = File(file).name
    if (!confirm(APP_NAME, Lang.format(Ids.IDS_WANT_UPDATE_MODIFIED_FILE, name))) return false
    val res = run(f.engine, Lang[Ids.IDS_PROGRESS_COMPRESSING], showErrors = false) { op ->
        f.engine.opFolder(op.handle, f.handle, FolderOp.UPDATE_FILE, intArrayOf(i), file)
    }
    if (!res.isOk && !res.isAborted) error(Lang.format(Ids.IDS_CANNOT_UPDATE_FILE, file) + "\n" + res.errorText)
    if (p.folder === f) p.refresh()
    return res.isOk
}
