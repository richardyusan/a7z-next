package io.github.richardyusan.a7znext.view

import android.os.Bundle
import io.github.rosemoe.sora.lang.EmptyLanguage
import io.github.rosemoe.sora.lang.analysis.AnalyzeManager
import io.github.rosemoe.sora.lang.analysis.AsyncIncrementalAnalyzeManager
import io.github.rosemoe.sora.lang.analysis.IncrementalAnalyzeManager.LineTokenizeResult
import io.github.rosemoe.sora.lang.completion.CompletionHelper
import io.github.rosemoe.sora.lang.completion.CompletionPublisher
import io.github.rosemoe.sora.lang.completion.IdentifierAutoComplete
import io.github.rosemoe.sora.lang.smartEnter.NewlineHandleResult
import io.github.rosemoe.sora.lang.smartEnter.NewlineHandler
import io.github.rosemoe.sora.lang.styling.CodeBlock
import io.github.rosemoe.sora.lang.styling.Span
import io.github.rosemoe.sora.lang.styling.SpanFactory
import io.github.rosemoe.sora.lang.styling.Styles
import io.github.rosemoe.sora.lang.styling.TextStyle
import io.github.rosemoe.sora.text.CharPosition
import io.github.rosemoe.sora.text.Content
import io.github.rosemoe.sora.text.ContentReference
import io.github.rosemoe.sora.widget.SymbolPairMatch
import io.github.rosemoe.sora.widget.schemes.EditorColorScheme

/** Connection of [Syntax] with the editor */
class EditorLanguage(private val syntax: Syntax, private val tabSize: Int) : EmptyLanguage() {
    private val analyzer = Analyzer(syntax)
    private val completion = IdentifierAutoComplete(syntax.keywords.toTypedArray())

    override fun getAnalyzeManager(): AnalyzeManager = analyzer

    override fun getSymbolPairs(): SymbolPairMatch =
        if (syntax === Syntax.PLAIN || syntax === Syntax.MARKDOWN) SymbolPairMatch() else SymbolPairMatch.DefaultSymbolPairs()

    override fun useTab() = syntax === Syntax.MAKE || syntax === Syntax.GO

    override fun getIndentAdvance(content: ContentReference, line: Int, column: Int): Int {
        val s = content.getLine(line).let { it.substring(0, minOf(column, it.length)) }.trimEnd()
        return if (s.isNotEmpty() && s.last() in syntax.indentAfter) tabSize else 0
    }

    /** "{|}": the closing bracket is moved to its own line */
    private val brackets = object : NewlineHandler {
        override fun matchesRequirement(text: Content, position: CharPosition, style: Styles?): Boolean {
            val s = text.getLineString(position.line)
            val c = position.column
            return c in 1 until s.length && (s[c - 1] == '{' && s[c] == '}' || s[c - 1] == '[' && s[c] == ']' || s[c - 1] == '(' && s[c] == ')') &&
                syntax.indentAfter.isNotEmpty()
        }

        override fun handleNewline(text: Content, position: CharPosition, style: Styles?, tabSize: Int): NewlineHandleResult {
            val indent = text.getLineString(position.line).takeWhile { it == ' ' || it == '\t' }
            val end = "\n" + indent
            val inner = if (useTab()) "\t" else " ".repeat(tabSize)
            return NewlineHandleResult("\n" + indent + inner + end, end.length)
        }
    }

    override fun getNewlineHandlers(): Array<NewlineHandler> = arrayOf(brackets)

    override fun requireAutoComplete(content: ContentReference, position: CharPosition, publisher: CompletionPublisher, extra: Bundle) {
        if (syntax === Syntax.PLAIN || syntax === Syntax.MARKDOWN) return
        val prefix = CompletionHelper.computePrefix(content, position) { it.isLetterOrDigit() || it == '_' }
        if (prefix.length < 2 || prefix[0].isDigit()) return
        val ids = IdentifierAutoComplete.DisposableIdentifiers()
        ids.beginBuilding()
        val lines = maxOf(0, position.line - 1500) until minOf(content.lineCount, position.line + 1500)
        val found = HashSet<String>()
        for (k in lines) {
            val s = content.getLine(k)
            if (s.length > 2000) continue
            var i = 0
            while (i < s.length) {
                if (!s[i].isLetter() && s[i] != '_') { i++; continue }
                val start = i
                while (i < s.length && (s[i].isLetterOrDigit() || s[i] == '_')) i++
                // the word that is typed now isn't an identifier
                if (i - start > 2 && !(k == position.line && position.column in start..i)) found += s.substring(start, i)
            }
        }
        for (s in found) if (s !in syntax.keywords) ids.addIdentifier(s)
        ids.finishBuilding()
        completion.requireAutoComplete(content, position, prefix, publisher, ids)
    }

