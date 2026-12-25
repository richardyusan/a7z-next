package io.github.richardyusan.a7znext.logic

import android.content.SharedPreferences
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

/** Settings of the app. The user interface is updated, when a value is changed. */
class Settings(private val prefs: SharedPreferences) {
    private inner class Pref<T : Any>(private val key: String, default: T) : ReadWriteProperty<Settings, T> {
        @Suppress("UNCHECKED_CAST")
        private val state = mutableStateOf(runCatching { prefs.all[key] as T? }.getOrNull()?.takeIf { it::class == default::class } ?: default)

        override fun getValue(thisRef: Settings, property: KProperty<*>) = state.value
        override fun setValue(thisRef: Settings, property: KProperty<*>, value: T) {
            state.value = value
            prefs.edit {
                when (value) {
                    is Boolean -> putBoolean(key, value)
                    is Int -> putInt(key, value)
                    is String -> putString(key, value)
                    else -> error(key)
                }
            }
        }
    }

    private inner class ListPref(private val key: String) : ReadWriteProperty<Settings, List<String>> {
        private val state = mutableStateOf(runCatching {
            val a = JSONArray(prefs.getString(key, "[]"))
            List(a.length()) { a.getString(it) }
        }.getOrDefault(emptyList()))

        override fun getValue(thisRef: Settings, property: KProperty<*>) = state.value
        override fun setValue(thisRef: Settings, property: KProperty<*>, value: List<String>) {
            state.value = value
            prefs.edit { putString(key, JSONArray(value).toString()) }
        }
    }

    var language by Pref("language", "")

    /** 0 - as in the system, 1 - light, 2 - dark */
    var darkMode by Pref("darkMode", 0)
    var theme by Pref("theme", Theme.ZIP)
    var twoPanels by Pref("twoPanels", false)
    var archiveToolbar by Pref("archiveToolbar", true)
    var standardToolbar by Pref("standardToolbar", true)
    var largeButtons by Pref("largeButtons", true)
    var buttonsText by Pref("buttonsText", true)
    var autoRefresh by Pref("autoRefresh", true)

    // page "Settings"
    var showDots by Pref("showDots", true)
    var thumbnails by Pref("thumbnails", true)
    var gridLines by Pref("gridLines", false)
    var showHidden by Pref("showHidden", true)

    /** kTimestampPrintLevel: -3 - day, -1 - minute, 0 - second, 7 - 100 ns, 9 - ns */
    var timeLevel by Pref("timeLevel", -1)
    var timeUtc by Pref("timeUtc", false)

    // page with the name of the app: items of context menu
    var menuCascaded by Pref("menuCascaded", false)
    var menuIcons by Pref("menuIcons", true)
    var menuHidden by ListPref("menuHidden")

    // page "Folders"
    var workDirMode by Pref("workDirMode", 0)
    var workDirPath by Pref("workDirPath", "")

    var memoryLimitGB by Pref("memoryLimitGB", 0)

    // page "Editor"
    var internalViewer by Pref("internalViewer", true)
    var internalEditor by Pref("internalEditor", true)
    var editorFontSize by Pref("editorFontSize", 14)
    var editorWordWrap by Pref("editorWordWrap", false)
    var editorTabSize by Pref("editorTabSize", 4)

    // root explorer
    var rootMode by Pref("rootMode", false)
    var rootWarningShown by Pref("rootWarningShown", false)

    var favorites by ListPref("favorites")
    var folderHistory by ListPref("folderHistory")
    var copyHistory by ListPref("copyHistory")
    var extractHistory by ListPref("extractHistory")
    var archiveHistory by ListPref("archiveHistory")
    var linkHistory by ListPref("linkHistory")

    // Extract dialog
    var extractPathMode by Pref("extractPathMode", 0)
    var extractOverwriteMode by Pref("extractOverwriteMode", 0)
    var extractSplitDest by Pref("extractSplitDest", true)
    var extractElimDup by Pref("extractElimDup", true)
    var showPassword by Pref("showPassword", false)

    // Add to Archive dialog
    var archiveType by Pref("archiveType", "7z")
    var encryptHeaders by Pref("encryptHeaders", false)
    var compressFormats by Pref("compressFormats", "{}")
    var symLinks by Pref("symLinks", false)
    var hardLinks by Pref("hardLinks", false)
    var preserveATime by Pref("preserveATime", false)

    var splitSize by Pref("splitSize", "")

    fun panelPath(index: Int): String = prefs.getString("path$index", "") ?: ""
    fun panelView(index: Int): JSONObject = runCatching { JSONObject(prefs.getString("view$index", "{}")!!) }.getOrDefault(JSONObject())
    fun savePanel(index: Int, path: String, view: JSONObject) =
        prefs.edit { putString("path$index", path).putString("view$index", view.toString()) }

    /** Columns of folder type: "id:width:visible" */
    fun columns(type: String): String = prefs.getString("columns.$type", "") ?: ""
    fun saveColumns(type: String, value: String) = prefs.edit { putString("columns.$type", value) }

    fun addToHistory(list: List<String>, value: String, max: Int = 20): List<String> =
        (listOf(value) + list.filter { it != value }).take(max)

    object Theme {
        const val ZIP = 0      // colors of the icon
        const val SYSTEM = 1   // colors of wallpaper (Android 12+)
        const val CLASSIC = 2  // as in Windows
    }
}
