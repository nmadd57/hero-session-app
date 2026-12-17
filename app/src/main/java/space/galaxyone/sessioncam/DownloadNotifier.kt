package space.galaxyone.sessioncam

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

/**
 * The notification for file downloads. While files are downloading, [DownloadService] runs in the
 * foreground so Android keeps the app alive with the screen off or the app in the background.
 * The work itself stays in the view model; this only shows it.
 */
class DownloadNotifier(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)
    private var lastPercent = -1
    private var lastText = ""

    init {
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Downloads", NotificationManager.IMPORTANCE_LOW)
        )
    }

    private fun builder(text: String): NotificationCompat.Builder {
        val open = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(context, CHANNEL)
            .setContentText(text)
            .setContentIntent(open)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
    }

    /** The ongoing notification, shown by the service. */
    fun progress(text: String, percent: Int): Notification =
        builder(text).setContentTitle("Downloading from camera")
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setOngoing(true)
            .setProgress(100, percent, false)
            .build()

    fun start(text: String) {
        lastPercent = -1
        lastText = ""
        ContextCompat.startForegroundService(
            context, Intent(context, DownloadService::class.java).putExtra(EXTRA_TEXT, text)
        )
    }

    /** Updates only when the text or whole percent changes, so a fast download doesn't flood it. */
    fun update(text: String, percent: Int) {
        if (percent == lastPercent && text == lastText) return
        lastPercent = percent
        lastText = text
        if (canNotify()) manager.notify(ONGOING_ID, progress(text, percent))
    }

    /** Ends the ongoing notification and leaves one that stays until dismissed. */
    fun finish(title: String, text: String) {
        context.stopService(Intent(context, DownloadService::class.java))
        if (!canNotify()) return
        manager.notify(
            DONE_ID,
            builder(text).setContentTitle(title)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setAutoCancel(true)
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .build(),
        )
    }

    private fun canNotify() = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(context, "android.permission.POST_NOTIFICATIONS") ==
        PackageManager.PERMISSION_GRANTED

    companion object {
        const val CHANNEL = "downloads"
        const val ONGOING_ID = 1
        const val DONE_ID = 2
        const val EXTRA_TEXT = "text"
    }
}

class DownloadService : Service() {
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val text = intent?.getStringExtra(DownloadNotifier.EXTRA_TEXT) ?: "Starting"
        val notification = DownloadNotifier(this).progress(text, 0)
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(
                DownloadNotifier.ONGOING_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(DownloadNotifier.ONGOING_ID, notification)
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
