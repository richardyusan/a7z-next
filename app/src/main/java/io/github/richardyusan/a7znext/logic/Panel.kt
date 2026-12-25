package io.github.richardyusan.a7znext.logic

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.richardyusan.a7znext.engine.Engine
import io.github.richardyusan.a7znext.engine.EngineException
import io.github.richardyusan.a7znext.engine.ItemFlags
import io.github.richardyusan.a7znext.engine.S_OK
import io.github.richardyusan.a7znext.lang.Ids
import io.github.richardyusan.a7znext.lang.Lang
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Folder object of the engine. It's released, when nobody uses it. */
class FolderRef(val engine: Engine, val handle: Long) {
    val path: String
    val type: String
    val isReadOnly: Boolean
    val isHash: Boolean
    private var refs = 1

    init {
        val info = engine.folderInfo(handle)
        path = info[0]
        type = info[1]
        isReadOnly = info[2] == "1"
        isHash = info[3] == "1"
    }

    val isFs get() = type == FS_TYPE

    @Synchronized fun retain(): FolderRef { refs++; return this }

    @Synchronized fun release() {
        if (--refs == 0) runCatching { engine.folderFree(handle) }
    }

    companion object { const val FS_TYPE = "FSFolder" }
}

class Column(val prop: Int, val isRaw: Boolean, val type: Int, val name: String) {
    /** identifier for functions of the engine: raw properties have negative values */
    val id = if (isRaw) -prop else prop
    var width by mutableIntStateOf(100)
    var visible by mutableStateOf(true)

    /** kpidSize and other numbers have right alignment */
    val isNumber = type in 16..21 || type == 2 || type == 3
}

/** Items of folder. Index is the index in the engine. */
class Items(
    val names: Array<String>, private val prefixes: Array<String>?,
    private val flags: ByteArray, val sizes: LongArray,
) {
    val size get() = names.size
    fun has(i: Int, flag: Int) = flags[i].toInt() and flag != 0
    fun isDir(i: Int) = has(i, ItemFlags.DIR)
    fun prefix(i: Int) = prefixes?.get(i) ?: ""
    /** path in the folder: prefix is used in Flat View mode */
    fun relPath(i: Int) = prefix(i) + names[i]

    companion object { val EMPTY = Items(emptyArray(), null, ByteArray(0), LongArray(0)) }
}

/** An archive that is opened in the panel. The levels are nested: archive in archive. */
class ArcLevel(
    /** the folder that contains the file of archive */
    val parent: FolderRef,
    val itemIndex: Int,
    val itemName: String,
    /** temporary folder for the file, if it's an archive in archive */
    val tempDir: String?,
    /** list of parent folder: state for "Up" */
    val parentState: ListPosition,
)

class ListPosition(val index: Int, val offset: Int)

enum class ViewMode { LARGE_ICONS, SMALL_ICONS, LIST, DETAILS }

class Panel(val app: App, val index: Int, val isBrowser: Boolean = false) {
    var folder by mutableStateOf<FolderRef?>(null)
        private set
    var path by mutableStateOf("")
        private set
    var isRoot by mutableStateOf(false)
        private set
    var isLoading by mutableStateOf(false)
    val levels = ArrayList<ArcLevel>()

    var items by mutableStateOf(Items.EMPTY)
        private set

    /** sorted list of item indices. [PARENT] is ".." */
    var rows by mutableStateOf(IntArray(0))
        private set
    var columns by mutableStateOf(emptyList<Column>())
        private set
    var sortId by mutableIntStateOf(PROP_NAME)
        private set
    var sortAscending by mutableStateOf(true)
        private set
    var selected by mutableStateOf<Set<Int>>(emptySet())
    var focused by mutableIntStateOf(NONE)

    /** touch selects items instead of opening */
    var selectMode by mutableStateOf(false)
    var viewMode by mutableStateOf(ViewMode.DETAILS)
    var flatFs by mutableStateOf(false)
    var flatArc by mutableStateOf(false)

    var listState by mutableStateOf(LazyListState())
    var gridState by mutableStateOf(LazyGridState())
    val headerScroll = ScrollState(0)

    val engine get() = folder?.engine ?: app.engine
    val isFs get() = folder?.isFs != false
    val isArc get() = !isFs
    val isFlat get() = if (isFs) flatFs else flatArc
    val visibleColumns get() = columns.filter { it.visible }

