package io.github.richardyusan.a7znext.logic

import io.github.richardyusan.a7znext.engine.E_ABORT
import io.github.richardyusan.a7znext.engine.E_NOINTERFACE
import io.github.richardyusan.a7znext.engine.Engine
import io.github.richardyusan.a7znext.engine.EngineException
import io.github.richardyusan.a7znext.engine.FolderOp
import io.github.richardyusan.a7znext.engine.ItemFlags
import io.github.richardyusan.a7znext.engine.S_OK
import io.github.richardyusan.a7znext.engine.errnoToResult
import io.github.richardyusan.a7znext.lang.APP_NAME
import io.github.richardyusan.a7znext.lang.Ids
import io.github.richardyusan.a7znext.lang.Lang
import io.github.richardyusan.a7znext.lang.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Commands of 7-Zip File Manager. The code is based on Panel.cpp, PanelOperations.cpp, PanelCopy.cpp, App.cpp,
// PanelMenu.cpp, PanelCrc.cpp, PanelSplitFile.cpp, LinkDialog.cpp

private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }

/** Items that were copied or cut in the "Edit" menu */
class Clipboard(val folder: FolderRef, val names: List<String>, val path: String, val isMove: Boolean)

/** Panel.CheckBeforeUpdate() */
private suspend fun App.canUpdate(p: Panel, titleId: Int): Boolean {
    val list = p.levels.map { it.parent } + listOfNotNull(p.folder)
    val f = list.firstOrNull { it.isReadOnly && !it.isFs } ?: return true
    error(Lang[titleId] + "\n\n" + f.path.ifEmpty { p.path } + "\n\n" + Lang[Ids.IDS_PROP_READ_ONLY] + "\n" + Lang[Ids.IDS_OPERATION_IS_NOT_SUPPORTED])
    return false
}

private fun Panel.operatedPaths(indices: IntArray = operated()) = indices.map { fullPath(it) }

/** Files of archives: folders aren't archives */
private suspend fun App.operatedFiles(p: Panel): List<Int>? {
    val list = p.operated().filter { !p.items.isDir(it) }
    if (list.isEmpty()) error(Ids.IDS_SELECT_FILES)
    return list.ifEmpty { null }
}

// ---------- Copy, Move ----------

/** Information about items for "Copy" window: CPanel::GetItemsInfoString() */
private fun itemsInfo(p: Panel, indices: IntArray): String {
    val s = StringBuilder()
    fun line(id: Int, count: Int, size: Long?) {
        if (count != 0 || size == null) {
            s.append(Lang.label(id)).append(": ").append(count)
            if (size != null && size >= 0) s.append("    ( ").append(sizeInfo(size)).append(" )")
            s.append('\n')
        }
    }
    val dirs = indices.filter { p.items.isDir(it) }
    val files = indices.filter { !p.items.isDir(it) }
    fun size(l: List<Int>) = l.sumOf { maxOf(0, p.items.sizes[it]) }
    line(Ids.IDS_PROP_FOLDERS, dirs.size, if (dirs.any { p.items.sizes[it] > 0 }) size(dirs) else -1)
    line(Ids.IDS_PROP_FILES, files.size, size(files))
    if (dirs.isNotEmpty() && files.isNotEmpty() && size(dirs) > 0)
        s.append(Lang.label(Ids.IDS_PROP_SIZE)).append(": ").append(sizeInfo(size(dirs) + size(files))).append('\n')
    s.append('\n').append(p.path)
    for (i in indices.take(16)) {
        s.append("\n  ").append(p.items.relPath(i))
        if (p.items.isDir(i)) s.append('/')
    }
    if (indices.size > 16) s.append("\n  ...")
    return s.toString()
}

fun sizeInfo(v: Long): String {
    val s = Panel.formatSize(v) + " bytes"
    return when {
        v >= 10L shl 30 -> s + " : " + Panel.formatSize(v shr 30) + " GiB"
        v >= 10L shl 20 -> s + " : " + Panel.formatSize(v shr 20) + " MiB"
        v >= 10L shl 10 -> s + " : " + Panel.formatSize(v shr 10) + " KiB"
        else -> s
    }
}

/** App.OnCopy(): "Copy To", "Move To" */
suspend fun App.copyTo(p: Panel, move: Boolean) {
    val f = p.folder ?: return
    val indices = p.operated()
    if (indices.isEmpty()) return
    if (move && !canUpdate(p, Ids.IDS_MOVE)) return
    if (f.isHash) return unsupported()
    val other = panels[1 - p.index]
    val useOther = settings.twoPanels && other.folder != null
    val title = Lang[if (move) Ids.IDS_MOVE else Ids.IDS_COPY]
    val history = settings.copyHistory
    val initial = when {
        useOther -> other.path
        // the previous folder is more useful for one panel than the current folder
        history.isNotEmpty() -> history[0]
        p.isFs -> p.path
        else -> p.levels.firstOrNull()?.parent?.path ?: p.path
    }
    val text = show(
        InputDialog(
            title, Lang[if (move) Ids.IDS_MOVE_TO else Ids.IDS_COPY_TO], initial,
            history = history, info = itemsInfo(p, indices), browseFolder = true, engine = rootEngine ?: engine,
        ),
    )?.trim() ?: return
    if (text.isEmpty()) return error(errnoToResult(2))
    if (p.folder !== f) return

    if (useOther && !other.isFs && text.trimEnd('/') == other.path.trimEnd('/')) return copyToPanel(p, indices, other, move)

    val base = if (p.isFs) p.path else p.levels.first().parent.path
    val dest = if (text.startsWith("/")) text else base + text
    if (move || p.isFs) {
        if (dest == p.path || dest.trimEnd('/') == p.path.trimEnd('/'))
            return error(tr("Cannot copy files onto itself") + "\n" + dest)
    }
    settings.copyHistory = settings.addToHistory(history, dest)
    val asRoot = other.isRoot && useOther && dest.startsWith(other.path)
    val ok = transfer(f, indices, p.operatedPaths(indices), dest, move, asRoot)
    finishCopy(p, f, ok, move)
}

