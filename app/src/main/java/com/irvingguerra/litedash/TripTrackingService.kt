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
 * Keeps the shared trip repository and its GPS/odometer algorithms alive when the dashboard
 * Activity is backgrounded. Started while the Activity is visible, as required by Android's
 * foreground-location-service rules.
 */
class TripTrackingService : Service() {
    private var acquired = false

    override fun onCreate() {
        super.onCreate()
        createChannel()
        // A foreground notification must be posted immediately after a foreground service starts.
        val notification = notification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        runCatching {
            (application as LiteDashApp).dependencies.trip.acquire()
            acquired = true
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
        if (acquired) {
            runCatching { (application as LiteDashApp).dependencies.trip.release() }
            acquired = false
        }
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
