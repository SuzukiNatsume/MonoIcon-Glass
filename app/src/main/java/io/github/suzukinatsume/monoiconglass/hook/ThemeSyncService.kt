package io.github.suzukinatsume.monoiconglass.hook

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import io.github.suzukinatsume.monoiconglass.R
import java.util.concurrent.Executors

/** Short, user-initiated transactions only. Background events stay on JobScheduler. */
class ThemeSyncService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "SukaIcon-switch") }
    @Volatile private var latest = 0
    private var pending: Runnable? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: HyperOs4ThemeSync.SCAN
        val channel = "theme_sync"
        val title = getString(R.string.theme_sync)
        val manager = getSystemService(NotificationManager::class.java)!!
        manager.createNotificationChannel(NotificationChannel(channel, title, NotificationManager.IMPORTANCE_LOW))
        val notification = Notification.Builder(this, channel)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(title)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
        try {
            val type = if (action == HyperOs4ThemeSync.STYLE && HyperOs4ThemeSync.hasPendingStyle(this)) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE
            startForeground(310, notification, type)
        } catch (e: IllegalStateException) {
            HyperOs4ThemeSync.enqueue(this, action)
            stopSelfResult(startId)
            return START_NOT_STICKY
        }
        latest = startId
        pending?.let(main::removeCallbacks)
        val task = Runnable {
            worker.execute {
                val ctx = applicationContext
                try {
                    if (latest != startId) return@execute
                    val ok = HyperOs4ThemeSync.run(ctx, listOf(Intent(action))) { latest == startId }
                    if (!ok && latest == startId) {
                        HyperOs4ThemeSync.markForReconcile(ctx)
                        HyperOs4ThemeSync.enqueue(ctx, action)
                    }
                } catch (e: Exception) {
                    HyperOs4ThemeSync.reportDeliveryFailure(ctx, e)
                    if (latest == startId) HyperOs4ThemeSync.enqueue(ctx, action)
                } finally {
                    main.post { if (latest == startId) stopSelfResult(startId) }
                }
            }
        }
        pending = task
        main.postDelayed(task, 150)
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int) {
        latest = 0
        HyperOs4ThemeSync.markForReconcile(this)
        HyperOs4ThemeSync.enqueue(this, HyperOs4ThemeSync.SCAN)
        stopSelf()
    }

    override fun onTimeout(startId: Int, fgsType: Int) = onTimeout(startId)

    override fun onDestroy() {
        latest = 0
        pending?.let(main::removeCallbacks)
        worker.shutdown()
        super.onDestroy()
    }
}