private suspend fun App.finishCopy(p: Panel, f: FolderRef, ok: Boolean, move: Boolean) {
    if (ok && !move && p.folder === f) {
        p.selected = emptySet()
        p.selectMode = false
    }
    refreshAll()
}

/**
 * It copies items to the folder of file system.
 * One item can be copied with another name, if [dest] has no "/" at the end.
 */
suspend fun App.transfer(f: FolderRef, indices: IntArray, fsPaths: List<String>, dest: String, move: Boolean, asRoot: Boolean): Boolean {
    val e = if (asRoot) rootEngine ?: engine else f.engine
    val title = Lang[if (move) Ids.IDS_MOVING else Ids.IDS_COPYING]
    // name of folder without "/": the user wants to copy to that folder, if it exists
    val target = io { if (dest.endsWith("/") || (e.fileStat(dest, true)?.get(0) ?: 0).toInt() and 0xF000 != 0x4000) dest else "$dest/" }
    val dir = if (indices.size == 1) target.substringBeforeLast('/') + "/" else target.trimEnd('/') + "/"
    val path = if (indices.size == 1) target else dir
    val errno = io { e.fileMkdirs(dir) }
    if (errno != 0) {
        errno(errno, Lang.format(Ids.IDS_CANNOT_CREATE_FOLDER, dir))
        return false
    }
    val res = if (e === f.engine) run(e, title) { op ->
        e.opCopyTo(op.handle, f.handle, indices, path, move, test = false, streamMode = false, hashMethods = emptyArray())
    } else if (f.isFs) run(e, title) { op -> e.opCopyFs(op.handle, fsPaths.toTypedArray(), path, move) }
    else {
        // archive of the app -> folder of root
        val temp = newTempDir("7zE")
        try {
            val r = run(f.engine, title) { op ->
                f.engine.opCopyTo(op.handle, f.handle, indices, temp, move, test = false, streamMode = false, hashMethods = emptyArray())
            }
            if (!r.isOk) r else {
                val list = io { java.io.File(temp).listFiles().orEmpty().map { it.path } }
                run(e, title) { op -> e.opCopyFs(op.handle, list.toTypedArray(), path, true) }
            }
        } finally {
            deleteTemp(temp)
        }
    }
    scanMedia(dir)
    if (move && f.isFs) scanMedia(*fsPaths.toTypedArray())
    return res.isOk
}

/** Copy to the archive that is opened in another panel */
private suspend fun App.copyToPanel(p: Panel, indices: IntArray, dest: Panel, move: Boolean) {
    val f = p.folder ?: return
    if (dest.isFs) {
        finishCopy(p, f, transfer(f, indices, p.operatedPaths(indices), dest.path, move, dest.isRoot), move)
        return
    }
    if (!canUpdate(dest, if (move) Ids.IDS_MOVE else Ids.IDS_COPY)) return
    val ok = copyToArchive(f, indices, p.operatedPaths(indices), p.path, dest, move)
    finishCopy(p, f, ok, move)
}

private suspend fun App.copyToArchive(f: FolderRef, indices: IntArray, fsPaths: List<String>, prefix: String, dest: Panel, move: Boolean): Boolean {
    val d = dest.folder ?: return false
    val title = Lang[if (move) Ids.IDS_MOVING else Ids.IDS_COPYING]
    val isDirect = f.isFs && (f.engine === d.engine || d.engine !== engine)
    if (isDirect) return run(d.engine, title) { op -> d.engine.opCopyFrom(op.handle, d.handle, fsPaths.toTypedArray(), prefix, move) }.isOk
    // archive -> archive
    val temp = newTempDir("7zE")
    try {
        val res = run(f.engine, title) { op ->
            f.engine.opCopyTo(op.handle, f.handle, indices, temp, move, test = false, streamMode = false, hashMethods = emptyArray())
        }
        if (!res.isOk) return false
        val list = io {
            takeOwnership(temp, f.engine)
            java.io.File(temp).listFiles().orEmpty().map { it.path }
        }
        return run(d.engine, title) { op -> d.engine.opCopyFrom(op.handle, d.handle, list.toTypedArray(), temp, false) }.isOk
    } finally {
        deleteTemp(temp, f.engine)
    }
}

