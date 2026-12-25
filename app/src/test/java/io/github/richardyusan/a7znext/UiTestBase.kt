package io.github.richardyusan.a7znext

import android.app.AppOpsManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Environment
import android.os.Looper
import android.os.Process
import android.view.KeyEvent
import android.view.View
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import io.github.richardyusan.a7znext.logic.App
import io.github.richardyusan.a7znext.logic.Dialog
import io.github.richardyusan.a7znext.logic.Settings
import io.github.richardyusan.a7znext.logic.copyTo
import io.github.richardyusan.a7znext.logic.extract
import io.github.richardyusan.a7znext.logic.openItem
import io.github.richardyusan.a7znext.logic.test
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowEnvironment
import java.io.File
import java.nio.IntBuffer
import kotlin.math.PI
import kotlin.math.sin

/**
 * The windows of the app with real files and the real engine.
 * With -Pscreenshots=folder the test saves pictures of the windows.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = UiTestBase.PHONE)
abstract class UiTestBase {
    @get:Rule val rule = createEmptyComposeRule()
    @get:Rule val tmp = TemporaryFolder()

    protected lateinit var app: App
    protected lateinit var home: File
    protected lateinit var activity: MainActivity
    protected lateinit var scenario: ActivityScenario<MainActivity>

    @Before
    fun prepare() {
        assumeTrue("The engine for the computer isn't built", ENGINE != null)
        // Robolectric prepares its classes for buffers here. That code doesn't work, if two threads call it first time
        Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).copyPixelsToBuffer(IntBuffer.allocate(1))
        // native library can't be loaded twice, but each class loader of Robolectric needs it
        if (System.getProperty("a7z.engine") == ENGINE) {
            val copy = File.createTempFile("a7z", ".so").apply { deleteOnExit() }
            File(ENGINE!!).copyTo(copy, overwrite = true)
            System.setProperty("a7z.engine", copy.path)
        }
        home = tmp.newFolder("0")
        ShadowEnvironment.setExternalStorageDirectory(home.toPath())
        ShadowEnvironment.addExternalDir(home.path)
        ShadowEnvironment.setExternalStorageState(home, Environment.MEDIA_MOUNTED)
        val context = ApplicationProvider.getApplicationContext<A7zApplication>()
        shadowOf(context.getSystemService(AppOpsManager::class.java))
            .setMode("android:manage_external_storage", Process.myUid(), context.packageName, AppOpsManager.MODE_ALLOWED)
        createFiles()
    }

    protected fun createFiles() {
        for (d in listOf("Download", "Documents", "DCIM", "Pictures", "Music", "Movies")) File(home, d).mkdir()
        val dir = File(home, "Download")
        File(dir, "source").mkdir()
        File(dir, "source/Main.kt").writeText(CODE)
        File(dir, "Holiday photos").mkdir()
        File(dir, "Main.kt").writeText(CODE)
        File(dir, "Report 2026.pdf").writeBytes(ByteArray(1_482_112))
        File(dir, "Invoice.docx").writeBytes(ByteArray(48_211) { (it * 7919 shr 3).toByte() })
        File(dir, "notes.txt").writeText("7-Zip for Android\n\n- compress to 7z, zip, tar...\n- extract everything\n")
        File(dir, "song.mp3").writeBytes(ByteArray(3_912_004))
        File(dir, "setup.apk").writeBytes(ByteArray(24_117))
        for ((i, name) in listOf("sunset.png", "mountains.png", "sea.png").withIndex()) picture(File(dir, name), i)
        dir.walk().forEach { it.setLastModified(1_790_000_000_000 + it.name.hashCode() % 9000 * 100_000L) }
    }

    protected fun picture(f: File, kind: Int) {
        val w = 640
        val h = 480
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val sky = listOf(0xFFFF9A5A.toInt() to 0xFF5A3A8C.toInt(), 0xFF9AD0F5.toInt() to 0xFF2E6FB7.toInt(), 0xFFCDEFFF.toInt() to 0xFF3C9FD8.toInt())[kind]
        for (y in 0 until h) for (x in 0 until w) {
            val t = y / h.toFloat()
            var c = mix(sky.second, sky.first, t)
            for (k in 1..3) {
                val top = h * (.35 + .16 * k) + 50.0 / k * sin(x * 2 * PI / (w / (k + 1.3)) + k * 1.7 + kind) + 18 * sin(x * .045 * k)
                if (y > top) c = mix(listOf(0xFF3B2B5E, 0xFF2F5D50, 0xFF0F6FA8)[kind].toInt(), 0xFF101820.toInt(), .28f * k)
            }
            b.setPixel(x, y, c)
        }
        f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    protected fun mix(a: Int, b: Int, t: Float): Int {
        fun c(s: Int) = ((a shr s and 255) + ((b shr s and 255) - (a shr s and 255)) * t).toInt().coerceIn(0, 255) shl s
        return (0xFF shl 24) or c(16) or c(8) or c(0)
    }

    protected fun start(settings: Settings.() -> Unit = {}) {
        app = ApplicationProvider.getApplicationContext<A7zApplication>().app
        app.settings.settings()
        scenario = ActivityScenario.launch(MainActivity::class.java)
        scenario.onActivity { activity = it }
        waitUntil("start") { app.isReady && app.panel.path.isNotEmpty() && !app.panel.isLoading }
        assertEquals(null, app.startError)
    }

    @After
    fun finish() {
        if (::scenario.isInitialized) scenario.close()
    }

    // ---------- tools ----------

    protected fun waitUntil(what: String, timeout: Long = 20_000, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + timeout
        while (!condition()) {
            if (System.currentTimeMillis() > end) {
                shot("error")
                fail("$what: " + app.dialogs.joinToString { d -> d.javaClass.simpleName + (d as? io.github.richardyusan.a7znext.logic.MessageDialog)?.let { " " + it.text }.orEmpty() })
            }
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(20))
            Thread.sleep(5)
        }
        settle()
    }

    /** animations and loading of texts */
    protected fun settle(ms: Int = 400) {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(20))
            rule.mainClock.advanceTimeBy(100)
            Thread.sleep(5)
        }
        rule.waitForIdle()
    }

    protected fun ui(block: suspend App.() -> Unit) {
        activity.runOnUiThread { app.launch { app.block() } }
        settle()
    }

    protected inline fun <reified D : Dialog<*>> dialog(name: String? = null): D {
        waitUntil(D::class.java.simpleName) { app.dialogs.lastOrNull() is D }
        if (name != null) shot(name)
        return app.dialogs.last() as D
    }

    protected fun closeDialogs() {
        var n = 0
        while (app.dialogs.isNotEmpty()) {
            assertTrue(app.dialogs.joinToString { it.javaClass.simpleName }, n++ < 20)
            activity.runOnUiThread { app.dialogs.last().back() }
            settle(150)
        }
    }

    protected fun index(name: String): Int {
        val i = app.panel.items.names.indexOf(name)
        assertTrue(name + " in " + app.panel.items.names.toList(), i >= 0)
        return i
    }

    protected fun open(name: String) {
        val path = app.panel.path
        ui { openItem(panel, index(name)) }
        waitUntil("open $name") { app.panel.path != path && !app.panel.isLoading }
    }

    protected fun select(vararg names: String) {
        activity.runOnUiThread {
            app.panel.selected = names.map { index(it) }.toSet()
            app.panel.selectMode = true
        }
        settle()
    }

    protected fun operationsEnd() {
        waitUntil("end of operation", 60_000) { app.dialogs.isEmpty() && app.operations.isEmpty() }
        settle()
    }

    protected fun node(text: String): SemanticsNodeInteraction {
        val list = rule.onAllNodes(hasText(text).or(hasContentDescription(text)).and(hasClickAction()), useUnmergedTree = false)
        assertTrue("no button: $text", list.fetchSemanticsNodes().isNotEmpty())
        return list[list.fetchSemanticsNodes().size - 1]
    }

    protected fun click(text: String) { node(text).performClick(); settle() }

    protected fun windows(): List<View> {
        val wm = Class.forName("android.view.WindowManagerGlobal")
        val global = wm.getMethod("getInstance").invoke(null)
        @Suppress("UNCHECKED_CAST")
        return (wm.getDeclaredField("mViews").apply { isAccessible = true }.get(global) as List<View>).toList()
    }

    protected fun pressBack() {
        activity.runOnUiThread {
            val v = windows().last()
            for (a in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) v.dispatchKeyEvent(KeyEvent(a, KeyEvent.KEYCODE_BACK))
        }
        settle()
    }

    /** The picture of all windows of the app */
    protected fun shot(name: String) {
        val dir = System.getProperty("a7z.screenshots") ?: return
        settle()
        val views = windows()
        val main = activity.window.decorView
        val bitmap = Bitmap.createBitmap(main.width, main.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        for (v in views) {
            if (v !== main && v.context.packageName != activity.packageName || !v.isShown || v.width == 0) continue
            val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
            activity.runOnUiThread { v.draw(Canvas(b)) }
            val at = IntArray(2).also { v.getLocationOnScreen(it) }
            canvas.drawBitmap(b, at[0].toFloat(), at[1].toFloat(), null)
        }
        File(dir).mkdirs()
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    companion object {
        const val PHONE = "w411dp-h891dp-xxhdpi"
        val ENGINE: String? = System.getProperty("a7z.engine")
        val CODE = """
            |package demo
            |
            |import java.io.File
            |
            |/** Small example for the notepad */
            |data class Item(val name: String, val size: Long)
            |
            |fun list(dir: File): List<Item> =
            |    dir.listFiles().orEmpty()
            |        .filter { it.isFile }
            |        .map { Item(it.name, it.length()) }
            |        .sortedByDescending { it.size }
            |
            |fun main() {
            |    val total = list(File(".")).sumOf { it.size }
            |    // print the result
            |    println("Total: ${'$'}total bytes")
            |    if (total > 1_000_000) println("Compress it with 7-Zip!")
            |}
            |""".trimMargin()
    }
}
