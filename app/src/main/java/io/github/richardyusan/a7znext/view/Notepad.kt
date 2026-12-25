package io.github.richardyusan.a7znext.view

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.richardyusan.a7znext.engine.Engine
import io.github.richardyusan.a7znext.engine.EngineException
import io.github.richardyusan.a7znext.engine.errnoToResult
import io.github.richardyusan.a7znext.lang.Ids
import io.github.richardyusan.a7znext.lang.Lang
import io.github.richardyusan.a7znext.lang.tr
import io.github.richardyusan.a7znext.logic.App
import io.github.richardyusan.a7znext.logic.MessageKind
import io.github.richardyusan.a7znext.logic.Screen
import io.github.richardyusan.a7znext.logic.sizeInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/** Decoding of text files */
object TextCodec {
    class Encoding(val name: String, val charset: Charset, val bom: ByteArray = ByteArray(0))

    val UTF8 = Encoding("UTF-8", Charsets.UTF_8)
    private val UTF8_BOM = Encoding("UTF-8 BOM", Charsets.UTF_8, byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()))
    private val UTF16_LE = Encoding("UTF-16 LE", Charsets.UTF_16LE, byteArrayOf(0xFF.toByte(), 0xFE.toByte()))
    private val UTF16_BE = Encoding("UTF-16 BE", Charsets.UTF_16BE, byteArrayOf(0xFE.toByte(), 0xFF.toByte()))

    val ALL: List<Encoding> = listOf(UTF8, UTF8_BOM, UTF16_LE, UTF16_BE) +
        listOf("windows-1252", "ISO-8859-1", "windows-1250", "windows-1251", "windows-1256", "Shift_JIS", "GB18030", "Big5", "EUC-KR")
            .filter { runCatching { Charset.isSupported(it) }.getOrDefault(false) }.map { Encoding(it, Charset.forName(it)) }

    fun detect(data: ByteArray): Encoding {
        for (e in listOf(UTF8_BOM, UTF16_LE, UTF16_BE)) if (hasBom(data, e)) return e
        // a text in UTF-16 without mark: each second byte is zero
        val n = minOf(data.size, 4096) and 1.inv()
        if (n >= 4) {
            val even = (0 until n step 2).count { data[it].toInt() == 0 }
            val odd = (1 until n step 2).count { data[it].toInt() == 0 }
            if (odd > n / 4 && even <= n / 32) return Encoding("UTF-16 LE", Charsets.UTF_16LE)
            if (even > n / 4 && odd <= n / 32) return Encoding("UTF-16 BE", Charsets.UTF_16BE)
        }
        if (decode(data, UTF8, true) != null) return UTF8
        return ALL.first { it.name == "windows-1252" || it.name == "ISO-8859-1" }
    }

    private fun hasBom(d: ByteArray, e: Encoding) = e.bom.isNotEmpty() && d.size >= e.bom.size && e.bom.indices.all { d[it] == e.bom[it] }

    fun decode(data: ByteArray, e: Encoding, strict: Boolean = false): String? {
        val skip = if (hasBom(data, e)) e.bom.size else 0
        val action = if (strict) CodingErrorAction.REPORT else CodingErrorAction.REPLACE
        return try {
            e.charset.newDecoder().onMalformedInput(action).onUnmappableCharacter(action).decode(ByteBuffer.wrap(data, skip, data.size - skip)).toString()
        } catch (_: CharacterCodingException) {
            null
        }
    }

    /** null, if the encoding has no some characters */
    fun encode(text: String, e: Encoding): ByteArray? = try {
        val b = e.charset.newEncoder().onUnmappableCharacter(CodingErrorAction.REPORT).onMalformedInput(CodingErrorAction.REPLACE).encode(java.nio.CharBuffer.wrap(text))
        val a = ByteArray(e.bom.size + b.remaining())
        e.bom.copyInto(a)
        b.get(a, e.bom.size, b.remaining())
        a
    } catch (_: CharacterCodingException) {
        null
    }

    /** Text files have no zero bytes, except of UTF-16 */
    fun isBinary(data: ByteArray): Boolean {
        val e = detect(data)
        if (e.name.startsWith("UTF-16")) return false
        val n = minOf(data.size, 1 shl 16)
        var bad = 0
        for (i in 0 until n) {
            val c = data[i].toInt()
            if (c == 0) return true
            if (c in 1..8 || c in 14..26 || c in 28..31) bad++
        }
        return n > 0 && bad > n / 20
    }

    fun hexDump(data: ByteArray): String {
        val s = StringBuilder(data.size / 16 * 76 + 80)
        val hex = "0123456789ABCDEF"
        for (p in data.indices step 16) {
            for (k in 28 downTo 0 step 4) s.append(hex[p ushr k and 15])
            s.append(": ")
            for (i in p until p + 16) {
                if (i < data.size) s.append(hex[data[i].toInt() shr 4 and 15]).append(hex[data[i].toInt() and 15]) else s.append("  ")
                s.append(if (i - p == 7) "  " else " ")
            }
            s.append(' ')
            for (i in p until minOf(p + 16, data.size)) s.append(data[i].toInt().let { if (it in 32..126) it.toChar() else '.' })
            s.append('\n')
        }
        return s.toString()
    }
}

