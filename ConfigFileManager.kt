package com.takasay.tunnel.data

import android.content.Context
import android.net.Uri
import com.takasay.tunnel.model.ConfigParser
import com.takasay.tunnel.model.TunnelProfile
import com.takasay.tunnel.model.TunnelProtocol
import org.json.JSONObject

object ConfigFileManager {

    const val FILE_EXTENSION = "tks"

    fun toJsonString(profile: TunnelProfile): String {
        return if (profile.protocol == TunnelProtocol.SSH) {
            JSONObject().apply {
                put("format", "takasay-tunnel")
                put("version", 1)
                put("name", profile.name)
                put("protocol", profile.protocol.name)
                put("mode", profile.sshMode.name)
                put("host", profile.server)
                put("port", profile.port)
                put("username", profile.username)
                put("password", profile.password)
                put("sni", profile.sni)
                put("proxy", profile.proxy)
                put("payload", profile.payload)
                put("useTls", profile.useTls)
            }.toString(2)
        } else {
            // Non-SSH profiles preserve rawConfig string directly so re-importing keeps full URI/JSON
            profile.rawConfig.ifBlank {
                JSONObject().apply {
                    put("format", "takasay-tunnel")
                    put("version", 1)
                    put("name", profile.name)
                    put("protocol", profile.protocol.name)
                    put("host", profile.server)
                    put("port", profile.port)
                }.toString(2)
            }
        }
    }

    fun suggestedFileName(profile: TunnelProfile): String {
        val safe = profile.name
            .trim()
            .replace(Regex("[^a-zA-Z0-9._-]+"), "_")
            .trim('_')
            .ifBlank { "takasay_config" }
        return "$safe.$FILE_EXTENSION"
    }

    fun exportToUri(context: Context, uri: Uri, profile: TunnelProfile): Result<Unit> {
        return runCatching {
            val content = toJsonString(profile)
            val stream = context.contentResolver.openOutputStream(uri)
                ?: throw IllegalStateException("Tidak bisa membuka lokasi simpan file.")
            stream.use { out ->
                out.write(content.toByteArray(Charsets.UTF_8))
                out.flush()
            }
        }
    }

    fun importFromUri(context: Context, uri: Uri): Result<TunnelProfile> {
        return runCatching {
            val stream = context.contentResolver.openInputStream(uri)
                ?: throw IllegalStateException("Tidak bisa membaca file yang dipilih.")
            val raw = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }.trim()
            if (raw.isEmpty()) {
                throw IllegalArgumentException("File config kosong.")
            }
            ConfigParser.parse(raw).getOrThrow()
        }
    }
}
