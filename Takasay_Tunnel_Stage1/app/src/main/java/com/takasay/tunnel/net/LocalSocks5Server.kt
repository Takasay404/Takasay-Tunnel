package com.takasay.tunnel.net

import com.jcraft.jsch.ChannelDirectTCPIP
import com.jcraft.jsch.Session
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Lightweight local SOCKS5 server forwarding TCP connections through JSch direct-tcpip.
 * Ready to be connected to tun2socks in Stage 3B.
 */
class LocalSocks5Server(
    private val session: Session,
    private val port: Int = 10808,
    private val onLog: (String) -> Unit
) {
    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null
    private val running = AtomicBoolean(false)

    fun start() {
        if (running.getAndSet(true)) return
        acceptThread = Thread {
            try {
                val ss = ServerSocket(port, 50, InetAddress.getByName("127.0.0.1"))
                serverSocket = ss
                onLog("Local SOCKS5 listening on 127.0.0.1:$port")
                while (running.get() && !ss.isClosed) {
                    val client = ss.accept()
                    Thread { handleClient(client) }.start()
                }
            } catch (e: Exception) {
                if (running.get()) {
                    onLog("SOCKS5 error: ${e.message ?: e.javaClass.simpleName}")
                }
            }
        }.also { it.start() }
    }

    fun stop() {
        running.set(false)
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        serverSocket = null
        acceptThread?.interrupt()
        acceptThread = null
    }

    private fun handleClient(client: Socket) {
        var channel: ChannelDirectTCPIP? = null
        try {
            client.soTimeout = 15000
            val cIn = client.getInputStream()
            val cOut = client.getOutputStream()

            // SOCKS5 greeting
            val ver = cIn.read()
            if (ver != 0x05) return
            val nMethods = cIn.read()
            if (nMethods <= 0) return
            val methods = ByteArray(nMethods)
            if (readFully(cIn, methods) < nMethods) return
            cOut.write(byteArrayOf(0x05, 0x00)) // No auth
            cOut.flush()

            // SOCKS5 CONNECT request
            val reqVer = cIn.read()
            val cmd = cIn.read()
            cIn.read() // RSV
            val atyp = cIn.read()
            if (reqVer != 0x05 || cmd != 0x01) {
                cOut.write(byteArrayOf(0x05, 0x07, 0x00, 0x01, 0, 0, 0, 0, 0, 0))
                cOut.flush()
                return
            }

            val destHost = when (atyp) {
                0x01 -> {
                    val ip = ByteArray(4)
                    if (readFully(cIn, ip) < 4) return
                    InetAddress.getByAddress(ip).hostAddress ?: return
                }
                0x03 -> {
                    val len = cIn.read()
                    if (len <= 0) return
                    val domain = ByteArray(len)
                    if (readFully(cIn, domain) < len) return
                    String(domain, Charsets.UTF_8)
                }
                0x04 -> {
                    val ip = ByteArray(16)
                    if (readFully(cIn, ip) < 16) return
                    InetAddress.getByAddress(ip).hostAddress ?: return
                }
                else -> return
            }

            val portBytes = ByteArray(2)
            if (readFully(cIn, portBytes) < 2) return
            val destPort = ((portBytes[0].toInt() and 0xFF) shl 8) or (portBytes[1].toInt() and 0xFF)

            channel = session.openChannel("direct-tcpip") as ChannelDirectTCPIP
            channel.setHost(destHost)
            channel.setPort(destPort)
            val chIn = channel.inputStream
            val chOut = channel.outputStream
            channel.connect(10000)

            cOut.write(byteArrayOf(0x05, 0x00, 0x00, 0x01, 0, 0, 0, 0, 0, 0))
            cOut.flush()
            client.soTimeout = 0

            val t1 = Thread { pipe(cIn, chOut) }
            t1.start()
            pipe(chIn, cOut)
            t1.join(500)
        } catch (_: Exception) {
        } finally {
            try { channel?.disconnect() } catch (_: Exception) {}
            try { client.close() } catch (_: Exception) {}
        }
    }

    private fun pipe(input: InputStream, output: OutputStream) {
        val buf = ByteArray(16384)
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

    private fun readFully(input: InputStream, buf: ByteArray): Int {
        var total = 0
        while (total < buf.size) {
            val n = input.read(buf, total, buf.size - total)
            if (n < 0) break
            total += n
        }
        return total
    }
}
