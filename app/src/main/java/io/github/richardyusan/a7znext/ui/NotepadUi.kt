package io.github.richardyusan.a7znext.ui

import android.graphics.Typeface
import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.richardyusan.a7znext.lang.Ids
import io.github.richardyusan.a7znext.lang.Lang
import io.github.richardyusan.a7znext.lang.tr
import io.github.richardyusan.a7znext.logic.App
import io.github.richardyusan.a7znext.logic.InputDialog
import io.github.richardyusan.a7znext.logic.copyText
import io.github.richardyusan.a7znext.logic.startViewer
import io.github.richardyusan.a7znext.view.EditorLanguage
import io.github.richardyusan.a7znext.view.LineEnd
import io.github.richardyusan.a7znext.view.Notepad
import io.github.richardyusan.a7znext.view.Syntax
import io.github.richardyusan.a7znext.view.TextCodec
import io.github.rosemoe.sora.event.ContentChangeEvent
import io.github.rosemoe.sora.event.PublishSearchResultEvent
import io.github.rosemoe.sora.event.SelectionChangeEvent
import io.github.rosemoe.sora.event.TextSizeChangeEvent
import io.github.rosemoe.sora.widget.CodeEditor
import io.github.rosemoe.sora.widget.EditorSearcher
import io.github.rosemoe.sora.widget.SelectionMovement
import io.github.rosemoe.sora.widget.schemes.EditorColorScheme
import java.util.regex.PatternSyntaxException

/** Colors of the editor for the current theme */
private class Colors(private val l: Look) : EditorColorScheme(l.isDark) {
    override fun applyDefault() {
        super.applyDefault()
        // this function is called by the constructor of the base class too
        @Suppress("SENSELESS_COMPARISON")
        if (l == null) return
        fun set(id: Int, light: Long, dark: Long) = setColor(id, (if (l.isDark) dark else light).toInt())
        fun set(id: Int, c: Color) = setColor(id, c.toArgb())
        set(WHOLE_BACKGROUND, l.field)
        set(TEXT_NORMAL, l.text)
        set(LINE_NUMBER_BACKGROUND, l.window)
        set(LINE_NUMBER, l.dimText.copy(alpha = .7f))
        set(LINE_NUMBER_CURRENT, l.accent)
        set(LINE_DIVIDER, l.border)
        set(CURRENT_LINE, l.accent.copy(alpha = .09f))
        set(SELECTED_TEXT_BACKGROUND, l.accent.copy(alpha = .32f))
        set(SELECTION_INSERT, l.accent)
        set(SELECTION_HANDLE, l.accent)
        set(MATCHED_TEXT_BACKGROUND, 0x66FFD54F, 0x66B28704)
        set(BLOCK_LINE, l.border)
        set(BLOCK_LINE_CURRENT, l.accent.copy(alpha = .6f))
        set(SCROLL_BAR_THUMB, l.dimText.copy(alpha = .4f))
        set(SCROLL_BAR_THUMB_PRESSED, l.accent)
        set(HIGHLIGHTED_DELIMITERS_FOREGROUND, l.accent)
        set(COMPLETION_WND_BACKGROUND, l.card)
        set(COMPLETION_WND_CORNER, l.border)
        set(COMPLETION_WND_ITEM_CURRENT, l.selection)
        set(COMPLETION_WND_TEXT_PRIMARY, l.text)
        set(COMPLETION_WND_TEXT_SECONDARY, l.dimText)
        set(COMPLETION_WND_TEXT_MATCHED, l.accent)
        set(TEXT_ACTION_WINDOW_BACKGROUND, l.card)
        set(TEXT_ACTION_WINDOW_ICON_COLOR, l.text)
        set(NON_PRINTABLE_CHAR, l.dimText.copy(alpha = .5f))

        set(KEYWORD, 0xFF8B2FB8, 0xFFD28CF0)
        set(COMMENT, 0xFF6B7F6B, 0xFF7F9A84)
        set(LITERAL, 0xFF1F7A33, 0xFF9CCC7C)
        set(OPERATOR, 0xFF4A5568, 0xFFABB2C4)
        set(IDENTIFIER_VAR, 0xFFB4550A, 0xFFE6A565)   // numbers
        set(IDENTIFIER_NAME, 0xFF9A6A00, 0xFFE9C46A)  // types
        set(FUNCTION_NAME, 0xFF1F5FBF, 0xFF74B0FF)
        set(ANNOTATION, 0xFF8A6D00, 0xFFD9B84A)
        set(HTML_TAG, 0xFFC62839, 0xFFF07F86)
        set(ATTRIBUTE_NAME, 0xFF9A5B00, 0xFFE0A060)
        set(ATTRIBUTE_VALUE, 0xFF1F7A33, 0xFF9CCC7C)
    }
}

