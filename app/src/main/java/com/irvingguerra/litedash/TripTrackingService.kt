package com.irvingguerra.litedash

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat

/**
 * Owns background vehicle processing while a trip is being tracked.
 *
 * The service keeps the shared GPS/trip/odometer pipeline alive, asks a configured OBD adapter
 * to maintain its connection, and initializes TPMS so its own persisted alert policy can run.
 * TPMS is deliberately not forced into continuous BLE scanning: its repository decides whether
 * background alerts are enabled and applies its configured source/power policy.
 */
class TripTrackingService : Service() {
    private var tripAcquired = false
    private var obdKept = false

    override fun onCreate() {
        super.onCreate()
        createChannel()
        val notification = notification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        runCatching {
            val dependencies = (application as LiteDashApp).dependencies

            dependencies.trip.acquire()
            tripAcquired = true

            // Do not wake an OBD adapter the user explicitly disabled or never configured.
            if (dependencies.obdSaved() && dependencies.prefs.obdModule != false) {
                dependencies.obdLazy.value.keep()
                obdKept = true
            }

            // Instantiation starts TPMS' repository policy observer. It collects only when its
            // configured source and background-alert setting require it; no artificial UI hold.
            if (dependencies.tpmsSaved()) {
                dependencies.tpmsLazy.value
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        runCatching {
            val dependencies = (application as LiteDashApp).dependencies
            if (obdKept) dependencies.obdLazy.value.disconnect()
            if (tripAcquired) dependencies.trip.release()
        }
        obdKept = false
        tripAcquired = false
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.trip_tracking_channel),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.trip_tracking_notification)
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun notification(): Notification {
        val stopIntent = Intent(this, TripTrackingService::class.java).setAction(ACTION_STOP)
        val stopPending = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(getString(R.string.trip_tracking_notification))
            .setContentText(getString(R.string.trip_tracking_background))
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(0, getString(R.string.trip_tracking_stop), stopPending)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "trip_tracking"
        private const val NOTIFICATION_ID = 7314
        private const val ACTION_STOP = "com.irvingguerra.litedash.action.STOP_TRIP_TRACKING"
    }
}
