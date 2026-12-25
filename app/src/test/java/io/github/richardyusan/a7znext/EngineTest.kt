package io.github.richardyusan.a7znext

import io.github.richardyusan.a7znext.engine.E_ABORT
import io.github.richardyusan.a7znext.engine.Engine
import io.github.richardyusan.a7znext.engine.EngineException
import io.github.richardyusan.a7znext.engine.EngineListener
import io.github.richardyusan.a7znext.engine.FolderOp
import io.github.richardyusan.a7znext.engine.ItemFlags
import io.github.richardyusan.a7znext.engine.Native
import io.github.richardyusan.a7znext.engine.RemoteEngine
import io.github.richardyusan.a7znext.engine.RootServer
import io.github.richardyusan.a7znext.engine.errnoToResult
import io.github.richardyusan.a7znext.lang.Lang
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import java.io.File
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.util.Random
import java.util.zip.ZipFile
import kotlin.concurrent.thread

/** Tests of the 7-Zip engine: directly, and with the protocol that is used for the process with root access. */
@RunWith(Parameterized::class)
class EngineTest(private val mode: String) {
    @get:Rule val temp = TemporaryFolder()
    private lateinit var e: Engine
    private var remote: RemoteEngine? = null
    private lateinit var dir: File
    private lateinit var src: File

    open class Listener(var password: String? = null, var overwrite: Int = 1) : EngineListener {
        var passwordCount = 0
        val overwritten = ArrayList<String>()
        override fun askPassword(): String? { passwordCount++; return password }
        override fun askOverwrite(oldPath: String, oldSize: Long, oldTime: Long, newPath: String, newSize: Long, newTime: Long, newIsFsFile: Boolean): Int {
            synchronized(overwritten) { overwritten += oldPath }
            return overwrite
        }
        override fun askMemory(requiredGB: Int, limitGB: Int, arcPath: String, filePath: String, testMode: Boolean, showRemember: Boolean) = 1 shl 18
    }

    inner class Op(val listener: Listener = Listener()) {
        val handle = e.opNew(listener)
        val messages get() = e.opMessages(handle).toList()
        val pairs get() = e.opPairs(handle).toList().chunked(2).map { it[0] to it[1] }
        val final get() = e.opFinalMessage(handle).toList()
        fun free() = e.opFree(handle)
    }

    private fun <T> op(listener: Listener = Listener(), block: Op.() -> T): T {
        val o = Op(listener)
        try { return o.block() } finally { o.free() }
    }

    @Before
    fun start() {
        assumeTrue("The engine for the computer isn't built", System.getProperty("a7z.engine") != null)
        assertEquals(0, Native.init())
        e = Native
        if (mode == "remote") {
            val toServer = PipedInputStream(1 shl 16)
            val fromServer = PipedInputStream(1 shl 16)
            val out1 = PipedOutputStream(toServer)
            val out2 = PipedOutputStream(fromServer)
            thread(isDaemon = true) { RootServer.serve(toServer, out2, Native) }
            remote = RemoteEngine(fromServer, out1) { }.also { it.connect() }
            e = remote!!.engine
        }
        dir = temp.root
        e.setTempDir(File(dir, "tmp").apply { mkdirs() }.path + "/")
        e.setWorkDir(0, "")
        e.setMemoryLimit(0)
        e.setTimeFormat(1, true)
        val strings = Lang.parse(File("src/main/assets/Lang/en.ttt").readLines().asSequence()).entries.toList()
        e.setLang(strings.map { it.key }.toIntArray(), strings.map { it.value }.toTypedArray(), 0)
        src = File(dir, "src").apply { mkdirs() }
        File(src, "hello.txt").writeText("Hello, 7-Zip!\n".repeat(2000))
        File(src, "folder/sub").mkdirs()
        File(src, "folder/data.bin").writeBytes(ByteArray(300_000).also { Random(1).nextBytes(it) })
        File(src, "folder/sub/наш файл.txt").writeText("unicode name")
        File(src, "folder/sub/файл 日本 émoji 😀.md").writeText("# text")
        File(src, "empty").mkdirs()
        File(src, "zero.dat").createNewFile()
    }

    @After
    fun stop() { remote?.close() }

    // ---------- helpers ----------

