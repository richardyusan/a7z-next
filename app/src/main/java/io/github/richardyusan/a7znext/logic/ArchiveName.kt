package io.github.richardyusan.a7znext.logic

import io.github.richardyusan.a7znext.engine.Engine

/** Rules of names from ArchiveName.cpp and PanelMenu.cpp of 7-Zip */
object ArchiveName {
    private val NEW_ARC_EXTS = setOf("7z", "zip", "tar", "wim")
    private val HASH_EXTS = setOf("sha256")

    /** IsItArcExt() */
    private val ARC_EXTS = setOf("7z", "bz2", "gz", "rar", "zip")

    /** Name of new archive without extension */
    fun create(paths: List<String>, engine: Engine, isDir: Boolean, isHash: Boolean = false): String {
        var name = "Archive"
        if (paths.size == 1) {
            name = paths[0].trimEnd('/').substringAfterLast('/')
            if (!isDir && !isHash) {
                val dot = name.indexOf('.')
                if (dot > 0 && name.indexOf('.', dot + 1) < 0) name = name.substring(0, dot)
            }
        } else if (paths.size > 1) {
            // the name of parent folder
            val dir = paths[0].substringBeforeLast('/', "").substringAfterLast('/')
            if (dir.isNotEmpty()) name = dir
        }
        name = engine.correctName(name).ifEmpty { "Archive" }

        // the archive must not have the name of a file that is compressed: "name.7z" -> "name_1.7z"
        val exts = if (isHash) HASH_EXTS else NEW_ARC_EXTS
        val ids = HashSet<Int>()
        var isSimpleAllowed = true
        for (path in paths) {
            val s = path.trimEnd('/').substringAfterLast('/')
            if (!s.startsWith(name)) continue
            val tail = s.substring(name.length)
            val dot = tail.lastIndexOf('.')
            if (dot < 0 || tail.substring(dot + 1).lowercase() !in exts) continue
            val n = tail.substring(0, dot)
            if (n.isEmpty()) isSimpleAllowed = false
            else if (n.startsWith("_")) n.substring(1).toIntOrNull()?.let { ids += it }
        }
        if (!isSimpleAllowed) {
            var k = 2
            while (k in ids) k++
            name += "_$k"
        }
        return name
    }

    /** GetSubFolderNameForExtract(): "file.7z" -> "file", "file" -> "file~" */
    fun subFolder(arcName: String): String {
        var dot = arcName.lastIndexOf('.')
        if (dot < 0) return "$arcName~"
        var res = arcName.substring(0, dot)
        val ext = arcName.substring(dot + 1).lowercase()
        dot = res.lastIndexOf('.')
        if (dot > 0) {
            val ext2 = res.substring(dot + 1).lowercase()
            if (ext == "001" && ext2 in ARC_EXTS || ext == "rar" && ext2 in setOf("part1", "part01", "part001")) res = res.substring(0, dot)
        }
        return res.trimEnd()
    }
}