    private var texts = HashMap<Int, Array<String>>()
    private var textColumns = IntArray(0)
    /** the state is changed, when texts must be read again */
    var textVersion by mutableIntStateOf(0)
        private set
    private var generation = 0

    // ---------- items ----------

    fun name(i: Int) = if (i == PARENT) ".." else items.names.getOrElse(i) { "" }
    fun isDir(i: Int) = i == PARENT || (i < items.size && items.isDir(i))
    fun fullPath(i: Int) = path + items.relPath(i)

    /** Texts for visible columns */
    fun rowTexts(row: Int): Array<String> {
        val i = rows.getOrElse(row) { return emptyArray() }
        if (i == PARENT) return emptyArray()
        texts[i]?.let { return it }
        val f = folder ?: return emptyArray()
        val cols = textColumns
        if (cols.isEmpty()) return emptyArray()
        val start = row / CHUNK * CHUNK
        val list = rows.copyOfRange(start, minOf(start + CHUNK, rows.size)).filter { it != PARENT }.toIntArray()
        // null means that an operation changes the folder now
        val res = runCatching { f.engine.folderTextsMulti(f.handle, list, cols) }.getOrNull() ?: return emptyArray()
        if (res.size == list.size * cols.size)
            for (k in list.indices) texts[list[k]] = Array(cols.size) { res[k * cols.size + it] }
        return texts[i] ?: emptyArray()
    }

    private fun resetTexts() {
        texts = HashMap()
        textColumns = visibleColumns.map { it.id }.toIntArray()
        textVersion++
    }

    fun text(i: Int, prop: Int): String {
        val f = folder ?: return ""
        if (i < 0 || i >= items.size) return ""
        return runCatching { f.engine.folderTexts(f.handle, i, intArrayOf(prop)) }.getOrNull()?.firstOrNull() ?: ""
    }

    // ---------- selection ----------

    /** Items for operation */
    fun operated(): IntArray = selected.sorted().toIntArray()

    fun toggle(i: Int) {
        if (i == PARENT) return
        selected = if (i in selected) selected - i else selected + i
        focused = i
        if (selected.isEmpty()) selectMode = false
    }

    fun selectOnly(i: Int) {
        focused = i
        selected = if (i == PARENT) emptySet() else setOf(i)
    }

    fun selectAll(value: Boolean) {
        selected = if (value) (0 until items.size).toHashSet() else emptySet()
        selectMode = value && items.size > 0
    }

    fun selectRange(from: Int, to: Int) {
        val a = rows.indexOf(from)
        val b = rows.indexOf(to)
        if (a < 0 || b < 0) return
        selected = selected + rows.slice(minOf(a, b)..maxOf(a, b)).filter { it != PARENT }
        focused = to
    }

    fun invertSelection() {
        val old = selected
        selected = (0 until items.size).filterTo(HashSet()) { it !in old }
        selectMode = selected.isNotEmpty()
    }

    fun selectWhere(value: Boolean, match: (Int) -> Boolean) {
        val set = selected.toHashSet()
        for (i in 0 until items.size) if (match(i)) if (value) set.add(i) else set.remove(i)
        selected = set
        selectMode = set.isNotEmpty()
    }

    // ---------- navigation ----------

    private class Loaded(
        val folder: FolderRef, val items: Items, val columns: List<Column>, val rows: IntArray,
        val path: String, val sortId: Int, val ascending: Boolean,
    )

    private fun load(f: FolderRef, prefix: String, flat: Boolean, sort: Pair<Int, Boolean>?): Loaded {
        f.engine.folderLoad(f.handle, flat)
        val a = f.engine.folderItems(f.handle)
        @Suppress("UNCHECKED_CAST")
        val items = Items(a[0] as Array<String>, a[1] as Array<String>?, a[2] as ByteArray, a[3] as LongArray)
        val c = f.engine.folderColumns(f.handle).toList().chunked(4).map { Column(it[0].toInt(), it[2] == "1", it[1].toInt(), it[3]) }
        val saved = restoreColumns(f.type, c)
        val s = sort ?: saved
        return Loaded(f, items, c, sorted(f, items, s.first, s.second), if (f.isFs) f.path else prefix + f.path, s.first, s.second)
    }

