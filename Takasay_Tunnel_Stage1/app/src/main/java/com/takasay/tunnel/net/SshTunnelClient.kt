package com.takasay.tunnel.net

import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import com.takasay.tunnel.model.TunnelProfile
import java.util.Properties
import java.util.concurrent.atomic.AtomicBoolean

class SshTunnelClient(
    private val onLog: (String) -> Unit,
    private val onStateChanged: (Boolean) -> Unit
) {
    private var session: Session? = null
    private var socksServer: LocalSocks5Server? = null
    private var httpProxyServer: LocalHttpProxyServer? = null
    private var workerThread: Thread? = null
    private val cancelled = AtomicBoolean(false)

    fun connect(profile: TunnelProfile, hotspotEnabled: Boolean = false, httpProxyPort: Int = HTTP_PROXY_PORT) {
        disconnect()
        cancelled.set(false)

        workerThread = Thread {
            try {
                onLog("SSH [${profile.sshMode.label}] -> ${profile.server}:${profile.port} (user: ${profile.username})")

                val jsch = JSch()
                val s = jsch.getSession(profile.username, profile.server, profile.port)
                s.setPassword(profile.password)
                s.setSocketFactory(TakasaySocketFactory(profile, onLog))

                val config = Properties().apply {
                    put("StrictHostKeyChecking", "no")
                    put("PreferredAuthentications", "password,keyboard-interactive")
                }
                s.setConfig(config)
                // KeepAlive prevents silent mobile NAT drops ("connected but no internet")
                s.serverAliveInterval = 15000
                s.serverAliveCountMax = 3
                s.timeout = 15000
                s.connect(15000)

                if (cancelled.get()) {
                    s.disconnect()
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

                onLog("SSH authenticated! Server: ${s.serverVersion}")
                onLog("SOCKS5 ready at 127.0.0.1:$SOCKS_PORT — starting tun2socks...")
                onStateChanged(true)
            } catch (e: Exception) {
                if (!cancelled.get()) {
                    onLog("SSH error: ${e.message ?: e.javaClass.simpleName}")
                }
                onStateChanged(false)
            }
        }.also { it.start() }
    }

    fun disconnect() {
        cancelled.set(true)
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
        onStateChanged(false)
    }

    companion object {
        const val SOCKS_PORT = 10808
        const val HTTP_PROXY_PORT = 8080
    }
}