fun App.setClipboard(p: Panel, move: Boolean) {
    val f = p.folder ?: return
    val indices = p.operated()
    if (indices.isEmpty()) return
    clipboard?.folder?.release()
    clipboard = Clipboard(f.retain(), indices.map { p.items.relPath(it) }, p.path, move)
    p.selected = emptySet()
    p.selectMode = false
    toast = Lang.format(Ids.IDS_N_SELECTED_ITEMS, indices.size.toString()) + " : " + tr("open a folder and use \"Paste\"")
}

fun App.clearClipboard() {
    clipboard?.folder?.release()
    clipboard = null
}

suspend fun App.paste(p: Panel) {
    val c = clipboard ?: return
    val dest = p.folder ?: return
    val titleId = if (c.isMove) Ids.IDS_MOVE else Ids.IDS_COPY
    if (dest.isFs && c.folder.isFs && p.path == c.path) return error(tr("Cannot copy files onto itself"))
    if (!dest.isFs && !canUpdate(p, titleId)) return
    // indices can be changed after refresh of folder
    val indices = if (c.folder.isFs) IntArray(c.names.size) else io {
        @Suppress("UNCHECKED_CAST")
        val a = c.folder.engine.folderItems(c.folder.handle).let { Items(it[0] as Array<String>, it[1] as Array<String>?, it[2] as ByteArray, it[3] as LongArray) }
        val set = c.names.toSet()
        (0 until a.size).filter { a.relPath(it) in set }.toIntArray()
    }
    if (indices.isEmpty()) return clearClipboard()
    val paths = c.names.map { c.path + it }
    val ok = if (!dest.isFs) copyToArchive(c.folder, indices, paths, c.path, p, c.isMove)
    else if (c.folder.isFs) {
        val e = if (c.folder.engine !== engine) c.folder.engine else dest.engine
        val res = run(e, Lang[if (c.isMove) Ids.IDS_MOVING else Ids.IDS_COPYING]) { op -> e.opCopyFs(op.handle, paths.toTypedArray(), dest.path, c.isMove) }
        scanMedia(dest.path)
        if (c.isMove) scanMedia(*paths.toTypedArray())
        res.isOk
    } else transfer(c.folder, indices, paths, dest.path, c.isMove, p.isRoot)
    if (ok && c.isMove) clearClipboard()
    refreshAll()
}

// ---------- Add ----------

suspend fun App.addToArchive(p: Panel) {
    if (!p.isFs) return addToOpenedArchive(p)
    val indices = p.operated()
    if (indices.isEmpty()) return error(Ids.IDS_SELECT_FILES)
    compress(p.operatedPaths(indices), p.path, indices.size == 1 && p.items.isDir(indices[0]), p.engine)
}

/** The original program shows an error for "Add" in archive. Here the user can select files that will be added. */
private suspend fun App.addToOpenedArchive(p: Panel) {
    if (!canUpdate(p, Ids.IDS_ADD)) return
    val d = p.folder ?: return
    val browser = Panel(this, 0, isBrowser = true)
    val path = show(BrowseDialog(Lang[Ids.IDS_ADD], browser.also { openExistingParent(it, p.levels.first().parent.path) }, folders = false))
    browser.release()
    if (path == null || p.folder !== d) return
    val prefix = path.trimEnd('/').substringBeforeLast('/', "") + "/"
    run(d.engine, Lang[Ids.IDS_COPYING]) { op -> d.engine.opCopyFrom(op.handle, d.handle, arrayOf(path.trimEnd('/')), prefix, false) }
    if (p.folder === d) p.refresh(path.trimEnd('/').substringAfterLast('/'))
}

/** "Add to Archive" window and compressing */
suspend fun App.compress(paths: List<String>, destDir: String, isDir: Boolean, e: Engine = engine) {
    val name = ArchiveName.create(paths, e, isDir)
    val original = if (paths.size == 1) paths[0].substringAfterLast('/') else name
    val params = show(CompressDialog(this, paths, destDir, name, original)) ?: return
    compress(params, e)
}

/** Fast command of the context menu: Add to "name.7z" */
suspend fun App.compressTo(p: Panel, type: String) {
    val indices = p.operated()
    if (!p.isFs || indices.isEmpty()) return
    val paths = p.operatedPaths(indices)
    val name = ArchiveName.create(paths, p.engine, indices.size == 1 && p.items.isDir(indices[0]))
    compress(CompressParams(p.path + name + "." + type, type, paths, exactName = false), p.engine)
}

private suspend fun App.compress(c: CompressParams, e: Engine) {
    val res = run(e, Lang[Ids.IDS_PROGRESS_COMPRESSING]) { op ->
        e.opUpdate(
            op.handle, c.arcPath, c.type, c.paths.toTypedArray(), c.props.toTypedArray(), c.volumes.toTypedArray(), c.password,
            if (c.isSfx) sfxModule else "",
            intArrayOf(
                c.updateMode, c.pathMode, if (c.exactName) 1 else 0, if (c.openShare) 1 else 0, if (c.deleteAfter) 1 else 0,
                c.symLinks, c.hardLinks, if (c.setArcMTime) 1 else 0, if (c.preserveATime) 1 else 0,
            ),
        )
    }
    scanMedia(c.arcPath)
    if (c.deleteAfter) scanMedia(*c.paths.toTypedArray())
    if (res.isOk) for (p in activePanels()) { p.selected = emptySet(); p.selectMode = false }
    val name = c.arcPath.substringAfterLast('/')
    for (p in activePanels()) p.refresh(if (res.isOk && p.path + name == c.arcPath) name else null)
    if (res.isOk) toast = name
}

