package io.github.richardyusan.a7znext.logic

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.richardyusan.a7znext.engine.E_ABORT
import io.github.richardyusan.a7znext.engine.S_OK
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** "Benchmark" window */
class BenchmarkDialog(private val app: App, val totalMode: Boolean = false) : Dialog<Unit>() {
    val info: List<String> = runCatching { app.engine.benchInfo().toList() }.getOrDefault(emptyList())
    private val cpus = runCatching { app.engine.numThreads() }.getOrDefault(1)
    val threadItems: List<Int>
    val dictItems: List<Long>
    val passItems = listOf(1, 2, 5, 10, 100, 1000, 10000, 100000, 1000000, 10000000)
    var threads by mutableIntStateOf(1)
        private set
    var dict by mutableLongStateOf(1L shl 25)
        private set
    var passes by mutableIntStateOf(10)
        private set
    var elapsed by mutableLongStateOf(0)
        private set
    var isRunning by mutableStateOf(false)
        private set
    var error by mutableStateOf("")
        private set

    /** number of passes, 5 lines with 5 values, log */
    var values by mutableStateOf(emptyList<String>())
        private set
    private var job: Job? = null
    private var handle = 0L

    init {
        val list = ArrayList<Int>()
        var v = 1
        val max = maxOf(1, app.engine.benchNumSysThreads()) * 2
        while (v <= max) { list += v; v += if (v < 2) 1 else 2 }
        threads = maxOf(1, cpus and 1.inv())
        if (threads !in list) list += threads
        threadItems = list.sorted()

        val dicts = ArrayList<Long>()
        for (i in (18 - 1) * 2..(32 - 1) * 2) {
            val d = (2L + (i and 1)) shl (i / 2)
            dicts += d
            if (d >= MAX_DICT) break
        }
        dictItems = dicts
        var log = 25
        while (log > 18 && !isMemoryOk(memory(threads, 1L shl log))) log--
        dict = 1L shl log
    }

    private fun memory(t: Int, d: Long) = app.engine.benchMemory(t, d, totalMode)
    private fun isMemoryOk(v: Long) = v + (1L shl 20) <= app.ramSize / 16 * 15
    val memoryText: String get() = "${memMb(memory(threads, dict))} MB / ${memMb(app.ramSize)} MB"
    private fun memMb(v: Long) = (v + (1 shl 20) - 1) shr 20

    fun selectThreads(v: Int) { threads = v; restart() }
    fun selectDict(v: Long) { dict = v; restart() }
    fun selectPasses(v: Int) { passes = v; restart() }

    fun restart() {
        val old = job
        stop()
        job = app.scope.launch {
            old?.join()
            error = ""
            values = emptyList()
            elapsed = 0
            if (!isMemoryOk(memory(threads, dict))) {
                error = app.errorText(io.github.richardyusan.a7znext.engine.E_OUTOFMEMORY)
                return@launch
            }
            val e = app.engine
            val h = withContext(Dispatchers.IO) { e.benchNew(dict, threads, passes, totalMode) }
            handle = h
            isRunning = true
            val start = System.nanoTime()
            val poll = launch {
                while (isActive) {
                    delay(250)
                    values = withContext(Dispatchers.IO) { e.benchPoll(h).toList() }
                    elapsed = (System.nanoTime() - start) / 1000000
                }
            }
            val res = withContext(Dispatchers.IO) { e.benchRun(h) }
            poll.cancel()
            poll.join()
            withContext(Dispatchers.IO) {
                values = e.benchPoll(h).toList()
                handle = 0
                e.benchFree(h)
            }
            elapsed = (System.nanoTime() - start) / 1000000
            isRunning = false
            if (res != S_OK && res != E_ABORT) error = app.errorText(res)
        }
    }

    fun stop() {
        if (handle != 0L) app.engine.benchStop(handle)
    }

    override fun back() {
        stop()
        close(Unit)
    }

    private companion object { val MAX_DICT = if (android.os.Process.is64Bit()) 1L shl 32 else 1L shl 30 }
}