    private fun sorted(f: FolderRef, items: Items, id: Int, ascending: Boolean): IntArray {
        val order = f.engine.folderSort(f.handle, id, ascending) ?: IntArray(items.size) { it }
        val visible = if (app.settings.showHidden || !f.isFs) order.toList() else order.filter { !items.has(it, ItemFlags.HIDDEN) }
        val dots = app.settings.showDots && (!f.isFs || f.path != "/")
        return (if (dots) listOf(PARENT) + visible else visible).toIntArray()
    }

    /** Path of archive file for paths in archive */
    private fun prefixFor(levels: List<ArcLevel>): String {
        val s = StringBuilder()
        for (l in levels) {
            s.append(l.parent.path)
            s.append(l.itemName).append('/')
        }
        return s.toString()
    }

    /**
     * It shows new folder. [ref] is owned by the panel after that call.
     * The current folder isn't changed, if there is an error.
     */
    suspend fun setFolder(
        ref: FolderRef, newLevels: List<ArcLevel> = levels.toList(), focusName: String? = null,
        position: ListPosition? = null,
    ) {
        isLoading = true
        val gen = ++generation
        try {
            val flat = if (ref.isFs) flatFs else flatArc
            val l = withContext(Dispatchers.IO) {
                try {
                    load(ref, prefixFor(newLevels), flat, null)
                } catch (e: Throwable) {
                    ref.release()
                    throw e
                }
            }
            if (gen != generation) { ref.release(); return }
            val old = folder
            folder = ref
            if (levels.toList() != newLevels) { levels.clear(); levels.addAll(newLevels) }
            apply(l)
            selected = emptySet()
            selectMode = false
            focused = if (focusName == null) NONE else l.items.names.indexOf(focusName).let { if (it < 0) NONE else it }
            val row = position?.index ?: if (focused == NONE) 0 else maxOf(0, rows.indexOf(focused) - 3)
            listState = LazyListState(row, position?.offset ?: 0)
            gridState = LazyGridState(row, position?.offset ?: 0)
            isRoot = ref.engine !== app.engine
            withContext(Dispatchers.IO) { old?.release() }
            if (!isBrowser) app.panelChanged(this)
        } finally {
            if (gen == generation) isLoading = false
        }
    }

    private fun apply(l: Loaded) {
        items = l.items
        rows = l.rows
        columns = l.columns
        sortId = l.sortId
        sortAscending = l.ascending
        path = l.path
        resetTexts()
    }

    /** It reads the folder again. Selection is saved by names. */
    suspend fun refresh(focusName: String? = null, selectFocus: Boolean = false) {
        val f = folder ?: return
        val gen = ++generation
        val names = selected.mapTo(HashSet()) { items.relPath(it) }
        val oldFocus = focusName ?: if (focused >= 0 && focused < items.size) items.relPath(focused) else null
        try {
            val l = withContext(Dispatchers.IO) { load(f, prefixFor(levels), isFlat, sortId to sortAscending) }
            if (gen != generation) return
            val columnsOld = columns
            apply(l)
            if (columnsOld.size == columns.size) columns = columnsOld
            if (names.isEmpty() && oldFocus == null) { selected = emptySet(); focused = NONE; return }
            val s = HashSet<Int>()
            var focus = NONE
            for (i in 0 until items.size) {
                val n = items.relPath(i)
                if (n in names) s.add(i)
                if (n == oldFocus) focus = i
            }
            if (selectFocus && focus != NONE) s.add(focus)
            selected = s
            focused = focus
            if (s.isEmpty()) selectMode = false
            if (focusName != null && focus != NONE) {
                val row = rows.indexOf(focus)
                val visible = listState.layoutInfo.visibleItemsInfo
                if (row >= 0 && visible.none { it.index == row }) {
                    listState.requestScrollToItem(maxOf(0, row - 3))
                    gridState.requestScrollToItem(maxOf(0, row - 3))
                }
            }
        } catch (e: EngineException) {
            // the folder was deleted, or the storage was disconnected
            if (f.isFs) app.openExistingParent(this, f.path) else throw e
        }
    }

