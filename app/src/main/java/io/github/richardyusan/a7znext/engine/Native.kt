package io.github.richardyusan.a7znext.engine

/** The engine in this process: library liba7z.so. See app/src/main/cpp/bridge/Jni.cpp */
@Suppress("KotlinJniMissingFunction") // functions are registered in JNI_OnLoad()
object Native : Engine {
    init {
        // The process with root access has no paths of libraries of the app. So it sets the path of file.
        // Tests use the library that was built for the computer.
        val path = System.getProperty("a7z.engine")
        if (path != null) @Suppress("UnsafeDynamicallyLoadedCode") System.load(path) else System.loadLibrary("a7z")
    }

    external override fun init(): Int
    external override fun version(): String
    external override fun setTempDir(path: String)
    external override fun setWorkDir(mode: Int, path: String)
    external override fun setMemoryLimit(limitGB: Int)
    external override fun getMemoryLimit(): Int
    external override fun ramSize(): Long
    external override fun numThreads(): Int
    external override fun setTimeFormat(level: Int, utc: Boolean)
    external override fun setLang(ids: IntArray, strings: Array<String>, numTranslated: Int)
    external override fun errorMessage(code: Int): String
    external override fun formats(): Array<String>
    external override fun correctName(name: String): String
    external override fun formatTime(time: Long, level: Int): String
    external override fun folderOpenFs(path: String): Long
    external override fun folderFree(folder: Long)
    external override fun folderLoad(folder: Long, flat: Boolean): Int
    external override fun folderItems(folder: Long): Array<Any?>
    external override fun folderColumns(folder: Long): Array<String>
    external override fun folderTexts(folder: Long, index: Int, props: IntArray): Array<String>?
    external override fun folderTextsMulti(folder: Long, indices: IntArray, props: IntArray): Array<String>?
    external override fun folderSort(folder: Long, prop: Int, ascending: Boolean): IntArray?
    external override fun folderInfo(folder: Long): Array<String>
    external override fun folderBind(folder: Long, index: Int): Long
    external override fun folderBindName(folder: Long, name: String): Long
    external override fun folderParent(folder: Long): Long
    external override fun folderWasChanged(folder: Long): Boolean
    external override fun folderComment(folder: Long, index: Int): String
    external override fun folderProperties(folder: Long, indices: IntArray): Array<String>
    external override fun folderArcFile(folder: Long): String?
    external override fun folderArcWasChanged(folder: Long): Boolean
    external override fun folderPassword(folder: Long): String?
    external override fun opNew(listener: EngineListener): Long
    external override fun opFree(op: Long)
    external override fun opStop(op: Long)
    external override fun opPause(op: Long, pause: Boolean)
    external override fun opPoll(op: Long): Array<Any?>?
    external override fun opLiveMessages(op: Long, start: Int): Array<String>
    external override fun opFinalMessage(op: Long): Array<String>
    external override fun opMessages(op: Long): Array<String>
    external override fun opPairs(op: Long): Array<String>
    external override fun opOpen(op: Long, parent: Long, index: Int, path: String, type: String, tempDir: String): Array<Any?>
    external override fun opCopyTo(op: Long, folder: Long, indices: IntArray, path: String, move: Boolean, test: Boolean, streamMode: Boolean, hashMethods: Array<String>): Int
    external override fun opCopyFs(op: Long, paths: Array<String>, dest: String, move: Boolean): Int
    external override fun opCopyFrom(op: Long, folder: Long, paths: Array<String>, prefix: String, move: Boolean): Int
    external override fun opFolder(op: Long, folder: Long, type: Int, indices: IntArray, name: String): Int
    external override fun opExtract(op: Long, arcPaths: Array<String>, outDir: String, type: String, password: String?, test: Boolean, elimDup: Int, pathMode: Int, overwriteMode: Int, hashMethods: Array<String>): Int
    external override fun opUpdate(op: Long, arcPath: String, type: String, paths: Array<String>, props: Array<String>, volumes: Array<String>, password: String, sfxModule: String, options: IntArray): Int
    external override fun opHash(op: Long, paths: Array<String>, methods: Array<String>): Int
    external override fun opSplit(op: Long, path: String, volBasePath: String, sizes: LongArray, numVolumes: Long): Int
    external override fun opCombine(op: Long, dirPrefix: String, names: Array<String>, outputPath: String, totalSize: Long): Int
    external override fun fileStat(path: String, followLink: Boolean): LongArray?
    external override fun fileReadLink(path: String): String?
    external override fun fileLink(path: String, target: String, hardLink: Boolean): Int
    external override fun fileChmod(path: String, mode: Int, recursive: Boolean, dirsNeedX: Boolean): Int
    external override fun fileChown(path: String, uid: Int, gid: Int, recursive: Boolean): Int
    external override fun fileOwnerName(id: Int, isGroup: Boolean): String
    external override fun fileContext(path: String): String
    external override fun fileMkdirs(path: String): Int
    external override fun fileRead(path: String, offset: Long, maxSize: Int): ByteArray
    external override fun fileWrite(path: String, data: ByteArray): Int
    external override fun fileDelete(path: String): Int
    external override fun fileMount(path: String): Array<String>
    external override fun fileRemount(path: String, writable: Boolean): Int
    external override fun fileSpace(path: String): LongArray?
    external override fun benchInfo(): Array<String>
    external override fun benchNumSysThreads(): Int
    external override fun benchMemory(threads: Int, dict: Long, total: Boolean): Long
    external override fun benchNew(dict: Long, threads: Int, passes: Int, total: Boolean): Long
    external override fun benchRun(bench: Long): Int
    external override fun benchStop(bench: Long)
    external override fun benchFree(bench: Long)
    external override fun benchPoll(bench: Long): Array<String>
}
