package io.github.richardyusan.a7znext.logic

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.richardyusan.a7znext.lang.APP_NAME
import io.github.richardyusan.a7znext.lang.Ids
import io.github.richardyusan.a7znext.lang.Lang
import org.json.JSONObject

/** List of values with the selected item. It's for combo boxes of the dialog. */
class Combo<T>(val items: List<Item<T>> = emptyList(), val index: Int = -1) {
    class Item<T>(val text: String, val value: T)

    val value: T? get() = items.getOrNull(index)?.value
    val text: String get() = items.getOrNull(index)?.text ?: ""
    fun select(i: Int) = Combo(items, i)
}

/** Volume sizes: "10M", "100M 20M -" */
object VolumeSizes {
    val PRESETS = listOf(
        "10M", "100M", "1000M", "650M - CD", "700M - CD",
        "4092M - FAT", "4480M - DVD", "8128M - DVD DL", "23040M - BD",
    )

    /** SplitUtils.cpp. It returns null, if the text is incorrect. */
    fun parse(s: String): List<Long>? {
        val res = ArrayList<Long>()
        var prevIsNumber = false
        var i = 0
        while (i < s.length) {
            val c = s[i++]
            if (c == ' ') continue
            if (c == '-') return res
            if (prevIsNumber) {
                prevIsNumber = false
                val bits = when (c.lowercaseChar()) {
                    'b' -> continue
                    'k' -> 10
                    'm' -> 20
                    'g' -> 30
                    't' -> 40
                    else -> return null
                }
                val v = res.last()
                if (v >= 1L shl (63 - bits)) return null
                res[res.size - 1] = v shl bits
            } else {
                val start = i - 1
                while (i < s.length && s[i] in '0'..'9') i++
                val v = s.substring(start, i).toLongOrNull() ?: return null
                if (v == 0L) return null
                res += v
                prevIsNumber = true
            }
        }
        return res
    }

    fun count(size: Long, volumes: List<Long>): Long {
        if (size == 0L || volumes.isEmpty()) return 1
        var rem = size
        for ((i, v) in volumes.withIndex()) {
            if (v >= rem) return i + 1L
            rem -= v
        }
        return volumes.size + (rem - 1) / volumes.last() + 1
    }
}

/** Options that are saved for each archive format */
class FormatOptions {
    var level = -1
    var dict = -1L
    var order = -1L
    var blockLog = -1
    var threads = -1
    var method = ""
    var options = ""
    var encryptionMethod = ""
    var memUse = ""
    var timePrec = -1
    var mTime: Boolean? = null
    var cTime: Boolean? = null
    var aTime: Boolean? = null
    var setArcMTime: Boolean? = null

    /** Level was changed, so other options get default values */
    fun resetForLevelChange() {
        blockLog = -1
        threads = -1
        dict = -1
        order = -1
        method = ""
    }

    fun toJson() = JSONObject().apply {
        put("level", level); put("dict", dict); put("order", order); put("block", blockLog); put("threads", threads)
        put("method", method); put("options", options); put("em", encryptionMethod); put("mem", memUse); put("tp", timePrec)
        put("tm", mTime); put("tc", cTime); put("ta", aTime); put("stl", setArcMTime)
    }

    companion object {
        fun from(o: JSONObject) = FormatOptions().apply {
            fun bool(k: String) = if (o.has(k)) o.optBoolean(k) else null
            level = o.optInt("level", -1); dict = o.optLong("dict", -1); order = o.optLong("order", -1)
            blockLog = o.optInt("block", -1); threads = o.optInt("threads", -1); method = o.optString("method")
            options = o.optString("options"); encryptionMethod = o.optString("em"); memUse = o.optString("mem")
            timePrec = o.optInt("tp", -1); mTime = bool("tm"); cTime = bool("tc"); aTime = bool("ta"); setArcMTime = bool("stl")
        }
    }
}

/**
 * "Add to Archive" dialog. The rules are from CompressDialog.cpp of 7-Zip:
 * lists of values, default values for each level and memory usage.
 */
