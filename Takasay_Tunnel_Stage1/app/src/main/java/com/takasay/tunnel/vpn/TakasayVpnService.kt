package com.takasay.tunnel.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.net.VpnService
import android.os.Build

/**
 * VpnService skeleton ready for Stage 3B native tun2socks (hev-socks5-tunnel arm64-v8a).
 */
class TakasayVpnService : VpnService() {

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        ensureChannel()
        val notification = Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("Takasay Tunnel")
            .setContentText("Local SOCKS5 ready (127.0.0.1:10808)")
            .setSmallIcon(android.R.drawable.stat_sys_warning)
            .build()
        startForeground(NOTIFICATION_ID, notification)
        return START_STICKY
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Takasay Tunnel VPN",
                NotificationManager.IMPORTANCE_LOW
            )
            nm?.createNotificationChannel(channel)
        }
    }

    companion object {
        const val ACTION_STOP = "com.takasay.tunnel.ACTION_STOP"
        private const val CHANNEL_ID = "takasay_tunnel_vpn"
        private const val NOTIFICATION_ID = 1001
    }
}
