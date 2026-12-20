# Takasay Tunnel v1.5.0

Aplikasi VPN & SSH Tunnel Android **Kotlin + Jetpack Compose** dengan tema **Pure AMOLED `#000000`** ringan, **hev-socks5-tunnel**, **Root Hotspot Router**, dan ekosistem config **`.tks`**.

## Perubahan v1.5.0
- **Perbaikan koneksi semua aplikasi & "connected tanpa internet":**
  - `mapdns` dipindah dari `240.0.0.0/4` ke **`198.18.0.0/15`** (RFC 2544) agar tidak ditolak aplikasi modern (Chrome, YouTube, Play Store, game, dll.).
  - DNS selalu diarahkan lewat `mapdns` (`10.0.0.1`) dan `setMetered(false)` agar resolusi domain tetap jalan meski server SSH tidak mengaktifkan UDPGW.
  - Menambahkan **SSH keepalive** (`serverAliveInterval = 15000`, `countMax = 3`) + perbaikan kebocoran `httpProxyServer` saat `disconnect()`.
  - `LocalSocks5Server` beralih ke `Executors.newCachedThreadPool()`, backlog `256`, `reuseAddress`, `tcpNoDelay`, dan `keepAlive`.
  - Buffer & timeout `hev-socks5-tunnel` diperbesar (`tcp-buffer-size: 131072`, `connect-timeout: 15000`, `read-write-timeout: 120000`).
- **UI ringan & sesuai brand Takasay:**
  - Background diganti **hitam polos `#000000`** (hapus rendering `app_bg.png`).
  - **Dynamic Island dihapus**.
  - Bulatan putih **START** diganti dengan **logo Takasay** (`ic_launcher_foreground`) di dalam lingkaran gelap monokrom.
  - Notifikasi disederhanakan: tulisan **"VPN aktif"** dihapus dan diganti **`Males Ribet`** (font **tebal/bold**).
- **Logs lebih nyaman:** auto-scroll ke baris terbaru di paling bawah + **coloring ala kode** (timestamp, tag, keyword protokol, IP/port, sukses, peringatan, error).
- **Izin berjalan di latar belakang:** tombol langsung untuk meminta pengecualian optimasi baterai (`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`) agar aplikasi tidak mudah dihentikan sistem.
