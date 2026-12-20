package com.takasay.tunnel.net

import com.jcraft.jsch.ChannelDirectTCPIP
import com.jcraft.jsch.Session
import java.io.InputStream
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Local SOCKS5 server forwarding:
 * - TCP (CMD 0x01 CONNECT) via JSch direct-tcpip
 * - UDP (CMD 0x03 UDP ASSOCIATE) via BadVPN UDPGW over JSch direct-tcpip (for online games like MLBB/FF/PUBG)
 */
class LocalSocks5Server(
    private val session: Session,
    private val port: Int = 10808,
    private val bindHost: String = "127.0.0.1",
    private val udpEnabled: Boolean = true,
    private val udpgwPort: Int = 7300,
    private val onLog: (String) -> Unit
) {
    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null
    private val running = AtomicBoolean(false)
    private val executor = Executors.newCachedThreadPool()
    @Volatile private var udpgwCooldownUntilMs: Long = 0L

    fun start() {
        if (running.getAndSet(true)) return
        acceptThread = Thread {
            try {
                val ss = ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(InetAddress.getByName(bindHost), port), 256) }
                serverSocket = ss
                val udpInfo = if (udpEnabled) " + UDPGW(:$udpgwPort)" else " (TCP only)"
                onLog("Local SOCKS5 listening on $bindHost:$port$udpInfo")
                while (running.get() && !ss.isClosed) {
                    val client = ss.accept()
                    executor.submit { handleClient(client) }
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
        runCatching { executor.shutdownNow() }
    }

    private fun handleClient(client: Socket) {
        var channel: ChannelDirectTCPIP? = null
        try {
            client.soTimeout = 15000
            client.tcpNoDelay = true
            client.keepAlive = true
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

            // SOCKS5 request header
            val reqVer = cIn.read()
            val cmd = cIn.read()
            cIn.read() // RSV
            val atyp = cIn.read()
            if (reqVer != 0x05) return

            // Branch CMD 0x03: UDP ASSOCIATE (BadVPN UDPGW bridge)
            if (cmd == 0x03) {
                if (!udpEnabled) {
                    cOut.write(byteArrayOf(0x05, 0x07, 0x00, 0x01, 0, 0, 0, 0, 0, 0))
                    cOut.flush()
                    return
                }
                consumeAddressAndPort(cIn, atyp)
                handleUdpAssociate(client, cIn, cOut)
                return
            }

            // Branch CMD 0x01: TCP CONNECT
            if (cmd != 0x01) {
                cOut.write(byteArrayOf(0x05, 0x07, 0x00, 0x01, 0, 0, 0, 0, 0, 0))
                cOut.flush()
                return
            }

            val destHost = readAddress(cIn, atyp) ?: return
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

            val t1 = executor.submit { pipe(cIn, chOut) }
            pipe(chIn, cOut)
            runCatching { client.shutdownOutput() }
            runCatching { channel.disconnect() }
            t1.cancel(true)
        } catch (_: Exception) {
        } finally {
            try { channel?.disconnect() } catch (_: Exception) {}
            try { client.close() } catch (_: Exception) {}
        }
    }

    private fun handleUdpAssociate(client: Socket, cIn: InputStream, cOut: OutputStream) {
        var udpSocket: DatagramSocket? = null
        var gwChannel: ChannelDirectTCPIP? = null
        val alive = AtomicBoolean(true)

        val now = System.currentTimeMillis()
        if (now < udpgwCooldownUntilMs) {
            try { client.close() } catch (_: Exception) {}
            return
        }
        try {
            // Bind local UDP relay socket for hev-socks5-tunnel
            udpSocket = DatagramSocket(0, InetAddress.getByName("127.0.0.1"))
            val localPort = udpSocket.localPort

            // Open BadVPN UDPGW channel through active SSH session
            gwChannel = session.openChannel("direct-tcpip") as ChannelDirectTCPIP
            gwChannel.setHost("127.0.0.1")
            gwChannel.setPort(udpgwPort)
            val gwIn = gwChannel.inputStream
            val gwOut = gwChannel.outputStream
            gwChannel.connect(10000)
            onLog("UDPGW bridge aktif -> 127.0.0.1:$udpgwPort (relay UDP :$localPort)")

            // Reply SOCKS5 UDP ASSOCIATE success with 127.0.0.1:<localPort>
            val reply = byteArrayOf(
                0x05, 0x00, 0x00, 0x01,
                127, 0, 0, 1,
                ((localPort ushr 8) and 0xFF).toByte(),
                (localPort and 0xFF).toByte()
            )
            cOut.write(reply)
            cOut.flush()
            client.soTimeout = 0

            val nextConId = AtomicInteger(1)
            val keyToConId = ConcurrentHashMap<String, Int>()
            val conIdToClientAddr = ConcurrentHashMap<Int, SocketAddress>()
            val gwWriteLock = Any()

            // Watch control TCP socket: close UDP relay once client disconnects
            val watcher = Thread {
                try {
                    val buf = ByteArray(64)
                    while (running.get() && alive.get() && cIn.read(buf) != -1) {
                        // keep alive until EOF
                    }
                } catch (_: Exception) {
                } finally {
                    alive.set(false)
                    try { udpSocket.close() } catch (_: Exception) {}
                }
            }
            watcher.start()

            // Thread: UDPGW TCP -> local UDP socket (server -> game)
            val gwReader = Thread {
                try {
                    val lenBuf = ByteArray(2)
                    while (running.get() && alive.get()) {
                        if (readFully(gwIn, lenBuf) < 2) break
                        val frameLen = (lenBuf[0].toInt() and 0xFF) or ((lenBuf[1].toInt() and 0xFF) shl 8)
                        if (frameLen < 3 || frameLen > 65535) continue
                        val frame = ByteArray(frameLen)
                        if (readFully(gwIn, frame) < frameLen) break

                        val flags = frame[0].toInt() and 0xFF
                        if ((flags and 0x01) != 0) continue // keepalive
                        val conId = (frame[1].toInt() and 0xFF) or ((frame[2].toInt() and 0xFF) shl 8)
                        val isIpv6 = (flags and 0x02) != 0
                        val addrLen = if (isIpv6) 16 else 4
                        if (frameLen < 3 + addrLen + 2) continue

                        val srcAddrBytes = frame.copyOfRange(3, 3 + addrLen)
                        val srcPortHi = frame[3 + addrLen]
                        val srcPortLo = frame[4 + addrLen]
                        val payloadOffset = 3 + addrLen + 2
                        val payloadLen = frameLen - payloadOffset
                        val clientAddr = conIdToClientAddr[conId] ?: continue

                        // Wrap with SOCKS5 UDP header: [RSV(2)|FRAG(1)|ATYP(1)|ADDR|PORT(2)|DATA]
                        val outBuf = ByteArray(4 + addrLen + 2 + payloadLen)
                        outBuf[0] = 0x00
                        outBuf[1] = 0x00
                        outBuf[2] = 0x00
                        outBuf[3] = if (isIpv6) 0x04 else 0x01
                        System.arraycopy(srcAddrBytes, 0, outBuf, 4, addrLen)
                        outBuf[4 + addrLen] = srcPortHi
                        outBuf[5 + addrLen] = srcPortLo
                        System.arraycopy(frame, payloadOffset, outBuf, 6 + addrLen, payloadLen)

                        udpSocket.send(DatagramPacket(outBuf, outBuf.size, clientAddr))
                    }
                } catch (_: Exception) {
                } finally {
                    alive.set(false)
                }
            }
            gwReader.start()

            // Main loop: local UDP socket -> UDPGW TCP (game -> server)
            val rxBuf = ByteArray(65535)
            while (running.get() && alive.get()) {
                val pkt = DatagramPacket(rxBuf, rxBuf.size)
                udpSocket.receive(pkt)
                if (pkt.length < 10) continue
                val data = pkt.data
                val frag = data[2].toInt() and 0xFF
                if (frag != 0) continue // fragmented UDP not supported

                val atyp = data[3].toInt() and 0xFF
                var offset = 4
                val isIpv6: Boolean
                val dstAddrBytes: ByteArray
                when (atyp) {
                    0x01 -> {
                        if (pkt.length < offset + 4 + 2) continue
                        isIpv6 = false
                        dstAddrBytes = data.copyOfRange(offset, offset + 4)
                        offset += 4
                    }
                    0x04 -> {
                        if (pkt.length < offset + 16 + 2) continue
                        isIpv6 = true
                        dstAddrBytes = data.copyOfRange(offset, offset + 16)
                        offset += 16
                    }
                    0x03 -> {
                        val dLen = data[offset].toInt() and 0xFF
                        offset += 1
                        if (pkt.length < offset + dLen + 2) continue
                        val domain = String(data, offset, dLen, Charsets.UTF_8)
                        offset += dLen
                        val resolved = runCatching { InetAddress.getByName(domain).address }.getOrNull() ?: continue
                        isIpv6 = resolved.size == 16
                        dstAddrBytes = resolved
                    }
                    else -> continue
                }

                val dstPortHi = data[offset]
                val dstPortLo = data[offset + 1]
                val dstPort = ((dstPortHi.toInt() and 0xFF) shl 8) or (dstPortLo.toInt() and 0xFF)
                offset += 2
                val payloadLen = pkt.length - offset
                if (payloadLen < 0) continue

                val key = "${InetAddress.getByAddress(dstAddrBytes).hostAddress}:$dstPort"
                val conId = keyToConId.getOrPut(key) { ((nextConId.getAndIncrement() and 0x7FFF) % 65534) + 1 }
                conIdToClientAddr[conId] = pkt.socketAddress

                // Build BadVPN UDPGW frame: [len(2 LE)|flags(1)|conid(2 LE)|addr|port(2 BE)|payload]
                val frameLen = 1 + 2 + dstAddrBytes.size + 2 + payloadLen
                val frame = ByteArray(2 + frameLen)
                frame[0] = (frameLen and 0xFF).toByte()
                frame[1] = ((frameLen ushr 8) and 0xFF).toByte()
                frame[2] = if (isIpv6) 0x02 else 0x00
                frame[3] = (conId and 0xFF).toByte()
                frame[4] = ((conId ushr 8) and 0xFF).toByte()
                System.arraycopy(dstAddrBytes, 0, frame, 5, dstAddrBytes.size)
                frame[5 + dstAddrBytes.size] = dstPortHi
                frame[6 + dstAddrBytes.size] = dstPortLo
                System.arraycopy(data, offset, frame, 7 + dstAddrBytes.size, payloadLen)

                synchronized(gwWriteLock) {
                    gwOut.write(frame)
                    gwOut.flush()
                }
            }

            gwReader.join(400)
            watcher.join(200)
        } catch (e: Exception) {
            if (running.get()) {
                udpgwCooldownUntilMs = System.currentTimeMillis() + 20_000L
                onLog("UDPGW error (cooldown 20d, cek port $udpgwPort di server): ${e.message ?: e.javaClass.simpleName}")
            }
        } finally {
            alive.set(false)
            try { gwChannel?.disconnect() } catch (_: Exception) {}
            try { udpSocket?.close() } catch (_: Exception) {}
        }
    }

    private fun readAddress(cIn: InputStream, atyp: Int): String? {
        return when (atyp) {
            0x01 -> {
                val ip = ByteArray(4)
                if (readFully(cIn, ip) < 4) null else InetAddress.getByAddress(ip).hostAddress
            }
            0x03 -> {
                val len = cIn.read()
                if (len <= 0) null else {
                    val domain = ByteArray(len)
                    if (readFully(cIn, domain) < len) null else String(domain, Charsets.UTF_8)
                }
            }
            0x04 -> {
                val ip = ByteArray(16)
                if (readFully(cIn, ip) < 16) null else InetAddress.getByAddress(ip).hostAddress
            }
            else -> null
        }
    }

    private fun consumeAddressAndPort(cIn: InputStream, atyp: Int) {
        readAddress(cIn, atyp)
        val p = ByteArray(2)
        readFully(cIn, p)
    }

    private fun pipe(input: InputStream, output: OutputStream) {
        val buf = ByteArray(32 * 1024)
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

    private fun readFully(input: InputStream, buffer: ByteArray): Int {
        var total = 0
        while (total < buffer.size) {
            val n = input.read(buffer, total, buffer.size - total)
            if (n <= 0) break
            total += n
        }
        return total
    }
}