    private fun files(root: File): Map<String, String> = root.walkTopDown().filter { it != root }.associate {
        it.relativeTo(root).path to if (it.isDirectory) "dir" else it.readBytes().let { b -> "${b.size}:${b.contentHashCode()}" }
    }

    private val updateOptions = intArrayOf(0, 0, 0, 0, 0, 0, 0, -1, 0)

    private fun compress(
        arc: File, type: String, props: List<String> = emptyList(), volumes: List<String> = emptyList(), password: String = "",
        paths: List<String> = src.listFiles()!!.map { it.path }, sfx: String = "", listener: Listener = Listener(), options: IntArray = updateOptions,
    ) = op(listener) {
        val res = e.opUpdate(handle, arc.path, type, paths.toTypedArray(), props.toTypedArray(), volumes.toTypedArray(), password, sfx, options)
        assertEquals("$type: ${e.errorMessage(res)} $messages $final", 0, res)
        assertEquals("$type $messages", 0, messages.size)
        assertTrue("$arc", arc.exists() || volumes.isNotEmpty())
    }

    private fun extract(arc: File, out: File, password: String? = null, listener: Listener = Listener(), test: Boolean = false, pathMode: Int = 0, overwrite: Int = 1, elim: Int = 0): Pair<Int, List<String>> =
        op(listener) {
            val res = e.opExtract(handle, arrayOf(arc.path), out.path + "/", "", password, test, elim, pathMode, overwrite, emptyArray())
            res to messages
        }

    private fun checkExtract(arc: File, password: String? = null) {
        val out = File(dir, "out_" + arc.name)
        val (res, messages) = extract(arc, out, password)
        assertEquals("$arc $messages", 0, res)
        assertEquals(messages.toString(), 0, messages.size)
        assertEquals(files(src), files(out))
        assertEquals(0, extract(arc, out, password, test = true).first)
    }

    private fun openArc(arc: File, listener: Listener = Listener(), type: String = ""): Long = op(listener) {
        val r = e.opOpen(handle, 0, -1, arc.path, type, "")
        val v = r[0] as LongArray
        assertEquals("${e.errorMessage(v[1].toInt())} ${r[1]}", 0L, v[1])
        v[0]
    }

    @Suppress("UNCHECKED_CAST")
    private fun names(folder: Long, flat: Boolean = false): List<String> {
        val count = e.folderLoad(folder, flat)
        val a = e.folderItems(folder)
        val prefixes = a[1] as Array<String>?
        assertEquals(count, (a[0] as Array<String>).size)
        return (a[0] as Array<String>).mapIndexed { i, s -> (prefixes?.get(i) ?: "") + s }
    }

    // ---------- tests ----------

    @Test
    fun formats() {
        val f = e.formats().toList().chunked(6)
        assertTrue(f.size > 50)
        val out = f.filter { it[5] == "1" }.map { it[0].lowercase() }.toSet()
        assertEquals(setOf("7z", "bzip2", "gzip", "tar", "wim", "xz", "zip", "hash"), out)
        assertTrue(f.any { it[0].startsWith("Rar") })
        assertTrue(e.version().startsWith("26.06"))
        assertTrue(e.ramSize() > 1 shl 28)
        assertNotEquals("", e.errorMessage(errnoToResult(13)))
        assertTrue(e.errorMessage(errnoToResult(2)).contains("No such file", true))
    }

    @Test
    fun compressAndExtract() {
        for (type in listOf("7z", "zip", "tar", "wim")) {
            val arc = File(dir, "a.$type")
            compress(arc, type)
            checkExtract(arc)
        }
        // other programs can read that
        ZipFile(File(dir, "a.zip")).use { z ->
            assertEquals("unicode name", z.getInputStream(z.getEntry("folder/sub/наш файл.txt")).readBytes().decodeToString())
            assertNotNull(z.getEntry("folder/sub/файл 日本 émoji 😀.md"))
        }
        val one = File(src, "hello.txt")
        for ((type, ext) in listOf("gzip" to "gz", "bzip2" to "bz2", "xz" to "xz")) {
            val arc = File(dir, "hello.txt.$ext")
            compress(arc, type, paths = listOf(one.path))
            val out = File(dir, "out_$type")
            assertEquals(0, extract(arc, out).first)
            assertArrayEquals(one.readBytes(), File(out, "hello.txt").readBytes())
        }
        java.util.zip.GZIPInputStream(File(dir, "hello.txt.gz").inputStream()).use { assertArrayEquals(one.readBytes(), it.readBytes()) }
    }