enum class LineEnd(val title: String, val text: String) { LF("LF", "\n"), CRLF("CRLF", "\r\n"), CR("CR", "\r") }

/** Built-in notepad. It works with files of file system. Files of archives are extracted before that. */
class Notepad(val app: App, private val engine: Engine, val path: String, val name: String, readOnly: Boolean) : Screen<Unit>() {
    var isReadOnly by mutableStateOf(readOnly)
    var isBinary by mutableStateOf(false)
        private set

    /** The file is too big, so only the first part is shown */
    var isPart by mutableStateOf(false)
        private set
    val canEdit get() = !isBinary && !isPart
    var isModified by mutableStateOf(false)
    var encoding by mutableStateOf(TextCodec.UTF8)
        private set
    var lineEnd by mutableStateOf(LineEnd.LF)
    var syntax by mutableStateOf(Syntax.PLAIN)

    /** New text for the editor: it's changed, when the file was read */
    var text by mutableStateOf("")
        private set
    var textVersion by mutableIntStateOf(0)
        private set
    var wasSaved = false
        private set

    var line by mutableIntStateOf(0)
    var column by mutableIntStateOf(0)
    var selectedLength by mutableIntStateOf(0)
    var lineCount by mutableIntStateOf(1)
    var canUndo by mutableStateOf(false)
    var canRedo by mutableStateOf(false)

    // find and replace
    var showFind by mutableStateOf(false)
    var showReplace by mutableStateOf(false)
    var findText by mutableStateOf("")
    var replaceText by mutableStateOf("")
    var matchCase by mutableStateOf(false)
    var wholeWord by mutableStateOf(false)
    var regex by mutableStateOf(false)
    var matches by mutableStateOf("")
    var preview by mutableStateOf<String?>(null)

    /** The function returns the text of the editor */
    var getText: () -> String = { text }

    private var data = ByteArray(0)
    private var time = 0L
    private var size = 0L

    suspend fun load(): Boolean = read(null)

    private suspend fun read(enc: TextCodec.Encoding?): Boolean {
        try {
            val t = withContext(Dispatchers.IO) {
                readStat()
                val limit = if (size > MAX_SIZE) PART_SIZE else MAX_SIZE
                if (data.isEmpty() || enc == null) data = engine.fileRead(path, 0, limit)
                val binary = enc == null && TextCodec.isBinary(data)
                val e = enc ?: TextCodec.detect(data)
                val s = if (binary) TextCodec.hexDump(if (data.size > HEX_SIZE) data.copyOf(HEX_SIZE) else data) else TextCodec.decode(data, e)!!
                Triple(binary, e, s)
            }
            isBinary = t.first
            isPart = size > (if (isBinary) HEX_SIZE else MAX_SIZE)
            if (!canEdit) isReadOnly = true
            encoding = t.second
            showText(t.third)
            return true
        } catch (e: EngineException) {
            app.error(path + "\n" + (e.message?.ifEmpty { null } ?: app.errorText(e.code)))
            return false
        }
    }

