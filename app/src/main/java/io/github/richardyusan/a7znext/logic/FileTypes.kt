package io.github.richardyusan.a7znext.logic

import android.webkit.MimeTypeMap
import java.util.Locale

/** Types of files by extension */
object FileTypes {
    fun ext(name: String): String {
        val dot = name.lastIndexOf('.')
        return if (dot < 0 || dot == name.length - 1) "" else name.substring(dot + 1).lowercase(Locale.ROOT)
    }

    /** 7-Zip starts these files in another program. It doesn't try to open them as archives. */
    private val START = (
        "exe bat ps1 com lnk chm msi doc dot xls ppt pps wps wpt wks xlr wdb vsd pub " +
            "docx docm dotx dotm xlsx xlsm xltx xltm xlsb xps xlam pptx pptm potx potm ppam ppsx ppsm vsdx xsn mpp msg dwf " +
            "flv swf epub odt ods odp wb3 pdf ps mp3 m4a ogg opus flac wav mp4 mkv webm avi mov 3gp apk"
        ).split(' ').toSet()

    private val IMAGE = "jpg jpeg jfif png gif webp bmp heic heif avif ico svg".split(' ').toSet()

    private val TEXT = (
        "txt log md markdown rst csv tsv ini cfg conf config properties prop toml yaml yml json json5 jsonc xml xsd xsl xslt " +
            "htm html xhtml xht css scss sass less js mjs cjs jsx ts tsx vue svelte php phtml asp aspx jsp " +
            "c h cc cpp cxx hpp hxx inl m mm cs java kt kts groovy gradle scala swift go rs dart zig d pas vb vbs " +
            "py pyw pyi rb pl pm lua tcl r jl ex exs erl hs lhs ml mli clj cljs lisp el scm " +
            "sh bash zsh fish bat cmd ps1 awk sed asm s mak mk cmake dockerfile " +
            "sql srt vtt ass sub lrc tex bib diff patch rc reg inf nfo smali pro aidl plist strings po pot svg " +
            "csproj vcproj vcxproj sln dsp dsw gitignore gitattributes editorconfig env lst list m3u m3u8 pls ttt service desktop"
        ).split(' ').toSet()

    private val TEXT_NAMES = setOf(
        "makefile", "dockerfile", "readme", "license", "copying", "changelog", "authors", "todo", "cmakelists.txt",
        "gradlew", "hosts", "fstab", "build.prop", ".bashrc", ".profile", ".gitignore",
    )

    private val AUDIO = "mp3 m4a aac ogg opus flac wav wma amr mid midi".split(' ').toSet()
    private val VIDEO = "mp4 mkv webm avi mov 3gp wmv flv mpg mpeg ts m4v".split(' ').toSet()

    /** Icons of types from 7-Zip: extension -> text on icon */
    private val ARCHIVE = (
        "7z zip rar 001 cab iso xz txz lzma tar cpio bz2 bzip2 tbz2 tbz gz gzip tgz tpz z taz lzh lha rpm deb arj vhd vhdx " +
            "wim swm esd fat ntfs dmg hfs xar squashfs apfs zst tzst jar run ext ext2 ext3 ext4 img vdi vmdk qcow qcow2 " +
            "lz4 br xpi ear war aar apks xapk apkm obb"
        ).split(' ').toSet()

    fun isAlwaysStart(name: String) = ext(name) in START
    fun isImage(name: String) = ext(name) in IMAGE
    fun isText(name: String) = ext(name) in TEXT || name.lowercase(Locale.ROOT) in TEXT_NAMES
    fun isArchive(name: String) = ext(name) in ARCHIVE
    fun isAudio(name: String) = ext(name) in AUDIO
    fun isVideo(name: String) = ext(name) in VIDEO

    fun mime(name: String): String {
        val e = ext(name)
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(e) ?: when {
            isText(name) -> "text/plain"
            e == "7z" -> "application/x-7z-compressed"
            else -> "application/octet-stream"
        }
    }

    fun commonMime(names: List<String>): String {
        val list = names.map(::mime).distinct()
        if (list.size == 1) return list[0]
        val top = list.map { it.substringBefore('/') }.distinct()
        return if (top.size == 1) top[0] + "/*" else "*/*"
    }
}
