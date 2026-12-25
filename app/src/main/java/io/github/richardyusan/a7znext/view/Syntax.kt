package io.github.richardyusan.a7znext.view

import io.github.richardyusan.a7znext.logic.FileTypes
import java.util.Locale

/** Kinds of tokens */
object Tok {
    const val TEXT = 0
    const val KEYWORD = 1
    const val COMMENT = 2
    const val STRING = 3
    const val NUMBER = 4
    const val OPERATOR = 5
    const val FUNCTION = 6
    const val TYPE = 7
    const val ANNOTATION = 8
    const val TAG = 9
    const val ATTRIBUTE = 10
    const val VALUE = 11
    const val HEADER = 12
    const val ADDED = 13
    const val REMOVED = 14

    /** "{" and "}" are used for blocks of code. The color is same as for [OPERATOR] */
    const val OPEN = 15
    const val CLOSE = 16
}

/** List of tokens of a line: start column and kind. A token ends at the start of the next token. */
class Tokens {
    val list = ArrayList<Long>()
    fun add(start: Int, kind: Int) {
        val last = list.lastOrNull()
        if (last != null) {
            if ((last shr 8).toInt() == start) { list[list.size - 1] = pack(start, kind); return }
            if ((last and 0xFF).toInt() == kind && kind < Tok.OPEN) return
        }
        list += pack(start, kind)
    }

    companion object {
        private fun pack(start: Int, kind: Int) = (start.toLong() shl 8) or kind.toLong()
        fun start(t: Long) = (t shr 8).toInt()
        fun kind(t: Long) = (t and 0xFF).toInt()
    }
}

/** Highlighting of code. The state is the state of lexer at the end of line. 0 is the initial state. */
abstract class Syntax(val name: String, val lineComment: String? = null, val keywords: Set<String> = emptySet()) {
    abstract fun tokenize(s: CharSequence, state: Int, out: Tokens): Int
    open val indentAfter: String get() = "{(["

