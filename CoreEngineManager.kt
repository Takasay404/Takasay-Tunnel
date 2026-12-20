package com.takasay.tunnel.net

import com.takasay.tunnel.model.TunnelProfile
import com.takasay.tunnel.model.TunnelProtocol

object CoreEngineManager {
    fun isNativeEngineAvailable(protocol: TunnelProtocol): Boolean {
        return when (protocol) {
            TunnelProtocol.SSH -> true
            TunnelProtocol.VLESS,
            TunnelProtocol.VMESS,
            TunnelProtocol.TROJAN,
            TunnelProtocol.SHADOWSOCKS,
            TunnelProtocol.JSON -> classExists("libv2ray.Libv2ray") || classExists("com.v2ray.ang.service.V2RayServiceManager")
            TunnelProtocol.HYSTERIA2 -> classExists("io.nekohasekai.libbox.Libbox")
            TunnelProtocol.WIREGUARD -> classExists("com.wireguard.android.backend.GoBackend")
            TunnelProtocol.OPENVPN -> classExists("de.blinkt.openvpn.core.OpenVPNService")
            TunnelProtocol.PSIPHON -> classExists("ca.psiphon.PsiphonTunnel")
            TunnelProtocol.UDP_CUSTOM -> false
            TunnelProtocol.SLOWDNS -> false
        }
    }

    fun missingCoreMessage(profile: TunnelProfile): String {
        val coreName = when (profile.protocol) {
            TunnelProtocol.VLESS,
            TunnelProtocol.VMESS,
            TunnelProtocol.TROJAN,
            TunnelProtocol.SHADOWSOCKS,
            TunnelProtocol.JSON -> "Xray/V2Ray core (.aar)"
            TunnelProtocol.HYSTERIA2 -> "Hysteria2 / sing-box core (.aar)"
            TunnelProtocol.WIREGUARD -> "WireGuard GoBackend (.aar)"
            TunnelProtocol.OPENVPN -> "OpenVPN native core (.aar)"
            TunnelProtocol.UDP_CUSTOM -> "UDP Custom binary"
            TunnelProtocol.PSIPHON -> "Psiphon tunnel-core (.aar)"
            TunnelProtocol.SLOWDNS -> "DNSTT / SlowDNS binary"
            TunnelProtocol.SSH -> "SSH"
        }
        val extra = if (profile.transport.name != "RAW" || profile.security.name != "NONE") {
            " [${profile.transport.label}/${profile.security.label}]"
        } else {
            ""
        }
        return "Profil ${profile.protocol.label}$extra tersimpan (${profile.server}:${profile.port}), tetapi $coreName belum dibundel di build ini. Saat ini engine aktif: SSH (Direct, Direct+SNI, Proxy, Proxy+SNI, WS, WSS)."
    }

    private fun classExists(name: String): Boolean {
        return try {
            Class.forName(name)
            true
        } catch (_: Throwable) {
            false
        }
    }
}
