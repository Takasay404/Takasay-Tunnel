# Takasay Tunnel (Stage 1)

Aplikasi Android **Kotlin + Jetpack Compose** dengan tema **AMOLED Black (`#000000`)** + aksen putih/silver monokrom dan emblem kupu-kupu Takasay.

## Fitur Stage 1
- UI utama AMOLED minimalis (Home, Profiles, Logs)
- Parser & penyimpanan lokal config: `vless://`, `vmess://`, `trojan://`, `ss://`, dan `.json`
- Workflow **GitHub Actions** (`.github/workflows/build-apk.yml`) untuk build `.apk` otomatis di cloud

> **Catatan:** Stage 1 fokus pada UI, parser config, dan pipeline build APK. Mesin VPN nyata (`VpnService` + core `sing-box` / `xray`) disiapkan untuk Stage 2.

## Cara Build APK di GitHub Actions
1. Buat repository baru di GitHub (mis. `Takasay-Tunnel`).
2. Ekstrak seluruh isi ZIP ini lalu upload/push ke branch `main` (pastikan folder `.github/workflows/build-apk.yml` ikut ter-upload).
3. Buka tab **Actions** → pilih **Build Takasay Tunnel APK** (berjalan otomatis saat push, atau klik *Run workflow*).
4. Setelah hijau/selesai, unduh **`Takasay-Tunnel-debug-apk`** di bagian **Artifacts**, ekstrak, lalu install `app-debug.apk`.
