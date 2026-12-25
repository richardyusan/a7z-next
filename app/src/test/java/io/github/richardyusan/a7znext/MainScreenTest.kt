package io.github.richardyusan.a7znext

import android.view.View
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performTouchInput
import io.github.richardyusan.a7znext.logic.InputDialog
import io.github.richardyusan.a7znext.logic.OptionsDialog
import io.github.richardyusan.a7znext.logic.Settings.Theme
import io.github.richardyusan.a7znext.logic.ViewMode
import io.github.richardyusan.a7znext.logic.copyTo
import io.github.richardyusan.a7znext.logic.setViewMode
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.annotation.Config

/** The main window: folders, menus, themes, tablet */
class MainScreenTest : UiTestBase() {
    @Test
    fun folders() {
        start()
        open("Download")
        shot("main_details")
        select("Main.kt", "notes.txt", "source")
        shot("main_select")
        for (m in listOf(ViewMode.LARGE_ICONS, ViewMode.LIST)) {
            ui { setViewMode(panel, m) }
            shot("main_" + m.name.lowercase())
        }
        ui { setViewMode(panel, ViewMode.DETAILS) }
        // a tap opens the folder, a long tap selects the item
        activity.runOnUiThread { app.panel.selectAll(false) }
        settle()
        node("source").performTouchInput { longClick() }
        settle()
        assertEquals(setOf(index("source")), app.panel.selected)
        click("Menu")
        shot("main_context")
        pressBack()
        assertEquals(setOf(index("source")), app.panel.selected)
        pressBack()
        assertEquals(emptySet<Int>(), app.panel.selected)
        click("source")
        waitUntil("folder") { app.panel.path.endsWith("/source/") }
        pressBack()
        waitUntil("parent folder") { app.panel.path.endsWith("/Download/") }
        assertEquals(index("source"), app.panel.focused)
    }

    @Test
    fun menus() {
        start()
        open("Download")
        select("Main.kt")
        for (menu in listOf("File", "Edit", "View", "Favorites", "Tools", "Help")) {
            click(menu)
            shot("menu_" + menu.lowercase())
            pressBack()
        }
        assertTrue(app.panel.path.endsWith("/Download/"))
    }

    @Test
    fun themes() {
        start { darkMode = 2 }
        open("Download")
        select("Main.kt")
        shot("theme_zip_dark")
        for (t in listOf(Theme.SYSTEM, Theme.CLASSIC)) for (dark in 1..2) {
            activity.runOnUiThread { app.settings.theme = t; app.settings.darkMode = dark }
            shot("theme_" + (if (t == Theme.SYSTEM) "system" else "classic") + if (dark == 2) "_dark" else "")
        }
    }

    @Test
    @Config(qualifiers = "w1180dp-h760dp-land-xhdpi")
    fun tablet() {
        start { twoPanels = true }
        waitUntil("second panel") { app.panels[1].path.isNotEmpty() }
        open("Download")
        select("Main.kt", "notes.txt")
        shot("tablet")
    }

    @Test
    fun twoPanels() {
        start { twoPanels = true }
        waitUntil("second panel") { app.panels[1].path.isNotEmpty() }
        open("Download")
        shot("two_panels")
        select("notes.txt")
        ui { copyTo(panel, false) }
        dialog<InputDialog>("dlg_copy")
        click("OK")
        waitUntil("copy") { File(home, "notes.txt").exists() }
        operationsEnd()
        assertTrue("notes.txt" in app.panels[1].items.names)
    }

    @Test
    fun indonesian() {
        start { language = "id" }
        open("Download")
        shot("lang_id")
        ui { open(OptionsDialog(5)) }
        dialog<OptionsDialog>("lang_id_options")
    }

    @Test
    fun rightToLeft() {
        start { language = "ar" }
        open("Download")
        shot("lang_ar")
    }
}