    @Test
    fun methods() {
        // "x" is the level
        val sets = listOf(
            "7z" to listOf("x=9", "0=LZMA2:d=1m", "mt=2"), "7z" to listOf("x=5", "0=PPMd"), "7z" to listOf("x=1", "0=BZip2"),
            "7z" to listOf("x=0"), "7z" to listOf("x=5", "0=LZMA", "s=off"), "zip" to listOf("x=9", "m=Deflate64"), "zip" to listOf("x=5", "m=LZMA"),
            "zip" to listOf("x=0"), "tar" to listOf("m=posix"),
        )
        sets.forEachIndexed { i, (type, props) ->
            val arc = File(dir, "m$i.$type")
            compress(arc, type, props)
            checkExtract(arc)
        }
    }

    @Test
    fun password() {
        val names7z = File(dir, "names.7z")
        compress(names7z, "7z", listOf("he=on"), password = "пароль 1")
        val aes = File(dir, "aes.zip")
        compress(aes, "zip", listOf("em=AES256"), password = "secret")
        checkExtract(names7z, "пароль 1")
        checkExtract(aes, "secret")
        // the password is requested
        val l = Listener("secret")
        assertEquals(0, extract(aes, File(dir, "asked"), null, l).first)
        assertEquals(1, l.passwordCount)
        // wrong password
        val (_, messages) = extract(aes, File(dir, "wrong"), "bad")
        assertTrue(messages.isNotEmpty())
        // the user canceled that
        assertEquals(E_ABORT, extract(aes, File(dir, "canceled"), null, Listener(null)).first)

        val l2 = Listener("пароль 1")
        val f = openArc(names7z, l2)
        assertEquals(1, l2.passwordCount)
        assertEquals("пароль 1", e.folderPassword(f))
        assertEquals(setOf("hello.txt", "folder", "empty", "zero.dat"), names(f).toSet())
        e.folderFree(f)
        op {
            val r = e.opOpen(handle, 0, -1, names7z.path, "", "")
            assertEquals(0L, (r[0] as LongArray)[0])
        }
        op(Listener("bad")) {
            val r = e.opOpen(handle, 0, -1, names7z.path, "", "")
            val v = r[0] as LongArray
            assertEquals(0L, v[0])
            assertEquals("wrong password is marked", 1L, v[2])
        }
    }

    @Test
    fun volumes() {
        val arc = File(dir, "vol.7z")
        compress(arc, "7z", listOf("x=1"), listOf("100k"))
        val parts = dir.listFiles()!!.filter { it.name.startsWith("vol.7z.") }.map { it.name }.sorted()
        assertTrue(parts.toString(), parts.size >= 3 && parts[0] == "vol.7z.001")
        val out = File(dir, "out_vol")
        val r = extract(File(dir, parts[0]), out)
        assertEquals(r.toString(), 0, r.first)
        assertEquals(files(src), files(out))
        val f = openArc(File(dir, parts[0]))
        assertTrue("folder" in names(f))
        e.folderFree(f)
    }

    @Test
    fun overwriteModes() {
        val arc = File(dir, "a.7z")
        compress(arc, "7z")
        val out = File(dir, "o")
        assertEquals(0, extract(arc, out).first)
        File(out, "hello.txt").writeText("changed")
        // ask: 2 - no, 3 - no to all, 4 - rename, 0 - yes
        var l = Listener(overwrite = 3)
        assertEquals(0, extract(arc, out, listener = l, overwrite = 0).first)
        assertEquals(1, l.overwritten.size)
        assertEquals("changed", File(out, "hello.txt").readText())
        l = Listener(overwrite = 4)
        assertEquals(0, extract(arc, out, listener = l, overwrite = 0).first)
        assertTrue(files(out).keys.toString(), File(out, "hello_1.txt").exists())
        l = Listener(overwrite = 5)
        assertEquals(E_ABORT, extract(arc, out, listener = l, overwrite = 0).first)
        assertEquals(0, extract(arc, out, overwrite = 2).first)
        assertEquals("changed", File(out, "hello.txt").readText())
        assertEquals(0, extract(arc, out, overwrite = 1).first)
        assertNotEquals("changed", File(out, "hello.txt").readText())
        // no pathnames
        val flat = File(dir, "flat")
        assertEquals(0, extract(arc, flat, pathMode = 2).first)
        assertTrue(File(flat, "data.bin").exists())
    }

