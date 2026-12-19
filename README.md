# Takasay Tunnel (Stage 3A)

Update **Stage 3A** untuk repo `Takasay404/Takasay-Tunnel` (langsung cocok dengan struktur `Takasay_Tunnel_Stage1/` + `.github/workflows/blank.yml`).

## Baru di Stage 3A
- **4 Mode SSH:** `Direct`, `Direct+SNI`, `Proxy`, `Proxy+SNI`
- **PayloadEngine:** render placeholder `[crlf]`, `[lf]`, `[cr]`, `[host]`, `[port]`, `[host_port]`, `[protocol]`, `[ua]`, dan `[split]`
- **TakasaySocketFactory:** socket TCP, TLS dengan `SNIHostName`, serta pengiriman payload sebelum handshake SSH
- **LocalSocks5Server:** dynamic SOCKS5 proxy di **`127.0.0.1:10808`** lewat JSch `direct-tcpip` (siap disambungkan ke `tun2socks` di Stage 3B)

## Cara Update
1. Ekstrak `Takasay_Tunnel_Stage3A.zip`.
2. Upload/timpa isi folder `Takasay_Tunnel_Stage1/` ke repo `Takasay404/Takasay-Tunnel` (branch `main`).
3. Tunggu **Actions** hijau, lalu unduh **`Takasay-Tunnel-debug-apk`**.
