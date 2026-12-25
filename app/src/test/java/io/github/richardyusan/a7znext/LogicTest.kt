package io.github.richardyusan.a7znext

import io.github.richardyusan.a7znext.lang.Lang
import io.github.richardyusan.a7znext.logic.SplitName
import io.github.richardyusan.a7znext.logic.VolumeSizes
import io.github.richardyusan.a7znext.logic.maskToRegex
import io.github.richardyusan.a7znext.view.Syntax
import io.github.richardyusan.a7znext.view.TextCodec
import io.github.richardyusan.a7znext.view.Tok
import io.github.richardyusan.a7znext.view.Tokens
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LogicTest {
    @Test
    fun masks() {
        assertTrue(maskToRegex("*.txt").matches("A.TXT"))
        assertTrue(maskToRegex("a?c.[x]").matches("abc.[x]"))
        assertFalse(maskToRegex("*.txt").matches("a.txt.bak"))
        assertTrue(maskToRegex("*").matches("name"))
    }

    @Test
    fun encodings() {
        val ru = "Привет, мир"
        assertEquals("UTF-8", TextCodec.detect(ru.toByteArray()).name)
        assertEquals("UTF-8 BOM", TextCodec.detect(byteArrayOf(-17, -69, -65) + ru.toByteArray()).name)
        for (e in TextCodec.ALL.take(4)) {
            val b = TextCodec.encode(ru, e)!!
            assertEquals(e.name, ru, TextCodec.decode(b, e))
            assertEquals(e.name, ru, TextCodec.decode(b, TextCodec.detect(b)))
        }
        assertEquals("UTF-16 LE", TextCodec.detect("plain text".toByteArray(Charsets.UTF_16LE)).name)
        assertEquals("windows-1252", TextCodec.detect(byteArrayOf(0x63, 0x61, 0x66, 0xE9.toByte())).name)
        assertNull(TextCodec.encode(ru, TextCodec.ALL.first { it.name == "windows-1252" }))
        assertTrue(TextCodec.isBinary(byteArrayOf(0x7F, 0x45, 0x4C, 0x46, 2, 1, 1, 0, 0, 0)))
        assertFalse(TextCodec.isBinary("text\r\n\ttext".toByteArray()))
        assertFalse(TextCodec.isBinary(ByteArray(0)))
        assertTrue(TextCodec.hexDump("7-Zip".toByteArray()).startsWith("00000000: 37 2D 5A 69 70"))
    }

    /** kinds of tokens of one line: "start:kind" */
    private fun Syntax.kinds(line: String, state: Int = 0): Pair<Map<Int, Int>, Int> {
        val out = Tokens()
        out.add(0, Tok.TEXT)
        val next = tokenize(line, state, out)
        var last = -1
        for (t in out.list) { assertTrue("$name: $line", Tokens.start(t) > last); assertTrue(Tokens.start(t) <= line.length); last = Tokens.start(t) }
        return out.list.associate { Tokens.start(it) to Tokens.kind(it) } to next
    }

    @Test
    fun syntax() {
        val kt = Syntax.find("Main.kt")
        assertEquals("Kotlin", kt.name)
        val (k, s) = kt.kinds("val s = \"a // b\" // comment")
        assertEquals(Tok.KEYWORD, k[0])
        assertEquals(Tok.STRING, k[8])
        assertEquals(Tok.COMMENT, k[17])
        assertEquals(0, s)
        val open = kt.kinds("/* comment").second
        assertTrue(open != 0)
        assertEquals(0, kt.kinds("end */ val x = 1", open).second)
        assertEquals("Shell", Syntax.find("run", "#!/bin/sh").name.takeIf { it.startsWith("Sh") || it == "Bash" }?.let { "Shell" })
        assertEquals("Python", Syntax.find("x", "#!/usr/bin/env python3").name)
        assertSame(Syntax.PLAIN, Syntax.find("readme.unknown"))
        // each lexer works with incorrect text and returns
        val lines = listOf("", " ", "\"", "'", "/*", "*/", "<!--", "<a href=\"x", "-->", "\"\"\"", "`", "#", "{ } ( )", "x = 1.5e-3;", "\\", "\"\\", "日本 😀", "@x", "</", "<", "&amp;", "```", "* a", "key: value", "[section]", "+a", "-b", "%", "$", "\${a}", "'''", "0x1F", "<?php echo 1 ?>", "<script>", "</script>", "<style>", "a{b:c}", "</style>")
        for (x in Syntax.ALL) {
            var state = 0
            for (round in 0..1) for (l in lines) state = x.kinds(l, state).second
        }
    }

    @Test
    fun volumeSizes() {
        assertEquals(listOf(10L shl 20), VolumeSizes.parse("10M"))
        assertEquals(listOf(100L shl 10, 1L shl 30), VolumeSizes.parse("100k 1g"))
        assertEquals(3L, VolumeSizes.count(300, listOf(100)))
        assertEquals(4L, VolumeSizes.count(301, listOf(100)))
        assertEquals(700L shl 20, VolumeSizes.parse("700M - CD")?.firstOrNull())
        assertNull(VolumeSizes.parse("abc"))
    }

    @Test
    fun splitNames() {
        fun names(first: String, count: Int): List<String> {
            val n = SplitName.parse(first)!!
            return List(count) { n.name.also { n.next() } }
        }
        assertEquals("file.7z", SplitName.parse("file.7z.001")!!.combined)
        assertEquals(listOf("file.7z.001", "file.7z.002"), names("file.7z.001", 2))
        assertEquals("a.010", names("a.001", 10).last())
        assertEquals("xab", names("xaa", 2).last())
        assertNull(SplitName.parse("file.txt"))
    }

    @Test
    fun languageFiles() {
        val map = Lang.parse(sequenceOf(";!@Lang2@!UTF-8!", "0", "7-Zip", "English", "401", "OK", "Cancel", "", "&Yes", "3012", "a\\nb"))
        assertEquals("OK", map[401])
        assertEquals("Cancel", map[402])
        assertNull(map[403])
        assertEquals("&Yes", map[404])
        assertEquals("a\nb", map[3012])
        assertEquals("Yes", Lang.clean("&Yes"))
        assertEquals("はい", Lang.clean("はい(&Y)"))
        assertEquals("A & B", Lang.clean("A && B"))
    }
}