// ---------- Extract, Test ----------

suspend fun App.extract(p: Panel) {
    if (!p.isFs) return copyTo(p, false)
    val files = operatedFiles(p) ?: return
    val paths = files.map { p.fullPath(it) }
    extract(paths, p.path, p.engine)
}

/** "Extract" window. CExtractDialog */
suspend fun App.extract(paths: List<String>, dir: String, e: Engine = engine) {
    val title = Lang[Ids.IDS_EXTRACT] + if (paths.size == 1) " : " + paths[0].substringAfterLast('/') else " : *"
    val d = ExtractDialog(title, settings.extractHistory, this).apply {
        path = dir
        subFolder = if (paths.size == 1) ArchiveName.subFolder(paths[0].substringAfterLast('/')) else "*"
        splitDest = settings.extractSplitDest
        pathMode = settings.extractPathMode
        overwriteMode = settings.extractOverwriteMode
        elimDup = settings.extractElimDup
        showPassword = settings.showPassword
    }
    show(d) ?: return
    with(settings) {
        extractSplitDest = d.splitDest
        extractPathMode = d.pathMode
        extractOverwriteMode = d.overwriteMode
        extractElimDup = d.elimDup
        showPassword = d.showPassword
        extractHistory = addToHistory(extractHistory, d.path)
    }
    var out = d.path.trim()
    if (!out.startsWith("/")) out = dir + out
    if (!out.endsWith("/")) out += "/"
    if (d.splitDest && d.subFolder.isNotBlank()) out += d.subFolder.trim().trim('/') + "/"
    extractTo(paths, out, d.password, d.elimDup, d.enginePathMode, d.overwriteMode, e)
}

/** "Extract Here", "Extract to "name/"" */
suspend fun App.extractFast(p: Panel, toFolder: Boolean) {
    val files = operatedFiles(p) ?: return
    val paths = files.map { p.fullPath(it) }
    val out = p.path + if (!toFolder) "" else (if (paths.size == 1) ArchiveName.subFolder(paths[0].substringAfterLast('/')) else "*") + "/"
    extractTo(paths, out, "", settings.extractElimDup, 0, 0, p.engine)
}

private suspend fun App.extractTo(paths: List<String>, out: String, password: String, elimDup: Boolean, pathMode: Int, overwriteMode: Int, e: Engine) {
    val res = run(e, Lang[Ids.IDS_PROGRESS_EXTRACTING]) { op ->
        e.opExtract(
            op.handle, paths.toTypedArray(), out, "", password.ifEmpty { null }, false, if (elimDup) 1 else 0,
            pathMode, overwriteMode, emptyArray(),
        )
    }
    val dir = out.substringBefore('*').trimEnd('/')
    scanMedia(dir)
    if (res.isOk) for (p in activePanels()) { p.selected = emptySet(); p.selectMode = false }
    for (p in activePanels()) p.refresh(if (dir.startsWith(p.path)) dir.substring(p.path.length).substringBefore('/').ifEmpty { null } else null)
    if (res.isOk) toast = dir
}

suspend fun App.test(p: Panel) {
    val f = p.folder ?: return
    val title = Lang[Ids.IDS_PROGRESS_TESTING]
    val res = if (!p.isFs) {
        val indices = p.operated().let { l -> if (l.isEmpty()) IntArray(p.items.size) { it } else l }
        run(f.engine, title) { op ->
            f.engine.opCopyTo(op.handle, f.handle, indices, "", move = false, test = true, streamMode = true, hashMethods = emptyArray())
        }
    } else {
        val files = operatedFiles(p) ?: return
        testFiles(files.map { p.fullPath(it) }, f.engine)
    }
    if (res.isOk) message(
        res.okTitle.ifEmpty { APP_NAME }, res.okText.ifEmpty { Lang[Ids.IDS_MESSAGE_NO_ERRORS] }, MessageKind.INFO,
    )
}

private suspend fun App.testFiles(paths: List<String>, e: Engine) = run(e, Lang[Ids.IDS_PROGRESS_TESTING]) { op ->
    e.opExtract(op.handle, paths.toTypedArray(), "", "", null, true, 0, 0, 0, emptyArray())
}

// ---------- Delete, Rename, Create ----------

private suspend fun App.folderOp(p: Panel, type: Int, indices: IntArray, name: String, titleId: Int, errorId: Int, focus: String? = null): Boolean {
    val f = p.folder ?: return false
    val res = run(f.engine, Lang[titleId], showErrors = true, errorCaption = Lang[errorId]) { op ->
        f.engine.opFolder(op.handle, f.handle, type, indices, name)
    }
    if (p.folder === f) p.refresh(if (res.code == S_OK) focus else null, selectFocus = false)
    for (o in activePanels()) if (o !== p && o.path == p.path) o.refresh()
    return res.code == S_OK
}