class CompressDialog(
    private val app: App,
    val paths: List<String>,
    dirPrefix: String,
    /** name of archive without extension */
    baseName: String,
    val originalName: String,
    private val pointerSize: Int = if (android.os.Process.is64Bit()) 8 else 4,
    private val ramTotal: Long = app.ramSize,
    private val numCpus: Int = Runtime.getRuntime().availableProcessors(),
) : Dialog<CompressParams>() {
    enum class Method(val title: String) {
        COPY("Copy"), LZMA("LZMA"), LZMA2("LZMA2"), PPMD("PPMd"), BZIP2("BZip2"), DEFLATE("Deflate"), DEFLATE64("Deflate64"),
        PPMD_ZIP("PPMd"), SHA256("SHA256"), SHA1("SHA1"), GNU("GNU"), POSIX("POSIX")
    }

    private class FormatInfo(val name: String, val levels: List<Int>, val methods: List<Method>, val flags: Int) {
        val filter get() = flags and FILTER != 0
        val solid get() = flags and SOLID != 0
        val multiThread get() = flags and MULTI_THREAD != 0
        val encrypt get() = flags and ENCRYPT != 0
        val encryptNames get() = flags and ENCRYPT_NAMES != 0
        val memUse get() = flags and MEM_USE != 0
        val sfx get() = flags and SFX != 0
    }

    val formats = app.formats.filter { it.canUpdate }
        .filter { !(it.name.equals("swfc", true)) && (it.isHash || !it.keepName || paths.size == 1 && !isFolder(paths[0])) }
        .sortedBy { it.name.lowercase() }
    private val options = HashMap<String, FormatOptions>()

    var dirPrefix by mutableStateOf(dirPrefix)
    var name by mutableStateOf(baseName)
    var format by mutableStateOf(formats.firstOrNull { it.name.equals(app.settings.archiveType, true) } ?: formats.first { it.is7z })
        private set
    var level by mutableStateOf(Combo<Int>())
        private set
    var method by mutableStateOf(Combo<Method?>())
        private set
    var dict by mutableStateOf(Combo<Long>())
        private set
    var order by mutableStateOf(Combo<Long>())
        private set
    var solid by mutableStateOf(Combo<Int>())
        private set
    var threads by mutableStateOf(Combo<Int>())
        private set
    var memUse by mutableStateOf(Combo<String>())
        private set
    var encryption by mutableStateOf(Combo<String>())
        private set
    var updateMode by mutableIntStateOf(0)
    var pathMode by mutableIntStateOf(0)
    var parameters by mutableStateOf("")
    var volume by mutableStateOf("")
    var sfx by mutableStateOf(false)
        private set
    var shared by mutableStateOf(false)
    var deleteAfter by mutableStateOf(false)
    var password by mutableStateOf("")
    var password2 by mutableStateOf("")
    var showPassword by mutableStateOf(app.settings.showPassword)
    var encryptNames by mutableStateOf(app.settings.encryptHeaders)
    var memoryText by mutableStateOf("")
        private set
    var memoryDecompressText by mutableStateOf("")
        private set
    var optionsText by mutableStateOf("")
        private set

    var symLinks by mutableStateOf(app.settings.symLinks)
    var hardLinks by mutableStateOf(app.settings.hardLinks)
    var preserveATime by mutableStateOf(app.settings.preserveATime)

    private var autoMethod: Method? = null
    private var autoDict = -1L
    private var autoOrder = 1L
    private var autoSolid = 1L shl 20
    private var autoThreads = 1

    private val ramReduced = maxOf(if (pointerSize == 4) minOf(ramTotal, 7L shl 28) else ramTotal, 1L shl 26)
    private val ramAuto = ramReduced / 100 * 80

    private val info get() = FORMATS.firstOrNull { it.name.equals(format.name, true) } ?: UNKNOWN
    val hardwareThreadsText get() = "/ $numCpus"
    val canEncrypt get() = info.encrypt
    val canEncryptNames get() = info.encryptNames
    val hasMemory get() = info.memUse
    val canSfx get() = info.sfx && (methodId.let { it == null || it in SFX_METHODS })

    init {
        val o = runCatching { JSONObject(app.settings.compressFormats) }.getOrDefault(JSONObject())
        for (k in o.keys()) o.optJSONObject(k)?.let { options[k] = FormatOptions.from(it) }
        formatChanged()
        setArchiveName(baseName, keepName = true)
    }

    private fun isFolder(path: String) = java.io.File(path).isDirectory

    val formatOptions: FormatOptions get() = options.getOrPut(format.name.lowercase()) { FormatOptions() }
    private val saved: FormatOptions? get() = options[format.name.lowercase()]

    // ---------- values ----------

    private val methodId: Method? get() = method.value ?: autoMethod
    val methodSpec: String get() = method.value?.title ?: ""
    private val levelValue get() = level.value ?: 5
    private val dictValue: Long get() = dict.value?.let { if (it == AUTO) autoDict else it } ?: -1
    private val dictSpec: Long get() = if (dict.items.size <= 1) -1 else dict.value ?: -1
    private val orderSpec: Long get() = if (order.items.size <= 1) -1 else order.value ?: -1
    private val solidSpec: Int get() = if (solid.items.size <= 1) -1 else solid.value ?: -1
    private val threadsSpec: Int get() = if (threads.items.size <= 1) -1 else threads.value ?: -1
    private val threadsValue: Int get() = if (threads.items.size <= 1) 1 else (threads.value ?: -1).let { if (it < 0) autoThreads else it }
    private val encryptionSpec: String get() = if (encryption.index <= 0) "" else encryption.text.replace("-", "")

    /** Options of a format are used only for the same method */
    private fun isMethodEqualTo(s: String) = if (s.isEmpty()) methodSpec.isEmpty() else s.equals(methodId?.title, true)

    // ---------- events ----------

    fun selectFormat(i: Int) {
        val prev = format
        val wasSfx = sfx && canSfx
        save()
        format = formats[i]
        formatChanged()
        changeExtension(prev, wasSfx)
    }

    fun selectLevel(i: Int) {
        level = level.select(i)
        formatOptions.resetForLevelChange()
        formatOptions.level = levelValue
        setMethods(null)
        setSolid()
        setThreads()
        checkSfxName()
        updateMemory()
    }

    fun selectMethod(i: Int) {
        method = method.select(i)
        methodChanged()
        setSolid()
        setThreads()
        checkSfxName()
        updateMemory()
        if (format.isHash) changeExtension(format, false)
    }

    fun selectDict(i: Int) {
        dict = dict.select(i)
        save()
        val block = solidSpec
        if (block != NON_SOLID && block != FULL_SOLID) formatOptions.blockLog = -1
        setSolid()
        setThreads()
        updateMemory()
    }

    fun selectOrder(i: Int) { order = order.select(i) }
    fun selectSolid(i: Int) { solid = solid.select(i); updateMemory() }
    fun selectThreads(i: Int) { threads = threads.select(i); updateMemory() }
    fun selectMemUse(i: Int) { memUse = memUse.select(i); save(); setThreads(); updateMemory() }
    fun selectEncryption(i: Int) { encryption = encryption.select(i) }

    fun changeSfx(value: Boolean) {
        sfx = value && canSfx
        setMethods(methodId)
        val dot = extPos(name)
        if (sfx) name = (if (dot >= 0) name.substring(0, dot) else name) + SFX_EXT
        else {
            if (dot >= 0 && name.substring(dot).equals(SFX_EXT, true)) name = name.substring(0, dot)
            setArchiveName(name)
        }
        updateMemory()
    }

    /** New path was selected or entered: the format is changed, if extension is for another format */
    fun pathChanged(path: String) {
        val slash = path.lastIndexOf('/')
        if (slash >= 0) dirPrefix = path.substring(0, slash + 1)
        name = path.substring(slash + 1)
        nameChanged()
    }

    fun nameChanged() {
        val dot = extPos(name)
        if (dot < 0) return
        val ext = name.substring(dot + 1)
        if (format.exts.any { it.equals(ext, true) }) return
        val f = formats.firstOrNull { x -> x.exts.any { it.equals(ext, true) } } ?: return
        save()
        format = f
        formatChanged()
    }

    private fun checkSfxName() {
        if (sfx && !canSfx) {
            sfx = false
            changeExtension(format, true)
        }
    }

    // ---------- name of archive ----------

    private fun extPos(s: String): Int {
        val dot = s.lastIndexOf('.')
        return if (dot > s.lastIndexOf('/') + 1) dot else -1
    }

    private fun changeExtension(prev: ArcFormat, wasSfx: Boolean) {
        var s = name
        if (prev.keepName) {
            val ext = if (wasSfx) SFX_EXT else "." + prev.mainExt
            if (s.endsWith(ext, true)) s = s.dropLast(ext.length)
        }
        setArchiveName(s)
    }

    private fun setArchiveName(s: String, keepName: Boolean = false) {
        var n = s
        if (format.keepName && !format.isHash) n = originalName
        else if (!keepName) {
            val dot = extPos(n)
            // names of folders can contain points: only extension of archive is removed
            if (dot >= 0 && isKnownExt(n.substring(dot + 1))) n = n.substring(0, dot)
        }
        n += if (sfx && canSfx) SFX_EXT else {
            var ext = format.mainExt
            if (format.isHash) methodId?.let { ext = it.title.lowercase() }
            ".$ext"
        }
        name = n
    }

    private fun isKnownExt(ext: String) =
        ext.equals(SFX_EXT.substring(1), true) || formats.any { f -> f.exts.any { it.equals(ext, true) } }

    // ---------- lists ----------

    private fun formatChanged() {
        setLevels()
        setSolid()
        parameters = saved?.options ?: ""
        setMemUse()
        setThreads()
        if (!canSfx) sfx = false
        setEncryption()
        updateMemory()
        updateOptionsText()
    }

    private fun setLevels() {
        val saved = saved?.level ?: -1
        val value = if (saved in 0..9) saved else 5
        val list = info.levels.map { i ->
            val id = LEVEL_NAMES[i]
            Combo.Item(if (id != null) "$i - ${Lang[id]}" else "$i", i)
        }
        level = Combo(list, list.indexOfLast { it.value <= value }.let { if (it < 0 && list.isNotEmpty()) 0 else it })
        setMethods(null)
    }

    private fun setMethods(keep: Method?) {
        autoMethod = null
        if (levelValue == 0 && !format.isHash && !format.isTar) {
            method = Combo()
            methodChanged()
            return
        }
        val default = saved?.method ?: ""
        val list = ArrayList<Combo.Item<Method?>>()
        var sel = -1
        var same = false
        for ((m, id) in info.methods.withIndex()) {
            if (sfx && id !in SFX_METHODS) continue
            if (m == 0) autoMethod = id
            list += Combo.Item(if (m == 0) AUTO_PREFIX + id.title else id.title, if (m == 0) null else id)
            if (keep == id) {
                sel = list.size - 1
                same = true
            } else if (!same && (m == 0 || default.equals(id.title, true))) sel = list.size - 1
        }
        method = Combo(list, sel)
        methodChanged()
    }

    private fun methodChanged() {
        setDict()
        setOrder()
    }

    private fun setDict() {
        autoDict = -1
        val saved = saved
        var default = if (saved != null && isMethodEqualTo(saved.method)) saved.dict else -1
        val lev = levelValue
        val list = ArrayList<Combo.Item<Long>>()
        var sel = 0
        fun add(real: Long, show: Long = real, prefix: String = "") = list.add(Combo.Item(prefix + dictText(show), real))
        fun check(d: Long) { if (default != -1L && (d <= default || sel <= 0)) sel = list.size - 1 }
        when (methodId) {
            Method.LZMA, Method.LZMA2 -> {
                autoDict = if (lev <= 4) 1L shl (lev * 2 + 16) else if (lev <= pointerSize / 2 + 4) 1L shl (lev + 20) else 1L shl (pointerSize / 2 + 24)
                if (default >= 15L shl 28) default = LZMA_MAX_DICT
                val max = 1L shl (20 + pointerSize / 4 * 6)
                add(AUTO, autoDict, AUTO_PREFIX)
                for (i in 30..62) {
                    if (i < 38 && i != 30 && i != 34 || i == 39) continue
                    val up = (2L + (i and 1)) shl (i / 2)
                    val d = minOf(up, LZMA_MAX_DICT)
                    add(d)
                    check(d)
                    if (up >= max) break
                }
            }
            Method.PPMD -> {
                autoDict = 1L shl (lev + 19)
                val default4g = (1L shl 32) - (1L shl 10)
                if (default >= 15L shl 28) default = default4g
                add(AUTO, autoDict, AUTO_PREFIX)
                for (i in 38..62) {
                    if (i == 39) continue
                    val up = (2L + (i and 1)) shl (i / 2)
                    val d = minOf(up, default4g)
                    add(d, up)
                    check(d)
                    if (up >= 1L shl (29 + pointerSize / 8)) break
                }
            }
            Method.PPMD_ZIP -> {
                autoDict = 1L shl (lev + 19)
                add(AUTO, autoDict, AUTO_PREFIX)
                for (i in 20..28) { add(1L shl i); check(1L shl i) }
            }
            Method.DEFLATE, Method.DEFLATE64 -> {
                autoDict = if (methodId == Method.DEFLATE) 1L shl 15 else 1L shl 16
                add(AUTO, autoDict, AUTO_PREFIX)
            }
            Method.BZIP2 -> {
                autoDict = if (lev >= 5) 900L shl 10 else if (lev >= 3) 500L shl 10 else 100L shl 10
                add(AUTO, autoDict, AUTO_PREFIX)
                for (i in 1..9) {
                    add((i * 100L) shl 10)
                    if (default != -1L && (i <= default / 100000 || sel <= 0)) sel = list.size - 1
                }
            }
            Method.COPY -> { autoDict = 0; add(0) }
            else -> {}
        }
        dict = Combo(list, if (list.isEmpty()) -1 else sel)
    }

    private fun setOrder() {
        autoOrder = 1
        val saved = saved
        val default = if (saved != null && isMethodEqualTo(saved.method)) saved.order else -1
        val lev = levelValue
        val list = ArrayList<Combo.Item<Long>>()
        var sel = 0
        fun auto(v: Int) { autoOrder = v.toLong(); list += Combo.Item("$AUTO_PREFIX$v", AUTO) }
        fun add(v: Long) {
            list += Combo.Item("$v", v)
            if (default != -1L && (v <= default || sel <= 0)) sel = list.size - 1
        }
        when (val m = methodId) {
            Method.LZMA, Method.LZMA2 -> {
                auto(if (lev < 7) 32 else 64)
                for (i in 4..15) add(((2L + (i and 1)) shl (i / 2)).let { if (it > 256) 273 else it })
            }
            Method.DEFLATE, Method.DEFLATE64 -> {
                auto(if (lev >= 9) 128 else if (lev >= 7) 64 else 32)
                for (i in 4..15) add(((2L + (i and 1)) shl (i / 2)).let { if (it > 256) (if (m == Method.DEFLATE64) 257 else 258) else it })
            }
            Method.PPMD -> {
                auto(if (lev >= 9) 32 else if (lev >= 7) 16 else if (lev >= 5) 6 else 4)
                var i = 0
                while (true) {
                    val v = if (i < 2) i + 2L else (4L + ((i - 2) and 3)) shl ((i - 2) / 4)
                    add(v)
                    if (v >= 32) break
                    i++
                }
            }
            Method.PPMD_ZIP -> {
                auto(lev + 3)
                for (i in 2..16) add(i.toLong())
            }
            else -> {}
        }
        order = Combo(list, if (list.isEmpty()) -1 else sel)
    }

    private val isPpmd get() = methodId == Method.PPMD || methodId == Method.PPMD_ZIP

    private fun setSolid() {
        autoSolid = 1L shl 20
        val lev = levelValue
        if (!info.solid || lev == 0) { solid = Combo(); return }
        var d = dictValue
        if (d == -1L) d = 1L shl 25
        val saved = saved
        val default = if (saved != null && isMethodEqualTo(saved.method)) saved.blockLog else -1
        val chunk = lzma2ChunkSize(d)
        var block = chunk
        if (format.is7z) {
            var max = 1L shl 32
            if (methodId == Method.LZMA2) {
                block = chunk shl 6
                max = 1L shl 34
            } else {
                if (methodId == Method.BZIP2) d = maxOf(d / 100000, 1) * 100000
                block = d shl 7
            }
            block = block.coerceIn(1L shl 24, max)
        }
        autoSolid = block
        val list = ArrayList<Combo.Item<Int>>()
        list += Combo.Item(AUTO_PREFIX + sizeText(block), -1)
        var sel = 0
        if (format.is7z) {
            list += Combo.Item(Lang[Ids.IDS_COMPRESS_NON_SOLID], NON_SOLID)
            if (default == NON_SOLID) sel = 1
        }
        for (i in 20..36) {
            list += Combo.Item(sizeText(1L shl i), i)
            if (default != -1 && default != NON_SOLID && (i <= default || list.size - 1 <= 1)) sel = list.size - 1
        }
        list += Combo.Item(Lang[Ids.IDS_COMPRESS_SOLID], FULL_SOLID)
        if (default == FULL_SOLID) sel = list.size - 1
        solid = Combo(list, sel)
    }

    private fun setThreads() {
        autoThreads = 1
        if (!info.multiThread) { threads = Combo(); return }
        val saved = saved
        val default = if (saved != null && isMethodEqualTo(saved.method)) saved.threads else -1
        val m = methodId
        val max = when {
            format.isZip -> 8 shl (pointerSize / 2)
            format.isXz -> 512
            m == Method.LZMA -> 2
            m == Method.LZMA2 -> 512
            m == Method.BZIP2 -> 64
            m == null -> numCpus * 2
            else -> 1
        }
        var auto = minOf(numCpus, max)
        val limit = memUseBytes()
        if (auto > 1) {
            if (format.isZip) {
                while (auto > 1 && memory(auto, dictValue).first.let { it == -1L || it > limit }) auto--
            } else if (m == Method.LZMA2) {
                val sub = if (levelValue >= 5) 2 else 1
                var blocks = auto / sub
                while (blocks > 1 && memory(blocks * sub, dictValue).first > limit) blocks--
                auto = maxOf(blocks, 1) * sub
            }
        }
        autoThreads = auto
        val list = ArrayList<Combo.Item<Int>>()
        list += Combo.Item("$AUTO_PREFIX$auto", -1)
        var sel = 0
        if (max != auto || auto != 1)
            for (i in 1..minOf(numCpus * 2, max)) {
                list += Combo.Item("$i", i)
                if (i == default) sel = list.size - 1
            }
        threads = Combo(list, sel)
    }

    private fun setMemUse() {
        if (!info.memUse) { memUse = Combo(); return }
        val list = ArrayList<Combo.Item<String>>()
        list += Combo.Item(AUTO_PREFIX + "80%", "")
        for (i in 10..100 step 10) list += Combo.Item("$i%", "$i%")
        for (i in 54..(20 + pointerSize * 3 - 1) * 2) {
            val size = (2L + (i and 1)) shl (i / 2)
            val s = if (size >= 1L shl 31 && size and 0x3FFFFFFF == 0L) "${size shr 30} GB" else "${size shr 20} MB"
            list += Combo.Item(s, s.replace(" ", "").removeSuffix("B"))
        }
        val value = saved?.memUse ?: ""
        memUse = Combo(list, list.indexOfFirst { it.value == value }.coerceAtLeast(0))
    }

    private fun setEncryption() {
        encryption = when {
            format.is7z -> Combo(listOf(Combo.Item("AES-256", "")), 0)
            format.isZip -> Combo(
                listOf(Combo.Item("ZipCrypto", ""), Combo.Item("AES-256", "AES256")),
                if (saved?.encryptionMethod?.startsWith("aes", true) == true) 1 else 0,
            )
            else -> Combo()
        }
    }

    // ---------- memory usage ----------

    private fun memUseBytes(): Long {
        val s = memUse.value ?: ""
        if (s.isEmpty()) return ramAuto
        if (s.endsWith("%")) return ramReduced / 100 * s.dropLast(1).toLong()
        val bits = when (s.last()) { 'G' -> 30; 'M' -> 20; else -> 10 }
        return s.dropLast(1).toLong() shl bits
    }

    /** @return memory for compressing, memory for decompressing. -1 means that it's unknown */
    fun memory(numThreads: Int, dict64: Long): Pair<Long, Long> {
        val lev = levelValue
        if (lev == 0) return (1L shl 20) to (1L shl 20)
        var size = 0L
        if (info.filter && lev >= 9) size += (12L shl 20) * 2 + (5L shl 20)
        var zipThreads = 1L
        val m = methodId
        if (format.isZip) {
            val sub = if (m == Method.LZMA && numThreads > 1 && lev >= 5) 2 else 1
            zipThreads = (numThreads / sub).toLong()
            if (zipThreads > 1) size += zipThreads * (pointerSize.toLong() shl 23) else zipThreads = 1
        }
        if (dict64 == -1L) return -1L to -1L
        when (m) {
            Method.LZMA, Method.LZMA2 -> {
                val d = minOf(dict64, LZMA_MAX_DICT)
                var hs = d - 1
                hs = hs or (hs shr 1)
                hs = hs or (hs shr 2)
                hs = hs or (hs shr 4)
                hs = hs or (hs shr 8)
                hs = hs shr 1
                if (hs >= 1L shl 24) hs = hs shr 1
                hs = hs or ((1L shl 16) - 1)
                if (lev < 5) hs = hs or ((256L shl 10) - 1)
                hs++
                var size1 = hs * 4 + d * 4
                if (lev >= 5) size1 += d * 4
                size1 += 2L shl 20
                var threads1 = 1
                if (numThreads > 1 && lev >= 5) {
                    size1 += (2L shl 20) + (4L shl 20)
                    threads1 = 2
                }
                var blockThreads = (numThreads / threads1).toLong()
                var chunk = 0L
                if (m != Method.LZMA && blockThreads != 1L) {
                    chunk = lzma2ChunkSize(d)
                    if (format.isXz) {
                        val log = solidSpec
                        if (log == FULL_SOLID) { blockThreads = 1; chunk = 0 } else if (log != -1 && log != NON_SOLID) chunk = 1L shl log
                    }
                }
                if (chunk == 0L) {
                    val max = (1L shl 32) - (1L shl 16)
                    var block = d + (1L shl 16) + (if (threads1 > 1) 1L shl 20 else 0)
                    block += block shr (if (block < 1L shl 30) 1 else 2)
                    size += blockThreads * (size1 + minOf(block, max))
                } else {
                    size += blockThreads * (size1 + chunk)
                    val packChunks = blockThreads + blockThreads / 8 + 1
                    size += packChunks * chunk
                }
                return size to d + (2L shl 20)
            }
            Method.PPMD -> { val x = dict64 + (2L shl 20); return size + x to x }
            Method.DEFLATE, Method.DEFLATE64 -> return size + (4L shl 20) * zipThreads to (2L shl 20)
            Method.BZIP2 -> return size + (10L shl 20) * numThreads to (7L shl 20)
            Method.PPMD_ZIP -> { val x = dict64 + (2L shl 20); return size + x * numThreads to x }
            else -> return -1L to -1L
        }
    }

    private fun updateMemory() {
        val (comp, decomp) = memory(threadsValue, dictValue)
        memoryText = if (comp == -1L) "?" else "${memText(comp)} / ${memText(memUseBytes())} / ${memText(ramTotal)}"
        memoryDecompressText = if (decomp == -1L) "?" else memText(decomp)
    }

    // ---------- "Options" window ----------

    fun updateOptionsText() {
        val o = formatOptions
        val s = ArrayList<String>()
        if (o.timePrec >= 0) s += "tp${o.timePrec}"
        fun add(name: String, v: Boolean?) { if (v != null) s += if (v) name else "$name-" }
        add("tm", o.mTime)
        add("tc", o.cTime)
        add("ta", o.aTime)
        add("-stl", o.setArcMTime)
        if (symLinks && format.has(ArcFormat.SYM_LINKS)) s += "SL"
        if (hardLinks && format.has(ArcFormat.HARD_LINKS)) s += "HL"
        optionsText = s.joinToString(" ")
    }

    val isPosixTar get() = format.isTar && methodId == Method.POSIX

    // ---------- result ----------

    private fun save() {
        val o = formatOptions
        o.options = parameters.trim()
        o.level = level.value ?: -1
        o.dict = dictSpec
        o.order = orderSpec
        o.method = methodSpec
        o.encryptionMethod = encryptionSpec
        o.threads = threadsSpec
        o.blockLog = solidSpec
        o.memUse = memUse.value ?: ""
    }

    /** It checks the values as in CCompressDialog::OnOK(). The dialog is closed, if there are no errors. */
    suspend fun ok() {
        if (format.isZip) {
            if (password.any { it.code !in 0x20..0x7F }) return app.error(Ids.IDS_PASSWORD_USE_ASCII)
            if (encryptionSpec.startsWith("aes", true) && password.length > 99) return app.error(Ids.IDS_PASSWORD_TOO_LONG)
        }
        if (canEncrypt && !showPassword && password != password2) return app.error(Ids.IDS_PASSWORD_NOT_MATCH)
        val usage = memory(threadsValue, dictValue).first
        val limit = memUseBytes()
        if (hasMemory && usage != -1L && usage > limit) {
            fun mb(v: Long) = "\n${(v + (1 shl 20) - 1) shr 20} MB : "
            return app.error(
                Lang[Ids.IDS_MEM_OPERATION_BLOCKED] + "\n" + Lang[Ids.IDS_MEM_REQUIRES_BIG_MEM] + "\n" +
                    mb(usage) + Lang[Ids.IDS_MEM_REQUIRED_MEM_SIZE] +
                    mb(ramTotal) + Lang[Ids.IDS_MEM_RAM_SIZE] +
                    mb(limit) + Lang[Ids.IDS_MEM_USAGE_LIMIT_SET_BY_7ZIP] +
                    "\n\n" + Lang[Ids.IDS_MEM_ERROR],
            )
        }
        save()
        val n = name.trim()
        if (n.isEmpty() || n.endsWith("/")) return app.error("Incorrect archive path")
        val arcPath = if (n.startsWith("/")) n else dirPrefix + n
        val volumes = if (volume.isBlank()) emptyList() else VolumeSizes.parse(volume.trim())
            ?: return app.error(Ids.IDS_INCORRECT_VOLUME_SIZE)
        if (volumes.isNotEmpty() && volumes.last() < 100 shl 10)
            if (!app.confirm(APP_NAME, Lang.format(Ids.IDS_SPLIT_CONFIRM, volumes.last()))) return

        with(app.settings) {
            archiveType = format.name
            encryptHeaders = this@CompressDialog.encryptNames
            showPassword = this@CompressDialog.showPassword
            symLinks = this@CompressDialog.symLinks
            hardLinks = this@CompressDialog.hardLinks
            preserveATime = this@CompressDialog.preserveATime
            archiveHistory = addToHistory(archiveHistory, arcPath)
            val o = JSONObject()
            for ((k, v) in options) o.put(k, v.toJson())
            compressFormats = o.toString()
        }

        close(
            CompressParams(
                arcPath = arcPath, type = format.name, paths = paths, props = properties(),
                volumes = volumes.map { it.toString() },
                password = if (canEncrypt) password else "", isSfx = sfx && canSfx,
                updateMode = updateMode, pathMode = pathMode, exactName = true, openShare = shared, deleteAfter = deleteAfter,
                symLinks = if (format.has(ArcFormat.SYM_LINKS)) (if (symLinks) 1 else -1) else -1,
                hardLinks = if (format.has(ArcFormat.HARD_LINKS)) (if (hardLinks) 1 else -1) else -1,
                setArcMTime = formatOptions.setArcMTime == true, preserveATime = preserveATime,
            ),
        )
    }

    /** SetOutProperties() from UpdateGUI.cpp */
    fun properties(): List<String> {
        val p = ArrayList<String>()
        val o = formatOptions
        fun add(name: String, value: Any) { p += "$name=$value" }
        fun onOff(b: Boolean) = if (b) "on" else "off"
        val user = parameters.trim().split(' ', '\t', '\n').filter { it.isNotEmpty() }.map { it.removePrefix("-m") }
        level.value?.let { add("x", it) }
        val is7z = format.is7z
        val isMethodSet = user.any { it.startsWith(if (is7z) "0=" else "m=", true) }
        if (!isMethodSet) {
            if (methodSpec.isNotEmpty()) add(if (is7z) "0" else "m", methodSpec)
            val prefix = if (is7z) "0" else ""
            if (dictSpec != -1L) add(prefix + (if (isPpmd) "mem" else "d"), "${dictSpec}b")
            if (orderSpec != -1L) add(prefix + (if (isPpmd) "o" else "fb"), orderSpec)
        }
        if (canEncrypt && encryptionSpec.isNotEmpty()) add("em", encryptionSpec)
        if (canEncryptNames && password.isNotEmpty()) add("he", onOff(encryptNames))
        if (info.solid && solidSpec != -1) add("s", when (solidSpec) {
            NON_SOLID -> "0b"
            FULL_SOLID -> "18446744073709551615b"
            else -> "${1L shl solidSpec}b"
        })
        if (threadsSpec != -1) add("mt", threadsSpec)
        memUse.value?.takeIf { it.isNotEmpty() }?.let { add("memuse", it) }
        o.mTime?.let { add("tm", onOff(it)) }
        o.cTime?.let { add("tc", onOff(it)) }
        o.aTime?.let { add("ta", onOff(it)) }
        if (o.timePrec >= 0) add("tp", o.timePrec)
        p += user
        return p
    }

    companion object {
        const val SFX_EXT = ".run"
        const val AUTO = -1L
        const val AUTO_PREFIX = "*  "
        const val NON_SOLID = 0
        const val FULL_SOLID = 64
        private const val LZMA_MAX_DICT = 15L shl 28

        private const val FILTER = 1
        private const val SOLID = 2
        private const val MULTI_THREAD = 4
        private const val ENCRYPT = 8
        private const val ENCRYPT_NAMES = 16
        private const val MEM_USE = 32
        private const val SFX = 64

        private val LEVEL_NAMES = mapOf(
            0 to Ids.IDS_METHOD_STORE, 1 to Ids.IDS_METHOD_FASTEST, 3 to Ids.IDS_METHOD_FAST,
            5 to Ids.IDS_METHOD_NORMAL, 7 to Ids.IDS_METHOD_MAXIMUM, 9 to Ids.IDS_METHOD_ULTRA,
        )
        private val SFX_METHODS = listOf(Method.COPY, Method.LZMA, Method.LZMA2, Method.PPMD)
        private val UNKNOWN = FormatInfo("", (0..9).toList(), emptyList(), MULTI_THREAD or MEM_USE)
        private val FORMATS = listOf(
            FormatInfo("7z", (0..9).toList(), listOf(Method.LZMA2, Method.LZMA, Method.PPMD, Method.BZIP2),
                FILTER or SOLID or MULTI_THREAD or ENCRYPT or ENCRYPT_NAMES or MEM_USE or SFX),
            FormatInfo("Zip", listOf(0, 1, 3, 5, 7, 9), listOf(Method.DEFLATE, Method.DEFLATE64, Method.BZIP2, Method.LZMA, Method.PPMD_ZIP),
                MULTI_THREAD or ENCRYPT or MEM_USE),
            FormatInfo("GZip", listOf(1, 5, 7, 9), listOf(Method.DEFLATE), MEM_USE),
            FormatInfo("BZip2", listOf(1, 3, 5, 7, 9), listOf(Method.BZIP2), MULTI_THREAD or MEM_USE),
            FormatInfo("xz", (1..9).toList(), listOf(Method.LZMA2), SOLID or MULTI_THREAD or MEM_USE),
            FormatInfo("Tar", listOf(0), listOf(Method.GNU, Method.POSIX), 0),
            FormatInfo("wim", listOf(0), emptyList(), 0),
            FormatInfo("Hash", emptyList(), listOf(Method.SHA256, Method.SHA1), 0),
        )

        private fun lzma2ChunkSize(dict: Long): Long {
            val min = 1L shl 20
            val cs = maxOf((dict shl 2).coerceIn(min, 1L shl 28), dict)
            return (cs + min - 1) and (min - 1).inv()
        }

        private fun dictText(v: Long) = when {
            v and 0xFFFFF == 0L -> "${v shr 20} MB"
            v and 0x3FF == 0L -> "${v shr 10} KB"
            else -> "$v B"
        }

        private fun sizeText(v: Long) = when {
            v and 0x3FFFFFFF == 0L -> "${v shr 30} GB"
            v and 0xFFFFF == 0L -> "${v shr 20} MB"
            v and 0x3FF == 0L -> "${v shr 10} KB"
            else -> "$v B"
        }

        private fun memText(v: Long) = if (v <= 16L shl 30) "${(v + (1 shl 20) - 1) shr 20} MB" else "${(v + (1 shl 30) - 1) shr 30} GB"
    }
}

