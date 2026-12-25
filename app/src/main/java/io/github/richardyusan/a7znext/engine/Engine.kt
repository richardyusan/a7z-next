package io.github.richardyusan.a7znext.engine

/**
 * 7-Zip engine.
 *
 * [Native] is the engine in the process of the app. [RemoteEngine] sends calls of the same interface to the process
 * with root access. So folders and operations work in same way for usual mode and for root mode.
 *
 * Handles are pointers of C++ objects. They must be released with [folderFree], [opFree], [benchFree].
 * Codes of results are HRESULT values: 0 means success.
 */
interface Engine {
    fun init(): Int
    fun version(): String
    fun setTempDir(path: String)
    fun setWorkDir(mode: Int, path: String)
    fun setMemoryLimit(limitGB: Int)
    fun getMemoryLimit(): Int
    fun ramSize(): Long
    fun numThreads(): Int
    fun setTimeFormat(level: Int, utc: Boolean)
    fun setLang(ids: IntArray, strings: Array<String>, numTranslated: Int)
    fun errorMessage(code: Int): String

    /** 6 strings for each format: name, extensions, additional extensions, flags, time flags, "1" if it can create archives */
    fun formats(): Array<String>
    fun correctName(name: String): String
    fun formatTime(time: Long, level: Int): String

    fun folderOpenFs(path: String): Long
    fun folderFree(folder: Long)

    /** It returns the number of items */
    fun folderLoad(folder: Long, flat: Boolean): Int

    /** { Array<String> names, Array<String>? prefixes, ByteArray flags, LongArray sizes } */
    fun folderItems(folder: Long): Array<Any?>

    /** 4 strings for each column: id, type, isRaw, name */
    fun folderColumns(folder: Long): Array<String>
    fun folderTexts(folder: Long, index: Int, props: IntArray): Array<String>?
    fun folderTextsMulti(folder: Long, indices: IntArray, props: IntArray): Array<String>?
    fun folderSort(folder: Long, prop: Int, ascending: Boolean): IntArray?

    /** { path, type, readOnly, isHash } */
    fun folderInfo(folder: Long): Array<String>
    fun folderBind(folder: Long, index: Int): Long
    fun folderBindName(folder: Long, name: String): Long
    fun folderParent(folder: Long): Long
    fun folderWasChanged(folder: Long): Boolean
    fun folderComment(folder: Long, index: Int): String
    fun folderProperties(folder: Long, indices: IntArray): Array<String>
    fun folderArcFile(folder: Long): String?
    fun folderArcWasChanged(folder: Long): Boolean
    fun folderPassword(folder: Long): String?

    fun opNew(listener: EngineListener): Long
    fun opFree(op: Long)
    fun opStop(op: Long)
    fun opPause(op: Long, pause: Boolean)

    /**
     * { LongArray(total bytes, completed bytes, total files, current files, unpacked size, packed size, mode, number of messages),
     *   Array<String>(title file name, status, file path) }, or null, if there is no progress information
     */
    fun opPoll(op: Long): Array<Any?>?
    fun opLiveMessages(op: Long, start: Int): Array<String>

    /** { error title, error message, OK title, OK message } */
    fun opFinalMessage(op: Long): Array<String>
    fun opMessages(op: Long): Array<String>
    fun opPairs(op: Long): Array<String>

    /** { LongArray(folder, result, encrypted), error message } */
    fun opOpen(op: Long, parent: Long, index: Int, path: String, type: String, tempDir: String): Array<Any?>
    fun opCopyTo(op: Long, folder: Long, indices: IntArray, path: String, move: Boolean, test: Boolean, streamMode: Boolean, hashMethods: Array<String>): Int
    fun opCopyFs(op: Long, paths: Array<String>, dest: String, move: Boolean): Int
    fun opCopyFrom(op: Long, folder: Long, paths: Array<String>, prefix: String, move: Boolean): Int
    fun opFolder(op: Long, folder: Long, type: Int, indices: IntArray, name: String): Int
    fun opExtract(op: Long, arcPaths: Array<String>, outDir: String, type: String, password: String?, test: Boolean, elimDup: Int, pathMode: Int, overwriteMode: Int, hashMethods: Array<String>): Int
    fun opUpdate(op: Long, arcPath: String, type: String, paths: Array<String>, props: Array<String>, volumes: Array<String>, password: String, sfxModule: String, options: IntArray): Int
    fun opHash(op: Long, paths: Array<String>, methods: Array<String>): Int
    fun opSplit(op: Long, path: String, volBasePath: String, sizes: LongArray, numVolumes: Long): Int
    fun opCombine(op: Long, dirPrefix: String, names: Array<String>, outputPath: String, totalSize: Long): Int

    /** { mode, uid, gid, number of links, inode, size, time }, or null, if there is no such file */
    fun fileStat(path: String, followLink: Boolean): LongArray?
    fun fileReadLink(path: String): String?
    // these functions return 0 or errno value
    fun fileLink(path: String, target: String, hardLink: Boolean): Int
    fun fileChmod(path: String, mode: Int, recursive: Boolean, dirsNeedX: Boolean): Int
    fun fileChown(path: String, uid: Int, gid: Int, recursive: Boolean): Int
    fun fileOwnerName(id: Int, isGroup: Boolean): String
    fun fileContext(path: String): String
    fun fileMkdirs(path: String): Int
    fun fileRead(path: String, offset: Long, maxSize: Int): ByteArray
    fun fileWrite(path: String, data: ByteArray): Int
    fun fileDelete(path: String): Int

    /** { mount point, "1" - writable, "0" - read only, "" - unknown } */
    fun fileMount(path: String): Array<String>
    fun fileRemount(path: String, writable: Boolean): Int

    /** { total size, available size } */
    fun fileSpace(path: String): LongArray?

    fun benchInfo(): Array<String>
    fun benchNumSysThreads(): Int
    fun benchMemory(threads: Int, dict: Long, total: Boolean): Long
    fun benchNew(dict: Long, threads: Int, passes: Int, total: Boolean): Long
    fun benchRun(bench: Long): Int
    fun benchStop(bench: Long)
    fun benchFree(bench: Long)
    fun benchPoll(bench: Long): Array<String>
}

object FolderOp {
    const val CREATE_FOLDER = 0
    const val CREATE_FILE = 1
    const val DELETE = 2
    const val RENAME = 3
    const val COMMENT = 4
    const val UPDATE_FILE = 5
    const val CALC_SIZE = 6
}

object ItemFlags {
    const val DIR = 1
    const val ALT_STREAM = 2
    const val LINK = 4
    const val ENCRYPTED = 8
    const val HIDDEN = 16
}

const val S_OK = 0
const val S_FALSE = 1
const val E_ABORT = 0x80004004.toInt()
const val E_FAIL = 0x80004005.toInt()
const val E_NOINTERFACE = 0x80004002.toInt()
const val E_OUTOFMEMORY = 0x8007000E.toInt()

/** HRESULT value for errno value: 7-Zip uses facility 0x800 for errno */
fun errnoToResult(errno: Int): Int = if (errno == 0) S_OK else if (errno < 0) E_FAIL else (errno and 0xFFFF) or 0x88000000.toInt()

val E_ACCESS_DENIED = errnoToResult(13)
val E_NOT_PERMITTED = errnoToResult(1)
