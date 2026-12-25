package io.github.richardyusan.a7znext

import io.github.richardyusan.a7znext.lang.Ids
import io.github.richardyusan.a7znext.lang.Lang
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Each text of the app must have a translation in assets/LangApp */
class TranslationTest {
    @Test
    fun allIdentifiersHaveText() {
        val names = File("src/main/java").walk().filter { it.extension == "kt" && it.name != "Lang.kt" }
            .flatMap { f -> Regex("""\bIds\.([A-Z_0-9]+)""").findAll(f.readText()).map { it.groupValues[1] } }.toSortedSet()
        assertTrue(names.size > 100)
        val strings = Lang.parse(File("src/main/assets/Lang/en.ttt").readLines().asSequence())
        assertEquals(emptyList<String>(), names.filter { strings[Ids::class.java.getField(it).getInt(null)].isNullOrBlank() })
    }

    @Test
    fun allStringsAreTranslated() {
        val call = Regex("""\btr\("((?:[^"\\]|\\.)*)"""")
        val used = File("src/main/java").walk().filter { it.extension == "kt" }.flatMap { f -> call.findAll(f.readText()).map { it.groupValues[1] } }.toSortedSet()
        used += listOf("Download", "Camera", "Pictures", "Music", "Movies")
        for (file in File("src/main/assets/LangApp").listFiles()!!) {
            val map = file.readLines().filter { '=' in it && !it.startsWith("#") }.associate { it.substringBefore('=') to it.substringAfter('=') }
            assertEquals("${file.name}: no translation", emptyList<String>(), used.filter { map[it].isNullOrBlank() })
            assertEquals("${file.name}: the string isn't used", emptyList<String>(), map.keys.filter { it !in used })
            for ((k, v) in map) assertEquals(k, Regex("""\{\d}""").findAll(k).map { it.value }.toSet(), Regex("""\{\d}""").findAll(v).map { it.value }.toSet())
        }
    }
}