suspend fun App.delete(p: Panel) {
    val indices = p.operated()
    if (indices.isEmpty()) return
    if (!canUpdate(p, Ids.IDS_ERROR_DELETING)) return
    val isOne = indices.size == 1
    val isDir = isOne && p.items.isDir(indices[0])
    val title = Lang[if (isDir) Ids.IDS_CONFIRM_FOLDER_DELETE else if (isOne) Ids.IDS_CONFIRM_FILE_DELETE else Ids.IDS_CONFIRM_ITEMS_DELETE]
    val text = Lang.format(
        if (isDir) Ids.IDS_WANT_TO_DELETE_FOLDER else if (isOne) Ids.IDS_WANT_TO_DELETE_FILE else Ids.IDS_WANT_TO_DELETE_ITEMS,
        if (isOne) p.items.relPath(indices[0]) else indices.size.toString(),
    )
    if (!confirm(title, text, if (p.isRoot) MessageKind.WARNING else MessageKind.QUESTION)) return
    val paths = p.operatedPaths(indices)
    folderOp(p, FolderOp.DELETE, indices, "", Ids.IDS_DELETING, Ids.IDS_ERROR_DELETING)
    if (p.isFs) scanMedia(*paths.toTypedArray())
}

private suspend fun App.isCorrectName(name: String): Boolean {
    val last = name.trimEnd('/').substringAfterLast('/')
    if (last.isNotEmpty() && last != "." && last != ".." && '\u0000' !in name) return true
    error(0x80070057.toInt())
    return false
}

suspend fun App.rename(p: Panel) {
    val i = p.operated().singleOrNull() ?: return error(Ids.IDS_SELECT_ONE_FILE)
    if (!canUpdate(p, Ids.IDS_ERROR_RENAMING)) return
    val old = p.items.names[i]
    val dot = old.lastIndexOf('.')
    val end = if (p.items.isDir(i) || dot <= 0) old.length else dot
    val name = show(InputDialog(Lang[Ids.IDM_RENAME], Lang[Ids.IDS_PROP_NAME], old, selectionEnd = end)) ?: return
    if (name == old || !isCorrectName(name)) return
    if (p.isFs && '/' !in name && !name.equals(old, true) &&
        io { p.engine.fileStat(p.path + p.items.prefix(i) + name, false) } != null
    ) return error(Lang[Ids.IDS_ERROR_RENAMING] + "\n" + Lang.format(Ids.IDS_FILE_EXIST, name))
    val oldPath = p.fullPath(i)
    if (folderOp(p, FolderOp.RENAME, intArrayOf(i), name, Ids.IDS_RENAMING, Ids.IDS_ERROR_RENAMING, p.items.prefix(i) + name) && p.isFs)
        scanMedia(oldPath, p.path + p.items.prefix(i) + name)
}

suspend fun App.create(p: Panel, isFolder: Boolean) {
    val errorId = if (isFolder) Ids.IDS_CREATE_FOLDER_ERROR else Ids.IDS_CREATE_FILE_ERROR
    if (!canUpdate(p, errorId)) return
    val name = show(
        InputDialog(
            Lang[if (isFolder) Ids.IDS_CREATE_FOLDER else Ids.IDS_CREATE_FILE],
            Lang[if (isFolder) Ids.IDS_CREATE_FOLDER_NAME else Ids.IDS_CREATE_FILE_NAME],
            Lang[if (isFolder) Ids.IDS_CREATE_FOLDER_DEFAULT_NAME else Ids.IDS_CREATE_FILE_DEFAULT_NAME],
        ),
    )?.trim() ?: return
    if (!isCorrectName(name)) return
    val focus = name.trimStart('/').substringBefore('/')
    val ok = folderOp(
        p, if (isFolder) FolderOp.CREATE_FOLDER else FolderOp.CREATE_FILE, IntArray(0), name,
        if (isFolder) Ids.IDS_CREATE_FOLDER else Ids.IDS_CREATE_FILE, errorId, focus,
    )
    if (ok && p.isFs && !isFolder) scanMedia(p.path + name)
}

suspend fun App.comment(p: Panel) {
    val f = p.folder ?: return
    val i = p.operated().singleOrNull() ?: return error(Ids.IDS_SELECT_ONE_FILE)
    if (p.isFs) return unsupported()
    if (!canUpdate(p, Ids.IDS_COMMENT)) return
    val old = io { f.engine.folderComment(f.handle, i) }
    val name = p.items.relPath(i)
    val text = show(InputDialog("$name : ${Lang[Ids.IDS_COMMENT]}", Lang[Ids.IDS_COMMENT2], old, multiline = true)) ?: return
    if (text == old) return
    val res = run(f.engine, Lang[Ids.IDS_PROGRESS_UPDATE], showErrors = false) { op ->
        f.engine.opFolder(op.handle, f.handle, FolderOp.COMMENT, intArrayOf(i), text)
    }
    if (res.code == E_NOINTERFACE) unsupported() else if (!res.isOk && !res.isAborted) error(res.errorText.ifEmpty { errorText(res.code) })
    if (p.folder === f) p.refresh(name)
}

// ---------- Split, Combine ----------

