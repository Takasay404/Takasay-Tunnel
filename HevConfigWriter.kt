package com.takasay.tunnel.vpn

import android.content.Context
import java.io.File

object HevConfigWriter {

    const val TUN_IPV4 = "10.0.0.2"
    const val DNS_VIRTUAL_IP = "10.0.0.1"
    const val TUN_MTU = 1420

    fun write(
        context: Context,
        socksHost: String = "127.0.0.1",
        socksPort: Int = 10808
    ): File {
        val yaml = """
            tunnel:
              name: tun0
              mtu: $TUN_MTU
              multi-queue: false
              ipv4: $TUN_IPV4

            socks5:
              port: $socksPort
              address: '$socksHost'
              udp: 'udp'

            mapdns:
              address: $DNS_VIRTUAL_IP
              port: 53
              network: 198.18.0.0
              netmask: 255.254.0.0
              cache-size: 10000

            misc:
              task-stack-size: 131072
              tcp-buffer-size: 131072
              connect-timeout: 15000
              read-write-timeout: 120000
              log-level: warn
        """.trimIndent()

        val file = File(context.filesDir, "hev-socks5-tunnel.yml")
        file.writeText(yaml)
        return file
    }
}