/** Actions of the notepad with the editor */
private class Editing(private val app: App, private val d: Notepad, private val editor: CodeEditor) {
    val view get() = editor

    fun undo() = editor.undo()
    fun redo() = editor.redo()

    fun insert(s: String) {
        if (d.isReadOnly) return
        when (s) {
            "\t" -> if (editor.cursor.isSelected) editor.indentSelection() else editor.indentOrCommitTab()
            // brackets and quotes: the cursor or the selected text is between them
            "()", "{}", "[]", "\"\"", "''", "``", "<>" -> {
                val c = editor.cursor
                if (c.isSelected) {
                    val text = editor.text.substring(c.left, c.right)
                    editor.commitText(s.take(1) + text + s.takeLast(1), false)
                } else editor.insertText(s, 1)
            }
            else -> editor.insertText(s, s.length)
        }
    }

    fun move(m: SelectionMovement) = editor.moveSelection(m)

    fun search(): Boolean {
        val searcher = editor.searcher
        if (d.findText.isEmpty() || !d.showFind) {
            searcher.stopSearch()
            d.matches = ""
            return false
        }
        val type = if (d.regex) EditorSearcher.SearchOptions.TYPE_REGULAR_EXPRESSION else if (d.wholeWord) EditorSearcher.SearchOptions.TYPE_WHOLE_WORD else EditorSearcher.SearchOptions.TYPE_NORMAL
        return try {
            searcher.search(d.findText, EditorSearcher.SearchOptions(type, !d.matchCase))
            true
        } catch (_: PatternSyntaxException) {
            searcher.stopSearch()
            d.matches = "?"
            false
        }
    }

    fun updateMatches() {
        val s = editor.searcher
        if (!s.hasQuery()) { d.matches = ""; return }
        val n = s.matchedPositionCount
        val i = s.currentMatchedPositionIndex
        d.matches = if (i >= 0) "${i + 1} / $n" else "$n"
    }

    fun next(forward: Boolean) {
        val s = editor.searcher
        if (!s.hasQuery() && !search()) return
        if (forward) s.gotoNext() else s.gotoPrevious()
        updateMatches()
    }

    fun replace(all: Boolean) {
        val s = editor.searcher
        if (d.isReadOnly || !s.hasQuery() || s.matchedPositionCount == 0) return
        if (all) s.replaceAll(d.replaceText)
        else if (s.isMatchedPositionSelected) s.replaceCurrentMatch(d.replaceText)
        else s.gotoNext()
    }

    fun goToLine() = app.launch {
        val s = app.show(InputDialog(tr("Go to line"), tr("Line number") + " (1 - ${editor.lineCount})", "${d.line + 1}")) ?: return@launch
        val n = s.trim().toIntOrNull() ?: return@launch
        editor.jumpToLine((n - 1).coerceIn(0, editor.lineCount - 1))
    }

    /** "Ctrl + /" */
    fun toggleComment() {
        if (d.isReadOnly) return
        val mark = d.syntax.lineComment ?: return
        val text = editor.text
        val c = editor.cursor
        val first = c.leftLine
        val last = if (c.rightLine > first && c.rightColumn == 0) c.rightLine - 1 else c.rightLine
        val used = (first..last).filter { text.getLineString(it).isNotBlank() }
        if (used.isEmpty()) return
        val remove = used.all { text.getLineString(it).trimStart().startsWith(mark) }
        val indent = used.minOf { k -> text.getLineString(k).let { s -> s.length - s.trimStart().length } }
        text.beginBatchEdit()
        try {
            for (k in used) {
                val s = text.getLineString(k)
                if (remove) {
                    val at = s.length - s.trimStart().length
                    val end = at + mark.length
                    text.delete(k, at, k, if (end < s.length && s[end] == ' ') end + 1 else end)
                } else text.insert(k, indent, "$mark ")
            }
        } finally {
            text.endBatchEdit()
        }
    }

    fun deleteLine() {
        if (d.isReadOnly) return
        val text = editor.text
        val c = editor.cursor
        val first = c.leftLine
        val last = c.rightLine
        if (last + 1 < text.lineCount) text.delete(first, 0, last + 1, 0)
        else if (first > 0) text.delete(first - 1, text.getColumnCount(first - 1), last, text.getColumnCount(last))
        else text.delete(0, 0, last, text.getColumnCount(last))
    }