/** "Options" window of "Add to Archive" */
class CompressOptionsDialog(val main: CompressDialog) : Dialog<Unit>() {
    class TimeBox(value: Boolean?, val default: Boolean) {
        var isSet by mutableStateOf(value != null)
        var value by mutableStateOf(value ?: default)
        fun changeSet(v: Boolean) { isSet = v; if (!v) value = default }
        val result get() = if (isSet) value else null
    }

    private val o = main.formatOptions
    private val f = main.format
    var symLinks by mutableStateOf(main.symLinks)
    var hardLinks by mutableStateOf(main.hardLinks)
    var preserveATime by mutableStateOf(main.preserveATime)
    val mTime = TimeBox(o.mTime, f.has(ArcFormat.MTIME_DEFAULT))
    val cTime = TimeBox(o.cTime, f.has(ArcFormat.CTIME_DEFAULT))
    val aTime = TimeBox(o.aTime, f.has(ArcFormat.ATIME_DEFAULT))
    val zTime = TimeBox(o.setArcMTime, false)

    private val defaultPrec = if (f.isGZip) 1 else f.defaultTimePrec
    private val precFlags = f.timePrecFlags or (if (f.defaultTimePrec != 0) 1 shl f.defaultTimePrec else 0)
    val precisions = (0..25).filter { precFlags ushr it and 1 != 0 }.map { Combo.Item(precText(it), it) }
    var isPrecSet by mutableStateOf(o.timePrec >= 0)
        private set
    var prec by mutableIntStateOf(if (o.timePrec >= 0) o.timePrec else defaultPrec)

