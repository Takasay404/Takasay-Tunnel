package com.takasay.tunnel.vpn

import java.io.BufferedReader
import java.io.DataOutputStream
import java.io.InputStreamReader
import java.net.NetworkInterface

/**
 * Optional root-based VPN hotspot tethering router (Magisk / KernelSU / APatch).
 * Routes traffic from active hotspot/tethering interfaces straight through tun0
 * so connected devices need NO manual proxy configuration.
 *
 * All rules are tagged/tracked and cleanly reverted when disabled or VPN stops.
 */
object RootHotspotRouter {

    private val TETHER_PREFIXES = listOf("ap", "swlan", "softap", "rndis", "usb", "bt-pan")

    @Volatile
    private var activeIfaces: List<String> = emptyList()

    @Volatile
    var isActive: Boolean = false
        private set

    fun isRootAvailable(): Boolean {
        return try {
            val res = runSu("id")
            res.first == 0 && res.second.contains("uid=0")
        } catch (_: Exception) {
            false
        }
    }

    fun detectHotspotInterfaces(): List<String> {
        val detected = mutableListOf<String>()
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return emptyList()
            for (ni in interfaces) {
                if (!ni.isUp || ni.isLoopback) continue
                val name = ni.name.lowercase()
                if (name.startsWith("tun") || name.startsWith("rmnet") || name.startsWith("ccmni")) continue
                if (TETHER_PREFIXES.any { name.startsWith(it) }) {
                    detected.add(ni.name)
                }
            }
        } catch (_: Exception) {
        }
        // Fallback: check via `ip -o addr show up` through root if Java enumeration missed ap0/wlan1
        if (detected.isEmpty()) {
            val out = runCatching { runSu("ip -o -4 addr show up").second }.getOrDefault("")
            for (line in out.lineSequence()) {
                val parts = line.trim().split(Regex("\\s+"))
                if (parts.size >= 2) {
                    val ifName = parts[1].lowercase()
                    if (TETHER_PREFIXES.any { ifName.startsWith(it) }) {
                        detected.add(parts[1])
                    }
                }
            }
        }
        return detected.distinct()
    }

    fun enable(tunIface: String = "tun0", onLog: (String) -> Unit): Boolean {
        if (!isRootAvailable()) {
            onLog("Root tidak terdeteksi — gunakan mode Proxy HTTP/SOCKS5 untuk Hotspot.")
            return false
        }

        val ifaces = detectHotspotInterfaces()
        if (ifaces.isEmpty()) {
            onLog("Root OK, tapi interface Hotspot (ap0/swlan/rndis) belum aktif. Nyalakan Hotspot dulu lalu reconnect.")
            return false
        }

        val cmds = mutableListOf<String>()
        cmds.add("echo 1 > /proc/sys/net/ipv4/ip_forward")
        cmds.add("iptables -t nat -C POSTROUTING -o $tunIface -j MASQUERADE 2>/dev/null || iptables -t nat -A POSTROUTING -o $tunIface -j MASQUERADE")
        cmds.add("iptables -t mangle -C FORWARD -o $tunIface -p tcp --tcp-flags SYN,RST SYN -j TCPMSS --clamp-mss-to-pmtu 2>/dev/null || iptables -t mangle -A FORWARD -o $tunIface -p tcp --tcp-flags SYN,RST SYN -j TCPMSS --clamp-mss-to-pmtu")

        for (iface in ifaces) {
            cmds.add("iptables -C FORWARD -i $iface -o $tunIface -j ACCEPT 2>/dev/null || iptables -I FORWARD 1 -i $iface -o $tunIface -j ACCEPT")
            cmds.add("iptables -C FORWARD -i $tunIface -o $iface -m state --state RELATED,ESTABLISHED -j ACCEPT 2>/dev/null || iptables -I FORWARD 1 -i $tunIface -o $iface -m state --state RELATED,ESTABLISHED -j ACCEPT")
            cmds.add("ip rule del iif $iface lookup $tunIface 2>/dev/null || true")
            cmds.add("ip rule add iif $iface lookup $tunIface pref 10500 2>/dev/null || true")
            // Add fallback route table copy in case ROM uses numeric table for tun0
            cmds.add("ip route replace default dev $tunIface table $tunIface 2>/dev/null || true")
        }

        val script = cmds.joinToString("\n")
        val (code, output) = runSu(script)
        if (code == 0) {
            activeIfaces = ifaces
            isActive = true
            onLog("Root VPN Hotspot AKTIF: ${ifaces.joinToString(", ")} -> $tunIface (tanpa proxy manual)")
            return true
        } else {
            onLog("Root Hotspot gagal (code=$code): ${output.take(180)}")
            return false
        }
    }

    fun disable(tunIface: String = "tun0", onLog: ((String) -> Unit)? = null) {
        if (!isActive && activeIfaces.isEmpty()) return
        val ifaces = activeIfaces
        val cmds = mutableListOf<String>()
        for (iface in ifaces) {
            cmds.add("iptables -D FORWARD -i $iface -o $tunIface -j ACCEPT 2>/dev/null || true")
            cmds.add("iptables -D FORWARD -i $tunIface -o $iface -m state --state RELATED,ESTABLISHED -j ACCEPT 2>/dev/null || true")
            cmds.add("ip rule del iif $iface lookup $tunIface 2>/dev/null || true")
        }
        cmds.add("iptables -t nat -D POSTROUTING -o $tunIface -j MASQUERADE 2>/dev/null || true")
        cmds.add("iptables -t mangle -D FORWARD -o $tunIface -p tcp --tcp-flags SYN,RST SYN -j TCPMSS --clamp-mss-to-pmtu 2>/dev/null || true")

        runCatching { runSu(cmds.joinToString("\n")) }
        activeIfaces = emptyList()
        isActive = false
        onLog?.invoke("Root VPN Hotspot rules dibersihkan.")
    }

    private fun runSu(command: String): Pair<Int, String> {
        val process = Runtime.getRuntime().exec("su")
        DataOutputStream(process.outputStream).use { os ->
            os.writeBytes(command)
            os.writeBytes("\nexit\n")
            os.flush()
        }
        val stdout = BufferedReader(InputStreamReader(process.inputStream)).readText()
        val stderr = BufferedReader(InputStreamReader(process.errorStream)).readText()
        val exitCode = process.waitFor()
        val combined = listOf(stdout.trim(), stderr.trim()).filter { it.isNotEmpty() }.joinToString(" | ")
        return exitCode to combined
    }
}