    /** It moves the current line or the selected lines */
    fun moveLines(down: Boolean) {
        if (d.isReadOnly) return
        val text = editor.text
        val c = editor.cursor
        val first = c.leftLine
        val last = c.rightLine
        val col1 = c.leftColumn
        val col2 = c.rightColumn
        if (if (down) last + 1 >= text.lineCount else first == 0) return
        val from = if (down) first else first - 1
        val to = if (down) last + 1 else last
        val lines = (from..to).map { text.getLineString(it) }
        val res = if (down) listOf(lines.last()) + lines.dropLast(1) else lines.drop(1) + lines.first()
        text.beginBatchEdit()
        try { text.replace(from, 0, to, text.getColumnCount(to), res.joinToString("\n")) } finally { text.endBatchEdit() }
        val shift = if (down) 1 else -1
        editor.setSelectionRegion(first + shift, col1, last + shift, col2)
    }

    fun preview() {
        val s = editor.text.toString()
        d.preview = if (s.trimStart().startsWith("<svg", true) || s.contains("<svg") && !s.contains("<html", true))
            "<html><body style=\"margin:0;display:flex;align-items:center;justify-content:center;height:100vh\">$s</body></html>" else s
    }

    val canPreview get() = d.syntax.name.let { it == "HTML" || it == "XML" && d.name.endsWith(".svg", true) }
}

@Composable
fun NotepadUi(app: App, d: Notepad) {
    val l = look
    val s = app.settings
    var editing by remember { mutableStateOf<Editing?>(null) }
    var menu by remember { mutableStateOf(false) }
    ScreenFrame((if (d.isModified) "● " else "") + d.name, d::back, actions = {
        if (d.preview == null) {
            SmallIconButton(Icons.Undo, tr("Undo"), size = 42.dp, enabled = d.canUndo && !d.isReadOnly) { editing?.undo() }
            SmallIconButton(Icons.Redo, tr("Redo"), size = 42.dp, enabled = d.canRedo && !d.isReadOnly) { editing?.redo() }
            SmallIconButton(Icons.Search, tr("Find"), size = 42.dp) { d.showFind = !d.showFind }
            SmallIconButton(Icons.Save, tr("Save"), size = 42.dp, tint = if (d.isModified) l.accent else l.dimText, enabled = d.isModified && d.canEdit) { app.launch { d.save() } }
            Box {
                SmallIconButton(Icons.More, tr("Menu"), size = 42.dp) { menu = true }
                PopupMenu(menu, { menu = false }) { editing?.let { notepadMenu(app, d, it) } ?: emptyList() }
            }
        }
    }) {
        val html = d.preview
        if (html != null) { PreviewUi(html, Modifier.weight(1f).fillMaxWidth()); return@ScreenFrame }
        if (d.showFind) FindBar(d, editing)
        if (d.isBinary || d.isPart) Text(
            if (d.isBinary) tr("Binary file: read only") else tr("The file is too big. Only the first part is shown: read only"),
            Modifier.fillMaxWidth().background(l.selection).padding(horizontal = 14.dp, vertical = 8.dp), color = l.text, fontSize = 13.sp,
        )
        HorizontalDivider(color = l.border)
        val colors = remember(l) { Colors(l) }
        AndroidView(
            { context ->
                CodeEditor(context).apply {
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    typefaceText = Typeface.MONOSPACE
                    typefaceLineNumber = Typeface.MONOSPACE
                    isLigatureEnabled = false
                    props.stickyScroll = false
                    setPinLineNumber(true)
                    val e = Editing(app, d, this)
                    subscribeAlways(ContentChangeEvent::class.java) { event ->
                        d.canUndo = canUndo()
                        d.canRedo = canRedo()
                        d.lineCount = lineCount
                        if (event.action != ContentChangeEvent.ACTION_SET_NEW_TEXT) d.isModified = true
                    }
                    subscribeAlways(SelectionChangeEvent::class.java) {
                        d.line = cursor.rightLine
                        d.column = cursor.rightColumn
                        d.selectedLength = cursor.right - cursor.left
                    }
                    subscribeAlways(PublishSearchResultEvent::class.java) { e.updateMatches() }
                    subscribeAlways(TextSizeChangeEvent::class.java) { event ->
                        s.editorFontSize = (event.newTextSize / resources.displayMetrics.scaledDensity).toInt().coerceIn(8, 40)
                    }
                    d.getText = { text.toString() }
                    editing = e
                }
            },
            Modifier.weight(1f).fillMaxWidth(), onRelease = { it.release() },
        ) { }
        val editor = editing?.view
        if (editor != null) {
            LaunchedEffect(colors) { editor.colorScheme = colors }
            LaunchedEffect(d.textVersion) { editor.setText(d.text); d.lineCount = editor.lineCount; d.canUndo = false; d.canRedo = false }
            LaunchedEffect(d.syntax, s.editorTabSize) { editor.tabWidth = s.editorTabSize; editor.setEditorLanguage(EditorLanguage(d.syntax, s.editorTabSize)) }
            LaunchedEffect(s.editorWordWrap) { editor.isWordwrap = s.editorWordWrap }
            LaunchedEffect(d.isReadOnly) { editor.isEditable = !d.isReadOnly }
            LaunchedEffect(s.editorFontSize) {
                val now = editor.textSizePx / editor.resources.displayMetrics.scaledDensity
                if (now.toInt() != s.editorFontSize) editor.setTextSize(s.editorFontSize.toFloat())
            }
            LaunchedEffect(d.showFind, d.findText, d.matchCase, d.wholeWord, d.regex) { editing?.search() }
        }
        if (!d.isReadOnly) SymbolBar(d, editing)
        StatusLine(d, app, editing)
    }
}

