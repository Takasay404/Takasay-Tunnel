package com.takasay.tunnel.net

import com.jcraft.jsch.ChannelDirectTCPIP
import com.jcraft.jsch.Session
import java.io.BufferedInputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.concurrent.Executors
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Lightweight local HTTP/HTTPS CONNECT proxy sharing the active SSH tunnel
 * with devices connected to Android Hotspot / Wi-Fi (no root required).
 */
class LocalHttpProxyServer(
    private val session: Session,
    private val port: Int = 8080,
    private val bindHost: String = "0.0.0.0",
    private val onLog: (String) -> Unit
) {
    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null
    private val running = AtomicBoolean(false)
    private val executor = Executors.newCachedThreadPool()

    fun start() {
        if (running.getAndSet(true)) return
        acceptThread = Thread {
            try {
                val ss = ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(InetAddress.getByName(bindHost), port), 128) }
                serverSocket = ss
                onLog("Hotspot HTTP Proxy aktif di $bindHost:$port")
                while (running.get() && !ss.isClosed) {
                    val client = ss.accept()
                    executor.submit { handleClient(client) }
                }
            } catch (e: Exception) {
                if (running.get()) {
                    onLog("HTTP Proxy error: ${e.message ?: e.javaClass.simpleName}")
                }
            }
        }.also { it.start() }
    }

    fun stop() {
        running.set(false)
        try { serverSocket?.close() } catch (_: Exception) {}
        serverSocket = null
        acceptThread?.interrupt()
        acceptThread = null
        runCatching { executor.shutdownNow() }
    }

    private fun handleClient(client: Socket) {
        var channel: ChannelDirectTCPIP? = null
        try {
            client.soTimeout = 15000
            client.tcpNoDelay = true
            client.keepAlive = true
            val cIn = BufferedInputStream(client.getInputStream())
            val cOut = client.getOutputStream()

            val headerBytes = readHeaders(cIn) ?: return
            val headerText = String(headerBytes, Charsets.ISO_8859_1)
            val lines = headerText.split("\r\n")
            if (lines.isEmpty()) return

            val reqParts = lines[0].split(" ")
            if (reqParts.size < 2) return
            val method = reqParts[0].uppercase()
            val target = reqParts[1]

            if (method == "CONNECT") {
                val hp = parseHostPort(target, 443) ?: return
                channel = session.openChannel("direct-tcpip") as ChannelDirectTCPIP
                channel.setHost(hp.first)
                channel.setPort(hp.second)
                val chIn = channel.inputStream
                val chOut = channel.outputStream
                channel.connect(10000)

                cOut.write("HTTP/1.1 200 Connection Established\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
                cOut.flush()
                client.soTimeout = 0

                val t1 = Thread { pipe(cIn, chOut) }
                t1.start()
                pipe(chIn, cOut)
                t1.join(400)
            } else {
                // Plain HTTP proxy request (GET http://example.com/path HTTP/1.1)
                val hostHeader = lines.firstOrNull { it.startsWith("Host:", ignoreCase = true) }
                    ?.substringAfter(":")?.trim()
                val (host, destPort, originPath) = if (target.startsWith("http://", ignoreCase = true)) {
                    val withoutScheme = target.substring(7)
                    val slashIdx = withoutScheme.indexOf('/')
                    val hostPortPart = if (slashIdx >= 0) withoutScheme.substring(0, slashIdx) else withoutScheme
                    val pathPart = if (slashIdx >= 0) withoutScheme.substring(slashIdx) else "/"
                    val hp = parseHostPort(hostPortPart, 80) ?: return
                    Triple(hp.first, hp.second, pathPart)
                } else {
                    val hp = parseHostPort(hostHeader ?: return, 80) ?: return
                    Triple(hp.first, hp.second, target)
                }

                channel = session.openChannel("direct-tcpip") as ChannelDirectTCPIP
                channel.setHost(host)
                channel.setPort(destPort)
                val chIn = channel.inputStream
                val chOut = channel.outputStream
                channel.connect(10000)

                val version = if (reqParts.size >= 3) reqParts[2] else "HTTP/1.1"
                val rebuilt = buildString {
                    append("$method $originPath $version\r\n")
                    for (i in 1 until lines.size) {
                        val line = lines[i]
                        if (line.isEmpty()) continue
                        if (line.startsWith("Proxy-Connection:", ignoreCase = true)) continue
                        append("$line\r\n")
                    }
                    append("\r\n")
                }
                chOut.write(rebuilt.toByteArray(Charsets.ISO_8859_1))
                chOut.flush()
                client.soTimeout = 0

                val t1 = Thread { pipe(cIn, chOut) }
                t1.start()
                pipe(chIn, cOut)
                t1.join(400)
            }
        } catch (_: Exception) {
        } finally {
            try { channel?.disconnect() } catch (_: Exception) {}
            try { client.close() } catch (_: Exception) {}
        }
    }

    private fun readHeaders(input: InputStream): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        var state = 0
        while (out.size() < 32 * 1024) {
            val b = input.read()
            if (b == -1) return null
            out.write(b)
            state = when (state) {
                0 -> if (b == '\r'.code) 1 else 0
                1 -> if (b == '\n'.code) 2 else 0
                2 -> if (b == '\r'.code) 3 else 0
                3 -> if (b == '\n'.code) return out.toByteArray() else 0
                else -> 0
            }
        }
        return null
    }

    private fun parseHostPort(raw: String, defaultPort: Int): Pair<String, Int>? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        return if (trimmed.startsWith("[")) {
            val closeIdx = trimmed.indexOf(']')
            if (closeIdx <= 1) return null
            val host = trimmed.substring(1, closeIdx)
            val port = trimmed.substring(closeIdx + 1).removePrefix(":").toIntOrNull() ?: defaultPort
            host to port
        } else {
            val colonIdx = trimmed.lastIndexOf(':')
            if (colonIdx > 0) {
                val host = trimmed.substring(0, colonIdx)
                val port = trimmed.substring(colonIdx + 1).toIntOrNull() ?: defaultPort
                host to port
            } else {
                trimmed to defaultPort
            }
        }
    }

    private fun pipe(input: InputStream, output: OutputStream) {
        val buf = ByteArray(16 * 1024)
        try {
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                output.write(buf, 0, n)
                output.flush()
            }
        } catch (_: Exception) {
        }
    }

    companion object {
        fun getHotspotIps(): List<String> {
            val results = mutableListOf<String>()
            try {
                val interfaces = NetworkInterface.getNetworkInterfaces() ?: return emptyList()
                for (ni in interfaces) {
                    if (!ni.isUp || ni.isLoopback) continue
                    val name = ni.name.lowercase()
                    if (name.startsWith("tun") || name.startsWith("rmnet") || name.startsWith("ccmni")) continue
                    for (addr in ni.inetAddresses) {
                        if (addr is Inet4Address && !addr.isLoopbackAddress) {
                            addr.hostAddress?.let { results.add(it) }
                        }
                    }
                }
            } catch (_: Exception) {
            }
            return results.distinct()
        }
    }
}