    companion object {
        private fun words(s: String) = s.split(' ', '\n').filter { it.isNotEmpty() }.toSet()

        val PLAIN: Syntax = object : Syntax("Text") {
            override fun tokenize(s: CharSequence, state: Int, out: Tokens): Int { out.add(0, Tok.TEXT); return 0 }
            override val indentAfter get() = ""
        }

        private const val C_WORDS = "break case char const continue default do double else enum extern float for goto if inline int long register return " +
            "short signed sizeof static struct switch typedef union unsigned void volatile while"
        private const val CPP_WORDS = " alignas alignof and asm auto bool catch class concept const_cast constexpr co_await co_return co_yield decltype " +
            "delete dynamic_cast explicit export false final friend mutable namespace new noexcept not nullptr operator or override private " +
            "protected public reinterpret_cast requires static_assert static_cast template this thread_local throw true try typeid typename using virtual " +
            "wchar_t NULL"

        val C = CodeSyntax("C/C++", "//", "/*", "*/", words(C_WORDS + CPP_WORDS), preprocessor = '#')
        val JAVA = CodeSyntax("Java", "//", "/*", "*/", words(
            "abstract assert boolean break byte case catch char class const continue default do double else enum extends final finally float for " +
                "goto if implements import instanceof int interface long native new package private protected public record return sealed short static " +
                "strictfp super switch synchronized this throw throws transient try var void volatile while yield true false null permits"), annotation = '@', triple = listOf("\"\"\""))
        val KOTLIN = CodeSyntax("Kotlin", "//", "/*", "*/", words(
            "abstract actual annotation as break by catch class companion const constructor continue crossinline data delegate do dynamic else enum " +
                "expect external false final finally for fun get if import in infix init inline inner interface internal is lateinit noinline null " +
                "object open operator out override package private protected public reified return sealed set super suspend tailrec this throw true " +
                "try typealias typeof val value var vararg when where while"), annotation = '@', triple = listOf("\"\"\""))
        val CSHARP = CodeSyntax("C#", "//", "/*", "*/", words(
            "abstract as async await base bool break byte case catch char checked class const continue decimal default delegate do double else enum event " +
                "explicit extern false finally fixed float for foreach get goto if implicit in int interface internal is lock long namespace new null " +
                "object operator out override params partial private protected public readonly record ref return sbyte sealed set short sizeof stackalloc " +
                "static string struct switch this throw true try typeof uint ulong unchecked unsafe ushort using var virtual void volatile where while yield"), preprocessor = '#')
        val JS = CodeSyntax("JavaScript", "//", "/*", "*/", words(
            "abstract any as async await boolean break case catch class const constructor continue debugger declare default delete do else enum export " +
                "extends false finally for from function get if implements import in instanceof interface keyof let namespace never new null number of " +
                "private protected public readonly return set static string super switch symbol this throw true try type typeof undefined unknown var " +
                "void while with yield NaN Infinity"), quotes = "\"'", triple = listOf("`"), annotation = '@')
        val GO = CodeSyntax("Go", "//", "/*", "*/", words(
            "append bool break byte cap case chan close complex const continue copy default defer delete else error fallthrough false float32 float64 " +
                "for func go goto if import int int16 int32 int64 int8 interface iota len make map new nil package panic print println range recover " +
                "return rune select string struct switch true type uint uint16 uint32 uint64 uint8 uintptr var"), triple = listOf("`"))
        val RUST = CodeSyntax("Rust", "//", "/*", "*/", words(
            "as async await bool box break char const continue crate dyn else enum extern f32 f64 false fn for i128 i16 i32 i64 i8 if impl in isize let " +
                "loop macro_rules match mod move mut pub ref return self Self static str struct super trait true type u128 u16 u32 u64 u8 union unsafe " +
                "use usize where while"), quotes = "\"", annotation = '#')
        val SWIFT = CodeSyntax("Swift", "//", "/*", "*/", words(
            "Any actor as associatedtype async await break case catch class continue convenience default defer deinit do else enum extension fallthrough " +
                "false fileprivate final for func guard if import in indirect init inout internal is lazy let mutating nil nonmutating open operator " +
                "optional override private protocol public repeat required rethrows return self Self set some static struct subscript super switch throw " +
                "throws true try typealias unowned var weak where while"), quotes = "\"", annotation = '@', triple = listOf("\"\"\""))
        val DART = CodeSyntax("Dart", "//", "/*", "*/", words(
            "abstract as assert async await bool break case catch class const continue covariant default deferred do double dynamic else enum export " +
                "extends extension external factory false final finally for Function get if implements import in int interface is late library List Map " +
                "mixin new null num on operator part required rethrow return sealed set static String super switch sync this throw true try typedef var " +
                "void when while with yield"), annotation = '@', triple = listOf("\"\"\"", "'''"))
        val PHP = CodeSyntax("PHP", "//", "/*", "*/", words(
            "abstract and array as break callable case catch class clone const continue declare default do echo else elseif empty enum extends false " +
                "final finally fn for foreach function global goto if implements include include_once instanceof insteadof interface isset list match " +
                "namespace new null or print private protected public readonly require require_once return self static string switch this throw trait true " +
                "try unset use var while xor yield int float bool void"), hashComment = true, variable = '$')
        val PYTHON = object : CodeSyntax("Python", "#", null, null, words(
            "and as assert async await break case class continue def del elif else except False finally for from global if import in is lambda match None " +
                "nonlocal not or pass raise return self True try while with yield print len range int str float list dict set tuple bool open"),
            annotation = '@', triple = listOf("\"\"\"", "'''")) {
            override val indentAfter get() = "{([:"
        }
        val RUBY = CodeSyntax("Ruby", "#", null, null, words(
            "alias and begin break case class def defined do else elsif end ensure false for if in module next nil not or puts redo require rescue retry " +
                "return self super then true undef unless until when while yield attr_accessor attr_reader attr_writer"), variable = '@')
        val PERL = CodeSyntax("Perl", "#", null, null, words(
            "and cmp do each else elsif eq for foreach ge gt if keys last le local lt my ne next no not or our package print push qw redo require return " +
                "say shift sub undef unless until use values while xor"), variable = '$')
        val SHELL = CodeSyntax("Shell", "#", null, null, words(
            "alias break case cd continue declare do done echo elif else esac eval exec exit export false fi for function if in local printf read " +
                "readonly return select set shift source test then trap true typeset unset until while sudo su mount cat ls rm cp mv mkdir chmod chown grep sed awk"),
            variable = '$', wordChars = "-")
        val POWERSHELL = CodeSyntax("PowerShell", "#", "<#", "#>", words(
            "begin break catch class continue data do dynamicparam else elseif end enum exit filter finally for foreach from function if in param " +
                "process return switch throw trap try until using while"), variable = '$', wordChars = "-", ignoreCase = true)
        val BATCH = object : Syntax("Batch", "rem ") {
            private val list = words("assoc call cd choice cls copy del dir do echo else endlocal erase exist exit for goto if in md mkdir move not off on pause " +
                "popd pushd rd ren rename rmdir set setlocal shift start title type xcopy")

            override fun tokenize(s: CharSequence, state: Int, out: Tokens): Int {
                val t = s.trimStart()
                if (t.startsWith("::") || t.startsWith("rem ", true) || t.startsWith("@rem ", true)) { out.add(0, Tok.COMMENT); return 0 }
                if (t.startsWith(":")) { out.add(0, Tok.FUNCTION); return 0 }
                var i = 0
                while (i < s.length) {
                    val c = s[i]
                    val start = i++
                    when {
                        c.isLetter() -> {
                            while (i < s.length && s[i].isLetterOrDigit()) i++
                            out.add(start, if (s.substring(start, i).lowercase(Locale.ROOT) in list) Tok.KEYWORD else Tok.TEXT)
                        }
                        c == '%' || c == '!' -> {
                            val e = s.indexOf(c, i)
                            if (e > 0 && s.subSequence(i, e).all { it.isLetterOrDigit() || it in "_~:=-," }) i = e + 1
                            out.add(start, Tok.ANNOTATION)
                        }
                        c == '"' -> { i = s.indexOf('"', i).let { if (it < 0) s.length else it + 1 }; out.add(start, Tok.STRING) }
                        c in "&|<>()=@" -> out.add(start, Tok.OPERATOR)
                        else -> out.add(start, Tok.TEXT)
                    }
                }
                return 0
            }
        }
        val SQL = CodeSyntax("SQL", "--", "/*", "*/", words(
            "add all alter and as asc autoincrement begin between bigint blob boolean by cascade case char check column commit constraint create cross " +
                "date datetime decimal default delete desc distinct drop else end exists float foreign from full group having if in index inner insert " +
                "int integer into is join key left like limit not null numeric offset on or order outer primary references replace right rollback select " +
                "set table text then timestamp top transaction trigger truncate union unique update values varchar view when where with"), ignoreCase = true)
        val LUA = CodeSyntax("Lua", "--", "--[[", "]]", words(
            "and break do else elseif end false for function goto if in local nil not or repeat return then true until while print pairs ipairs require"))
        val CSS = CssSyntax()
        val JSON = CodeSyntax("JSON", "//", "/*", "*/", setOf("true", "false", "null"), isJson = true)
        val YAML = ConfigSyntax("YAML", "#", ':')
        val INI = ConfigSyntax("INI", "#", '=')
        val TOML = ConfigSyntax("TOML", "#", '=')
        val XML = XmlSyntax("XML", false)
        val HTML = XmlSyntax("HTML", true)
        val MARKDOWN = MarkdownSyntax()
        val DIFF = DiffSyntax()
        val GRADLE = CodeSyntax("Gradle", "//", "/*", "*/", JAVA.keywords + words("def in as trait implementation api apply plugin plugins id dependencies android task"), triple = listOf("\"\"\"", "'''"))
        val SMALI = CodeSyntax("Smali", "#", null, null, words(
            "public private protected static final constructor const const-string invoke-virtual invoke-static invoke-direct invoke-interface invoke-super " +
                "move-result move-result-object return-void return return-object iget iput sget sput new-instance goto check-cast"),
            variable = '.', wordChars = "-", quotes = "\"")
        val MAKE = CodeSyntax("Makefile", "#", null, null, words(
            "define endef ifeq ifneq ifdef ifndef else endif include override export unexport all clean install function endfunction macro endmacro " +
                "foreach endforeach if elseif set project add_library add_executable target_link_libraries"), variable = '$')

        val ALL = listOf(
            PLAIN, BATCH, C, CSHARP, CSS, DART, DIFF, GO, GRADLE, HTML, INI, JAVA, JS, JSON, KOTLIN, LUA, MAKE, MARKDOWN,
            PERL, PHP, POWERSHELL, PYTHON, RUBY, RUST, SHELL, SMALI, SQL, SWIFT, TOML, XML, YAML,
        )

        fun find(fileName: String, firstLine: String = ""): Syntax {
            val name = fileName.lowercase(Locale.ROOT)
            val res = when (FileTypes.ext(name)) {
                "c", "h", "cc", "cpp", "cxx", "hpp", "hxx", "inl", "m", "mm", "aidl" -> C
                "java" -> JAVA
                "kt", "kts" -> KOTLIN
                "cs" -> CSHARP
                "js", "mjs", "cjs", "jsx", "ts", "tsx" -> JS
                "go" -> GO
                "rs" -> RUST
                "swift" -> SWIFT
                "dart" -> DART
                "php", "phtml" -> PHP
                "py", "pyw", "pyi" -> PYTHON
                "rb" -> RUBY
                "pl", "pm" -> PERL
                "sh", "bash", "zsh", "fish" -> SHELL
                "ps1" -> POWERSHELL
                "bat", "cmd" -> BATCH
                "sql" -> SQL
                "lua" -> LUA
                "css", "scss", "sass", "less" -> CSS
                "json", "json5", "jsonc" -> JSON
                "yaml", "yml" -> YAML
                "ini", "cfg", "conf", "config", "properties", "prop", "inf", "reg", "env", "editorconfig", "desktop", "service", "gitconfig", "rc" -> INI
                "toml" -> TOML
                "xml", "xsd", "xsl", "xslt", "svg", "plist", "csproj", "vcxproj", "vcproj" -> XML
                "html", "htm", "xhtml", "xht", "vue", "svelte", "asp", "aspx", "jsp" -> HTML
                "md", "markdown" -> MARKDOWN
                "diff", "patch" -> DIFF
                "gradle", "groovy", "scala" -> GRADLE
                "smali" -> SMALI
                "mk", "mak", "cmake" -> MAKE
                else -> null
            }
            if (res != null) return res
            return when {
                name in setOf("makefile", "dockerfile", "cmakelists.txt") -> MAKE
                name in setOf("gradlew", ".bashrc", ".profile", ".zshrc") -> SHELL
                name == "build.prop" || name == "hosts" -> INI
                firstLine.startsWith("#!") -> when {
                    "python" in firstLine -> PYTHON
                    "perl" in firstLine -> PERL
                    "ruby" in firstLine -> RUBY
                    "node" in firstLine -> JS
                    else -> SHELL
                }
                firstLine.trimStart().startsWith("<?xml") -> XML
                firstLine.trimStart().startsWith("<!doctype html", true) -> HTML
                else -> PLAIN
            }
        }
    }
}