@Composable
private fun SymbolBar(d: Notepad, e: Editing?) {
    val l = look
    HorizontalDivider(color = l.border)
    Row(Modifier.fillMaxWidth().height(44.dp).background(l.card).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
        @Composable
        fun key(text: String, wide: Boolean = false, action: () -> Unit) = Box(
            Modifier.fillMaxHeight().widthIn(min = if (wide) 52.dp else 40.dp).clickable(onClick = action), contentAlignment = Alignment.Center,
        ) { Text(text, color = l.text, fontSize = if (wide) 13.sp else 18.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Medium) }
        key("Tab", true) { e?.insert("\t") }
        key("←") { e?.move(SelectionMovement.LEFT) }
        key("→") { e?.move(SelectionMovement.RIGHT) }
        key("↑") { e?.move(SelectionMovement.UP) }
        key("↓") { e?.move(SelectionMovement.DOWN) }
        for (x in listOf("{}", "()", "[]", "<>", "\"\"", "''")) key(x) { e?.insert(x) }
        for (x in listOf(";", ":", ",", ".", "=", "/", "\\", "|", "&", "!", "?", "+", "-", "*", "_", "#", "$", "%", "@", "~", "^", "`")) key(x) { e?.insert(x) }
        key("Home", true) { e?.move(SelectionMovement.LINE_START) }
        key("End", true) { e?.move(SelectionMovement.LINE_END) }
    }
}

