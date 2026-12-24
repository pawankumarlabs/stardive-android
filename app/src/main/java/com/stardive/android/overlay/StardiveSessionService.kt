package com.stardive.android.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkRequest
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.stardive.android.R
import com.stardive.android.data.SessionController
import com.stardive.android.protocol.AgentStatus
import com.stardive.android.ui.MainActivity

/**
 * Foreground service that keeps voice capture, live MediaProjection screen mirroring,
 * and the floating pill overlay alive while the user operates other apps.
 *
 * Strictly handles Android 14/15 foreground service rules: only requests
 * FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION after user consent has been granted.
 * Holds a PARTIAL_WAKE_LOCK while active and watches network recovery so Stardive stays responsive.
 */
class StardiveSessionService : Service() {

    private val notificationManager by lazy {
        getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    }
    private var wakeLock: PowerManager.WakeLock? = null
    private var connectivityManager: ConnectivityManager? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        acquireWakeLock()
        registerNetworkCallback()
    }

    override fun onDestroy() {
        unregisterNetworkCallback()
        releaseWakeLock()
        super.onDestroy()
    }

    private fun acquireWakeLock() {
        runCatching {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            if (wakeLock == null) {
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "stardive:session").apply {
                    setReferenceCounted(false)
                }
            }
            if (wakeLock?.isHeld == false) {
                wakeLock?.acquire(3 * 60 * 60 * 1000L) // 3 hours max safety cap
            }
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        wakeLock = null
    }

    private fun registerNetworkCallback() {
        runCatching {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    SessionController.get(applicationContext).onNetworkAvailable()
                }
            }
            cm.registerNetworkCallback(NetworkRequest.Builder().build(), cb)
            connectivityManager = cm
            networkCallback = cb
        }
    }

    private fun unregisterNetworkCallback() {
        runCatching {
            val cb = networkCallback ?: return
            connectivityManager?.unregisterNetworkCallback(cb)
        }
        networkCallback = null
        connectivityManager = null
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                releaseWakeLock()
                SessionController.get(applicationContext).stopAsync()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_CANCEL_COUNTDOWN -> {
                SessionController.get(applicationContext).cancelCountdownAsync()
                return START_STICKY
            }
            ACTION_UPDATE -> {
                val label = intent.getStringExtra(EXTRA_LABEL) ?: "Listening"
                val detail = intent.getStringExtra(EXTRA_DETAIL).orEmpty()
                val countdown = intent.getIntExtra(EXTRA_COUNTDOWN, -1).takeIf { it >= 0 }
                val mirroring = intent.getBooleanExtra(EXTRA_MIRRORING, false)
                notificationManager.notify(NOTIFICATION_ID, buildNotification(label, detail, countdown, mirroring))
                return START_STICKY
            }
            ACTION_START_WITH_MIRROR -> {
                val notification = buildNotification("Listening · LIVE", "Live screen mirroring active", null, true)
                startForegroundWithType(notification, withMediaProjection = true)
                // Notify SessionController that FGS with mediaProjection type is now active
                SessionController.get(applicationContext).onMirrorServiceReady()
                return START_STICKY
            }
            else -> {
                val notification = buildNotification("Listening", "Say what you want done.", null, false)
                startForegroundWithType(notification, withMediaProjection = false)
                return START_STICKY
            }
        }
    }

    private fun startForegroundWithType(notification: Notification, withMediaProjection: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                if (withMediaProjection) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                } else {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                }
            } else {
                0
            }
            startForeground(NOTIFICATION_ID, notification, type)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.notification_channel_desc)
                setShowBadge(false)
            }
            notificationManager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(label: String, detail: String, countdown: Int?, mirroring: Boolean): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, StardiveSessionService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val baseTitle = if (countdown != null) "$label ($countdown)" else label
        val title = if (mirroring && !baseTitle.contains("LIVE")) "$baseTitle · LIVE" else baseTitle
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle(title)
            .setContentText(detail.ifBlank { "Tap to open Stardive" })
            .setOngoing(true)
            .setContentIntent(openIntent)
            .setPriority(NotificationCompat.PRIORITY_LOW)

        if (countdown != null) {
            val cancelIntent = PendingIntent.getService(
                this,
                2,
                Intent(this, StardiveSessionService::class.java).apply { action = ACTION_CANCEL_COUNTDOWN },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            builder.addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancel ($countdown)", cancelIntent)
        }
        builder.addAction(android.R.drawable.ic_media_pause, "Stop", stopIntent)
        return builder.build()
    }

    companion object {
        private const val CHANNEL_ID = "stardive_session"
        private const val NOTIFICATION_ID = 4201
        const val ACTION_START = "com.stardive.android.START"
        const val ACTION_START_WITH_MIRROR = "com.stardive.android.START_WITH_MIRROR"
        const val ACTION_UPDATE = "com.stardive.android.UPDATE"
        const val ACTION_STOP = "com.stardive.android.STOP"
        const val ACTION_CANCEL_COUNTDOWN = "com.stardive.android.CANCEL_COUNTDOWN"
        const val EXTRA_LABEL = "label"
        const val EXTRA_DETAIL = "detail"
        const val EXTRA_COUNTDOWN = "countdown"
        const val EXTRA_MIRRORING = "mirroring"

        fun start(context: Context, withMirror: Boolean = false) {
            val intent = Intent(context, StardiveSessionService::class.java).apply {
                action = if (withMirror) ACTION_START_WITH_MIRROR else ACTION_START
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun update(context: Context, status: AgentStatus, mirroring: Boolean = false) {
            val intent = Intent(context, StardiveSessionService::class.java).apply {
                action = ACTION_UPDATE
                putExtra(EXTRA_LABEL, status.label)
                putExtra(EXTRA_DETAIL, status.detail)
                putExtra(EXTRA_COUNTDOWN, status.countdown ?: -1)
                putExtra(EXTRA_MIRRORING, mirroring)
            }
            runCatching { context.startService(intent) }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, StardiveSessionService::class.java)) }
        }
    }
}
