package com.takasay.tunnel.net

object PayloadEngine {
    private const val DEFAULT_UA = "Mozilla/5.0 (Linux; Android 16) TakasayTunnel/1.2"

    fun defaultWsPayload(host: String): String =
        "GET / HTTP/1.1[crlf]Host: $host[crlf]Connection: Upgrade[crlf]Upgrade: websocket[crlf]User-Agent: [ua][crlf][crlf]"

    fun renderSegments(rawPayload: String, targetHost: String, targetPort: Int): List<String> {
        val base = rawPayload.ifBlank { defaultWsPayload(targetHost) }
        val replaced = base
            .replace("[host_port]", "$targetHost:$targetPort", ignoreCase = true)
            .replace("[host]", targetHost, ignoreCase = true)
            .replace("[port]", targetPort.toString(), ignoreCase = true)
            .replace("[protocol]", "HTTP/1.1", ignoreCase = true)
            .replace("[ua]", DEFAULT_UA, ignoreCase = true)
            .replace("[crlf]", "\r\n", ignoreCase = true)
            .replace("[lfcr]", "\n\r", ignoreCase = true)
            .replace("[cr]", "\r", ignoreCase = true)
            .replace("[lf]", "\n", ignoreCase = true)

        return replaced
            .split("[split]", ignoreCase = true)
            .map { it }
            .filter { it.isNotEmpty() }
    }
}