    private fun showText(s: String) {
        val lf = s.count { it == '\n' }
        val crlf = if ('\r' in s) Regex("\r\n").findAll(s).count() else 0
        lineEnd = if (crlf > 0 && crlf * 2 >= lf) LineEnd.CRLF else if (lf == 0 && '\r' in s) LineEnd.CR else LineEnd.LF
        text = if ('\r' in s) s.replace("\r\n", "\n").replace('\r', '\n') else s
        if (textVersion == 0) syntax = if (isBinary) Syntax.PLAIN else Syntax.find(name, text.substringBefore('\n').take(200))
        isModified = false
        textVersion++
    }

    private fun readStat() {
        val st = engine.fileStat(path, true)
        size = st?.get(5) ?: 0
        time = st?.get(6) ?: 0
    }

    /** It reads the file again with another encoding */
    suspend fun reopen(e: TextCodec.Encoding) {
        if (isModified && !app.confirm(name, tr("The changes will be lost. Do you want to continue?"), MessageKind.WARNING)) return
        read(e)
    }

    /** Encoding for "Save" */
    fun changeEncoding(e: TextCodec.Encoding) {
        encoding = e
        isModified = true
    }

    fun changeLineEnd(e: LineEnd) {
        if (e == lineEnd) return
        lineEnd = e
        isModified = true
    }

    suspend fun save(): Boolean {
        if (!canEdit) return false
        var s = getText()
        if (lineEnd != LineEnd.LF) s = s.replace("\n", lineEnd.text)
        val bytes = withContext(Dispatchers.Default) { TextCodec.encode(s, encoding) }
        if (bytes == null) {
            if (!app.confirm(name, tr("The encoding {0} cannot store some characters of this text. Do you want to use UTF-8?", encoding.name))) return false
            encoding = TextCodec.UTF8
            return save()
        }
        val st = withContext(Dispatchers.IO) { runCatching { engine.fileStat(path, true) }.getOrNull() }
        if (st != null && (st[5] != size || st[6] != time) &&
            !app.confirm(name, tr("Another program has changed the file. Do you want to overwrite it?"), MessageKind.WARNING)
        ) return false
        val errno = withContext(Dispatchers.IO) {
            engine.fileWrite(path, bytes).also { if (it == 0) readStat() }
        }
        if (errno != 0) {
            app.error(Lang.format(Ids.IDS_CANNOT_UPDATE_FILE, path) + "\n" + app.errorText(errnoToResult(errno)))
            return false
        }
        data = bytes
        wasSaved = true
        isModified = false
        app.toast = tr("Saved") + " : " + sizeInfo(bytes.size.toLong())
        return true
    }

    override fun back() {
        if (preview != null) { preview = null; return }
        if (showFind) { showFind = false; return }
        if (!isModified) { close(Unit); return }
        app.launch {
            when (app.show(
                io.github.richardyusan.a7znext.logic.MessageDialog(
                    name, tr("Do you want to save the changes?"), MessageKind.QUESTION, listOf(Lang[Ids.YES], Lang[Ids.NO], Lang[Ids.CANCEL]),
                ),
            )) {
                0 -> if (save()) close(Unit)
                1 -> close(Unit)
            }
        }
    }

    companion object {
        const val MAX_SIZE = 8 shl 20
        private const val PART_SIZE = 2 shl 20
        private const val HEX_SIZE = 256 shl 10
    }
}
