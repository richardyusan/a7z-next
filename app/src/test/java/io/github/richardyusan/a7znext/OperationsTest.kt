package io.github.richardyusan.a7znext

import android.content.Intent
import io.github.richardyusan.a7znext.engine.S_OK
import io.github.richardyusan.a7znext.logic.CompressDialog
import io.github.richardyusan.a7znext.logic.CompressOptionsDialog
import io.github.richardyusan.a7znext.logic.ExtractDialog
import io.github.richardyusan.a7znext.logic.HistoryDialog
import io.github.richardyusan.a7znext.logic.InputDialog
import io.github.richardyusan.a7znext.logic.LinkDialog
import io.github.richardyusan.a7znext.logic.MessageDialog
import io.github.richardyusan.a7znext.logic.Operation
import io.github.richardyusan.a7znext.logic.OperationResult
import io.github.richardyusan.a7znext.logic.OverwriteDialog
import io.github.richardyusan.a7znext.logic.PasswordDialog
import io.github.richardyusan.a7znext.logic.PermissionsDialog
import io.github.richardyusan.a7znext.logic.PropertiesDialog
import io.github.richardyusan.a7znext.logic.SplitDialog
import io.github.richardyusan.a7znext.logic.addToArchive
import io.github.richardyusan.a7znext.logic.combine
import io.github.richardyusan.a7znext.logic.create
import io.github.richardyusan.a7znext.logic.delete
import io.github.richardyusan.a7znext.logic.extract
import io.github.richardyusan.a7znext.logic.extractFast
import io.github.richardyusan.a7znext.logic.foldersHistory
import io.github.richardyusan.a7znext.logic.goUp
import io.github.richardyusan.a7znext.logic.hash
import io.github.richardyusan.a7znext.logic.link
import io.github.richardyusan.a7znext.logic.openItem
import io.github.richardyusan.a7znext.logic.permissions
import io.github.richardyusan.a7znext.logic.properties
import io.github.richardyusan.a7znext.logic.rename
import io.github.richardyusan.a7znext.logic.selectByMask
import io.github.richardyusan.a7znext.logic.setClipboard
import io.github.richardyusan.a7znext.logic.split
import io.github.richardyusan.a7znext.logic.test
import io.github.richardyusan.a7znext.view.Notepad
import java.io.File
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf

/** Operations with files and archives */
class OperationsTest : UiTestBase() {
    private fun compress(name: String, vararg items: String, change: (CompressDialog) -> Unit = {}) {
        select(*items)
        ui { addToArchive(panel) }
        val d = dialog<CompressDialog>()
        change(d)
        settle()
        click("OK")
        waitUntil("compress", 60_000) { app.dialogs.isEmpty() && app.operations.isEmpty() }
        assertTrue(name + " " + app.panel.items.names.toList(), File(app.panel.path, name).length() > 0)
        waitUntil("refresh") { name in app.panel.items.names }
    }

    @Test
    fun archives() {
        start()
        open("Download")
        select("Main.kt", "notes.txt", "source", "sunset.png")
        ui { addToArchive(panel) }
        dialog<CompressDialog>("dlg_compress")
        click("Options")
        dialog<CompressOptionsDialog>("dlg_compress_options")
        closeDialogs()
        compress("Download.7z", "Main.kt", "notes.txt", "source", "sunset.png")
        open("Download.7z")
        shot("main_archive")
        assertEquals(setOf("Main.kt", "notes.txt", "source", "sunset.png"), app.panel.items.names.toSet())
        // rename and delete inside the archive
        select("notes.txt")
        ui { rename(panel) }
        dialog<InputDialog>("dlg_rename").text = "read me.txt"
        click("OK")
        waitUntil("rename") { "read me.txt" in app.panel.items.names && app.dialogs.isEmpty() }
        select("Main.kt")
        ui { delete(panel) }
        dialog<MessageDialog>("dlg_delete")
        click("Yes")
        waitUntil("delete") { "Main.kt" !in app.panel.items.names && app.dialogs.isEmpty() }
        select("sunset.png")
        ui { properties(panel) }
        dialog<PropertiesDialog>("dlg_info_archive")
        closeDialogs()
        ui { goUp(panel) }
        waitUntil("close archive") { app.panel.path.endsWith("/Download/") }

        select("Download.7z")
        ui { test(panel) }
        dialog<MessageDialog>("dlg_test")
        closeDialogs()
        ui { extract(panel) }
        dialog<ExtractDialog>("dlg_extract")
        click("OK")
        waitUntil("extract") { File(home, "Download/Download/read me.txt").exists() && app.dialogs.isEmpty() && app.operations.isEmpty() }
        assertEquals(CODE, File(home, "Download/Download/source/Main.kt").readText())
        // second time: the files exist
        select("Download.7z")
        ui { extractFast(panel, true) }
        dialog<OverwriteDialog>("dlg_overwrite")
        click("Yes to All")
        operationsEnd()
    }