    @Test
    fun folderOfFileSystem() {
        val f = e.folderOpenFs(src.path + "/")
        assertEquals(src.path + "/", e.folderInfo(f)[0])
        val names = names(f)
        assertEquals(setOf("hello.txt", "folder", "empty", "zero.dat"), names.toSet())
        val items = e.folderItems(f)
        val flags = items[2] as ByteArray
        val sizes = items[3] as LongArray
        val k = names.indexOf("hello.txt")
        assertEquals(File(src, "hello.txt").length(), sizes[k])
        assertEquals(0, flags[k].toInt() and ItemFlags.DIR)
        assertEquals(ItemFlags.DIR, flags[names.indexOf("folder")].toInt() and ItemFlags.DIR)
        assertEquals(5, names(f, true).count { !it.endsWith("folder") && !it.endsWith("sub") && !it.endsWith("empty") })

        assertEquals(4, e.folderLoad(f, false))
        val columns = e.folderColumns(f).toList().chunked(4)
        assertTrue(columns.any { it[0] == "4" })
        // name = 4, size = 7, time = 12
        val order = e.folderSort(f, 4, true)!!.map { names[it] }
        assertEquals(listOf("empty", "folder", "hello.txt", "zero.dat"), order)
        assertEquals(listOf("zero.dat", "hello.txt"), e.folderSort(f, 7, true)!!.map { names[it] }.drop(2))
        val texts = e.folderTexts(f, k, intArrayOf(4, 7, 12))!!
        assertEquals("hello.txt", texts[0])
        assertEquals("28000", texts[1].filter { it.isDigit() })
        assertTrue(texts[2], texts[2].startsWith("20"))
        assertEquals(6, e.folderTextsMulti(f, intArrayOf(0, 1), intArrayOf(4, 7, 12))!!.size)

        val sub = e.folderBind(f, names.indexOf("folder"))
        assertEquals(setOf("data.bin", "sub"), names(sub).toSet())
        val parent = e.folderParent(sub)
        assertEquals(src.path + "/", e.folderInfo(parent)[0])
        assertTrue(e.folderProperties(f, intArrayOf(k)).isNotEmpty())
        for (h in listOf(parent, sub, f)) e.folderFree(h)
        try {
            val h = e.folderOpenFs(dir.path + "/no such folder/")
            e.folderFree(h)
            fail()
        } catch (_: EngineException) {
        }
    }

    @Test
    fun editFileSystem() {
        val f = e.folderOpenFs(src.path + "/")
        fun run(type: Int, item: String?, name: String) = op {
            val names = names(f)
            e.opFolder(handle, f, type, if (item == null) IntArray(0) else intArrayOf(names.indexOf(item)), name)
        }
        assertEquals(0, run(FolderOp.CREATE_FOLDER, null, "new folder"))
        assertTrue(File(src, "new folder").isDirectory)
        assertEquals(0, run(FolderOp.CREATE_FILE, null, "new.txt"))
        assertTrue(File(src, "new.txt").isFile)
        assertNotEquals(0, run(FolderOp.CREATE_FOLDER, null, "new folder"))
        assertEquals(0, run(FolderOp.RENAME, "new.txt", "renamed.txt"))
        assertTrue(File(src, "renamed.txt").isFile)
        assertEquals(0, run(FolderOp.DELETE, "renamed.txt", ""))
        assertFalse(File(src, "renamed.txt").exists())
        assertEquals(0, run(FolderOp.DELETE, "folder", ""))
        assertFalse(File(src, "folder").exists())
        e.folderFree(f)

        // copy, move
        val dest = File(dir, "dest").apply { mkdirs() }
        assertEquals(0, op { e.opCopyFs(handle, arrayOf(File(src, "hello.txt").path, File(src, "new folder").path), dest.path + "/", false) })
        assertTrue(File(dest, "hello.txt").exists() && File(src, "hello.txt").exists() && File(dest, "new folder").isDirectory)
        assertEquals(0, op { e.opCopyFs(handle, arrayOf(File(src, "zero.dat").path), dest.path + "/", true) })
        assertTrue(File(dest, "zero.dat").exists() && !File(src, "zero.dat").exists())
    }

