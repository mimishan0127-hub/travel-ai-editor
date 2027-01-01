package com.travelaieditor.nativeapp.engine

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager

/**
 * Unified Android Foreground Service + Partial WakeLock that keeps BOTH:
 * 1. 5m–20m 4K hardware exports, AND
 * 2. Multi-video 10-Engine AI background analysis
 * alive and running at full speed even when the user locks the phone screen or switches to LINE/IG!
 */
class ExportForegroundService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    private fun acquireWakeLock() {
        try {
            if (wakeLock?.isHeld == true) return
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "TravelAIStudio::BgAiWorker").apply {
                setReferenceCounted(false)
                acquire(30 * 60 * 1000L) // 30-min safety cap
            }
        } catch (_: Exception) {}
    }

    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        } catch (_: Exception) {}
        wakeLock = null
    }

    override fun onDestroy() {
        releaseWakeLock()
        super.onDestroy()
    }

    override fun onTimeout(startId: Int) {
        // v20.0 Android 15 (API 35) dataSync 6-hour FGS timeout guard
        releaseWakeLock()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            releaseWakeLock()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        acquireWakeLock()
        val title = intent?.getStringExtra(EXTRA_TITLE) ?: "旅剪大腦 Pro 背景運算中"
        val text = intent?.getStringExtra(EXTRA_TEXT) ?: "背景安全運算中，鎖屏或切換 App 皆不會中斷..."
        val progress = intent?.getIntExtra(EXTRA_PROGRESS, 0) ?: 0
        val notif = buildNotification(title, text, progress)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                startForeground(NOTIF_ID, notif)
            }
        } catch (_: Exception) {
            // v20.0: never leak WakeLock if startForeground fails
            releaseWakeLock()
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun buildNotification(title: String, text: String, progress: Int): Notification {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(CHANNEL_ID, "影片硬體匯出進度", NotificationManager.IMPORTANCE_LOW)
            nm.createNotificationChannel(ch)
        }
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return builder
            .setContentTitle(title)
            .setContentText(text)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, progress.coerceIn(0, 100), progress <= 0)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "travel_ai_export_channel"
        private const val NOTIF_ID = 5101
        private const val ACTION_STOP = "STOP_EXPORT_FG"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_TEXT = "text"
        private const val EXTRA_PROGRESS = "progress"

        private fun createNotification(context: Context, title: String, text: String, progress: Int): Notification {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val ch = NotificationChannel(CHANNEL_ID, "影片硬體匯出進度", NotificationManager.IMPORTANCE_LOW)
                nm.createNotificationChannel(ch)
            }
            val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Notification.Builder(context, CHANNEL_ID)
            } else {
                @Suppress("DEPRECATION")
                Notification.Builder(context)
            }
            return builder
                .setContentTitle(title)
                .setContentText(text)
                .setSmallIcon(android.R.drawable.stat_sys_upload)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setProgress(100, progress.coerceIn(0, 100), progress <= 0)
                .build()
        }

        fun start(context: Context, detail: String) {
            try {
                val intent = Intent(context, ExportForegroundService::class.java).apply {
                    putExtra(EXTRA_TITLE, "🎬 旅剪大腦硬體匯出中 (2%)")
                    putExtra(EXTRA_TEXT, detail)
                    putExtra(EXTRA_PROGRESS, 2)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (_: Exception) {}
        }

        /**
         * Updates progress via NotificationManager.notify() directly — safe even when app is backgrounded on Android 12–15!
         */
        fun notifyProgress(context: Context, progressPct: Int, detail: String) {
            try {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                val notif = createNotification(context, "🎬 旅剪大腦硬體匯出中 ($progressPct%)", detail, progressPct)
                nm.notify(NOTIF_ID, notif)
            } catch (_: Exception) {}
        }

        /** v11.1 Starts Foreground Service + Partial WakeLock for screen-off AI video analysis! */
        fun startAnalysis(context: Context, totalVideos: Int) {
            try {
                val intent = Intent(context, ExportForegroundService::class.java).apply {
                    putExtra(EXTRA_TITLE, "🧠 AI 背景分析中 (0 / $totalVideos)")
                    putExtra(EXTRA_TEXT, "鎖屏或切換其他 App 皆會持續分析不中斷")
                    putExtra(EXTRA_PROGRESS, 1)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (_: Exception) {}
        }

        fun notifyAnalysisProgress(context: Context, done: Int, total: Int) {
            try {
                val pct = if (total > 0) ((done * 100) / total).coerceIn(1, 99) else 0
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                val notif = createNotification(
                    context,
                    "🧠 AI 背景分析中 ($done / $total · $pct%)",
                    "10 引擎背景運算中，可安心鎖屏或切至其他 App",
                    pct
                )
                nm.notify(NOTIF_ID, notif)
            } catch (_: Exception) {}
        }

        fun notifyQueueProgress(
            context: Context,
            projectName: String,
            done: Int,
            total: Int,
            pendingCount: Int,
            thermalBadge: String = ""
        ) {
            val pct = if (total > 0) ((done * 100) / total).coerceIn(0, 100) else 0
            val queueSuffix = if (pendingCount > 0) " · 排隊 +$pendingCount 案" else ""
            val title = "🧠 $projectName ($done / $total$queueSuffix)"
            val body = if (thermalBadge.isNotBlank()) {
                "$thermalBadge · 100% 全片精審中，可安心切至他案或鎖屏"
            } else {
                "v24.0 多專案佇列背景精審中，可安心切至他案或鎖屏"
            }
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.notify(NOTIF_ID, createNotification(context, title, body, pct))
        }

        fun stop(context: Context) {
            try {
                // v20.0: stopService works safely even when app is in background (Android 8+/15)
                context.stopService(Intent(context, ExportForegroundService::class.java))
            } catch (_: Exception) {}
        }
    }
}