    val canStoreMTime get() = f.has(ArcFormat.MTIME)
    /** CTime and ATime can be stored only in some modes of zip and tar */
    val canStoreCTime get() = f.has(ArcFormat.CTIME) && !f.isTar && (!f.isZip || prec == 0)
    val canStoreATime get() = f.has(ArcFormat.ATIME) && (if (f.isTar) main.isPosixTar else !f.isZip || prec == 0)
    /** 7-Zip changes that option only for formats with single file */
    val canChangeMTime get() = f.keepName || o.mTime != null
    val canSymLinks get() = f.has(ArcFormat.SYM_LINKS)
    val canHardLinks get() = f.has(ArcFormat.HARD_LINKS)

    fun changePrecSet(v: Boolean) {
        isPrecSet = v
        if (!v) prec = defaultPrec
    }

    fun ok() {
        main.symLinks = symLinks
        main.hardLinks = hardLinks
        main.preserveATime = preserveATime
        o.timePrec = if (isPrecSet) prec else -1
        o.mTime = mTime.result.takeIf { canStoreMTime }
        o.cTime = cTime.result.takeIf { canStoreCTime }
        o.aTime = aTime.result.takeIf { canStoreATime }
        o.setArcMTime = zTime.result
        main.updateOptionsText()
        close(Unit)
    }

    private fun precText(p: Int): String {
        val sec = Lang[Ids.IDS_COMPRESS_SEC]
        val ns = Lang[Ids.IDS_COMPRESS_NS]
        return when (p) {
            0 -> "100 $ns : Windows"
            1 -> "1 $sec : Unix"
            2 -> "2 $sec : DOS"
            3 -> "1 $ns : Linux"
            16 -> "1 $sec"
            in 17..25 -> "${(p until 25).fold(1L) { d, _ -> d * 10 }} $ns"
            else -> "$p"
        }
    }
}

class CompressParams(
    val arcPath: String, val type: String, val paths: List<String>, val props: List<String> = emptyList(),
    val volumes: List<String> = emptyList(), val password: String = "", val isSfx: Boolean = false,
    val updateMode: Int = 0, val pathMode: Int = 0, val exactName: Boolean = true,
    val openShare: Boolean = false, val deleteAfter: Boolean = false,
    val symLinks: Int = -1, val hardLinks: Int = -1,
    val setArcMTime: Boolean = false, val preserveATime: Boolean = false,
)
