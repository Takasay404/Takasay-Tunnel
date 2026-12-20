package com.takasay.tunnel.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Typeface
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StyleSpan
import android.util.Log
import androidx.core.app.NotificationCompat
import com.takasay.tunnel.MainActivity
import hev.htproxy.TProxyService
import java.net.Socket

/**
 * Full system-wide VPN service bridging tun0 to local SOCKS5 (127.0.0.1:10808)
 * via native hev-socks5-tunnel.
 */
class TakasayVpnService : VpnService() {

    private var vpnInterface: ParcelFileDescriptor? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var connectivityManager: ConnectivityManager? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    @Volatile
    private var lastNetworkId: String? = null

    @Volatile
    private var running = false

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopVpn(notifyListener = true)
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_START, null -> {
                val socksPort = intent?.getIntExtra(EXTRA_SOCKS_PORT, 10808) ?: 10808
                val customDns = intent?.getStringExtra(EXTRA_DNS_SERVER)?.trim().orEmpty()
                val rootHotspot = intent?.getBooleanExtra(EXTRA_ROOT_HOTSPOT, false) ?: false
                startForegroundWithNotification()
                if (running) {
                    emitLog("Memperbarui sesi VPN...")
                    stopVpn(notifyListener = false)
                    startForegroundWithNotification()
                }
                startVpn(socksPort, customDns, rootHotspot)
            }
        }
        return START_STICKY
    }

    private fun acquireWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) return
            val pm = getSystemService(POWER_SERVICE) as? PowerManager ?: return
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "TakasayX::VpnKeepAlive").apply {
                setReferenceCounted(false)
                acquire()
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
            unregisterNetworkCallback()
            val cm = getSystemService(CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
            connectivityManager = cm
            val req = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                .build()
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    val id = network.toString()
                    val prev = lastNetworkId
                    lastNetworkId = id
                    if (prev != null && prev != id && running) {
                        emitLog("Jaringan berubah terdeteksi (Wi-Fi / Seluler).")
                        onNetworkChangedListener?.invoke()
                    }
                }
            }
            networkCallback = cb
            cm.registerNetworkCallback(req, cb)
        }
    }

    private fun unregisterNetworkCallback() {
        runCatching {
            val cb = networkCallback ?: return
            connectivityManager?.unregisterNetworkCallback(cb)
        }
        networkCallback = null
        lastNetworkId = null
    }

    private fun startVpn(socksPort: Int, customDns: String = "", rootHotspot: Boolean = false) {
        if (running) return
        instance = this

        val builder = Builder()
            .setSession("Takasay X")
            .setMtu(HevConfigWriter.TUN_MTU)
            .addAddress(HevConfigWriter.TUN_IPV4, 30)
            .addRoute("0.0.0.0", 0)
            .addDnsServer(HevConfigWriter.DNS_VIRTUAL_IP)
            .setMetered(false)

        if (customDns.isNotBlank()) {
            emitLog("DNS mode: mapdns (${HevConfigWriter.DNS_VIRTUAL_IP}) aktif — mencegah DNS macet pada server tanpa UDPGW")
        }

        // Exclude self from tun0 to prevent routing loops
        runCatching { builder.addDisallowedApplication(packageName) }

        val pfd = try {
            builder.establish()
        } catch (t: Throwable) {
            emitLog("VPN establish error: ${t.message ?: t.javaClass.simpleName}")
            null
        }

        if (pfd == null) {
            emitLog("VPN gagal dibuat. Pastikan izin VPN sudah diberikan.")
            stopForeground(STOP_FOREGROUND_REMOVE)
            instance = null
            stopSelf()
            return
        }

        vpnInterface = pfd
        running = true
        isRunning = true
        acquireWakeLock()
        registerNetworkCallback()

        val configFile = HevConfigWriter.write(
            context = this,
            socksHost = "127.0.0.1",
            socksPort = socksPort
        )

        val started = try {
            emitLog("tun0 aktif -> hev-socks5-tunnel (127.0.0.1:$socksPort, mtu=${HevConfigWriter.TUN_MTU}, fd=${pfd.fd})")
            val ok = TProxyService.TProxyStartService(configFile.absolutePath, pfd.fd)
            val alive = runCatching { TProxyService.TProxyIsRunning() }.getOrDefault(ok)
            emitLog("hev-socks5-tunnel start=$ok, running=$alive")
            if (ok && rootHotspot) {
                Thread {
                    Thread.sleep(600)
                    RootHotspotRouter.enable("tun0") { msg -> emitLog(msg) }
                }.start()
            }
            ok
        } catch (t: Throwable) {
            Log.e(TAG, "hev-socks5-tunnel error", t)
            emitLog("tun2socks error: ${t.message ?: t.javaClass.simpleName}")
            false
        }

        if (!started) {
            releaseWakeLock()
            unregisterNetworkCallback()
            running = false
            isRunning = false
            runCatching { pfd.close() }
            vpnInterface = null
            instance = null
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun stopVpn(notifyListener: Boolean) {
        unregisterNetworkCallback()
        releaseWakeLock()
        RootHotspotRouter.disable("tun0") { msg -> emitLog(msg) }
        if (!running && vpnInterface == null) {
            isRunning = false
            instance = null
            stopForeground(STOP_FOREGROUND_REMOVE)
            return
        }
        running = false
        isRunning = false

        runCatching { TProxyService.TProxyStopService() }
        runCatching { vpnInterface?.close() }
        vpnInterface = null
        instance = null

        emitLog("hev-socks5-tunnel berhenti.")
        stopForeground(STOP_FOREGROUND_REMOVE)
        if (notifyListener) {
            onStoppedListener?.invoke()
        }
    }

    private fun startForegroundWithNotification() {
        ensureChannel()

        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, TakasayVpnService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val boldStatus = SpannableString("Males Ribet").apply {
            setSpan(StyleSpan(Typeface.BOLD), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }

        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Takasay X")
            .setContentText(boldStatus)
            .setSmallIcon(android.R.drawable.stat_sys_warning)
            .setContentIntent(openPending)
            .setOngoing(true)
            .addAction(0, "Putus", stopPending)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Takasay X",
                NotificationManager.IMPORTANCE_LOW
            )
            nm?.createNotificationChannel(channel)
        }
    }

    override fun onRevoke() {
        stopVpn(notifyListener = true)
        stopSelf()
        super.onRevoke()
    }

    override fun onDestroy() {
        stopVpn(notifyListener = false)
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.takasay.tunnel.ACTION_START"
        const val ACTION_STOP = "com.takasay.tunnel.ACTION_STOP"
        const val EXTRA_SOCKS_PORT = "extra_socks_port"
        const val EXTRA_DNS_SERVER = "extra_dns_server"
        const val EXTRA_ROOT_HOTSPOT = "extra_root_hotspot"

        private const val CHANNEL_ID = "takasay_tunnel_vpn"
        private const val NOTIFICATION_ID = 1001
        private const val TAG = "TakasayVpnService"

        @Volatile
        private var instance: TakasayVpnService? = null

        @Volatile
        var isRunning: Boolean = false
            private set

        @Volatile
        var onLogListener: ((String) -> Unit)? = null

        @Volatile
        var onStoppedListener: (() -> Unit)? = null

        @Volatile
        var onNetworkChangedListener: (() -> Unit)? = null

        fun protectSocket(socket: Socket): Boolean {
            return instance?.protect(socket) ?: false
        }

        private fun emitLog(message: String) {
            Log.i(TAG, message)
            onLogListener?.invoke(message)
        }
    }
}