    @Test
    fun encryptedArchive() {
        start()
        open("Download")
        compress("Download.7z", "Main.kt", "notes.txt") { it.password = "secret"; it.password2 = "secret"; it.encryptNames = true }
        ui { openItem(panel, index("Download.7z")) }
        dialog<PasswordDialog>("dlg_password").text = "wrong"
        click("OK")
        val m = dialog<MessageDialog>("dlg_wrong_password")
        assertTrue(m.text, "assword" in m.text)
        closeDialogs()
        ui { openItem(panel, index("Download.7z")) }
        dialog<PasswordDialog>().text = "secret"
        click("OK")
        waitUntil("open") { app.panel.path.endsWith("/Download.7z/") }
        // the password is used for the files too
        ui { openItem(panel, index("notes.txt")) }
        dialog<Notepad>()
        closeDialogs()
    }

    @Test
    fun files() {
        start()
        open("Download")
        ui { create(panel, true) }
        dialog<InputDialog>("dlg_create_folder").text = "Backup"
        click("OK")
        waitUntil("create folder") { "Backup" in app.panel.items.names && app.dialogs.isEmpty() }
        select("song.mp3", "source")
        ui { setClipboard(panel, false) }
        shot("main_paste")
        open("Backup")
        click("Paste")
        waitUntil("paste") { app.panel.items.names.toSet() == setOf("song.mp3", "source") }
        operationsEnd()

        select("song.mp3")
        ui { split(panel) }
        val d = dialog<SplitDialog>("dlg_split")
        d.volume = "1M"
        click("OK")
        waitUntil("split") { File(app.panel.path, "song.mp3.004").exists() }
        operationsEnd()
        File(app.panel.path, "song.mp3").delete()
        waitUntil("refresh") { "song.mp3.001" in app.panel.items.names }
        select("song.mp3.001")
        ui { combine(panel) }
        dialog<InputDialog>("dlg_combine")
        click("OK")
        waitUntil("combine") { File(app.panel.path, "song.mp3").length() == 3_912_004L && app.dialogs.isEmpty() }
        operationsEnd()

        select("song.mp3")
        ui { hash(panel, "SHA256") }
        val r = dialog<PropertiesDialog>("dlg_hash")
        val sum = MessageDigest.getInstance("SHA-256").digest(File(app.panel.path, "song.mp3").readBytes()).joinToString("") { "%02x".format(it) }
        assertTrue(r.pairs.toString(), r.pairs.any { it.second.equals(sum, true) })
        closeDialogs()
        ui { properties(panel) }
        dialog<PropertiesDialog>("dlg_info")
        closeDialogs()
        ui { link(panel) }
        dialog<LinkDialog>("dlg_link")
        closeDialogs()
        ui { permissions(panel) }
        dialog<PermissionsDialog>("dlg_permissions")
        closeDialogs()
        ui { selectByMask(panel, true) }
        dialog<InputDialog>("dlg_select").text = "*.0*"
        click("OK")
        waitUntil("select") { app.panel.selected.size == 5 && app.dialogs.isEmpty() }
        ui { delete(panel) }
        dialog<MessageDialog>()
        click("Yes")
        waitUntil("delete") { app.panel.items.names.toList() == listOf("source") }
        operationsEnd()
        ui { foldersHistory(panel) }
        dialog<HistoryDialog>("dlg_history")
        closeDialogs()
    }

    /** Android closes the app, if a service is stopped after startForegroundService(), but before startForeground() */
    @Test
    fun service() {
        start()
        val context = activity.application
        val shadow = shadowOf(context)
        // Robolectric doesn't run services, so a service from another test can be in the state STARTING
        Robolectric.buildService(OperationService::class.java, Intent()).create().startCommand(0, 1).destroy()
        while (shadow.nextStartedService != null) Unit
        while (shadow.nextStoppedService != null) Unit
        val ok = OperationResult(S_OK, emptyList(), "", "", "", "", emptyList())

        fun operation(name: String): Operation {
            lateinit var op: Operation
            ui {
                op = Operation(app, app.engine, name)
                app.operationStarted(op)
                OperationService.update(context, app)
            }
            assertEquals(OperationService::class.java.name, shadow.nextStartedService?.component?.className)
            return op
        }

        // the operation is finished before the start of the service: the service must stop itself
        val short = operation("short")
        ui { app.operationFinished(short, ok) }
        assertEquals(null, shadow.nextStoppedService)
        var service = Robolectric.buildService(OperationService::class.java, Intent()).create().startCommand(0, 1)
        assertTrue(shadowOf(service.get()).lastForegroundNotification != null)
        assertTrue(shadowOf(service.get()).isStoppedBySelf)
        service.destroy()

        // usual operation
        val long = operation("long")
        service = Robolectric.buildService(OperationService::class.java, Intent()).create().startCommand(0, 2)
        assertTrue(shadowOf(service.get()).lastForegroundNotification != null)
        assertTrue(!shadowOf(service.get()).isStoppedBySelf)
        ui { app.operationFinished(long, ok) }
        assertEquals(OperationService::class.java.name, shadow.nextStoppedService?.component?.className)
        service.destroy()
    }
}
