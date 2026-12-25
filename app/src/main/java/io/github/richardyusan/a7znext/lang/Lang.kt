package io.github.richardyusan.a7znext.lang

import android.content.res.AssetManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.richardyusan.a7znext.engine.Engine
import java.util.Locale

/** Name of the app in all texts. The name "7-Zip" is only used for the original program: copyright, licenses, documentation. */
const val APP_NAME = "A7z-next"

class LangInfo(val code: String, val englishName: String, val nativeName: String)

/** Strings for current language. Files of 7-Zip are used for strings of 7-Zip. */
object Lang {
    private class Table(val strings: Map<Int, String>, val extra: Map<String, String>)

    private const val EN = "en.ttt"
    private var english: Map<Int, String> = emptyMap()
    private var table by mutableStateOf(Table(emptyMap(), emptyMap()))

    var code = "en"
        private set
    var languages: List<LangInfo> = emptyList()
        private set

    /** Direction of text */
    val isRtl get() = code in RTL

    /** String for controls: without "&" that marks a key in Windows menus */
    operator fun get(id: Int): String = clean(raw(id))

    fun raw(id: Int): String = table.strings[id] ?: english[id] ?: ""

    fun format(id: Int, vararg args: Any): String {
        var s = raw(id)
        args.forEachIndexed { i, a -> s = s.replace("{$i}", a.toString()) }
        return s
    }

    /** Label without ":" */
    fun label(id: Int) = get(id).trim().trimEnd(':', '：')

    /** Text that doesn't exist in 7-Zip. English text is the key. */
    fun tr(text: String): String = table.extra[text] ?: text

    fun load(assets: AssetManager, setting: String, systemLocale: Locale) {
        if (english.isEmpty()) english = RESOURCES + read(assets, EN)
        if (languages.isEmpty()) languages = readList(assets)
        val c = setting.ifEmpty { findCode(systemLocale) }
        code = c
        val strings = if (c == "en") emptyMap() else runCatching { read(assets, "$c.txt") }.getOrDefault(emptyMap())
        table = Table(strings, readExtra(assets, c))
    }

    fun send(engine: Engine) {
        val t = table.strings
        val first = t.entries.toList()
        val rest = english.entries.filter { it.key !in t }
        val ids = IntArray(first.size + rest.size) { (if (it < first.size) first[it] else rest[it - first.size]).key }
        val strings = Array(ids.size) { (if (it < first.size) first[it] else rest[it - first.size]).value }
        engine.setLang(ids, strings, first.size)
    }

    private fun findCode(locale: Locale): String {
        val lang = when (locale.language) {
            "in" -> "id"
            "iw" -> "he"
            "no" -> "nb"
            "fil" -> "tl"
            else -> locale.language
        }
        val codes = languages.map { it.code }
        val candidates = buildList {
            if (lang == "zh") add(if (locale.script == "Hant" || locale.country in setOf("TW", "HK", "MO")) "zh-tw" else "zh-cn")
            if (lang == "sr") add(if (locale.script == "Latn") "sr-spl" else "sr-spc")
            add("$lang-${locale.country.lowercase(Locale.ROOT)}")
            if (lang == "uz" && locale.script == "Cyrl") add("uz-cyrl")
            if (lang == "ku" && locale.script == "Arab") add("ku-ckb")
            if (lang == "ckb") add("ku-ckb")
            add(lang)
        }
        return candidates.firstOrNull { it in codes } ?: "en"
    }

    private fun readList(assets: AssetManager): List<LangInfo> =
        assets.list("Lang").orEmpty().filter { it.endsWith(".txt") || it == EN }.map { file ->
            val s = read(assets, file, 3)
            val c = file.substringBeforeLast('.')
            LangInfo(c, s[1] ?: c, s[2] ?: s[1] ?: c)
        }.sortedBy { it.englishName }

    private fun read(assets: AssetManager, name: String, maxId: Int = Int.MAX_VALUE): Map<Int, String> =
        assets.open("Lang/$name").bufferedReader().use { r -> rename(parse(r.lineSequence(), maxId)) }

    private val ORIGINAL_NAME = Regex("7-&?zip", RegexOption.IGNORE_CASE)

