package io.github.richardyusan.a7znext

import io.github.richardyusan.a7znext.logic.AboutDialog
import io.github.richardyusan.a7znext.logic.BenchmarkDialog
import io.github.richardyusan.a7znext.logic.HelpScreen
import io.github.richardyusan.a7znext.logic.MemoryDialog
import io.github.richardyusan.a7znext.logic.OptionsDialog
import io.github.richardyusan.a7znext.logic.TempFilesDialog
import io.github.richardyusan.a7znext.logic.TextDialog
import io.github.richardyusan.a7znext.logic.openItem
import io.github.richardyusan.a7znext.view.ImageViewer
import io.github.richardyusan.a7znext.view.Notepad
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Options, viewers and other windows */
class WindowsTest : UiTestBase() {
    @Test
    fun options() {
        start()
        for (i in 0..6) {
            ui { open(OptionsDialog(i)) }
            dialog<OptionsDialog>("options_$i")
            closeDialogs()
        }
        ui { open(AboutDialog()) }
        dialog<AboutDialog>("dlg_about")
        click("Licenses")
        assertTrue("richardyusan" in dialog<TextDialog>("dlg_licenses").text)
        closeDialogs()
        ui { open(TempFilesDialog()) }
        dialog<TempFilesDialog>("dlg_temp")
        closeDialogs()
        ui { open(MemoryDialog(9, 4, 12, "/storage/emulated/0/Download/big.7z", "video.mkv", testMode = false, showRemember = true)) }
        dialog<MemoryDialog>("dlg_memory")
        closeDialogs()
    }

    @Test
    fun benchmark() {
        start()
        ui { open(BenchmarkDialog(this)) }
        val d = dialog<BenchmarkDialog>()
        settle(6000)
        shot("dlg_benchmark")
        assertTrue(app.dialogs.contains(d))
        closeDialogs()
    }

    @Test
    fun notepad() {
        start()
        open("Download")
        ui { openItem(panel, index("Main.kt")) }
        val d = dialog<Notepad>()
        settle(1500)
        shot("notepad")
        assertFalse(d.isReadOnly)
        closeDialogs()
    }

    @Test
    fun images() {
        start()
        open("Download")
        ui { openItem(panel, index("sea.png")) }
        dialog<ImageViewer>()
        settle(1000)
        shot("viewer")
        closeDialogs()
    }

    @Test
    fun help() {
        start()
        ui { open(HelpScreen("start.htm")) }
        dialog<HelpScreen>("help")
        closeDialogs()
    }
}