    @Test
    fun changesAreFound() {
        val f = e.folderOpenFs(src.path + "/")
        names(f)
        e.folderWasChanged(f)
        assertFalse(e.folderWasChanged(f))
        File(src, "x.txt").writeText("1")
        var found = false
        for (i in 0..20) { if (e.folderWasChanged(f)) { found = true; break }; Thread.sleep(50) }
        assertTrue(found)
        e.folderFree(f)
    }

    @Test
    fun editArchive() {
        for (type in listOf("7z", "zip", "tar")) {
            val arc = File(dir, "edit.$type")
            compress(arc, type)
            val f = openArc(arc)
            assertEquals(arc.path, e.folderArcFile(f))
            fun run(op: Int, item: String?, name: String) = op {
                val names = names(f)
                val res = e.opFolder(handle, f, op, if (item == null) IntArray(0) else intArrayOf(names.indexOf(item)), name)
                assertEquals("$type $op ${e.errorMessage(res)} $messages", 0, res)
            }
            run(FolderOp.CREATE_FOLDER, null, "added")
            run(FolderOp.RENAME, "hello.txt", "привет.txt")
            run(FolderOp.DELETE, "folder", "")
            assertEquals(type, setOf("added", "привет.txt", "empty", "zero.dat"), names(f).toSet())
            // add files
            val res = op { e.opCopyFrom(handle, f, arrayOf("hello.txt", "folder"), src.path + "/", false) }
            assertEquals(0, res)
            assertTrue(names(f).containsAll(listOf("hello.txt", "folder")))
            // add files to a folder of the archive
            val sub = e.folderBindName(f, "added")
            names(sub)
            assertEquals(0, op { e.opCopyFrom(handle, sub, arrayOf("zero.dat"), src.path + "/", false) })
            assertEquals(listOf("zero.dat"), names(sub))
            // the object of another folder was changed, so the old data must not be used before new loading
            assertEquals(0, (e.folderItems(f)[0] as Array<*>).size)
            // extract the selected item
            val names = names(f)
            val out = File(dir, "part_$type").apply { mkdirs() }
            assertEquals(0, op { e.opCopyTo(handle, f, intArrayOf(names.indexOf("folder")), out.path + "/", false, false, false, emptyArray()) })
            assertArrayEquals(File(src, "folder/data.bin").readBytes(), File(out, "folder/data.bin").readBytes())
            assertEquals(0, op { e.opCopyTo(handle, f, names.indices.toList().toIntArray(), "", false, true, false, emptyArray()) })
            if (type == "zip") {
                run(FolderOp.COMMENT, "hello.txt", "my comment")
                assertEquals("my comment", e.folderComment(f, names(f).indexOf("hello.txt")))
            }
            // the app asks to update the parent archive in that case
            assertTrue(e.folderArcWasChanged(f))
            e.folderFree(sub)
            e.folderFree(f)
            assertEquals(0, extract(arc, File(dir, "t"), test = true).first)
        }
    }

    /** Data of archive can't be changed, while another operation reads it. But folder can be loaded in any time. */
    @Test
    fun simultaneousOperations() {
        val arc = File(dir, "sim.zip")
        compress(arc, "zip")
        val f = openArc(arc)
        val names = names(f)
        val listener = object : Listener(overwrite = 0) {
            var update = 0
            override fun askOverwrite(oldPath: String, oldSize: Long, oldTime: Long, newPath: String, newSize: Long, newTime: Long, newIsFsFile: Boolean): Int {
                update = op { e.opFolder(handle, f, FolderOp.DELETE, intArrayOf(0), "") }
                assertEquals(names.size, names(f).size)
                return overwrite
            }
        }
        val out = File(dir, "sim").apply { mkdirs() }
        File(out, "hello.txt").writeText("old")
        val i = intArrayOf(names.indexOf("hello.txt"))
        assertEquals(0, op(listener) { e.opCopyTo(handle, f, i, out.path + "/", false, false, false, emptyArray()) })
        assertEquals(0x88000010.toInt(), listener.update) // EBUSY
        assertNotEquals("old", File(out, "hello.txt").readText())
        assertEquals(0, op { e.opFolder(handle, f, FolderOp.DELETE, i, "") })
        assertFalse("hello.txt" in names(f))
        e.folderFree(f)
    }

