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
    JSON("JSON")
}

enum class SshMode(val label: String) {
    DIRECT("Direct"),
    DIRECT_SNI("Direct+SNI"),
    PROXY("Proxy"),
    PROXY_SNI("Proxy+SNI")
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
    val udpgwPort: Int = 7300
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
                trimmed.startsWith("vless://", ignoreCase = true) -> parseUri(trimmed, TunnelProtocol.VLESS)
                trimmed.startsWith("trojan://", ignoreCase = true) -> parseUri(trimmed, TunnelProtocol.TROJAN)
                trimmed.startsWith("vmess://", ignoreCase = true) -> parseVmess(trimmed)
                trimmed.startsWith("ss://", ignoreCase = true) -> parseShadowsocks(trimmed)
                trimmed.startsWith("{") -> parseJson(trimmed)
                else -> Result.failure(
                    IllegalArgumentException(
                        "Format belum didukung. Gunakan host:port@user:pass, ssh://, vless://, vmess://, trojan://, ss://, atau JSON."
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
            else -> null
        }
    }

    private fun inferSshMode(port: Int, proxy: String, sni: String): SshMode = when {
        proxy.isNotBlank() && (port == 443 || sni.isNotBlank()) -> SshMode.PROXY_SNI
        proxy.isNotBlank() -> SshMode.PROXY
        port == 443 || sni.isNotBlank() -> SshMode.DIRECT_SNI
        else -> SshMode.DIRECT
    }

    private fun parseSshShort(
        raw: String,
        customName: String = "",
        proxy: String = "",
        payload: String = "",
        sniOverride: String = "",
        modeOverride: SshMode? = null
    ): Result<TunnelProfile> {
        val match = SSH_SHORT_REGEX.matchEntire(raw)
            ?: return Result.failure(IllegalArgumentException("Format SSH harus host:port@username:password"))
        val host = match.groupValues[1]
        val port = match.groupValues[2].toIntOrNull() ?: 443
        val user = match.groupValues[3]
        val pass = match.groupValues[4]
        val mode = modeOverride ?: inferSshMode(port, proxy, sniOverride)
        val useTls = mode == SshMode.DIRECT_SNI || mode == SshMode.PROXY_SNI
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
                sshMode = mode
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
                useTls = mode == SshMode.DIRECT_SNI || mode == SshMode.PROXY_SNI,
                sshMode = mode
            )
        )
    }

    private fun parseUri(raw: String, protocol: TunnelProtocol): Result<TunnelProfile> {
        val uri = Uri.parse(raw)
        val host = uri.host ?: return Result.failure(IllegalArgumentException("Host tidak ditemukan."))
        val port = if (uri.port > 0) uri.port else 443
        val remark = uri.fragment?.takeIf { it.isNotBlank() }?.let { Uri.decode(it) } ?: "$host:$port"
        return Result.success(
            TunnelProfile(
                name = remark,
                protocol = protocol,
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
        return Result.success(
            TunnelProfile(
                name = remark,
                protocol = TunnelProtocol.VMESS,
                server = host,
                port = port,
                rawConfig = raw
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
                modeOverride = parseModeString(obj.optString("mode", ""))
            )
        }

        val host = obj.optString("host", obj.optString("server", "")).trim()
        val user = obj.optString("username", obj.optString("user", "")).trim()
        val pass = obj.optString("password", obj.optString("pass", "")).trim()
        val proxy = obj.optString("proxy", "").trim()
        val payload = obj.optString("payload", "").trim()
        val sni = obj.optString("sni", "").trim()

        // Treat as SSH profile when host + username are provided (or host + payload/proxy)
        if (host.isNotEmpty() && (user.isNotEmpty() || payload.isNotEmpty() || proxy.isNotEmpty())) {
            val port = obj.optString("port", "443").toIntOrNull() ?: obj.optInt("port", 443)
            val mode = parseModeString(obj.optString("mode", "")) ?: inferSshMode(port, proxy, sni)
            val useTls = mode == SshMode.DIRECT_SNI || mode == SshMode.PROXY_SNI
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
                    sshMode = mode
                )
            )
        }
        return null
    }

    private fun parseJson(raw: String): Result<TunnelProfile> {
        val json = JSONObject(raw)

        // 1. Nested {"config": { ... }} format
        val cfg = json.optJSONObject("config")
        if (cfg != null) {
            parseSshFromJsonObject(cfg, raw)?.let { return it }
        }

        // 2. Flat SSH JSON format (host/port/username/password/proxy/sni/payload/mode)
        parseSshFromJsonObject(json, raw)?.let { return it }

        // 3. Fallback: sing-box / Xray JSON preview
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
