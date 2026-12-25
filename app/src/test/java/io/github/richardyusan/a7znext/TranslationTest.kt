package io.github.richardyusan.a7znext

import io.github.richardyusan.a7znext.lang.APP_NAME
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

    /** The texts of 7-Zip and Android show the name of the app. "7-Zip" is only for the license and the author of 7-Zip. */
    @Test
    fun nameOfApp() {
        val old = Regex("7.{0,2}zip", RegexOption.IGNORE_CASE)
        val files = File("src/main/assets/Lang").listFiles()!!
        assertTrue(files.size > 90)
        for (file in files) {
            val strings = Lang.rename(Lang.parse(file.readLines().asSequence()))
            assertEquals(file.name, emptyMap<Int, String>(), strings.filter { (id, s) -> id != Ids.IDT_ABOUT_INFO && old in s })
        }
        val english = Lang.rename(Lang.parse(File("src/main/assets/Lang/en.ttt").readLines().asSequence()))
        assertEquals("About $APP_NAME", english[Ids.IDD_ABOUT])
        assertEquals("7-Zip is free software", english[Ids.IDT_ABOUT_INFO])
        for (file in File("src/main/res").walk().filter { it.name == "strings.xml" }) assertTrue(file.path, old !in file.readText())
        for (file in File("src/main/assets/LangApp").listFiles()!!) {
            assertEquals(file.name, emptyList<String>(), file.readLines().filter { old in it && !it.startsWith("#") && "unofficial port" !in it })
        }
    }
}
