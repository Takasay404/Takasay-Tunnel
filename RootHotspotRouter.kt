package com.takasay.tunnel.vpn

import java.io.BufferedReader
import java.io.DataOutputStream
import java.io.InputStreamReader
import java.net.NetworkInterface
import java.util.concurrent.TimeUnit

/**
 * Root-based VPN hotspot tethering router (Magisk / KernelSU / APatch).
 * Uses numeric routing table 105 (pref 9000), rp_filter=0, NAT MASQUERADE,
 * and DNS DNAT -> mapdns (10.0.0.1:53) so connected PC/phones get internet & DNS
 * without manual proxy setup.
 */
object RootHotspotRouter {

    private val TETHER_PREFIXES = listOf("ap", "swlan", "softap", "rndis", "usb", "bt-pan")
    private const val ROUTE_TABLE_ID = "105"
    private const val RULE_PREF = "9000"
    private const val DNS_TARGET = HevConfigWriter.DNS_VIRTUAL_IP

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
        cmds.add("echo 0 > /proc/sys/net/ipv4/conf/all/rp_filter")
        cmds.add("echo 0 > /proc/sys/net/ipv4/conf/$tunIface/rp_filter 2>/dev/null || true")
        cmds.add("ip route replace default dev $tunIface table $ROUTE_TABLE_ID")
        cmds.add("ip route replace 198.18.0.0/15 dev $tunIface table $ROUTE_TABLE_ID 2>/dev/null || true")
        cmds.add("ip route replace 10.0.0.0/30 dev $tunIface table $ROUTE_TABLE_ID 2>/dev/null || true")
        cmds.add("iptables -t nat -C POSTROUTING -o $tunIface -j MASQUERADE 2>/dev/null || iptables -t nat -I POSTROUTING 1 -o $tunIface -j MASQUERADE")
        cmds.add("iptables -t mangle -C FORWARD -o $tunIface -p tcp --tcp-flags SYN,RST SYN -j TCPMSS --clamp-mss-to-pmtu 2>/dev/null || iptables -t mangle -I FORWARD 1 -o $tunIface -p tcp --tcp-flags SYN,RST SYN -j TCPMSS --clamp-mss-to-pmtu")

        for (iface in ifaces) {
            cmds.add("echo 0 > /proc/sys/net/ipv4/conf/$iface/rp_filter 2>/dev/null || true")
            cmds.add("iptables -C FORWARD -i $iface -o $tunIface -j ACCEPT 2>/dev/null || iptables -I FORWARD 1 -i $iface -o $tunIface -j ACCEPT")
            cmds.add("iptables -C FORWARD -i $tunIface -o $iface -m state --state RELATED,ESTABLISHED -j ACCEPT 2>/dev/null || iptables -I FORWARD 1 -i $tunIface -o $iface -m state --state RELATED,ESTABLISHED -j ACCEPT")
            // Redirect client DNS queries (UDP & TCP 53) straight to mapdns (10.0.0.1:53)
            cmds.add("iptables -t nat -C PREROUTING -i $iface -p udp --dport 53 -j DNAT --to-destination $DNS_TARGET:53 2>/dev/null || iptables -t nat -I PREROUTING 1 -i $iface -p udp --dport 53 -j DNAT --to-destination $DNS_TARGET:53")
            cmds.add("iptables -t nat -C PREROUTING -i $iface -p tcp --dport 53 -j DNAT --to-destination $DNS_TARGET:53 2>/dev/null || iptables -t nat -I PREROUTING 1 -i $iface -p tcp --dport 53 -j DNAT --to-destination $DNS_TARGET:53")
            cmds.add("ip rule del iif $iface lookup $ROUTE_TABLE_ID pref $RULE_PREF 2>/dev/null || true")
            cmds.add("ip rule del iif $iface lookup $ROUTE_TABLE_ID 2>/dev/null || true")
            cmds.add("ip rule del iif $iface lookup $tunIface 2>/dev/null || true")
            cmds.add("ip rule add from all iif $iface lookup $ROUTE_TABLE_ID pref $RULE_PREF")
        }

        val (code, output) = runSu(cmds.joinToString("\n"))
        if (code == 0) {
            val checkRule = runCatching { runSu("ip rule show | grep 'lookup $ROUTE_TABLE_ID'").second }.getOrDefault("")
            if (checkRule.isNotBlank()) {
                activeIfaces = ifaces
                isActive = true
                onLog("Root VPN Hotspot AKTIF: ${ifaces.joinToString(", ")} -> $tunIface (table $ROUTE_TABLE_ID, DNS->$DNS_TARGET)")
                return true
            }
            onLog("Root Hotspot gagal verifikasi rule table $ROUTE_TABLE_ID: $output")
            return false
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
            cmds.add("iptables -t nat -D PREROUTING -i $iface -p udp --dport 53 -j DNAT --to-destination $DNS_TARGET:53 2>/dev/null || true")
            cmds.add("iptables -t nat -D PREROUTING -i $iface -p tcp --dport 53 -j DNAT --to-destination $DNS_TARGET:53 2>/dev/null || true")
            cmds.add("ip rule del iif $iface lookup $ROUTE_TABLE_ID pref $RULE_PREF 2>/dev/null || true")
            cmds.add("ip rule del iif $iface lookup $ROUTE_TABLE_ID 2>/dev/null || true")
            cmds.add("ip rule del iif $iface lookup $tunIface 2>/dev/null || true")
        }
        cmds.add("ip route flush table $ROUTE_TABLE_ID 2>/dev/null || true")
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
        val finished = process.waitFor(8, TimeUnit.SECONDS)
        if (!finished) {
            process.destroyForcibly()
            return -1 to "Timeout menunggu izin root (su)"
        }
        val exitCode = process.exitValue()
        val combined = listOf(stdout.trim(), stderr.trim()).filter { it.isNotEmpty() }.joinToString(" | ")
        return exitCode to combined
    }
}