private fun CharSequence.has(s: String, at: Int): Boolean {
    if (at + s.length > length) return false
    for (i in s.indices) if (this[at + i] != s[i]) return false
    return true
}

/** Syntax that is similar to C */
open class CodeSyntax(
    name: String,
    lineComment: String?,
    private val open: String?,
    private val close: String?,
    keywords: Set<String>,
    private val quotes: String = "\"'",
    /** strings with several lines */
    private val triple: List<String> = emptyList(),
    private val preprocessor: Char? = null,
    private val annotation: Char? = null,
    private val variable: Char? = null,
    private val hashComment: Boolean = false,
    private val wordChars: String = "",
    private val ignoreCase: Boolean = false,
    private val isJson: Boolean = false,
) : Syntax(name, lineComment, keywords) {

    // states: 0 - code, 1 - comment, 2 + k - multiline string number k

    override fun tokenize(s: CharSequence, state: Int, out: Tokens): Int {
        val n = s.length
        var i = 0
        if (state != 0) {
            val end = if (state == 1) close!! else triple[state - 2]
            out.add(0, if (state == 1) Tok.COMMENT else Tok.STRING)
            val e = find(s, end, 0, state != 1)
            if (e < 0) return state
            i = e
        }
        if (preprocessor != null && state == 0) {
            val k = s.indexOfFirst { !it.isWhitespace() }
            if (k >= 0 && s[k] == preprocessor) {
                i = k + 1
                while (i < n && (s[i].isLetter() || s[i] == ' ')) { if (s[i] == ' ' && i > k + 1) break; i++ }
                out.add(0, Tok.ANNOTATION)
                if (s.substring(k + 1, i).trim() == "include") { out.add(i, Tok.STRING); return 0 }
            }
        }
        while (i < n) {
            val c = s[i]
            val start = i
            if (open != null && s.has(open, i)) {
                out.add(start, Tok.COMMENT)
                val e = find(s, close!!, i + open.length, false)
                if (e < 0) return 1
                i = e
                continue
            }
            if (lineComment != null && s.has(lineComment, i) && (lineComment != "#" || isCommentStart(s, i)) || hashComment && c == '#') {
                out.add(start, Tok.COMMENT)
                return 0
            }
            val t = triple.indexOfFirst { s.has(it, i) }
            if (t >= 0) {
                out.add(start, Tok.STRING)
                val e = find(s, triple[t], i + triple[t].length, true)
                if (e < 0) return 2 + t
                i = e
                continue
            }
            i++
            if (c in quotes) {
                while (i < n && s[i] != c) i += if (s[i] == '\\') 2 else 1
                i = minOf(i + 1, n)
                var k = i
                while (k < n && s[k] == ' ') k++
                out.add(start, if (isJson && k < n && s[k] == ':') Tok.ATTRIBUTE else Tok.STRING)
                continue
            }
            if (c.isLetter() || c == '_' || c == variable || c == annotation && i < n && (s[i].isLetter() || s[i] == '[')) {
                if (c == '$' && i < n && s[i] == '{') i++
                while (i < n && (s[i].isLetterOrDigit() || s[i] == '_' || s[i] in wordChars)) i++
                if (c == variable) {
                    if (c == '$' && i < n && s[i - 1] == '{') i = s.indexOf('}', i).let { if (it < 0) n else it + 1 }
                    out.add(start, if (i > start + 1) Tok.ATTRIBUTE else Tok.TEXT)
                    continue
                }
                if (c == annotation) { out.add(start, Tok.ANNOTATION); continue }
                var word = s.substring(start, i)
                if (ignoreCase) word = word.lowercase(Locale.ROOT)
                out.add(
                    start, when {
                        word in keywords -> Tok.KEYWORD
                        i < n && s[i] == '(' -> Tok.FUNCTION
                        c.isUpperCase() && word.any { it.isLowerCase() } -> Tok.TYPE
                        else -> Tok.TEXT
                    },
                )
                continue
            }
            if (c in '0'..'9') {
                while (i < n && (s[i].isLetterOrDigit() || s[i] == '_' || s[i] == '.' && i + 1 < n && s[i + 1] in '0'..'9')) i++
                out.add(start, Tok.NUMBER)
                continue
            }
            out.add(start, when (c) {
                '{' -> Tok.OPEN
                '}' -> Tok.CLOSE
                ' ', '\t' -> Tok.TEXT
                else -> if (c.code < 128) Tok.OPERATOR else Tok.TEXT
            })
        }
        return 0
    }

    /** "$#" and "a#b" aren't comments in shell */
    private fun isCommentStart(s: CharSequence, i: Int) = i == 0 || s[i - 1].isWhitespace() || s[i - 1] in ";(){}[],:\"'"

    /** position after the end mark, or -1 */
    private fun find(s: CharSequence, mark: String, from: Int, escapes: Boolean): Int {
        var i = from
        while (i < s.length) {
            if (escapes && s[i] == '\\') { i += 2; continue }
            if (s.has(mark, i)) return i + mark.length
            i++
        }
        return -1
    }
}

