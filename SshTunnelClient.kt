package com.takasay.tunnel.net

import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import com.takasay.tunnel.model.TunnelProfile
import java.util.Properties
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class SshTunnelClient(
    private val onLog: (String) -> Unit,
    private val onStateChanged: (Boolean) -> Unit
) {
    private var session: Session? = null
    private var socksServer: LocalSocks5Server? = null
    private var httpProxyServer: LocalHttpProxyServer? = null
    private var workerThread: Thread? = null
    private var monitorThread: Thread? = null
    private val cancelled = AtomicBoolean(false)
    private val connectionGen = AtomicInteger(0)

    @Volatile
    private var lastConnectMs: Long = 0L

    @Synchronized
    fun connect(profile: TunnelProfile, hotspotEnabled: Boolean = false, httpProxyPort: Int = HTTP_PROXY_PORT) {
        val now = System.currentTimeMillis()
        if (now - lastConnectMs < CONNECT_DEBOUNCE_MS) {
            return
        }
        lastConnectMs = now

        val myGen = connectionGen.incrementAndGet()
        cleanupLocked(notifyState = false)
        cancelled.set(false)

        startWorker(profile, hotspotEnabled, httpProxyPort, myGen, attempt = 0)
    }

    private fun startWorker(
        profile: TunnelProfile,
        hotspotEnabled: Boolean,
        httpProxyPort: Int,
        myGen: Int,
        attempt: Int
    ) {
        workerThread = Thread {
            var localSession: Session? = null
            try {
                if (myGen != connectionGen.get() || cancelled.get()) return@Thread
                val prefix = if (attempt > 0) "Reconnect #$attempt: " else ""
                onLog("${prefix}SSH [${profile.sshMode.label}] -> ${profile.server}:${profile.port} (user: ${profile.username})")

                val jsch = JSch()
                val s = jsch.getSession(profile.username, profile.server, profile.port)
                localSession = s
                s.setPassword(profile.password)
                s.setSocketFactory(TakasaySocketFactory(profile, onLog))

                val config = Properties().apply {
                    put("StrictHostKeyChecking", "no")
                    put("PreferredAuthentications", "password,keyboard-interactive")
                }
                s.setConfig(config)
                s.serverAliveInterval = 15000
                s.serverAliveCountMax = 3
                s.timeout = 20000
                s.connect(20000)

                if (myGen != connectionGen.get() || cancelled.get()) {
                    try { s.disconnect() } catch (_: Exception) {}
                    return@Thread
                }

                synchronized(this@SshTunnelClient) {
                    if (myGen != connectionGen.get() || cancelled.get()) {
                        try { s.disconnect() } catch (_: Exception) {}
                        return@Thread
                    }
                    session = s
                    val bindHost = if (hotspotEnabled) "0.0.0.0" else "127.0.0.1"
                    val socks = LocalSocks5Server(s, SOCKS_PORT, bindHost, profile.udpEnabled, profile.udpgwPort, onLog)
                    socks.start()
                    socksServer = socks
                    if (hotspotEnabled) {
                        val hp = LocalHttpProxyServer(s, httpProxyPort, "0.0.0.0", onLog)
                        hp.start()
                        httpProxyServer = hp
                        val ips = LocalHttpProxyServer.getHotspotIps()
                        val ipHint = ips.firstOrNull() ?: "192.168.43.1"
                        onLog("Hotspot Share ON -> Proxy HP teman: $ipHint:$httpProxyPort (SOCKS5 :$SOCKS_PORT)")
                    }
                }

                if (myGen != connectionGen.get() || cancelled.get()) return@Thread
                onLog("SSH authenticated! Server: ${s.serverVersion}")
                onLog("SOCKS5 ready at 127.0.0.1:$SOCKS_PORT — starting tun2socks...")
                onStateChanged(true)

                // Monitor active session and auto-reconnect on unexpected drop
                monitorThread = Thread {
                    try {
                        while (myGen == connectionGen.get() && !cancelled.get() && s.isConnected) {
                            Thread.sleep(2500)
                        }
                        if (myGen == connectionGen.get() && !cancelled.get()) {
                            onLog("Sesi SSH terputus mendadak, mencoba reconnect...")
                            scheduleReconnect(profile, hotspotEnabled, httpProxyPort, myGen, nextAttempt = 1)
                        }
                    } catch (_: InterruptedException) {
                    }
                }.also { it.start() }
            } catch (e: Exception) {
                try { localSession?.disconnect() } catch (_: Exception) {}
                if (myGen == connectionGen.get() && !cancelled.get()) {
                    onLog("SSH error: ${e.message ?: e.javaClass.simpleName}")
                    if (attempt in 1..MAX_RECONNECT_ATTEMPTS) {
                        scheduleReconnect(profile, hotspotEnabled, httpProxyPort, myGen, nextAttempt = attempt + 1)
                    } else {
                        onStateChanged(false)
                    }
                }
            }
        }.also { it.start() }
    }

    private fun scheduleReconnect(
        profile: TunnelProfile,
        hotspotEnabled: Boolean,
        httpProxyPort: Int,
        myGen: Int,
        nextAttempt: Int
    ) {
        if (nextAttempt > MAX_RECONNECT_ATTEMPTS) {
            if (myGen == connectionGen.get() && !cancelled.get()) {
                onLog("Auto-reconnect gagal setelah $MAX_RECONNECT_ATTEMPTS percobaan.")
                onStateChanged(false)
            }
            return
        }
        val delayMs = (2000L shl (nextAttempt - 1)).coerceAtMost(8000L)
        synchronized(this) {
            if (myGen != connectionGen.get() || cancelled.get()) return
            cleanupLocked(notifyState = false)
            cancelled.set(false)
        }
        onLog("Menunggu ${delayMs / 1000}d sebelum reconnect #$nextAttempt...")
        try {
            Thread.sleep(delayMs)
        } catch (_: InterruptedException) {
            return
        }
        if (myGen == connectionGen.get() && !cancelled.get()) {
            startWorker(profile, hotspotEnabled, httpProxyPort, myGen, nextAttempt)
        }
    }

    @Synchronized
    fun disconnect() {
        connectionGen.incrementAndGet()
        cleanupLocked(notifyState = true)
    }

    private fun cleanupLocked(notifyState: Boolean) {
        cancelled.set(true)
        monitorThread?.interrupt()
        monitorThread = null
        try {
            httpProxyServer?.stop()
        } catch (_: Exception) {
        }
        httpProxyServer = null
        try {
            socksServer?.stop()
        } catch (_: Exception) {
        }
        socksServer = null
        try {
            session?.disconnect()
        } catch (_: Exception) {
        }
        session = null
        workerThread?.interrupt()
        workerThread = null
        if (notifyState) {
            onStateChanged(false)
        }
    }

    companion object {
        const val SOCKS_PORT = 10808
        const val HTTP_PROXY_PORT = 8080
        private const val CONNECT_DEBOUNCE_MS = 500L
        private const val MAX_RECONNECT_ATTEMPTS = 3
    }
}
