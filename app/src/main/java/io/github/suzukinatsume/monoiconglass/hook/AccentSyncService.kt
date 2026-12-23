package io.github.suzukinatsume.monoiconglass.hook

import io.github.suzukinatsume.monoiconglass.config.MonetStyle
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.app.job.JobScheduler
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.Process
import android.util.Log
import io.github.suzukinatsume.monoiconglass.R
import io.github.suzukinatsume.monoiconglass.config.ConfigManager
import io.github.suzukinatsume.monoiconglass.theme.archive.ThemeArchiveInstaller
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.Executors

/** User-initiated system theme update. Uses a foreground service during the root transaction. */
internal class AccentSyncService : Service() {
    private val worker = Executors.newSingleThreadExecutor { task ->
        Thread({
            runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_FOREGROUND) }
            task.run()
        }, "SukaAccentSync")
    }
    @Volatile private var active = true

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null || mutableStatus.value != Status.SYNCING) {
            stopSelfResult(startId)
            return START_NOT_STICKY
        }
        val channel = "theme_sync"
        val title = getString(R.string.theme_sync)
        val manager = getSystemService(NotificationManager::class.java)
        try {
            manager.createNotificationChannel(NotificationChannel(channel, title, NotificationManager.IMPORTANCE_LOW))
            startForeground(311, Notification.Builder(this, channel)
                .setSmallIcon(R.drawable.ic_launcher_monochrome)
                .setContentTitle(title)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE)
        } catch (failure: Exception) {
            Log.w(TAG, "Unable to start accent sync in foreground", failure)
            mutableStatus.value = Status.FAILED
            stopSelf()
            return START_NOT_STICKY
        }
        val desired = ConfigManager.accentDraft.value
        worker.execute {
            val done = runCatching {
                ThemeArchiveInstaller.applySystemAccent(applicationContext, desired)
                ConfigManager.commitChoice(desired)
                Log.i(TAG, "Foreground app accent synced to ${desired.encode()}")
            }.onFailure { Log.w(TAG, "Foreground app accent sync failed", it) }.isSuccess
            mainExecutor.execute {
                if (!active) return@execute
                mutableStatus.value = when {
                    !done -> Status.FAILED
                    desired == ConfigManager.accentDraft.value -> Status.SYNCED
                    else -> Status.PENDING
                }
                stopSelfResult(startId)
            }
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int) {
        active = false
        mutableStatus.value = Status.FAILED
        stopSelf()
    }

    override fun onTimeout(startId: Int, fgsType: Int) = onTimeout(startId)

    override fun onDestroy() {
        active = false
        worker.shutdown()
        if (mutableStatus.value == Status.SYNCING) mutableStatus.value = Status.PENDING
        UserThemeOperation.release(UserThemeOperation.Kind.ACCENT)
        super.onDestroy()
    }

    enum class Status { SYNCED, PENDING, SYNCING, FAILED }

    companion object {
        private const val TAG = "SukaAccent"
        private const val RETIRED_IDLE_JOB = 0x53414343
        private val mutableStatus = MutableStateFlow(Status.SYNCED)
        val status = mutableStatus.asStateFlow()

        fun init(context: Context) {
            context.getSystemService(JobScheduler::class.java)?.cancel(RETIRED_IDLE_JOB)
            ConfigManager.loadDraft()
            selectionChanged()
        }

        fun selectionChanged() {
            if (mutableStatus.value == Status.SYNCING) return
            mutableStatus.value = if (ConfigManager.accentDraft.value == ConfigManager.appliedChoice()) {
                Status.SYNCED
            } else Status.PENDING
        }

        fun select(accent: io.github.suzukinatsume.monoiconglass.config.SystemAccent, style: MonetStyle? = null) {
            if (!UserThemeOperation.acquire(UserThemeOperation.Kind.ACCENT)) return
            try {
                ConfigManager.selectDraft(accent, style)
                selectionChanged()
            } finally {
                UserThemeOperation.release(UserThemeOperation.Kind.ACCENT)
            }
        }

        fun start(context: Context) {
            if (!UserThemeOperation.acquire(UserThemeOperation.Kind.ACCENT)) return
            mutableStatus.value = Status.SYNCING
            runCatching {
                checkNotNull(context.startForegroundService(Intent(context, AccentSyncService::class.java)))
            }.onFailure {
                Log.w(TAG, "Unable to start accent sync", it)
                mutableStatus.value = Status.FAILED
                UserThemeOperation.release(UserThemeOperation.Kind.ACCENT)
            }
        }
    }
}