class CssSyntax : Syntax("CSS") {
    // bit 0 - comment, other bits: level of braces
    override fun tokenize(s: CharSequence, state: Int, out: Tokens): Int {
        var level = state shr 1
        var comment = state and 1 != 0
        var i = 0
        var isValue = false
        if (s.isEmpty()) return state
        while (i < s.length) {
            val start = i
            if (comment || s.has("/*", i)) {
                out.add(start, Tok.COMMENT)
                val e = s.indexOf("*/", if (comment) i else i + 2)
                comment = e < 0
                if (comment) break
                i = e + 2
                continue
            }
            if (s.has("//", i) && (i == 0 || s[i - 1] != ':')) { out.add(start, Tok.COMMENT); break }
            val c = s[i++]
            when {
                c == '{' -> { level++; isValue = false; out.add(start, Tok.OPEN) }
                c == '}' -> { level = maxOf(0, level - 1); isValue = false; out.add(start, Tok.CLOSE) }
                c == ':' && level > 0 -> { isValue = true; out.add(start, Tok.OPERATOR) }
                c == ';' || c == ',' || c == '(' || c == ')' -> { if (c == ';') isValue = false; out.add(start, Tok.OPERATOR) }
                c == '"' || c == '\'' -> { i = s.indexOf(c, i).let { if (it < 0) s.length else it + 1 }; out.add(start, Tok.STRING) }
                c == '@' || c == '$' -> { while (i < s.length && (s[i].isLetterOrDigit() || s[i] == '-')) i++; out.add(start, Tok.ANNOTATION) }
                c.isDigit() || c == '#' && isValue -> { while (i < s.length && (s[i].isLetterOrDigit() || s[i] in ".%")) i++; out.add(start, Tok.NUMBER) }
                c.isLetter() || c in "-_.#" -> {
                    while (i < s.length && (s[i].isLetterOrDigit() || s[i] in "-_")) i++
                    out.add(start, if (level == 0) Tok.TAG else if (isValue) Tok.TEXT else Tok.ATTRIBUTE)
                }
                else -> out.add(start, Tok.TEXT)
            }
        }
        return level * 2 + if (comment) 1 else 0
    }
}

