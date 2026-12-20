package com.takasay.tunnel.model

import android.net.Uri
import android.util.Base64
import org.json.JSONObject
import java.util.UUID

enum class TunnelProtocol(val label: String) {
    SSH("SSH"),
    VLESS("VLESS"),
    VMESS("VMESS"),
    TROJAN("TROJAN"),
    SHADOWSOCKS("SS"),
    WIREGUARD("WG"),
    HYSTERIA2("HY2"),
    OPENVPN("OVPN"),
    UDP_CUSTOM("UDP"),
    PSIPHON("PSIPHON"),
    SLOWDNS("DNSTT"),
    JSON("JSON")
}

enum class SshMode(val label: String) {
    DIRECT("Direct"),
    DIRECT_SNI("Direct+SNI"),
    PROXY("Proxy"),
    PROXY_SNI("Proxy+SNI"),
    WS("WS"),
    WSS("WSS")
}

enum class V2RayTransport(val label: String) {
    RAW("RAW"),
    WS("WS"),
    GRPC("gRPC"),
    HTTP_UPGRADE("HTTPUpgrade"),
    XHTTP("XHTTP"),
    MKCP("mKCP")
}

enum class TunnelSecurity(val label: String) {
    NONE("None"),
    TLS("TLS"),
    REALITY("REALITY")
}

data class TunnelProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val protocol: TunnelProtocol,
    val server: String,
    val port: Int,
    val rawConfig: String,
    val username: String = "",
    val password: String = "",
    val sni: String = "",
    val proxy: String = "",
    val payload: String = "",
    val useTls: Boolean = false,
    val sshMode: SshMode = SshMode.DIRECT,
    val udpEnabled: Boolean = true,
    val udpgwPort: Int = 7300,
    val wsPath: String = "/",
    val transport: V2RayTransport = V2RayTransport.RAW,
    val security: TunnelSecurity = TunnelSecurity.NONE,
    val dnsServer: String = "",
    val pubKey: String = ""
)

object ConfigParser {
    private val SSH_SHORT_REGEX = Regex("^([^@\\s:]+):(\\d+)@([^:\\s]+):([^\\s]+)$")

