// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import dev.swingrdp.app.R
import java.util.function.Consumer

/** Keeps the existing process-owned RDP transport foreground only while a user session is active. */
internal class RdpSessionService : Service() {
    private val rdp = HostRuntime.rdp
    private val lifetime = Consumer<Boolean> { active -> if (!active) stopSessionService() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_KEEP -> {
                val manager = getSystemService(NotificationManager::class.java)
                manager.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.ux_rdp),
                    NotificationManager.IMPORTANCE_LOW))
                try {
                    startForeground(NOTIFICATION, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
                    rdp.trace("foreground-service-started")
                    rdp.observeLifetime(lifetime)
                } catch (_: SecurityException) {
                    rdp.trace("foreground-service-denied")
                    stopSelf(startId)
                } catch (_: ForegroundServiceStartNotAllowedException) {
                    rdp.trace("foreground-service-denied")
                    stopSelf(startId)
                }
            }
            ACTION_DISCONNECT -> {
                rdp.stop()
                if (!rdp.isActive) stopSessionService()
            }
            else -> stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    private fun notification(): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, DisplayActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE)
        val disconnect = PendingIntent.getService(this, 0, Intent(this, RdpSessionService::class.java).setAction(ACTION_DISCONNECT),
            PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL)
            .setContentTitle(getString(R.string.ux_session_notification))
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, getString(R.string.ux_disconnect), disconnect).build())
            .setOngoing(true)
            .build()
    }

    private fun stopSessionService() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        rdp.unobserveLifetime(lifetime)
        rdp.trace("foreground-service-ended")
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "rdp_session"
        private const val NOTIFICATION = 3391
        private const val ACTION_KEEP = "dev.swingrdp.app.KEEP_RDP"
        private const val ACTION_DISCONNECT = "dev.swingrdp.app.DISCONNECT_RDP"

        fun start(context: Context): Boolean = try {
            context.startForegroundService(Intent(context, RdpSessionService::class.java).setAction(ACTION_KEEP))
            true
        } catch (_: SecurityException) { false }
          catch (_: ForegroundServiceStartNotAllowedException) { false }
    }
}