/** key = value, key: value */
class ConfigSyntax(name: String, comment: String, private val separator: Char) : Syntax(name, comment) {
    override val indentAfter get() = if (separator == ':') ":" else ""

    override fun tokenize(s: CharSequence, state: Int, out: Tokens): Int {
        val first = s.indexOfFirst { !it.isWhitespace() }
        if (first < 0) { out.add(0, Tok.TEXT); return 0 }
        val c = s[first]
        if (c == '#' || c == ';' && separator == '=') { out.add(0, Tok.COMMENT); return 0 }
        if (c == '[' && separator == '=') { out.add(0, Tok.HEADER); return 0 }
        var i = 0
        val sep = if (separator == ':') {
            var k = s.indexOf(':')
            while (k >= 0 && k + 1 < s.length && s[k + 1] != ' ') k = s.indexOf(':', k + 1)
            k
        } else s.indexOf('=').let { e -> if (e >= 0) e else if (name == "INI") s.indexOf(':') else -1 }
        if (sep >= 0) {
            out.add(0, Tok.ATTRIBUTE)
            out.add(sep, Tok.OPERATOR)
            i = sep + 1
        }
        while (i < s.length) {
            val start = i
            val x = s[i++]
            when {
                x == '#' && separator == ':' && (start == 0 || s[start - 1] == ' ') || x == '#' && name == "TOML" -> { out.add(start, Tok.COMMENT); return 0 }
                x == '"' || x == '\'' && (start == 0 || !s[start - 1].isLetter()) -> {
                    while (i < s.length && s[i] != x) i += if (s[i] == '\\') 2 else 1
                    i = minOf(i + 1, s.length)
                    out.add(start, Tok.STRING)
                }
                x.isLetterOrDigit() -> {
                    while (i < s.length && (s[i].isLetterOrDigit() || s[i] in "._-")) i++
                    val w = s.substring(start, i)
                    out.add(start, if (w.lowercase() in BOOL) Tok.KEYWORD else if (w[0].isDigit() && w.all { it.isLetterOrDigit() || it in ".x" }) Tok.NUMBER else Tok.VALUE)
                }
                x in "-[]{},&*|>" -> out.add(start, Tok.OPERATOR)
                else -> out.add(start, Tok.TEXT)
            }
        }
        return 0
    }

