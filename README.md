# Takasay Tunnel (Stage 3B)

Update **Stage 3B** untuk repo `Takasay404/Takasay-Tunnel` — sekarang sudah menjadi **VPN penuh seluruh HP** (`tun0` → `hev-socks5-tunnel` → `127.0.0.1:10808` → SSH `direct-tcpip`).

## Baru di Stage 3B
- **Full System-Wide VPN (`TakasayVpnService`):** membuat interface `tun0` (`198.18.0.1/30`, MTU `1500`) dan menghubungkannya ke `hev-socks5-tunnel` dengan `mapdns` (`198.18.0.2`).
- **Anti Routing Loop (`protectSocket`):** seluruh socket SSH/Proxy/TLS di `TakasaySocketFactory` otomatis diproteksi lewat `VpnService.protect()` + `addDisallowedApplication(packageName)`.
- **Smart JSON SSH Parser (`ConfigParser`):** paste JSON yang berisi `host`, `port`, `username`, `password`, `mode`, `proxy`, `sni`, dan `payload` langsung terbaca sebagai profil **`SSH`** (tidak lagi jatuh ke `json-config` preview).
- **Auto-bundle `hev-socks5-tunnel.aar`:** workflow `.github/workflows/blank.yml` otomatis mengunduh AAR resmi terbaru dari `heiher/hev-socks5-tunnel` saat build di GitHub Actions (`arm64-v8a` & `armeabi-v7a`).
- **Izin VPN & Notifikasi:** `MainActivity` otomatis meminta izin VPN (`VpnService.prepare`) sebelum menyambungkan SSH + `tun2socks`, dan tombol **`Putus`** di notifikasi ikut memutuskan sesi SSH.

## Cara Update
1. Ekstrak `Takasay-Tunnel-Stage3B.zip`.
2. Timpa isi folder `Takasay_Tunnel_Stage1/`, `.github/workflows/blank.yml`, dan `README.md` di repo `Takasay404/Takasay-Tunnel` (branch `main`).
3. Tunggu **Actions** hijau, lalu unduh **`Takasay-Tunnel-debug-apk`**.
