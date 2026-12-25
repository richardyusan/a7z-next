package io.github.richardyusan.a7znext.logic

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.richardyusan.a7znext.engine.Engine
import kotlinx.coroutines.CompletableDeferred

/** Modal dialog. Code of an operation waits in [App.show] until the dialog is closed. */
abstract class Dialog<T> {
    internal var result = CompletableDeferred<T?>()
        private set

    /** The dialog can be shown again after that call */
    fun reset() { result = CompletableDeferred() }

    fun close(value: T?) { result.complete(value) }

    /** The "Back" key or [X] button. */
    open fun back() = close(null)
}

enum class MessageKind { ERROR, WARNING, QUESTION, INFO }

class MessageDialog(
    val title: String,
    val text: String,
    val kind: MessageKind,
    /** labels of buttons. The result is the index */
    val buttons: List<String>,
) : Dialog<Int>()

/** Dialogs with one text field: Create folder, Rename, Comment, Select, Copy to, Combine */
class InputDialog(
    val title: String,
    val label: String,
    initial: String,
    val history: List<String> = emptyList(),
    val info: String = "",
    val multiline: Boolean = false,
    /** the end of selected part of text. Extension isn't selected for "Rename". */
    val selectionEnd: Int = initial.length,
    val browseFolder: Boolean = false,
    val engine: Engine? = null,
    val okLabel: String? = null,
) : Dialog<String>() {
    var text by mutableStateOf(initial)
}

class PasswordDialog(show: Boolean) : Dialog<String>() {
    var text by mutableStateOf("")
    var show by mutableStateOf(show)
}

class OverwriteDialog(
    val oldPath: String, val oldSize: Long, val oldTime: String,
    val newPath: String, val newSize: Long, val newTime: String,
) : Dialog<Int>()

class MemoryDialog(
    val requiredGB: Int, val limitGB: Int, val ramGB: Int, val arcPath: String, val filePath: String,
    val testMode: Boolean, val showRemember: Boolean,
) : Dialog<Int>() {
    val isAllowed = requiredGB <= ramGB
    var limit by mutableIntStateOf(requiredGB)
    var save by mutableStateOf(false)
    var remember by mutableStateOf(false)
    var allow by mutableStateOf(isAllowed)
    fun ok() = close(limit.coerceIn(1, 0xFFFF) or (if (save) 1 shl 16 else 0) or (if (remember) 1 shl 17 else 0) or (if (allow) 0 else 1 shl 18))
}

/** List of properties: name - value */
class PropertiesDialog(val title: String, val pairs: List<Pair<String, String>>, val path: String? = null) : Dialog<Unit>()

/** Folders history. The result is index of folder */
class HistoryDialog(val title: String, items: List<String>, val onDelete: (String) -> Unit) : Dialog<String>() {
    var items by mutableStateOf(items)
}

/** Short work without progress information */
class BusyDialog(val text: String) : Dialog<Unit>() {
    override fun back() {}
}

class TextDialog(val title: String, val text: String) : Dialog<Unit>()

class ChoiceDialog(val title: String, val text: String, val items: List<String>) : Dialog<Int>()

class BrowseDialog(
    val title: String,
    val panel: Panel,
    val folders: Boolean,
    /** the field with name of file */
    initialName: String = "",
) : Dialog<String>() {
    var name by mutableStateOf(initialName)
}

class LinkDialog(
    from: String, to: String, val currentTarget: String, type: Int,
    val history: List<String>, val engine: Engine,
) : Dialog<Unit>() {
    var from by mutableStateOf(from)
    var to by mutableStateOf(to)
    /** 0 - hard link, 1 - symbolic link */
    var type by mutableIntStateOf(type)
}

class PermissionsDialog(val paths: List<String>, val engine: Engine, val isRoot: Boolean, val hasFolder: Boolean, mode: Int, uid: Int, gid: Int) : Dialog<Unit>() {
    val oldMode = mode
    val oldUid = uid
    val oldGid = gid
    var mode by mutableIntStateOf(mode)
    var octal by mutableStateOf(Integer.toOctalString(mode).padStart(3, '0'))
    var uid by mutableStateOf(uid.toString())
    var gid by mutableStateOf(gid.toString())
    var recursive by mutableStateOf(false)
    var context by mutableStateOf("")

    fun toggle(bit: Int) {
        mode = mode xor bit
        octal = Integer.toOctalString(mode).padStart(3, '0')
    }

    fun enterOctal(s: String) {
        octal = s.filter { it in '0'..'7' }.take(4)
        mode = octal.ifEmpty { "0" }.toInt(8)
    }
}

class SplitDialog(val filePath: String, path: String, volume: String) : Dialog<Unit>() {
    var path by mutableStateOf(path)
    var volume by mutableStateOf(volume)
}

class ExtractDialog(val title: String, val history: List<String>, val app: App) : Dialog<Unit>() {
    var path by mutableStateOf("")
    var splitDest by mutableStateOf(true)
    var subFolder by mutableStateOf("")
    /** index in the list: full pathnames, no pathnames, absolute pathnames */
    var pathMode by mutableIntStateOf(0)

    /** NExtract::NPathMode: kFullPaths, kNoPaths, kAbsPaths */
    val enginePathMode get() = intArrayOf(0, 2, 3).getOrElse(pathMode) { 0 }
    var overwriteMode by mutableIntStateOf(0)
    var elimDup by mutableStateOf(true)
    var password by mutableStateOf("")
    var showPassword by mutableStateOf(false)
}

class OptionsDialog(val page: Int = 0) : Dialog<Unit>()
class AboutDialog : Dialog<Unit>()
class TempFilesDialog : Dialog<Unit>()

/** Screens. They use the full window. */
abstract class Screen<T> : Dialog<T>()
class HelpScreen(val topic: String) : Screen<Unit>()
