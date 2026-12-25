package io.github.richardyusan.a7znext

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import io.github.richardyusan.a7znext.lang.APP_NAME
import io.github.richardyusan.a7znext.lang.Ids
import io.github.richardyusan.a7znext.lang.Lang
import io.github.richardyusan.a7znext.logic.App
import io.github.richardyusan.a7znext.logic.Operation
import io.github.richardyusan.a7znext.logic.OperationResult

/** The service keeps the process while an operation works. Its notification shows the progress. */
class OperationService : Service() {
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val n = notification ?: baseNotification(this).build()
        try {
            ServiceCompat.startForeground(
                this, PROGRESS_ID, n,
                if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0,
            )
        } catch (_: Exception) {
            // the system doesn't allow the service now. The operation works without it.
            state = State.STOPPED
            stopSelf(startId)
            return START_NOT_STICKY
        }
        state = State.RUNNING
        if (!isNeeded) {
            // the operation was finished before the start of the service
            state = State.STOPPED
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (wakeLock == null) {
            val pm = getSystemService(POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "$APP_NAME:operation").apply {
                setReferenceCounted(false)
                acquire(6 * 3600 * 1000L)
            }
        }
        return START_NOT_STICKY
    }

    /** Android 15 limits the time of services */
    override fun onTimeout(startId: Int, fgsType: Int) = stopSelf()

    override fun onDestroy() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        if (state == State.RUNNING) state = State.STOPPED
        super.onDestroy()
    }

    /**
     * Android closes the app, if a service is stopped between startForegroundService() and startForeground(),
     * so nothing stops the service in the state STARTING.
     */
    private enum class State { STOPPED, STARTING, RUNNING }

    companion object {
        private const val CHANNEL_PROGRESS = "progress"
        private const val CHANNEL_RESULT = "result"
        private const val PROGRESS_ID = 1
        private const val RESULT_ID = 2
        private var state = State.STOPPED
        private var isNeeded = false
        private var notification: Notification? = null
        private var lastUpdate = 0L

        private fun manager(c: Context) = NotificationManagerCompat.from(c)

        private fun notify(c: Context, id: Int, n: Notification) {
            try {
                manager(c).notify(id, n)
            } catch (_: SecurityException) {
                // the user doesn't allow notifications
            }
        }

        private fun channel(c: Context, id: String, name: String, importance: Int): String {
            if (Build.VERSION.SDK_INT >= 26) (c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                .createNotificationChannel(NotificationChannel(id, name, importance).apply { setShowBadge(false) })
            return id
        }

        private fun builder(c: Context, channel: String): NotificationCompat.Builder {
            val intent = PendingIntent.getActivity(
                c, 0, Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            return NotificationCompat.Builder(c, channel).setSmallIcon(R.drawable.ic_notification)
                .setColor(0xFFFF9800.toInt()).setContentIntent(intent)
        }

        private fun baseNotification(c: Context) =
            builder(c, channel(c, CHANNEL_PROGRESS, Lang[Ids.IDT_PROGRESS_PROCESSED].trimEnd(':'), NotificationManager.IMPORTANCE_LOW))
                .setOngoing(true).setOnlyAlertOnce(true).setSilent(true).setContentTitle(APP_NAME)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)

        /** It's called while an operation works */
        fun update(c: Context, app: App) {
            val op = app.operations.lastOrNull() ?: return
            val now = android.os.SystemClock.elapsedRealtime()
            if (state != State.STOPPED && now - lastUpdate < 1000) return
            lastUpdate = now
            isNeeded = true
            val i = op.info
            notification = baseNotification(c)
                .setContentTitle((if (i.percent >= 0) "${i.percent}% " else "") + op.title)
                .setContentText(i.filePath.substringAfterLast('/').ifEmpty { i.titleName })
                .setProgress(100, maxOf(0, i.percent), i.percent < 0)
                .build()
            if (state == State.RUNNING) notification?.let { notify(c, PROGRESS_ID, it) }
            else if (state == State.STOPPED && app.isForeground) try {
                ContextCompat.startForegroundService(c, Intent(c, OperationService::class.java))
                state = State.STARTING
            } catch (_: IllegalStateException) {
                // the app is in background
            }
        }

        fun finished(c: Context, app: App, op: Operation, res: OperationResult) {
            if (app.operations.isEmpty()) {
                isNeeded = false
                notification = null
                if (state == State.RUNNING) {
                    state = State.STOPPED
                    c.stopService(Intent(c, OperationService::class.java))
                    manager(c).cancel(PROGRESS_ID)
                }
            }
            if (app.isForeground || op.info.elapsed < 1500 || res.isAborted) return
            result(c, op.title, if (res.isOk) Lang[Ids.IDS_MESSAGE_NO_ERRORS] else (res.errorText.ifEmpty { res.messages.firstOrNull() ?: "" }))
        }

        /** The operation waits for the user: password, overwrite */
        fun question(c: Context, app: App, op: Operation) {
            if (!app.isForeground) result(c, op.title, io.github.richardyusan.a7znext.lang.tr("A7z-next waits for your answer"))
        }

        private fun result(c: Context, title: String, text: String) {
            val n = builder(c, channel(c, CHANNEL_RESULT, Lang[Ids.IDS_MESSAGE], NotificationManager.IMPORTANCE_DEFAULT))
                .setContentTitle(title).setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text)).setAutoCancel(true).build()
            notify(c, RESULT_ID, n)
        }

        fun clearResults(c: Context) = manager(c).cancel(RESULT_ID)
    }
}
