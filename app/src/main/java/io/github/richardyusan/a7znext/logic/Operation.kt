package io.github.richardyusan.a7znext.logic

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.richardyusan.a7znext.engine.E_ABORT
import io.github.richardyusan.a7znext.engine.Engine
import io.github.richardyusan.a7znext.engine.EngineException
import io.github.richardyusan.a7znext.engine.EngineListener
import io.github.richardyusan.a7znext.engine.S_OK
import io.github.richardyusan.a7znext.lang.APP_NAME
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

data class ProgressInfo(
    val total: Long = -1,
    val completed: Long = -1,
    val totalFiles: Long = -1,
    val files: Long = 0,
    val inSize: Long = -1,
    val outSize: Long = -1,
    val filesProgress: Boolean = false,
    val status: String = "",
    val titleName: String = "",
    val filePath: String = "",
    val elapsed: Long = 0,
    val remaining: Long = -1,
    val speed: Long = -1,
) {
    /** 0..1, or -1 if it's unknown */
    val fraction: Float
        get() {
            val t = if (filesProgress) totalFiles else total
            val c = if (filesProgress) files else completed
            return if (t <= 0 || c < 0) -1f else (c.toDouble() / t).toFloat().coerceIn(0f, 1f)
        }
    val percent: Int get() = if (fraction < 0) -1 else (fraction * 100).toInt()
}

/** Operation of the engine with progress window */
class Operation(private val app: App, val engine: Engine, val title: String) : EngineListener {
    val handle = engine.opNew(this)
    var info by mutableStateOf(ProgressInfo())
    val messages = mutableStateListOf<String>()
    var isPaused by mutableStateOf(false)
    var isInBackground by mutableStateOf(false)
    var isFinished by mutableStateOf(false)
    var isStopping by mutableStateOf(false)

    private var elapsed = 0L
    private var lastTick = SystemClock.elapsedRealtime()

    // speed and remaining time are calculated as in 7-Zip: from start of the operation
    fun poll() {
        val now = SystemClock.elapsedRealtime()
        if (!isPaused) elapsed += now - lastTick
        lastTick = now
        val a = engine.opPoll(handle) ?: run {
            info = info.copy(elapsed = elapsed)
            return
        }
        val v = a[0] as LongArray
        @Suppress("UNCHECKED_CAST") val s = a[1] as Array<String>
        val filesProgress = v[6].toInt() and 1 != 0
        val total = if (filesProgress) v[2] else v[0]
        val completed = if (filesProgress) v[3] else v[1]
        val sizeDone = if (v[4] > 0) v[4] else if (filesProgress) -1 else v[1]
        info = ProgressInfo(
            total = v[0], completed = v[1], totalFiles = v[2], files = v[3], inSize = v[4], outSize = v[5],
            filesProgress = filesProgress, titleName = s[0], status = s[1], filePath = s[2],
            elapsed = elapsed,
            remaining = if (elapsed > 1000 && total > 0 && completed in 1..total)
                (elapsed.toDouble() * (total - completed) / completed).toLong() else -1,
            speed = if (elapsed > 300 && sizeDone > 0) (sizeDone.toDouble() * 1000 / elapsed).toLong() else -1,
        )
        if (v[7] > messages.size) messages.addAll(engine.opLiveMessages(handle, messages.size))
    }

    fun pause(value: Boolean) {
        isPaused = value
        engine.opPause(handle, value)
    }

    fun stop() {
        isStopping = true
        engine.opStop(handle)
        if (isPaused) pause(false)
    }

    // ---------- questions from the thread of the operation ----------

    private fun <T> ask(block: suspend () -> T): T = runBlocking {
        withContext(Dispatchers.Main) {
            app.notifyQuestion(this@Operation)
            block()
        }
    }

    override fun askPassword(): String? = ask { app.askPassword() }

    override fun askOverwrite(
        oldPath: String, oldSize: Long, oldTime: Long,
        newPath: String, newSize: Long, newTime: Long, newIsFsFile: Boolean,
    ): Int = ask {
        fun time(t: Long) = if (t == Long.MIN_VALUE) "" else app.formatTime(t, 1)
        app.show(OverwriteDialog(oldPath, oldSize, time(oldTime), newPath, newSize, time(newTime))) ?: 5
    }

