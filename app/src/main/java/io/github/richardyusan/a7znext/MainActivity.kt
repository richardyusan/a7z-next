package io.github.richardyusan.a7znext

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import io.github.richardyusan.a7znext.logic.App
import io.github.richardyusan.a7znext.logic.checkWatchedFiles
import io.github.richardyusan.a7znext.logic.handleIntent
import io.github.richardyusan.a7znext.ui.AppTheme
import io.github.richardyusan.a7znext.ui.MainScreen
import io.github.richardyusan.a7znext.ui.Shortcuts
import io.github.richardyusan.a7znext.ui.isDarkTheme

class MainActivity : ComponentActivity() {
    private lateinit var app: App
    private val requestFiles = registerForActivityResult(RequestMultiplePermissions()) { result ->
        updateAccess()
        // the user selected "Don't ask again": only the system window can change that
        if (!app.hasStorageAccess && result.keys.none { shouldShowRequestPermissionRationale(it) }) openAppSettings()
    }
    private val requestNotifications = registerForActivityResult(RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = (application as A7zApplication).app
        app.requestStorageAccess = ::requestAccess
        updateAccess()
        app.start()
        enableEdgeToEdge()
        setContent {
            val dark = isDarkTheme(app)
            SideEffect {
                val style = if (dark) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, 0x40000000)
                enableEdgeToEdge(style, style)
            }
            LaunchedEffect(app.operations.isNotEmpty()) { if (app.operations.isNotEmpty()) askNotifications() }
            LaunchedEffect(app.exitRequested) { if (app.exitRequested) { app.exitRequested = false; finishAndRemoveTask() } }
            AppTheme(app) { MainScreen(app) }
        }
        if (savedInstanceState == null) openIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openIntent(intent)
    }

    private fun openIntent(intent: Intent) {
        if (intent.action == null || intent.action == Intent.ACTION_MAIN) return
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        app.launch {
            app.waitStart()
            app.handleIntent(intent)
        }
    }

    override fun onResume() {
        super.onResume()
        app.isForeground = true
        updateAccess()
        OperationService.clearResults(this)
        app.launch {
            app.waitStart()
            app.checkWatchedFiles()
        }
    }

    override fun onPause() {
        app.isForeground = false
        super.onPause()
    }

    override fun onDestroy() {
        if (!isChangingConfigurations) app.requestStorageAccess = {}
        super.onDestroy()
    }

    /** Keys of a hardware keyboard are same as in 7-Zip */
    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean = super.dispatchKeyEvent(event) || Shortcuts.handle(app, event)

    // ---------- permissions ----------

    private fun updateAccess() {
        app.storageAccessChanged(
            if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
            else ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED,
        )
    }

    private fun requestAccess() {
        if (Build.VERSION.SDK_INT >= 30) {
            val uri = "package:$packageName".toUri()
            runCatching { startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, uri)) }
                .recoverCatching { startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
                .onFailure { openAppSettings() }
        } else if (app.hasStorageAccess) openAppSettings()
        else requestFiles.launch(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE))
    }

    private fun openAppSettings() {
        runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri())) }
    }

    private var wasAsked = false

    private fun askNotifications() {
        if (Build.VERSION.SDK_INT < 33 || wasAsked) return
        wasAsked = true
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}