    override fun destroy() = analyzer.destroy()
}

private class Analyzer(private val syntax: Syntax) : AsyncIncrementalAnalyzeManager<Int, Long>() {
    override fun getInitialState() = 0
    override fun stateEquals(a: Int, b: Int) = a == b

    override fun tokenizeLine(line: CharSequence, state: Int, lineIndex: Int): LineTokenizeResult<Int, Long> {
        val out = Tokens()
        out.add(0, Tok.TEXT)
        // colors of very long lines are too slow
        val next = if (line.length > MAX_LINE) state else syntax.tokenize(line, state, out)
        return LineTokenizeResult(next, out.list)
    }

    override fun generateSpansForLine(tokens: LineTokenizeResult<Int, Long>): List<Span> =
        tokens.tokens.map { SpanFactory.obtain(Tokens.start(it), STYLES[Tokens.kind(it)]) }

    override fun computeBlocks(text: Content, delegate: CodeBlockAnalyzeDelegate): List<CodeBlock> {
        val stack = ArrayDeque<CodeBlock>()
        val res = ArrayList<CodeBlock>()
        var maxSwitch = 0
        var current = 0
        for (line in 0 until text.lineCount) {
            if (delegate.isCancelled) break
            val tokens = getState(line)?.tokens ?: continue
            for (t in tokens) when (Tokens.kind(t)) {
                Tok.OPEN -> {
                    if (stack.isEmpty()) { maxSwitch = maxOf(maxSwitch, current); current = 0 }
                    current++
                    stack.addLast(CodeBlock().apply { startLine = line; startColumn = Tokens.start(t) })
                }
                Tok.CLOSE -> stack.removeLastOrNull()?.let {
                    it.endLine = line
                    it.endColumn = Tokens.start(t)
                    if (it.startLine != it.endLine) res += it
                }
            }
        }
        delegate.setSuppressSwitch(maxOf(maxSwitch, current) + 10)
        return res
    }

    private companion object {
        const val MAX_LINE = 5000
        val STYLES = LongArray(17).also { a ->
            fun set(kind: Int, color: Int, bold: Boolean = false, italic: Boolean = false) {
                a[kind] = TextStyle.makeStyle(color, 0, bold, italic, false)
            }
            set(Tok.TEXT, EditorColorScheme.TEXT_NORMAL)
            set(Tok.KEYWORD, EditorColorScheme.KEYWORD, bold = true)
            set(Tok.COMMENT, EditorColorScheme.COMMENT, italic = true)
            set(Tok.STRING, EditorColorScheme.LITERAL)
            set(Tok.NUMBER, EditorColorScheme.IDENTIFIER_VAR)
            set(Tok.OPERATOR, EditorColorScheme.OPERATOR)
            set(Tok.FUNCTION, EditorColorScheme.FUNCTION_NAME)
            set(Tok.TYPE, EditorColorScheme.IDENTIFIER_NAME)
            set(Tok.ANNOTATION, EditorColorScheme.ANNOTATION)
            set(Tok.TAG, EditorColorScheme.HTML_TAG)
            set(Tok.ATTRIBUTE, EditorColorScheme.ATTRIBUTE_NAME)
            set(Tok.VALUE, EditorColorScheme.ATTRIBUTE_VALUE)
            set(Tok.HEADER, EditorColorScheme.KEYWORD, bold = true)
            set(Tok.ADDED, EditorColorScheme.LITERAL)
            set(Tok.REMOVED, EditorColorScheme.HTML_TAG)
            set(Tok.OPEN, EditorColorScheme.OPERATOR)
            set(Tok.CLOSE, EditorColorScheme.OPERATOR)
        }
    }
}
