package com.takasay.tunnel.net

import com.jcraft.jsch.SocketFactory
import com.takasay.tunnel.model.SshMode
import com.takasay.tunnel.model.TunnelProfile
import com.takasay.tunnel.vpn.TakasayVpnService
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.Base64
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

class TakasaySocketFactory(
    private val profile: TunnelProfile,
    private val onLog: (String) -> Unit
) : SocketFactory {

    override fun createSocket(host: String, port: Int): Socket {
        return when (profile.sshMode) {
            SshMode.DIRECT -> {
                onLog("Socket mode: Direct -> $host:$port")
                openProtectedSocket(host, port)
            }

            SshMode.DIRECT_SNI -> {
                val sniHost = profile.sni.ifBlank { host }
                onLog("Socket mode: Direct+SNI -> $host:$port (SNI: $sniHost)")
                wrapTlsWithSni(openProtectedSocket(host, port), sniHost, port)
            }

            SshMode.PROXY -> {
                val (pHost, pPort) = parseProxy(profile.proxy, host, port)
                onLog("Socket mode: Proxy -> $pHost:$pPort")
                val raw = openProtectedSocket(pHost, pPort)
                sendPayloadAndPeek(raw, host, port)
                raw
            }

            SshMode.PROXY_SNI -> {
                val (pHost, pPort) = parseProxy(profile.proxy, host, port)
                val sniHost = profile.sni.ifBlank { pHost }
                onLog("Socket mode: Proxy+SNI -> $pHost:$pPort (SNI: $sniHost)")
                val raw = openProtectedSocket(pHost, pPort)
                val tls = wrapTlsWithSni(raw, sniHost, pPort)
                sendPayloadAndPeek(tls, host, port)
                tls
            }

            SshMode.WS -> {
                val wsHost = profile.sni.ifBlank { host }
                val path = normalizePath(profile.wsPath)
                onLog("Socket mode: SSH+WS -> $host:$port (path: $path)")
                val raw = openProtectedSocket(host, port)
                sendWebSocketUpgrade(raw, wsHost, path)
                raw
            }

            SshMode.WSS -> {
                val sniHost = profile.sni.ifBlank { host }
                val path = normalizePath(profile.wsPath)
                onLog("Socket mode: SSH+WSS -> $host:$port (SNI: $sniHost, path: $path)")
                val raw = openProtectedSocket(host, port)
                val tls = wrapTlsWithSni(raw, sniHost, port)
                sendWebSocketUpgrade(tls, sniHost, path)
                tls
            }
        }
    }

    private fun openProtectedSocket(host: String, port: Int): Socket {
        val socket = Socket()
        TakasayVpnService.protectSocket(socket)
        socket.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
        return socket
    }

    private fun wrapTlsWithSni(base: Socket, sniHost: String, port: Int): Socket {
        val trustAll = arrayOf<TrustManager>(
            object : X509TrustManager {
                override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
                override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
                override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            }
        )
        val sslContext = SSLContext.getInstance("TLS")
        sslContext.init(null, trustAll, SecureRandom())
        val factory = sslContext.socketFactory
        val ssl = factory.createSocket(base, sniHost, port, true) as SSLSocket
        val params = ssl.sslParameters
        params.serverNames = listOf(SNIHostName(sniHost))
        ssl.sslParameters = params
        ssl.soTimeout = CONNECT_TIMEOUT_MS
        ssl.startHandshake()
        ssl.soTimeout = 0
        onLog("TLS handshake OK (${ssl.session.protocol})")
        return ssl
    }

    private fun normalizePath(rawPath: String): String {
        val clean = rawPath.trim()
        if (clean.isEmpty()) return "/"
        return if (clean.startsWith('/')) clean else "/$clean"
    }

    private fun sendWebSocketUpgrade(socket: Socket, hostHeader: String, path: String) {
        val nonce = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val wsKey = Base64.getEncoder().encodeToString(nonce)
        val req = buildString {
            append("GET $path HTTP/1.1\r\n")
            append("Host: $hostHeader\r\n")
            append("Upgrade: websocket\r\n")
            append("Connection: Upgrade\r\n")
            append("Sec-WebSocket-Key: $wsKey\r\n")
            append("Sec-WebSocket-Version: 13\r\n")
            append("\r\n")
        }
        val out = socket.getOutputStream()
        out.write(req.toByteArray(Charsets.ISO_8859_1))
        out.flush()
        onLog("WebSocket upgrade handshake sent ($path)")
        peekHttpResponse(socket)
    }

    private fun sendPayloadAndPeek(socket: Socket, targetHost: String, targetPort: Int) {
        val segments = PayloadEngine.renderSegments(profile.payload, targetHost, targetPort)
        val out = socket.getOutputStream()
        segments.forEachIndexed { idx, seg ->
            out.write(seg.toByteArray(Charsets.ISO_8859_1))
            out.flush()
            onLog("Payload segment #${idx + 1} sent (${seg.length} bytes)")
        }
        peekHttpResponse(socket)
    }

    private fun peekHttpResponse(socket: Socket) {
        socket.soTimeout = READ_TIMEOUT_MS
        try {
            val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.ISO_8859_1))
            val statusLine = reader.readLine()
            if (!statusLine.isNullOrBlank()) {
                onLog("Proxy response: $statusLine")
            }
            // Drain remaining HTTP response headers before handing stream to SSH
            while (true) {
                val line = reader.readLine() ?: break
                if (line.isEmpty()) break
            }
        } catch (_: Exception) {
            onLog("No immediate HTTP status line (continuing SSH stream)")
        } finally {
            socket.soTimeout = 0
        }
    }

    private fun parseProxy(proxyField: String, fallbackHost: String, fallbackPort: Int): Pair<String, Int> {
        val clean = proxyField.trim()
        if (clean.isEmpty()) return fallbackHost to fallbackPort
        val host = clean.substringBefore(':').ifBlank { fallbackHost }
        val port = clean.substringAfter(':', "").toIntOrNull() ?: fallbackPort
        return host to port
    }

    override fun getInputStream(socket: Socket): InputStream = socket.getInputStream()
    override fun getOutputStream(socket: Socket): OutputStream = socket.getOutputStream()

    companion object {
        private const val CONNECT_TIMEOUT_MS = 12000
        private const val READ_TIMEOUT_MS = 10000
    }
}
