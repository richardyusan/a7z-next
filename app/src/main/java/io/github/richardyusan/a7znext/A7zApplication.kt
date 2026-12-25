package io.github.richardyusan.a7znext

import android.app.Application
import io.github.richardyusan.a7znext.logic.App
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** The state lives longer than the activity, so operations continue in the background. */
class A7zApplication : Application() {
    val app by lazy { App(this, CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)) }
}