    suspend fun sort(id: Int, toggle: Boolean = true) {
        val f = folder ?: return
        val column = columns.firstOrNull { it.id == id }
        sortAscending = when {
            id == sortId && toggle -> !sortAscending
            // as in 7-Zip: big sizes and new files are first
            else -> !(id == PROP_SIZE || id == PROP_PACK_SIZE || id in DATE_PROPS || column?.isNumber == true)
        }
        sortId = id
        rows = withContext(Dispatchers.IO) { sorted(f, items, id, sortAscending) }
        saveColumns()
    }

    /** Sizes of folders were calculated */
    suspend fun reloadSizes() {
        val f = folder ?: return
        val a = withContext(Dispatchers.IO) { f.engine.folderItems(f.handle) }
        @Suppress("UNCHECKED_CAST")
        items = Items(a[0] as Array<String>, a[1] as Array<String>?, a[2] as ByteArray, a[3] as LongArray)
        resetTexts()
    }

    /** Settings of the list were changed */
    suspend fun updateRows() {
        val f = folder ?: return
        rows = withContext(Dispatchers.IO) { sorted(f, items, sortId, sortAscending) }
        resetTexts()
    }

    // ---------- columns ----------

    fun showColumn(c: Column, visible: Boolean) {
        c.visible = visible
        resetTexts()
        saveColumns()
    }

    fun saveColumns() {
        val f = folder ?: return
        if (isBrowser) return
        val o = JSONObject().put("sort", sortId).put("asc", sortAscending)
        val a = JSONArray()
        for (c in columns) a.put(JSONArray().put(c.id).put(c.width).put(c.visible))
        app.settings.saveColumns(f.type, o.put("columns", a).toString())
    }

    private fun restoreColumns(type: String, list: List<Column>): Pair<Int, Boolean> {
        for (c in list) {
            c.width = when {
                c.id == PROP_NAME -> 0 // the width is calculated from width of the screen
                c.id in DATE_PROPS -> 128
                c.id == PROP_SIZE || c.id == PROP_PACK_SIZE -> 88
                else -> 100
            }
        }
        val o = runCatching { JSONObject(app.settings.columns(type)) }.getOrNull() ?: return PROP_NAME to true
        val a = o.optJSONArray("columns") ?: JSONArray()
        for (i in 0 until a.length()) {
            val x = a.optJSONArray(i) ?: continue
            val c = list.firstOrNull { it.id == x.optInt(0) } ?: continue
            c.width = x.optInt(1).coerceIn(0, 2000)
            c.visible = x.optBoolean(2, true) || c.id == PROP_NAME
        }
        return o.optInt("sort", PROP_NAME) to o.optBoolean("asc", true)
    }

    // ---------- status bar ----------

    /** 4 fields as in 7-Zip */
    fun statusTexts(): List<String> {
        val ops = operated()
        return listOf(
            Lang.format(Ids.IDS_N_SELECTED_ITEMS, "${ops.size} / ${items.size}"),
            if (ops.isEmpty()) "" else formatSize(ops.sumOf { maxOf(0, items.sizes[it]) }),
            if (ops.isEmpty() || focused !in selected) "" else formatSize(maxOf(0, items.sizes[focused])),
            if (ops.isEmpty() || focused !in selected) "" else text(focused, PROP_MTIME),
        )
    }

    fun release() {
        folder?.release()
        folder = null
        levels.forEach { it.parent.release() }
        levels.clear()
    }

    companion object {
        const val PARENT = -1
        const val NONE = -2
        const val PROP_NAME = 4
        const val PROP_EXTENSION = 5
        const val PROP_SIZE = 7
        const val PROP_PACK_SIZE = 8
        const val PROP_CTIME = 10
        const val PROP_ATIME = 11
        const val PROP_MTIME = 12
        const val PROP_CHANGE_TIME = 98
        const val PROP_COMMENT = 28
        const val PROP_CRC = 19
        val DATE_PROPS = setOf(PROP_CTIME, PROP_ATIME, PROP_MTIME, PROP_CHANGE_TIME)
        private const val CHUNK = 64

        /** "1 234 567" */
        fun formatSize(v: Long): String {
            val s = v.toString()
            val r = StringBuilder()
            s.forEachIndexed { i, c ->
                if (i > 0 && (s.length - i) % 3 == 0) r.append(' ')
                r.append(c)
            }
            return r.toString()
        }
    }
}