@Composable
private fun StatusLine(d: Notepad, app: App, e: Editing?) {
    val l = look
    HorizontalDivider(color = l.border)
    Row(Modifier.fillMaxWidth().height(36.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        @Composable
        fun cell(text: String, items: (() -> List<MenuItem?>)? = null, action: () -> Unit = {}) = Box {
            var open by remember { mutableStateOf(false) }
            Box(
                Modifier.fillMaxHeight().clip(l.smallShape).clickable { if (items != null) open = true else action() }.padding(horizontal = 9.dp), contentAlignment = Alignment.Center,
            ) { Text(text, color = l.dimText, fontSize = 13.sp, maxLines = 1) }
            if (items != null) PopupMenu(open, { open = false }, items)
        }
        cell("${d.line + 1}:${d.column + 1}" + (if (d.selectedLength > 0) " (${d.selectedLength})" else "") + " / ${d.lineCount}") { e?.goToLine() }
        cell(d.syntax.name, { syntaxMenu(d) })
        cell(d.encoding.name, { encodingMenu(app, d, false) })
        cell(d.lineEnd.title, { lineEndMenu(d) })
        cell(if (d.isReadOnly) tr("Read only") else tr("Edit")) { if (d.canEdit) d.isReadOnly = !d.isReadOnly }
    }
}

@Composable
private fun FindBar(d: Notepad, e: Editing?) {
    val l = look
    Column(Modifier.fillMaxWidth().background(l.card).padding(horizontal = 8.dp, vertical = 6.dp), Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Field(d.findText, { d.findText = it }, Modifier.weight(1f), onDone = { e?.next(true) }, placeholder = tr("Find"))
            Text(d.matches, Modifier.padding(horizontal = 8.dp), color = l.dimText, fontSize = 13.sp)
            SmallIconButton(Icons.Up, tr("Previous"), size = 40.dp) { e?.next(false) }
            SmallIconButton(Icons.ChevronDown, tr("Next"), size = 40.dp) { e?.next(true) }
            SmallIconButton(Icons.Close, Lang[Ids.IDS_CLOSE], size = 40.dp) { d.showFind = false }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            @Composable
            fun toggle(text: String, on: Boolean, set: (Boolean) -> Unit) = Box(
                Modifier.heightIn(min = 36.dp).widthIn(min = 42.dp).clip(l.smallShape).background(if (on) l.accent else l.window).clickable { set(!on) }.padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center,
            ) { Text(text, color = if (on) l.onAccent else l.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
            toggle("Aa", d.matchCase) { d.matchCase = it }
            toggle("\"ab\"", d.wholeWord) { d.wholeWord = it; if (it) d.regex = false }
            toggle(".*", d.regex) { d.regex = it; if (it) d.wholeWord = false }
            if (!d.isReadOnly) toggle(tr("Replace"), d.showReplace) { d.showReplace = it }
        }
        if (d.showReplace && !d.isReadOnly) Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Field(d.replaceText, { d.replaceText = it }, Modifier.weight(1f), onDone = { e?.replace(false) }, placeholder = tr("Replace with"))
            SimpleButton(tr("Replace")) { e?.replace(false) }
            SimpleButton(tr("All")) { e?.replace(true) }
        }
    }
}

private fun syntaxMenu(d: Notepad) = Syntax.ALL.map { x -> MenuItem(x.name, checked = d.syntax === x) { d.syntax = x } }
private fun encodingMenu(app: App, d: Notepad, reopen: Boolean) = TextCodec.ALL.map { x ->
    MenuItem(x.name, checked = d.encoding.name == x.name, enabled = reopen || d.canEdit) { if (reopen) app.launch { d.reopen(x) } else d.changeEncoding(x) }
}
private fun lineEndMenu(d: Notepad) = LineEnd.entries.map { x ->
    MenuItem(when (x) { LineEnd.LF -> "LF (Linux, Android)"; LineEnd.CRLF -> "CRLF (Windows)"; LineEnd.CR -> "CR (Mac OS 9)" }, checked = d.lineEnd == x, enabled = d.canEdit) { d.changeLineEnd(x) }
}

private fun notepadMenu(app: App, d: Notepad, e: Editing): List<MenuItem?> {
    val s = app.settings
    val edit = !d.isReadOnly
    return listOf(
        MenuItem(tr("Find"), Icons.Search) { d.showFind = true },
        MenuItem(tr("Replace"), Icons.Edit, enabled = edit) { d.showFind = true; d.showReplace = true },
        MenuItem(tr("Go to line")) { e.goToLine() },
        null,
        MenuItem(tr("Duplicate line"), enabled = edit) { e.view.duplicateLine() },
        MenuItem(tr("Delete line"), enabled = edit) { e.deleteLine() },
        MenuItem(tr("Move line up"), enabled = edit) { e.moveLines(false) },
        MenuItem(tr("Move line down"), enabled = edit) { e.moveLines(true) },
        MenuItem(tr("Comment / uncomment"), enabled = edit && d.syntax.lineComment != null) { e.toggleComment() },
        MenuItem(tr("Increase indent"), enabled = edit) { e.view.indentLines(false) },
        MenuItem(tr("Decrease indent"), enabled = edit) { e.view.unindentSelection() },
        null,
        MenuItem(tr("Word wrap"), checked = s.editorWordWrap) { s.editorWordWrap = !s.editorWordWrap },
        MenuItem(tr("Read only"), checked = d.isReadOnly, enabled = d.canEdit) { d.isReadOnly = !d.isReadOnly },
        null,
        MenuItem(tr("Language") + " : " + d.syntax.name, children = syntaxMenu(d)),
        MenuItem(tr("Encoding") + " : " + d.encoding.name, children = encodingMenu(app, d, false)),
        MenuItem(tr("Open with encoding"), children = encodingMenu(app, d, true)),
        MenuItem(tr("Line ends") + " : " + d.lineEnd.title, children = lineEndMenu(d)),
        null,
        MenuItem(tr("Preview"), Icons.Eye, enabled = e.canPreview) { e.preview() },
        MenuItem(tr("Copy all"), Icons.Paste) { app.copyText(d.getText()) },
        MenuItem(Lang[Ids.IDM_OPEN_OUTSIDE], Icons.OpenIn, enabled = java.io.File(d.path).canRead()) { app.launch { app.startViewer(d.path, d.name) } },
    )
}