    @Test
    fun nestedArchive() {
        val inner = File(dir, "inner.zip")
        compress(inner, "zip")
        val outer = File(dir, "outer.7z")
        compress(outer, "7z", paths = listOf(inner.path, File(src, "hello.txt").path))
        val f = openArc(outer)
        val k = names(f).indexOf("inner.zip")
        val h = op {
            val r = e.opOpen(handle, f, k, "", "", File(dir, "tmp").path + "/")
            val v = r[0] as LongArray
            // 7z has no random access to packed data, so the app extracts the file
            if (v[0] == 0L) {
                assertEquals(0, e.opCopyTo(handle, f, intArrayOf(k), dir.path + "/tmp/", false, false, false, emptyArray()))
                openArc(File(dir, "tmp/inner.zip"))
            } else v[0]
        }
        assertTrue("hello.txt" in names(h))
        e.folderFree(h)
        e.folderFree(f)
    }

    @Test
    fun checksums() = op {
        val file = File(dir, "abc.txt").apply { writeText("abc") }
        val res = e.opHash(handle, arrayOf(file.path), arrayOf("CRC32", "SHA256", "SHA1", "MD5", "SHA512", "BLAKE2sp", "XXH64", "CRC64", "SHA3-256", "SHA384"))
        assertEquals(0, res)
        val text = pairs.joinToString("\n") { it.first + " " + it.second }.lowercase()
        for (s in listOf("352441c2", "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", "a9993e364706816aba3e25717850c26c9cd0d89d", "900150983cd24fb0d6963f7d28e17f72"))
            assertTrue("$s in $text", s in text)
    }

    @Test
    fun splitAndCombine() {
        val file = File(src, "folder/data.bin")
        val base = File(dir, "s/data.bin").apply { parentFile!!.mkdirs() }
        assertEquals(0, op { e.opSplit(handle, file.path, base.path, longArrayOf(100_000), 3) })
        val parts = base.parentFile!!.list()!!.sorted()
        assertEquals(listOf("data.bin.001", "data.bin.002", "data.bin.003"), parts)
        val out = File(dir, "combined.bin")
        assertEquals(0, op { e.opCombine(handle, base.parent + "/", parts.toTypedArray(), out.path, 300_000) })
        assertArrayEquals(file.readBytes(), out.readBytes())
    }

    @Test
    fun filesOfSystem() {
        val file = File(src, "hello.txt").path
        assertEquals(0, e.fileChmod(file, 0x1A0, recursive = false, dirsNeedX = false)) // 640
        val st = e.fileStat(file, true)!!
        assertEquals(0x1A0L, st[0] and 0xFFF)
        assertEquals(28000L, st[5])
        assertNull(e.fileStat("$file.no", true))
        val link = File(dir, "link").path
        assertEquals(0, e.fileLink(link, file, false))
        assertEquals(file, e.fileReadLink(link))
        assertNotEquals(st[4], e.fileStat(link, false)!![4])
        assertEquals(st[4], e.fileStat(link, true)!![4])
        // a link can be changed, but a file isn't replaced
        assertEquals(0, e.fileLink(link, "$file.2", false))
        assertEquals("$file.2", e.fileReadLink(link))
        assertEquals(0, e.fileLink(link, file, false))
        assertEquals(17, e.fileLink(file, link, false)) // EEXIST
        assertEquals(0, e.fileMkdirs("$dir/a/b/c"))
        assertTrue(File(dir, "a/b/c").isDirectory)
        assertEquals("Hello", e.fileRead(file, 0, 5).decodeToString())
        assertEquals("7-Zip", e.fileRead(file, 7, 5).decodeToString())
        // the mode of the file isn't changed after writing
        assertEquals(0, e.fileWrite(file, "new text".toByteArray()))
        assertEquals("new text", File(file).readText())
        assertEquals(0x1A0L, e.fileStat(file, true)!![0] and 0xFFF)
        assertEquals(0, e.fileDelete("$dir/a"))
        assertFalse(File(dir, "a").exists())
        // the target of link isn't deleted
        assertEquals(0, e.fileDelete(link))
        assertTrue(File(file).exists())
        assertEquals("root", e.fileOwnerName(0, false))
        assertTrue(e.fileSpace(dir.path)!![0] > 0)
        assertEquals("1", e.fileMount(dir.path)[1])
        try { e.fileRead("$file.no", 0, 10); fail() } catch (x: EngineException) { assertEquals(errnoToResult(2), x.code) }
        assertEquals(0, e.fileChmod(src.path, 0x1C0, recursive = true, dirsNeedX = true)) // 700
        assertEquals(0x1C0L, e.fileStat("$src/folder/sub", true)!![0] and 0xFFF)
    }