suspend fun App.split(p: Panel) {
    if (!p.isFs) return unsupported()
    val i = p.operated().singleOrNull()?.takeIf { !p.items.isDir(it) } ?: return error(Ids.IDS_SELECT_ONE_FILE)
    val e = p.engine
    val src = p.fullPath(i)
    val other = panels[1 - p.index]
    val destPath = if (settings.twoPanels && other.isFs && other.folder != null) other.path else p.path
    val d = SplitDialog(src, destPath, settings.splitSize.ifEmpty { VolumeSizes.PRESETS[0] })
    var volumes: List<Long>
    while (true) {
        show(d) ?: return
        volumes = VolumeSizes.parse(d.volume.trim()).orEmpty()
        if (volumes.isNotEmpty()) break
        error(Ids.IDS_INCORRECT_VOLUME_SIZE)
        d.reset()
    }
    settings.splitSize = d.volume.trim()
    val size = io { e.fileStat(src, true)?.get(5) } ?: return error(errnoToResult(2))
    val count = VolumeSizes.count(size, volumes)
    if (count <= 1) return error(Ids.IDS_SPLIT_VOL_MUST_BE_SMALLER)
    if (count >= 100 && !confirm(
            Lang[Ids.IDS_SPLIT_CONFIRM_TITLE], Lang.format(Ids.IDS_SPLIT_CONFIRM_MESSAGE, count.toString()), MessageKind.QUESTION,
        )
    ) return
    if (count >= 1 shl 29) return error("There are too many parts")
    var dir = d.path.trim()
    if (!dir.startsWith("/")) dir = p.path + dir
    if (!dir.endsWith("/")) dir += "/"
    io { e.fileMkdirs(dir) }.let { if (it != 0) return errno(it, Lang.format(Ids.IDS_CANNOT_CREATE_FOLDER, dir)) }
    run(e, Lang[Ids.IDS_SPLITTING]) { op -> e.opSplit(op.handle, src, dir + p.items.names[i], volumes.toLongArray(), count) }
    refreshAll()
}

suspend fun App.combine(p: Panel) {
    if (!p.isFs) return unsupported()
    val i = p.operated().singleOrNull()?.takeIf { !p.items.isDir(it) } ?: return error(Ids.IDS_COMBINE_SELECT_ONE_FILE)
    val e = p.engine
    val name = p.items.names[i]
    val dir = p.path + p.items.prefix(i)
    var seq = SplitName.parse(name) ?: return error(Ids.IDS_COMBINE_CANT_DETECT_SPLIT_FILE)
    val names = ArrayList<String>()
    var total = 0L
    io {
        fun add(s: String): Boolean {
            val st = e.fileStat(dir + s, true) ?: return false
            if (st[0].toInt() and 0xF000 == 0x4000) return false
            names += s
            total += st[5]
            return true
        }
        add(name)
        while (seq.next()) {
            if (add(seq.name)) continue
            // split of Linux can add two characters after "z"
            if (!seq.isComplicated) break
            seq.addPostfix()
            if (!add(seq.name)) break
        }
    }
    if (names.size <= 1) return error(Ids.IDS_COMBINE_CANT_FIND_MORE_THAN_ONE_PART)
    if (total == 0L) return error("No data")
    val outName = SplitName.parse(name)!!.combined
    val info = StringBuilder(Lang.label(Ids.IDS_PROP_FILES)).append(": ").append(names.size)
        .append("    ( ").append(sizeInfo(total)).append(" )\n")
    val shown = if (names.size <= 3) names else names.take(2) + "..." + names.last()
    shown.forEach { info.append("\n  ").append(it) }
    val other = panels[1 - p.index]
    val destDir = if (settings.twoPanels && other.isFs && other.folder != null) other.path else p.path
    var dest = show(
        InputDialog(
            "${Lang[Ids.IDS_COMBINE]} $outName", Lang[Ids.IDS_COMBINE_TO], destDir,
            history = settings.copyHistory, info = info.toString(), browseFolder = true, engine = e,
        ),
    )?.trim() ?: return
    if (!dest.startsWith("/")) dest = p.path + dest
    if (!dest.endsWith("/")) dest += "/"
    io { e.fileMkdirs(dest) }.let { if (it != 0) return errno(it, Lang.format(Ids.IDS_CANNOT_CREATE_FOLDER, dest)) }
    val out = dest + outName
    if (io { e.fileStat(out, false) } != null) return error(Lang.format(Ids.IDS_FILE_EXIST, out))
    val res = run(e, Lang[Ids.IDS_COMBINING]) { op -> e.opCombine(op.handle, dir, names.toTypedArray(), out, total) }
    scanMedia(out)
    for (x in activePanels()) x.refresh(if (res.isOk && x.path == dest) outName else null)
}

// ---------- Properties, checksum ----------

suspend fun App.properties(p: Panel) {
    val f = p.folder ?: return
    val indices = p.operated()
    if (f.isFs && indices.size == 1) {
        // size of folder isn't known before that
        val i = indices[0]
        if (p.items.isDir(i) && p.items.sizes[i] <= 0) run(f.engine, Lang[Ids.IDS_SCANNING], showErrors = false) { op ->
            f.engine.opFolder(op.handle, f.handle, FolderOp.CALC_SIZE, indices, "")
        }
    }
    val a = io { f.engine.folderProperties(f.handle, indices) }.toList().chunked(2) { it[0] to it[1] }.toMutableList()
    var path: String? = null
    if (f.isFs && indices.isNotEmpty()) {
        path = p.path
        if (indices.size == 1) {
            path = p.fullPath(indices[0])
            a += io { fileProperties(f.engine, path) }
        }
    }
    show(PropertiesDialog(Lang[Ids.IDS_PROPERTIES], a, path))
}

