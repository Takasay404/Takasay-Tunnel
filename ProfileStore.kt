package com.takasay.tunnel.data

import android.content.Context
import com.takasay.tunnel.model.SshMode
import com.takasay.tunnel.model.TunnelProfile
import com.takasay.tunnel.model.TunnelProtocol
import com.takasay.tunnel.model.TunnelSecurity
import com.takasay.tunnel.model.V2RayTransport
import org.json.JSONArray
import org.json.JSONObject

class ProfileStore(context: Context) {
    private val prefs = context.getSharedPreferences("takasay_tunnel_prefs", Context.MODE_PRIVATE)

    fun loadProfiles(): List<TunnelProfile> {
        val raw = prefs.getString(KEY_PROFILES, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    val protocol = runCatching {
                        TunnelProtocol.valueOf(obj.getString("protocol"))
                    }.getOrDefault(TunnelProtocol.VLESS)
                    val mode = runCatching {
                        SshMode.valueOf(obj.optString("sshMode", SshMode.DIRECT.name))
                    }.getOrDefault(SshMode.DIRECT)
                    add(
                        TunnelProfile(
                            id = obj.getString("id"),
                            name = obj.getString("name"),
                            protocol = protocol,
                            server = obj.getString("server"),
                            port = obj.getInt("port"),
                            rawConfig = obj.getString("rawConfig"),
                            username = obj.optString("username", ""),
                            password = obj.optString("password", ""),
                            sni = obj.optString("sni", ""),
                            proxy = obj.optString("proxy", ""),
                            payload = obj.optString("payload", ""),
                            useTls = obj.optBoolean("useTls", false),
                            sshMode = mode,
                            udpEnabled = obj.optBoolean("udpEnabled", true),
                            udpgwPort = obj.optInt("udpgwPort", 7300),
                            wsPath = obj.optString("wsPath", "/"),
                            transport = runCatching { V2RayTransport.valueOf(obj.optString("transport", V2RayTransport.RAW.name)) }.getOrDefault(V2RayTransport.RAW),
                            security = runCatching { TunnelSecurity.valueOf(obj.optString("security", TunnelSecurity.NONE.name)) }.getOrDefault(TunnelSecurity.NONE),
                            dnsServer = obj.optString("dnsServer", ""),
                            pubKey = obj.optString("pubKey", "")
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveProfiles(profiles: List<TunnelProfile>) {
        val array = JSONArray()
        profiles.forEach { p ->
            val obj = JSONObject()
                .put("id", p.id)
                .put("name", p.name)
                .put("protocol", p.protocol.name)
                .put("server", p.server)
                .put("port", p.port)
                .put("rawConfig", p.rawConfig)
                .put("username", p.username)
                .put("password", p.password)
                .put("sni", p.sni)
                .put("proxy", p.proxy)
                .put("payload", p.payload)
                .put("useTls", p.useTls)
                .put("sshMode", p.sshMode.name)
                .put("udpEnabled", p.udpEnabled)
                .put("udpgwPort", p.udpgwPort)
                .put("wsPath", p.wsPath)
                .put("transport", p.transport.name)
                .put("security", p.security.name)
                .put("dnsServer", p.dnsServer)
                .put("pubKey", p.pubKey)
            array.put(obj)
        }
        prefs.edit().putString(KEY_PROFILES, array.toString()).apply()
    }

    fun loadSelectedId(): String? = prefs.getString(KEY_SELECTED_ID, null)

    fun saveSelectedId(id: String?) {
        prefs.edit().putString(KEY_SELECTED_ID, id).apply()
    }

    fun loadHotspotEnabled(): Boolean = prefs.getBoolean(KEY_HOTSPOT_ENABLED, false)
    fun loadRootHotspotEnabled(): Boolean = prefs.getBoolean(KEY_ROOT_HOTSPOT_ENABLED, false)
    fun saveRootHotspotEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ROOT_HOTSPOT_ENABLED, enabled).apply()
    }
    fun saveHotspotEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_HOTSPOT_ENABLED, enabled).apply()
    }

    fun loadHttpProxyPort(): Int = prefs.getInt(KEY_HTTP_PROXY_PORT, 8080)
    fun saveHttpProxyPort(port: Int) {
        prefs.edit().putInt(KEY_HTTP_PROXY_PORT, port).apply()
    }

    fun loadCustomDns(): String = prefs.getString(KEY_CUSTOM_DNS, "") ?: ""
    fun saveCustomDns(dns: String) {
        prefs.edit().putString(KEY_CUSTOM_DNS, dns.trim()).apply()
    }

    companion object {
        private const val KEY_PROFILES = "profiles_json"
        private const val KEY_SELECTED_ID = "selected_profile_id"
        private const val KEY_HOTSPOT_ENABLED = "hotspot_enabled"
        private const val KEY_ROOT_HOTSPOT_ENABLED = "root_hotspot_enabled"
        private const val KEY_HTTP_PROXY_PORT = "http_proxy_port"
        private const val KEY_CUSTOM_DNS = "custom_dns"
    }
}