    @Test
    fun badArchives() {
        val bad = File(dir, "bad.zip").apply { writeText("this isn't an archive") }
        op {
            val v = e.opOpen(handle, 0, -1, bad.path, "", "")[0] as LongArray
            assertEquals(0L, v[0])
            assertEquals(1L, v[1])
        }
        val arc = File(dir, "damaged.7z")
        compress(arc, "7z", listOf("x=0"))
        val data = arc.readBytes()
        for (i in 1000..1100) data[i] = (data[i].toInt() xor 0xFF).toByte()
        arc.writeBytes(data)
        val (_, messages) = extract(arc, File(dir, "d"), test = true)
        assertTrue(messages.toString(), messages.any { "CRC" in it })
        val missing = extract(File(dir, "missing.7z"), File(dir, "d"))
        assertTrue(missing.first != 0 || missing.second.isNotEmpty())
    }

    @Test
    fun operationCanBeStopped() {
        val big = File(dir, "big.bin")
        big.outputStream().use { o -> val b = ByteArray(1 shl 20); val r = Random(2); repeat(60) { r.nextBytes(b); o.write(b) } }
        op {
            var res = -1
            val t = thread { res = e.opUpdate(handle, "$dir/big.7z", "7z", arrayOf(big.path), arrayOf("x=9", "mt=1"), emptyArray(), "", "", updateOptions) }
            var progress = false
            for (i in 0..200) {
                val p = e.opPoll(handle)
                if (p != null && (p[0] as LongArray)[1] > 0) { progress = true; break }
                Thread.sleep(25)
            }
            assertTrue(progress)
            e.opPause(handle, true)
            Thread.sleep(300)
            val c1 = (e.opPoll(handle)!![0] as LongArray)[1]
            Thread.sleep(300)
            val c2 = (e.opPoll(handle)!![0] as LongArray)[1]
            assertEquals(c1, c2)
            e.opPause(handle, false)
            e.opStop(handle)
            t.join(20000)
            assertFalse(t.isAlive)
            assertEquals(E_ABORT, res)
            assertFalse(File("$dir/big.7z").exists())
        }
    }

    @Test
    fun benchmark() {
        assertTrue(e.benchInfo().size >= 5)
        assertTrue(e.benchMemory(2, 1 shl 20, false) > 1 shl 20)
        val b = e.benchNew(1 shl 18, 2, 1, false)
        assertEquals(0, e.benchRun(b))
        val v = e.benchPoll(b)
        assertEquals(27, v.size)
        assertEquals("1", v[0])
        assertTrue(v.toList().toString(), v[24].contains("GIPS"))
        assertTrue(v[26].contains("Compr"))
        e.benchFree(b)
    }

    @Test
    fun symbolicLinks() {
        java.nio.file.Files.createSymbolicLink(File(src, "ln").toPath(), java.nio.file.Paths.get("hello.txt"))
        val o = updateOptions.copyOf().also { it[5] = 1 }
        for (type in listOf("7z", "tar", "zip")) {
            val arc = File(dir, "l.$type")
            compress(arc, type, options = o)
            val out = File(dir, "l_$type")
            assertEquals(0, extract(arc, out).first)
            assertEquals(type, "hello.txt", java.nio.file.Files.readSymbolicLink(File(out, "ln").toPath()).toString())
        }
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun modes() = listOf("native", "remote")
    }
}
