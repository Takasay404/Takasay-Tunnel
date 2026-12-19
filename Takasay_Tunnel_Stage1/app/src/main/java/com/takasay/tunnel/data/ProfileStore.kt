package com.takasay.tunnel.data

import android.content.Context
import com.takasay.tunnel.model.SshMode
import com.takasay.tunnel.model.TunnelProfile
import com.takasay.tunnel.model.TunnelProtocol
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
                            sshMode = mode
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
            array.put(obj)
        }
        prefs.edit().putString(KEY_PROFILES, array.toString()).apply()
    }

    fun loadSelectedId(): String? = prefs.getString(KEY_SELECTED_ID, null)

    fun saveSelectedId(id: String?) {
        prefs.edit().putString(KEY_SELECTED_ID, id).apply()
    }

    companion object {
        private const val KEY_PROFILES = "profiles_json"
        private const val KEY_SELECTED_ID = "selected_profile_id"
    }
}