    private companion object { val BOOL = setOf("true", "false", "yes", "no", "on", "off", "null") }
}

class XmlSyntax(name: String, private val html: Boolean) : Syntax(name) {
    // states: 0 - text, 1 - comment, 2 - in tag, 3/4 - in value with " or ', 5 - CDATA,
    // SCRIPT + state of JS, STYLE + state of CSS; IN_SCRIPT, IN_STYLE - flags for the tag
    override val indentAfter get() = ""

    override fun tokenize(s: CharSequence, state: Int, out: Tokens): Int {
        var st = state and 0xFF
        var flags = state and (IN_SCRIPT or IN_STYLE)
        var i = 0
        if (state and (SCRIPT or STYLE) != 0) {
            val isScript = state and SCRIPT != 0
            val end = s.indexOf(if (isScript) "</script" else "</style", 0, true)
            val inner = Tokens()
            val text = if (end < 0) s else s.subSequence(0, end)
            val syntax: Syntax = if (isScript) JS else CSS
            val next = syntax.tokenize(text, state and 0xFF, inner)
            for (t in inner.list) out.add(Tokens.start(t), Tokens.kind(t))
            if (end < 0) return (if (isScript) SCRIPT else STYLE) or (next and 0xFF)
            i = end
            st = 0
            flags = 0
        }
        if (s.isEmpty()) return state
        while (i < s.length) {
            val start = i
            when (st) {
                1, 5 -> {
                    out.add(start, if (st == 1) Tok.COMMENT else Tok.STRING)
                    val mark = if (st == 1) "-->" else "]]>"
                    val e = s.indexOf(mark, i)
                    if (e < 0) return st
                    i = e + 3
                    st = 0
                }
                3, 4 -> {
                    out.add(start, Tok.VALUE)
                    val e = s.indexOf(if (st == 3) '"' else '\'', i)
                    if (e < 0) return st or flags
                    i = e + 1
                    st = 2
                }
                2 -> {
                    val c = s[i++]
                    when {
                        c == '>' -> {
                            out.add(start, Tok.TAG)
                            val isEmpty = start > 0 && s[start - 1] == '/'
                            st = 0
                            if (html && flags != 0 && !isEmpty) {
                                val f = flags
                                flags = 0
                                val rest = tokenizeRest(s, i, if (f == IN_SCRIPT) SCRIPT else STYLE, out)
                                if (rest >= 0) return rest
                                i = -rest - 1
                            }
                        }
                        c == '"' || c == '\'' -> { out.add(start, Tok.VALUE); st = if (c == '"') 3 else 4 }
                        c == '/' || c == '?' -> out.add(start, Tok.TAG)
                        c == '=' -> out.add(start, Tok.OPERATOR)
                        c.isWhitespace() -> out.add(start, Tok.TEXT)
                        else -> {
                            while (i < s.length && !s[i].isWhitespace() && s[i] !in "=>/\"'") i++
                            out.add(start, Tok.ATTRIBUTE)
                        }
                    }
                }
                else -> {
                    if (s.has("<!--", i)) { st = 1; out.add(start, Tok.COMMENT); i += 4; continue }
                    if (s.has("<![CDATA[", i)) { st = 5; out.add(start, Tok.STRING); i += 9; continue }
                    val c = s[i++]
                    if (c == '<' && i < s.length && (s[i].isLetter() || s[i] in "/!?")) {
                        i++
                        while (i < s.length && !s[i].isWhitespace() && s[i] !in "/>") i++
                        out.add(start, Tok.TAG)
                        val tag = s.substring(start + 1, i).lowercase()
                        flags = if (!html) 0 else if (tag == "script") IN_SCRIPT else if (tag == "style") IN_STYLE else 0
                        st = 2
                    } else if (c == '&') {
                        val e = s.indexOf(';', i)
                        if (e in i..i + 10) i = e + 1
                        out.add(start, Tok.ANNOTATION)
                    } else out.add(start, Tok.TEXT)
                }
            }
        }
        return st or if (st == 2 || st == 3 || st == 4) flags else 0
    }