    /** The files of languages are from 7-Zip, so they contain its name. Only the text about the license of 7-Zip keeps it. */
    fun rename(strings: Map<Int, String>): Map<Int, String> =
        strings.mapValues { (id, s) -> if (id == Ids.IDT_ABOUT_INFO) s else s.replace(ORIGINAL_NAME, APP_NAME) }

    fun parse(lines: Sequence<String>, maxId: Int = Int.MAX_VALUE): Map<Int, String> {
        val map = HashMap<Int, String>()
        var id = -1
        for (l in lines) {
            val line = l.trimEnd('\r')
            if (line.startsWith("\uFEFF") || line.startsWith(";")) continue
            if (line.isNotEmpty() && line.length < 9 && line.all { it in '0'..'9' }) {
                id = line.toInt()
                if (id > maxId) break
                continue
            }
            if (id < 0) continue
            if (line.isNotEmpty()) map[id] = unescape(line)
            id++
        }
        return map
    }

    private fun unescape(s: String): String {
        if ('\\' !in s) return s
        val r = StringBuilder()
        var i = 0
        while (i < s.length) {
            val c = s[i++]
            if (c != '\\' || i == s.length) { r.append(c); continue }
            when (val d = s[i++]) {
                'n' -> r.append('\n')
                't' -> r.append('\t')
                '\\', '"' -> r.append(d)
                else -> r.append(c).append(d)
            }
        }
        return r.toString()
    }

    private fun readExtra(assets: AssetManager, code: String): Map<String, String> = runCatching {
        assets.open("LangApp/$code.txt").bufferedReader().useLines { lines ->
            lines.filter { '=' in it && !it.startsWith("#") }.associate {
                unescape(it.substringBefore('=').trim()) to unescape(it.substringAfter('=').trim())
            }
        }
    }.getOrDefault(emptyMap())

    /** Strings of 7-Zip that exist only in resources: they aren't translated */
    private val RESOURCES = mapOf(
        Ids.IDS_PROP_CRC to "CRC",
        Ids.IDS_PROP_SHA1 to "SHA-1",
        Ids.IDS_PROP_SHA256 to "SHA-256",
        Ids.IDS_PROP_IS_NOT_ARC_TYPE to "Is not archive type",
        Ids.IDS_PROP_PHY_SIZE_CANT_BE_DETECTED to "Physical Size can't be detected",
        Ids.IDS_PROP_ZEROS_TAIL_IS_ALLOWED to "Zeros Tail Is Allowed",
        Ids.IDS_PROP_STREAM_ID to "Stream ID",
        Ids.IDS_PROP_OUT_NAME to "Out Name",
        Ids.IDS_PROP_ARC_FILE_NAME to "ArcFileName",
        Ids.IDS_PROP_IS_HASH to "IsHash",
        Ids.IDS_PROP_USER_ID to "User ID",
        Ids.IDS_PROP_GROUP_ID to "Group ID",
        Ids.IDS_PROP_DEVICE_MAJOR to "Device Major",
        Ids.IDS_PROP_DEVICE_MINOR to "Device Minor",
        Ids.IDS_PROP_DEV_MAJOR to "Dev Major",
        Ids.IDS_PROP_DEV_MINOR to "Dev Minor",
        Ids.IDS_CHECKSUM_CRC_STREAMS_NAMES to "CRC checksum for streams and names:",
    )

    private val KEY_IN_BRACKETS = Regex("""\s*\(&[^)]\)""")

    fun clean(s: String): String {
        if ('&' !in s) return s
        val t = s.replace(KEY_IN_BRACKETS, "")
        val r = StringBuilder()
        var i = 0
        while (i < t.length) {
            if (t[i] == '&') { i++; if (i < t.length && t[i] == '&') { r.append('&'); i++ }; continue }
            r.append(t[i++])
        }
        return r.toString()
    }

    private val RTL = setOf("ar", "fa", "he", "ku-ckb", "ps", "ug", "ur", "yi")
}

/** Text of the app that doesn't exist in 7-Zip */
fun tr(text: String) = Lang.tr(text)
fun tr(text: String, vararg args: Any): String {
    var s = Lang.tr(text)
    args.forEachIndexed { i, a -> s = s.replace("{$i}", a.toString()) }
    return s
}