private fun fileProperties(e: Engine, path: String): List<Pair<String, String>> {
    val res = ArrayList<Pair<String, String>>()
    val st = e.fileStat(path, false) ?: return res
    res += "" to ""
    res += tr("Permissions") to modeText(st[0].toInt()) + "  " + Integer.toOctalString(st[0].toInt() and 0xFFF)
    res += Lang[Ids.IDS_PROP_USER] to "${e.fileOwnerName(st[1].toInt(), false)} (${st[1]})"
    res += Lang[Ids.IDS_PROP_GROUP] to "${e.fileOwnerName(st[2].toInt(), true)} (${st[2]})"
    e.fileContext(path).let { if (it.isNotEmpty()) res += "SELinux" to it }
    e.fileReadLink(path)?.let { res += Lang[Ids.IDS_PROP_SYM_LINK] to it }
    e.fileMount(path).let { if (it.isNotEmpty() && it[0].isNotEmpty()) res += tr("Mount point") to it[0] + if (it[1] == "0") "  (" + Lang[Ids.IDS_PROP_READ_ONLY] + ")" else "" }
    e.fileSpace(path)?.let {
        res += Lang[Ids.IDS_PROP_FREE_SPACE] to sizeInfo(it[1])
        res += Lang[Ids.IDS_PROP_TOTAL_SIZE] to sizeInfo(it[0])
    }
    return res
}

/** drwxr-xr-x */
fun modeText(mode: Int): String {
    val s = StringBuilder()
    s.append(when (mode and 0xF000) { 0x4000 -> 'd'; 0xA000 -> 'l'; 0x2000 -> 'c'; 0x6000 -> 'b'; 0x1000 -> 'p'; 0xC000 -> 's'; else -> '-' })
    for (k in 2 downTo 0) {
        val m = mode shr (k * 3)
        val special = mode and (0x200 shl k) != 0
        s.append(if (m and 4 != 0) 'r' else '-').append(if (m and 2 != 0) 'w' else '-')
        val x = m and 1 != 0
        s.append(if (!special) (if (x) 'x' else '-') else if (k == 0) (if (x) 't' else 'T') else if (x) 's' else 'S')
    }
    return s.toString()
}

val HASH_METHODS = listOf("CRC32", "CRC64", "XXH64", "MD5", "SHA1", "SHA256", "SHA384", "SHA512", "SHA3-256", "BLAKE2sp", "*")
val HASH_NAMES = listOf("CRC-32", "CRC-64", "XXH64", "MD5", "SHA-1", "SHA-256", "SHA-384", "SHA-512", "SHA3-256", "BLAKE2sp", "*")

suspend fun App.hash(p: Panel, method: String) {
    val f = p.folder ?: return
    val indices = p.operated()
    if (indices.isEmpty()) return error(Ids.IDS_SELECT_FILES)
    val title = Lang[Ids.IDS_CHECKSUM_CALCULATING]
    val res = run(f.engine, title) { op ->
        if (f.isFs) f.engine.opHash(op.handle, p.operatedPaths(indices).toTypedArray(), arrayOf(method))
        else f.engine.opCopyTo(op.handle, f.handle, indices, "", move = false, test = false, streamMode = true, hashMethods = arrayOf(method))
    }
    if (res.code == S_OK && res.pairs.isNotEmpty()) show(PropertiesDialog(Lang[Ids.IDS_CHECKSUM_INFORMATION], res.pairs))
}

/** Size of folders: key "Space" in 7-Zip */
suspend fun App.calcFolderSizes(p: Panel) {
    val f = p.folder ?: return
    val list = p.operated().filter { p.items.isDir(it) }
    if (list.isEmpty()) return
    for (i in list) {
        val res = run(f.engine, Lang[Ids.IDS_SCANNING]) { op -> f.engine.opFolder(op.handle, f.handle, FolderOp.CALC_SIZE, intArrayOf(i), "") }
        if (res.code != S_OK) break
    }
    p.reloadSizes()
}

// ---------- Selection ----------

suspend fun App.selectByMask(p: Panel, select: Boolean) {
    val mask = show(InputDialog(Lang[if (select) Ids.IDS_SELECT else Ids.IDS_DESELECT], Lang[Ids.IDS_SELECT_MASK], "*")) ?: return
    val regex = maskToRegex(mask)
    p.selectWhere(select) { regex.matches(p.items.names[it]) }
}