    /** Text after <script>. It returns new state, or -(position of the end tag) - 1 */
    private fun tokenizeRest(s: CharSequence, from: Int, mode: Int, out: Tokens): Int {
        val end = s.indexOf(if (mode == SCRIPT) "</script" else "</style", from, true)
        val syntax: Syntax = if (mode == SCRIPT) JS else CSS
        val inner = Tokens()
        val next = syntax.tokenize(s.subSequence(from, if (end < 0) s.length else end), 0, inner)
        if (from < s.length) for (t in inner.list) out.add(from + Tokens.start(t), Tokens.kind(t))
        return if (end < 0) mode or (next and 0xFF) else -end - 1
    }

    private companion object {
        const val IN_SCRIPT = 0x100
        const val IN_STYLE = 0x200
        const val SCRIPT = 0x400
        const val STYLE = 0x800
    }
}

class MarkdownSyntax : Syntax("Markdown") {
    override val indentAfter get() = ""

    override fun tokenize(s: CharSequence, state: Int, out: Tokens): Int {
        val t = s.trimStart()
        if (t.startsWith("```") || t.startsWith("~~~")) { out.add(0, Tok.STRING); return 1 - state }
        if (state == 1) { out.add(0, Tok.STRING); return 1 }
        if (t.startsWith("#")) { out.add(0, Tok.HEADER); return 0 }
        if (t.startsWith(">")) { out.add(0, Tok.COMMENT); return 0 }
        var i = 0
        val first = s.length - t.length
        while (i < s.length) {
            val start = i
            val c = s[i++]
            when {
                start == first && (c in "-*+" && i < s.length && s[i] == ' ') -> out.add(start, Tok.KEYWORD)
                c == '`' -> { i = s.indexOf('`', i).let { if (it < 0) s.length else it + 1 }; out.add(start, Tok.STRING) }
                c == '*' || c == '_' && (start == 0 || !s[start - 1].isLetterOrDigit()) -> {
                    val mark = if (i < s.length && s[i] == c) "$c$c" else "$c"
                    val e = s.indexOf(mark, start + mark.length)
                    if (e > 0) i = e + mark.length
                    out.add(start, if (e > 0) Tok.TYPE else Tok.TEXT)
                }
                c == '[' || c == '!' && i < s.length && s[i] == '[' -> {
                    val e = s.indexOf("](", i)
                    val e2 = if (e < 0) -1 else s.indexOf(')', e)
                    if (e2 > 0) { out.add(start, Tok.FUNCTION); out.add(e + 1, Tok.VALUE); i = e2 + 1 } else out.add(start, Tok.TEXT)
                }
                else -> out.add(start, Tok.TEXT)
            }
        }
        return 0
    }
}

class DiffSyntax : Syntax("Diff") {
    override val indentAfter get() = ""
    override fun tokenize(s: CharSequence, state: Int, out: Tokens): Int {
        out.add(0, when {
            s.startsWith("+++") || s.startsWith("---") || s.startsWith("diff ") || s.startsWith("index ") -> Tok.HEADER
            s.startsWith("@@") -> Tok.ANNOTATION
            s.startsWith("+") -> Tok.ADDED
            s.startsWith("-") -> Tok.REMOVED
            else -> Tok.TEXT
        })
        return 0
    }
}