    fun parse(input: String): Result<TunnelProfile> {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("Config kosong."))
        }

        return try {
            when {
                trimmed.startsWith("ssh://", ignoreCase = true) -> parseSshUri(trimmed)
                SSH_SHORT_REGEX.matches(trimmed) -> parseSshShort(trimmed)
                trimmed.startsWith("vless://", ignoreCase = true) -> parseXrayUri(trimmed, TunnelProtocol.VLESS)
                trimmed.startsWith("trojan://", ignoreCase = true) -> parseXrayUri(trimmed, TunnelProtocol.TROJAN)
                trimmed.startsWith("vmess://", ignoreCase = true) -> parseVmess(trimmed)
                trimmed.startsWith("ss://", ignoreCase = true) -> parseShadowsocks(trimmed)
                trimmed.startsWith("hy2://", ignoreCase = true) || trimmed.startsWith("hysteria2://", ignoreCase = true) ->
                    parseSimpleUri(trimmed, TunnelProtocol.HYSTERIA2, 443)
                trimmed.startsWith("wireguard://", ignoreCase = true) || trimmed.startsWith("wg://", ignoreCase = true) ->
                    parseSimpleUri(trimmed, TunnelProtocol.WIREGUARD, 51820)
                trimmed.contains("[Interface]") && trimmed.contains("[Peer]") -> parseWireGuardIni(trimmed)
                trimmed.startsWith("udp://", ignoreCase = true) ->
                    parseSimpleUri(trimmed, TunnelProtocol.UDP_CUSTOM, 36712)
                trimmed.startsWith("dnstt://", ignoreCase = true) || trimmed.startsWith("slowdns://", ignoreCase = true) ->
                    parseSlowDnsUri(trimmed)
                trimmed.startsWith("psiphon://", ignoreCase = true) ->
                    parseSimpleUri(trimmed, TunnelProtocol.PSIPHON, 443)
                looksLikeOvpn(trimmed) -> parseOpenVpn(trimmed)
                trimmed.startsWith("{") -> parseJson(trimmed)
                else -> Result.failure(
                    IllegalArgumentException(
                        "Format belum didukung. Gunakan host:port@user:pass, ssh://, vless://, vmess://, trojan://, ss://, hy2://, wg://, udp://, dnstt://, psiphon://, .ovpn, atau JSON."
                    )
                )
            }
        } catch (e: Exception) {
            Result.failure(IllegalArgumentException("Gagal membaca config: ${e.message ?: "format tidak valid"}"))
        }
    }

    private fun parseModeString(rawMode: String?): SshMode? {
        return when (rawMode?.trim()?.uppercase()) {
            "DIRECT" -> SshMode.DIRECT
            "DIRECT_SNI", "DIRECT+SNI", "SSL", "TLS", "SNI" -> SshMode.DIRECT_SNI
            "PROXY", "HTTP", "HTTP_PROXY" -> SshMode.PROXY
            "PROXY_SNI", "PROXY+SNI", "SSL_PROXY", "TLS_PROXY" -> SshMode.PROXY_SNI
            "WS", "WEBSOCKET", "SSH_WS" -> SshMode.WS
            "WSS", "WS_TLS", "WS_SSL", "SSH_WSS" -> SshMode.WSS
            else -> null
        }
    }

    private fun parseTransport(raw: String?): V2RayTransport {
        return when (raw?.trim()?.lowercase()) {
            "ws", "websocket" -> V2RayTransport.WS
            "grpc" -> V2RayTransport.GRPC
            "httpupgrade", "http_upgrade", "upgrade" -> V2RayTransport.HTTP_UPGRADE
            "xhttp", "splithttp" -> V2RayTransport.XHTTP
            "kcp", "mkcp" -> V2RayTransport.MKCP
            else -> V2RayTransport.RAW
        }
    }

    private fun parseSecurity(raw: String?): TunnelSecurity {
        return when (raw?.trim()?.lowercase()) {
            "tls", "ssl" -> TunnelSecurity.TLS
            "reality" -> TunnelSecurity.REALITY
            else -> TunnelSecurity.NONE
        }
    }

    private fun inferSshMode(port: Int, proxy: String, sni: String): SshMode = when {
        proxy.isNotBlank() && (port == 443 || sni.isNotBlank()) -> SshMode.PROXY_SNI
        proxy.isNotBlank() -> SshMode.PROXY
        port == 443 || sni.isNotBlank() -> SshMode.DIRECT_SNI
        else -> SshMode.DIRECT
    }

    private fun isTlsMode(mode: SshMode): Boolean =
        mode == SshMode.DIRECT_SNI || mode == SshMode.PROXY_SNI || mode == SshMode.WSS

    private fun parseSshShort(
        raw: String,
        customName: String = "",
        proxy: String = "",
        payload: String = "",
        sniOverride: String = "",
        wsPath: String = "/",
        modeOverride: SshMode? = null
    ): Result<TunnelProfile> {
        val match = SSH_SHORT_REGEX.matchEntire(raw)
            ?: return Result.failure(IllegalArgumentException("Format SSH harus host:port@username:password"))
        val host = match.groupValues[1]
        val port = match.groupValues[2].toIntOrNull() ?: 443
        val user = match.groupValues[3]
        val pass = match.groupValues[4]
        val mode = modeOverride ?: inferSshMode(port, proxy, sniOverride)
        val useTls = isTlsMode(mode)
        val sni = sniOverride.ifBlank { if (useTls) host else "" }
        return Result.success(
            TunnelProfile(
                name = customName.ifBlank { "$host:$port" },
                protocol = TunnelProtocol.SSH,
                server = host,
                port = port,
                rawConfig = raw,
                username = user,
                password = pass,
                sni = sni,
                proxy = proxy,
                payload = payload,
                useTls = useTls,
                sshMode = mode,
                wsPath = wsPath.ifBlank { "/" }
            )
        )
    }

    private fun parseSshUri(raw: String): Result<TunnelProfile> {
        val uri = Uri.parse(raw)
        val host = uri.host ?: return Result.failure(IllegalArgumentException("Host SSH tidak ditemukan."))
        val port = if (uri.port > 0) uri.port else 22
        val userInfo = uri.userInfo ?: ""
        val user = userInfo.substringBefore(':')
        val pass = userInfo.substringAfter(':', "")
        val remark = uri.fragment?.takeIf { it.isNotBlank() }?.let { Uri.decode(it) } ?: "$host:$port"
        val proxy = uri.getQueryParameter("proxy") ?: ""
        val sni = uri.getQueryParameter("sni") ?: if (port == 443) host else ""
        val payload = uri.getQueryParameter("payload") ?: ""
        val wsPath = uri.getQueryParameter("path") ?: "/"
        val mode = parseModeString(uri.getQueryParameter("mode")) ?: inferSshMode(port, proxy, sni)
        return Result.success(
            TunnelProfile(
                name = remark,
                protocol = TunnelProtocol.SSH,
                server = host,
                port = port,
                rawConfig = raw,
                username = user,
                password = pass,
                sni = sni,
                proxy = proxy,
                payload = payload,
                useTls = isTlsMode(mode),
                sshMode = mode,
                wsPath = wsPath.ifBlank { "/" }
            )
        )
    }

    private fun parseXrayUri(raw: String, protocol: TunnelProtocol): Result<TunnelProfile> {
        val uri = Uri.parse(raw)
        val host = uri.host ?: return Result.failure(IllegalArgumentException("Host tidak ditemukan."))
        val port = if (uri.port > 0) uri.port else 443
        val remark = uri.fragment?.takeIf { it.isNotBlank() }?.let { Uri.decode(it) } ?: "$host:$port"
        val transport = parseTransport(uri.getQueryParameter("type"))
        val security = parseSecurity(uri.getQueryParameter("security"))
        val sni = uri.getQueryParameter("sni") ?: uri.getQueryParameter("host") ?: ""
        val path = uri.getQueryParameter("path") ?: "/"
        val pubKey = uri.getQueryParameter("pbk") ?: ""
        return Result.success(
            TunnelProfile(
                name = remark,
                protocol = protocol,
                server = host,
                port = port,
                rawConfig = raw,
                sni = sni,
                useTls = security == TunnelSecurity.TLS || security == TunnelSecurity.REALITY,
                wsPath = path.ifBlank { "/" },
                transport = transport,
                security = security,
                pubKey = pubKey
            )
        )
    }

    private fun parseSimpleUri(raw: String, protocol: TunnelProtocol, defaultPort: Int): Result<TunnelProfile> {
        val uri = Uri.parse(raw)
        val host = uri.host ?: return Result.failure(IllegalArgumentException("Host ${protocol.label} tidak ditemukan."))
        val port = if (uri.port > 0) uri.port else defaultPort
        val remark = uri.fragment?.takeIf { it.isNotBlank() }?.let { Uri.decode(it) } ?: "$host:$port"
        val userInfo = uri.userInfo ?: ""
        val user = userInfo.substringBefore(':')
        val pass = userInfo.substringAfter(':', "")
        val sni = uri.getQueryParameter("sni") ?: ""
        val pubKey = uri.getQueryParameter("pbk") ?: uri.getQueryParameter("publickey") ?: ""
        return Result.success(
            TunnelProfile(
                name = remark,
                protocol = protocol,
                server = host,
                port = port,
                rawConfig = raw,
                username = user,
                password = pass,
                sni = sni,
                pubKey = pubKey
            )
        )
    }

    private fun parseSlowDnsUri(raw: String): Result<TunnelProfile> {
        val uri = Uri.parse(raw)
        val host = uri.host ?: return Result.failure(IllegalArgumentException("Domain nameserver SlowDNS tidak ditemukan."))
        val port = if (uri.port > 0) uri.port else 53
        val remark = uri.fragment?.takeIf { it.isNotBlank() }?.let { Uri.decode(it) } ?: "SlowDNS $host"
        val dns = uri.getQueryParameter("dns") ?: uri.getQueryParameter("resolver") ?: "8.8.8.8"
        val pubKey = uri.getQueryParameter("pubkey") ?: uri.getQueryParameter("key") ?: ""
        return Result.success(
            TunnelProfile(
                name = remark,
                protocol = TunnelProtocol.SLOWDNS,
                server = host,
                port = port,
                rawConfig = raw,
                dnsServer = dns,
                pubKey = pubKey
            )
        )
    }

    private fun parseWireGuardIni(raw: String): Result<TunnelProfile> {
        val endpointLine = raw.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.startsWith("Endpoint", ignoreCase = true) && it.contains('=') }
            ?: return Result.failure(IllegalArgumentException("Field Endpoint tidak ditemukan di config WireGuard."))
        val ep = endpointLine.substringAfter('=').trim()
        val host = ep.substringBeforeLast(':')
        val port = ep.substringAfterLast(':', "51820").toIntOrNull() ?: 51820
        val pubKeyLine = raw.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.startsWith("PublicKey", ignoreCase = true) && it.contains('=') }
        val pubKey = pubKeyLine?.substringAfter('=')?.trim() ?: ""
        return Result.success(
            TunnelProfile(
                name = "WireGuard $host",
                protocol = TunnelProtocol.WIREGUARD,
                server = host,
                port = port,
                rawConfig = raw,
                pubKey = pubKey
            )
        )
    }

    private fun looksLikeOvpn(raw: String): Boolean {
        val lower = raw.lowercase()
        return lower.contains("remote ") && (lower.contains("client") || lower.contains("<ca>"))
    }

    private fun parseOpenVpn(raw: String): Result<TunnelProfile> {
        val remoteLine = raw.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.startsWith("remote ", ignoreCase = true) }
            ?: return Result.failure(IllegalArgumentException("Baris 'remote' tidak ditemukan di profil OpenVPN."))
        val parts = remoteLine.split(Regex("\\s+"))
        val host = parts.getOrNull(1) ?: return Result.failure(IllegalArgumentException("Host OpenVPN tidak valid."))
        val port = parts.getOrNull(2)?.toIntOrNull() ?: 1194
        return Result.success(
            TunnelProfile(
                name = "OpenVPN $host:$port",
                protocol = TunnelProtocol.OPENVPN,
                server = host,
                port = port,
                rawConfig = raw
            )
        )
    }

    private fun parseVmess(raw: String): Result<TunnelProfile> {
        val encoded = raw.removePrefix("vmess://").removePrefix("VMESS://").trim()
        val decodedBytes = Base64.decode(encoded, Base64.DEFAULT)
        val json = JSONObject(String(decodedBytes, Charsets.UTF_8))
        val host = json.optString("add", "").trim()
        if (host.isEmpty()) {
            return Result.failure(IllegalArgumentException("Field 'add' (host) tidak ditemukan di VMESS."))
        }
        val port = json.optString("port", "443").toIntOrNull() ?: json.optInt("port", 443)
        val remark = json.optString("ps", "$host:$port").ifBlank { "$host:$port" }
        val transport = parseTransport(json.optString("net", "tcp"))
        val security = parseSecurity(json.optString("tls", ""))
        val path = json.optString("path", "/").ifBlank { "/" }
        val sni = json.optString("sni", json.optString("host", "")).trim()
        return Result.success(
            TunnelProfile(
                name = remark,
                protocol = TunnelProtocol.VMESS,
                server = host,
                port = port,
                rawConfig = raw,
                sni = sni,
                useTls = security == TunnelSecurity.TLS || security == TunnelSecurity.REALITY,
                wsPath = path,
                transport = transport,
                security = security
            )
        )
    }

    private fun parseShadowsocks(raw: String): Result<TunnelProfile> {
        val withoutScheme = raw.substring(5)
        val hashIndex = withoutScheme.indexOf('#')
        val body = if (hashIndex >= 0) withoutScheme.substring(0, hashIndex) else withoutScheme
        val remark = if (hashIndex >= 0) Uri.decode(withoutScheme.substring(hashIndex + 1)) else "Shadowsocks"
        val atIndex = body.lastIndexOf('@')
        val serverPart = if (atIndex >= 0) body.substring(atIndex + 1) else return Result.failure(
            IllegalArgumentException("Format ss:// harus mengandung '@host:port'.")
        )
        val hostPort = serverPart.substringBefore('?').substringBefore('/')
        val host = hostPort.substringBeforeLast(':')
        val port = hostPort.substringAfterLast(':', "8388").toIntOrNull() ?: 8388
        return Result.success(
            TunnelProfile(
                name = remark.ifBlank { "$host:$port" },
                protocol = TunnelProtocol.SHADOWSOCKS,
                server = host,
                port = port,
                rawConfig = raw
            )
        )
    }

    private fun parseSshFromJsonObject(obj: JSONObject, raw: String): Result<TunnelProfile>? {
        val sshField = obj.optString("sshField", "").trim()
        if (sshField.isNotEmpty() && SSH_SHORT_REGEX.matches(sshField)) {
            return parseSshShort(
                raw = sshField,
                customName = obj.optString("name", obj.optString("remarks", "")).trim(),
                proxy = obj.optString("proxy", "").trim(),
                payload = obj.optString("payload", "").trim(),
                sniOverride = obj.optString("sni", "").trim(),
                wsPath = obj.optString("path", "/").trim(),
                modeOverride = parseModeString(obj.optString("mode", ""))
            )
        }

        val host = obj.optString("host", obj.optString("server", "")).trim()
        val user = obj.optString("username", obj.optString("user", "")).trim()
        val pass = obj.optString("password", obj.optString("pass", "")).trim()
        val proxy = obj.optString("proxy", "").trim()
        val payload = obj.optString("payload", "").trim()
        val sni = obj.optString("sni", "").trim()
        val wsPath = obj.optString("path", "/").trim()

        if (host.isNotEmpty() && (user.isNotEmpty() || payload.isNotEmpty() || proxy.isNotEmpty())) {
            val port = obj.optString("port", "443").toIntOrNull() ?: obj.optInt("port", 443)
            val mode = parseModeString(obj.optString("mode", "")) ?: inferSshMode(port, proxy, sni)
            val useTls = isTlsMode(mode)
            val remark = obj.optString("name", obj.optString("remarks", "$host:$port")).trim()
            return Result.success(
                TunnelProfile(
                    name = remark.ifBlank { "$host:$port" },
                    protocol = TunnelProtocol.SSH,
                    server = host,
                    port = port,
                    rawConfig = raw,
                    username = user,
                    password = pass,
                    sni = sni.ifBlank { if (useTls) host else "" },
                    proxy = proxy,
                    payload = payload,
                    useTls = useTls,
                    sshMode = mode,
                    wsPath = wsPath.ifBlank { "/" }
                )
            )
        }
        return null
    }

    private fun parseJson(raw: String): Result<TunnelProfile> {
        val json = JSONObject(raw)

        val cfg = json.optJSONObject("config")
        if (cfg != null) {
            parseSshFromJsonObject(cfg, raw)?.let { return it }
        }

        parseSshFromJsonObject(json, raw)?.let { return it }

        val remark = json.optString("remarks", json.optString("name", "Custom JSON Config"))
        val outbounds = json.optJSONArray("outbounds")
        var server = "json-config"
        var port = 443
        if (outbounds != null && outbounds.length() > 0) {
            val first = outbounds.optJSONObject(0)
            val settings = first?.optJSONObject("settings")
            val vnext = settings?.optJSONArray("vnext")
            val servers = settings?.optJSONArray("servers")
            when {
                vnext != null && vnext.length() > 0 -> {
                    val v0 = vnext.optJSONObject(0)
                    server = v0?.optString("address", server) ?: server
                    port = v0?.optInt("port", port) ?: port
                }
                servers != null && servers.length() > 0 -> {
                    val s0 = servers.optJSONObject(0)
                    server = s0?.optString("address", server) ?: server
                    port = s0?.optInt("port", port) ?: port
                }
            }
        }
        return Result.success(
            TunnelProfile(
                name = remark.ifBlank { "Custom JSON Config" },
                protocol = TunnelProtocol.JSON,
                server = server,
                port = port,
                rawConfig = raw
            )
        )
    }
}
