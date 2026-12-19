package com.takasay.tunnel.vpn

import android.content.Context
import java.io.File

object HevConfigWriter {

    const val TUN_IPV4 = "198.18.0.1"
    const val TUN_IPV6 = "fc00::1"
    const val TUN_MTU = 1500
    const val DNS_VIRTUAL_IP = "198.18.0.2"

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
              ipv6: '$TUN_IPV6'

            socks5:
              port: $socksPort
              address: '$socksHost'
              udp: 'tcp'

            mapdns:
              address: $DNS_VIRTUAL_IP
              port: 53
              network: 240.0.0.0
              netmask: 240.0.0.0
              cache-size: 10000

            misc:
              task-stack-size: 86016
              tcp-buffer-size: 65536
              connect-timeout: 5000
              read-write-timeout: 60000
              log-level: warn
        """.trimIndent()

        val file = File(context.filesDir, "hev-socks5-tunnel.yml")
        file.writeText(yaml)
        return file
    }
}