    override fun askMemory(
        requiredGB: Int, limitGB: Int, arcPath: String, filePath: String, testMode: Boolean, showRemember: Boolean,
    ): Int = ask {
        val res = app.show(MemoryDialog(requiredGB, limitGB, app.ramGB, arcPath, filePath, testMode, showRemember)) ?: -1
        if (res >= 0 && res and (1 shl 16) != 0) app.settings.memoryLimitGB = res and 0xFFFF
        res
    }
}

class OperationResult(
    val code: Int,
    val messages: List<String>,
    val errorTitle: String,
    val errorText: String,
    val okTitle: String,
    val okText: String,
    val pairs: List<Pair<String, String>>,
) {
    val isOk get() = code == S_OK && messages.isEmpty() && errorText.isEmpty()
    val isAborted get() = code == E_ABORT
}

/** Progress dialog of 7-Zip. After the operation it shows list of errors. */
class ProgressDialog(val operation: Operation) : Dialog<Unit>() {
    var askCancel by mutableStateOf(false)

    override fun back() {
        if (operation.isFinished) close(Unit) else askCancel = true
    }
}

/**
 * It runs the operation in a background thread and shows the progress dialog.
 * @param showErrors errors are shown in message box after the operation
 */
suspend fun App.run(
    engine: Engine,
    title: String,
    showErrors: Boolean = true,
    errorCaption: String? = null,
    showProgress: Boolean = true,
    block: (Operation) -> Int,
): OperationResult = withContext(Dispatchers.Main) {
    val op = Operation(this@run, engine, title)
    val dialog = ProgressDialog(op)
    // the engine can ask for a password, before the progress window is shown
    val level = dialogs.size
    operationStarted(op)
    var showJob: Job? = null
    try {
        showJob = if (!showProgress) null else scope.launch {
            delay(DIALOG_DELAY)
            if (!op.isFinished) show(dialog, level)
        }
        val pollJob = scope.launch {
            while (isActive) {
                runCatching { withContext(Dispatchers.IO) { op.poll() } }
                operationProgress(op)
                delay(POLL_INTERVAL)
            }
        }
        var thrown: String? = null
        val code = withContext(Dispatchers.IO) {
            try {
                block(op)
            } catch (e: EngineException) {
                thrown = e.message
                e.code
            }
        }
        op.isFinished = true
        pollJob.cancel()
        val res = withContext(Dispatchers.IO) {
            val fin = runCatching { engine.opFinalMessage(op.handle) }.getOrDefault(arrayOf("", "", "", ""))
            val messages = runCatching { engine.opMessages(op.handle).toList() }.getOrDefault(emptyList())
            val pairs = runCatching { engine.opPairs(op.handle).toList().chunked(2) { it[0] to it[1] } }.getOrDefault(emptyList())
            val error = when {
                fin[1].isNotEmpty() -> fin[1]
                code != S_OK && code != E_ABORT && messages.isEmpty() -> thrown ?: errorText(code)
                else -> ""
            }
            OperationResult(code, messages, fin[0], error, fin[2], fin[3], pairs)
        }
        operationFinished(op, res)
        if (showErrors && res.messages.isNotEmpty()) {
            // the list of errors is shown in same window
            op.messages.clear()
            op.messages.addAll(res.messages)
            runCatching { withContext(Dispatchers.IO) { op.poll() } }
            showJob?.cancel()
            dialog.close(Unit)
            show(ProgressDialog(op))
        } else {
            showJob?.cancel()
            dialog.close(Unit)
        }
        if (showErrors && res.errorText.isNotEmpty())
            message(errorCaption ?: res.errorTitle.ifEmpty { APP_NAME }, res.errorText, MessageKind.ERROR)
        res
    } finally {
        op.isFinished = true
        showJob?.cancel()
        dialog.close(Unit)
        withContext(Dispatchers.IO) { runCatching { engine.opFree(op.handle) } }
    }
}

private const val DIALOG_DELAY = 250L
private const val POLL_INTERVAL = 200L