/** Names in the storage of Android are case-insensitive, so masks work in the same way */
fun maskToRegex(mask: String): Regex {
    val s = StringBuilder()
    for (c in mask) when (c) {
        '*' -> s.append(".*")
        '?' -> s.append('.')
        else -> s.append(Regex.escape(c.toString()))
    }
    return Regex(s.toString(), setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
}

fun App.selectByType(p: Panel, select: Boolean) {
    val i = p.focused
    if (i < 0 || i >= p.items.size) return
    if (p.items.isDir(i)) return p.selectWhere(select) { p.items.isDir(it) }
    val name = p.items.names[i]
    val dot = name.lastIndexOf('.')
    val ext = if (dot < 0) null else name.substring(dot)
    p.selectWhere(select) {
        val n = p.items.names[it]
        !p.items.isDir(it) && if (ext == null) '.' !in n else n.endsWith(ext)
    }
}

// ---------- Links, permissions ----------

suspend fun App.link(p: Panel) {
    if (!p.isFs) return unsupported()
    val i = p.operated().singleOrNull() ?: return error(Ids.IDS_SELECT_ONE_FILE)
    val e = p.engine
    val path = p.fullPath(i)
    val target = io { e.fileReadLink(path) }
    val other = panels[1 - p.index]
    val name = p.items.names[i]
    val isLink = p.items.has(i, ItemFlags.LINK) && target != null
    val from = if (isLink) path else if (settings.twoPanels && other.isFs && other.folder != null) other.path + name else p.path + name
    val d = LinkDialog(from, if (isLink) target!! else path, target ?: "", if (isLink || p.items.isDir(i) || p.path.startsWith("/storage/")) 1 else 0, settings.linkHistory, e)
    while (true) {
        show(d) ?: return
        val f = d.from.trim().let { if (it.startsWith("/")) it else p.path + it }
        val t = d.to.trim()
        val errno = io { e.fileLink(f, if (d.type == 0 && !t.startsWith("/")) p.path + t else t, d.type == 0) }
        if (errno == 0) {
            settings.linkHistory = settings.addToHistory(settings.linkHistory, f)
            break
        }
        errno(errno, f)
        d.reset()
    }
    refreshAll()
}

suspend fun App.permissions(p: Panel) {
    if (!p.isFs) return unsupported()
    val indices = p.operated()
    if (indices.isEmpty()) return error(Ids.IDS_SELECT_FILES)
    val e = p.engine
    val paths = p.operatedPaths(indices)
    val st = io { e.fileStat(paths[0], true) } ?: return error(errnoToResult(2))
    val d = PermissionsDialog(paths, e, p.isRoot, indices.any { p.items.isDir(it) }, st[0].toInt() and 0xFFF, st[1].toInt(), st[2].toInt())
    d.context = io { e.fileContext(paths[0]) }
    while (true) {
        show(d) ?: return
        val uid = d.uid.toIntOrNull() ?: d.oldUid
        val gid = d.gid.toIntOrNull() ?: d.oldGid
        var errno = 0
        var bad = ""
        io {
            for (path in paths) {
                // owner is first: chown() clears "set user id" bit
                if (uid != d.oldUid || gid != d.oldGid || (d.recursive && p.isRoot)) errno = e.fileChown(path, uid, gid, d.recursive)
                if (errno == 0) errno = e.fileChmod(path, d.mode, d.recursive, true)
                if (errno != 0) { bad = path; break }
            }
        }
        if (errno == 0) break
        errno(errno, bad)
        d.reset()
    }
    p.refresh()
}

/** Remount of file system for root explorer */
suspend fun App.remount(p: Panel) {
    if (!p.isRoot || !p.isFs) return
    val e = p.engine
    val m = io { e.fileMount(p.path) }
    if (m.size < 2 || m[0].isEmpty()) return unsupported()
    val writable = m[1] != "1"
    if (!confirm(
            m[0], if (writable) tr("Do you want to mount this file system for writing? It's possible only for some systems.")
            else tr("Do you want to mount this file system as read-only?"), MessageKind.WARNING,
        )
    ) return
    val errno = io { e.fileRemount(p.path, writable) }
    if (errno != 0) errno(errno, m[0]) else toast = m[0] + " : " + if (writable) "RW" else "RO"
    p.refresh()
}

/** It shows file system of root or usual mode in the panel */
suspend fun App.switchRoot(p: Panel, value: Boolean) {
    if (value == p.isRoot) return
    val path = if (p.isFs) p.path else p.levels.first().parent.path
    if (!openPath(p, path, value) && !value) openExistingParent(p, "/")
}

// ---------- other commands ----------

suspend fun App.setFlat(p: Panel, value: Boolean) {
    if (p.isFs) p.flatFs = value else p.flatArc = value
    try {
        p.refresh()
    } catch (e: EngineException) {
        if (p.isFs) p.flatFs = false else p.flatArc = false
        if (e.code != E_ABORT) throw e
    }
    panelChanged(p)
}

suspend fun App.setViewMode(p: Panel, mode: ViewMode) {
    p.viewMode = mode
    panelChanged(p)
}

suspend fun App.openRootFolder(p: Panel) { openPath(p, places.firstOrNull()?.path ?: "/", false) }

suspend fun App.foldersHistory(p: Panel) {
    val d = HistoryDialog(Lang[Ids.IDS_FOLDERS_HISTORY], settings.folderHistory) { x -> settings.folderHistory = settings.folderHistory - x }
    openPath(p, show(d) ?: return, p.isRoot)
}

/** 10 folders as in 7-Zip */
fun App.setFavorite(index: Int, path: String) {
    val list = settings.favorites.toMutableList()
    while (list.size <= index) list += ""
    list[index] = path
    settings.favorites = list
}
