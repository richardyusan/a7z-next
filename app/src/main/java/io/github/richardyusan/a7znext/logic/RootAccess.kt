package io.github.richardyusan.a7znext.logic

import android.content.Context
import android.os.Process
import io.github.richardyusan.a7znext.engine.Engine
import io.github.richardyusan.a7znext.engine.RemoteEngine
import io.github.richardyusan.a7znext.engine.RootServer
import java.io.File
import java.io.IOException

/** It starts the process with root access. "su" of Magisk, KernelSU, APatch or a similar program is required. */
class RootAccess(private val context: Context, private val onLost: () -> Unit) {
    private var remote: RemoteEngine? = null
    private var process: java.lang.Process? = null

    val engine: Engine? get() = remote?.takeIf { !it.isClosed }?.engine

    /** It must be called from a background thread, because "su" can ask the user. */
    @Synchronized
    fun connect(): Engine {
        engine?.let { return it }
        val su = findSu() ?: throw IOException("su")
        val command = command()
        var error: Exception? = null
        // the second form is for "su" from AOSP
        for (args in listOf(listOf(su, "-c", command), listOf(su, "0", "sh", "-c", command))) {
            try {
                return start(args)
            } catch (e: Exception) {
                error = e
            }
        }
        throw error!!
    }

    private fun command(): String {
        val app = if (Process.is64Bit()) "app_process64" else "app_process32"
        val lib = File(context.applicationInfo.nativeLibraryDir, "liba7z.so").path
        fun q(s: String) = "'" + s.replace("'", "'\\''") + "'"
        // some versions of su have umask 0: then all apps could change new files
        return "umask 022; APP=/system/bin/$app; [ -x \$APP ] || APP=/system/bin/app_process; " +
            "CLASSPATH=${q(context.applicationInfo.sourceDir)} exec \$APP /system/bin --nice-name=a7znext_root " +
            "${RootServer::class.java.name} ${q(lib)}"
    }

    private fun start(args: List<String>): Engine {
        val p = ProcessBuilder(args).start()
        val log = StringBuilder()
        // stderr must be read, because the process stops, when the pipe is full
        val reader = Thread {
            runCatching {
                p.errorStream.bufferedReader().forEachLine { synchronized(log) { if (log.length < 4000) log.append(it).append('\n') } }
            }
        }.apply { isDaemon = true; start() }
        val r = RemoteEngine(p.inputStream, p.outputStream) {
            p.destroy()
            onLost()
        }
        try {
            r.connect()
        } catch (e: IOException) {
            r.close()
            // the text of the error is read in another thread. Process.waitFor(time) is new in Android 8
            reader.join(500)
            throw IOException(synchronized(log) { log.toString().trim() }.ifEmpty { e.message ?: e.toString() })
        }
        process = p
        remote = r
        return r.engine
    }

    fun close() {
        remote?.close()
        remote = null
        process = null
    }

    companion object {
        private val DIRS = listOf(
            "/system/bin", "/system/xbin", "/sbin", "/debug_ramdisk", "/product/bin", "/vendor/bin",
            "/su/bin", "/system/sbin", "/data/adb/ksu/bin", "/data/adb/ap/bin", "/data/local/xbin", "/data/local/bin",
        )

        fun findSu(): String? =
            ((System.getenv("PATH") ?: "").split(':') + DIRS).map { "$it/su" }.firstOrNull { File(it).exists() }
    }
}
