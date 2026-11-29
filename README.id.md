<div align="center">

  <img src="app/src/main/res/drawable-nodpi/ic_launcher_logo.png" alt="Logo Antigravity Turbo" width="88" height="88" style="border-radius: 18px;" />

  # Antigravity Turbo untuk Android

  <p align="center">
    <a href="README.md"><img src="https://img.shields.io/badge/English-007ACC?style=for-the-badge" alt="English" /></a>
    &nbsp;
    <a href="README.id.md"><img src="https://img.shields.io/badge/Bahasa%20Indonesia-DC3545?style=for-the-badge" alt="Bahasa Indonesia" /></a>
  </p>

  [![Android](https://img.shields.io/badge/Android-11.0%2B-3DDC84?style=flat-square&logo=android&logoColor=white)](https://android.com)
  [![Arsitektur](https://img.shields.io/badge/Arsitektur-ARM64-blue?style=flat-square)](https://arm.com)
  [![Rust Engine](https://img.shields.io/badge/Rust%20Engine-v1.6.0%20(22%20JNI)-DEA584?style=flat-square&logo=rust&logoColor=white)](https://www.rust-lang.org)
  [![UI](https://img.shields.io/badge/UI-Jetpack%20Compose-4285F4?style=flat-square&logo=jetpackcompose&logoColor=white)](https://developer.android.com/jetpack/compose)
  [![Bahasa](https://img.shields.io/badge/Kotlin-2.0.21-7F52FF?style=flat-square&logo=kotlin&logoColor=white)](https://kotlinlang.org)
  [![Lisensi](https://img.shields.io/badge/Lisensi-AGPL_3.0-blue?style=flat-square)](LICENSE)

  <br /><br />

  <img src="assets/banner.png" alt="Antigravity Turbo Showcase" width="100%" />

</div>

**Antigravity Turbo** (`id.vern.antigravity.turbo`) adalah fork berfokus performa dari [KuatoDev/Antigravity](https://github.com/KuatoDev/Antigravity) untuk menjalankan Google Antigravity AI coding agent secara native di HP Android ARM64. Aplikasi ini memadukan userspace Linux ARM64 lokal, UI Jetpack Compose responsif, serta **Rust Native Engine (`v1.6.0`, 22 fungsi JNI)** agar agen dapat membaca proyek, meninjau Git diff, menjalankan terminal (`git`, `bash`, `python3`, `pkg`), dan bekerja di latar belakang langsung dari HP tanpa PC.

## Fitur Unggulan Antigravity Turbo

- **Rust Native Engine `v1.6.0` (22 JNI Exports)**: Memindahkan beban berat ke binary Rust ARM64 native (`libantigravity_turbo.so`) untuk unified diff, syntax highlighting, parsing transkrip JSONL, tokenizer Markdown inline, deteksi topologi CPU, pinning thread ke cluster core kencang, dan telemetri proses `/proc`.
- **Performance Mode + Android Quick Settings Tile**:
  - Toggle Performance Mode 1-tap langsung dari panel Quick Settings Android (tile `Turbo Perf` dengan subtitle live Android 10+: `Aktif · CPU 4-7`, `Cooling`, atau `Off`).
  - Menjaga daemon ACP tetap hangat (tanpa idle reap 6 menit), mem-pin thread `agy acp` dan `agy-daemon` ke cluster big-core (`freq > min_freq`), serta dilengkapi Katup Termal Ganda (`43.0°C` / histeresis `39.5°C` + Android Thermal HAL `SEVERE`).
- **`TranHiber OEM Guard` & Banner Auto-Notice**:
  - Baca-balik (readback) langsung via Shizuku untuk Phantom Process Killer, pengecualian Doze, `RUN_ANY_IN_BACKGROUND`, Standby Bucket, dan proteksi hibernasi Transsion XOS (`Usf_Hiber` / `POLICY_HIBER=false`, `appType=white`).
  - Banner peringatan non-mengganggu di Chat & Settings bila Performance Mode ON tetapi Shizuku terputus habis reboot atau `TranHiber` kembali ke `third` setelah update XOS, lengkap dengan tombol cepat **Terapkan Ulang** dan **Penggunaan Baterai**.
- **Cari di Chat + Export 1-Tap ke Markdown**:
  - Pencarian teks langsung di dalam percakapan (pesan, blok thinking, dan langkah eksekusi) dengan jumlah hasil, navigasi atas/bawah, serta highlight bubble aktif.
  - Export percakapan langsung ke `/storage/emulated/0/Download/Antigravity_<judul>_<waktu>.md` dalam 1 ketukan.
- **Mini Git Panel di Workspace**:
  - Panel Git bawaan (tersedia di mode portrait maupun rail landscape/layar lebar) untuk melihat branch aktif, daftar file berubah dengan badge status (`M`, `A`, `D`, `??`), buka `DiffViewer` terhadap `HEAD` dalam 1 tap, serta tombol cepat `git pull` dan `git diff`.

## Fitur Inti

- **UI Jetpack Compose**: Tampilan portrait & landscape imersif dengan chat, file tree, code editor, diff viewer, panel Git, dan terminal.
- **Userspace Linux Lokal**: Environment ARM64 mandiri dengan `bash`, `python3`, `git`, dan CLI tools.
- **Engine Resmi Antigravity**: Menjalankan binary `language_server` / `agy` resmi via login Google OAuth 2.0 PKCE.
- **Package Manager `pkg`**: Package manager bawaan (Bash & AWK) untuk memasang tool CLI di terminal.
- **Background Daemon (`agy-daemon`)**: Service latar belakang untuk cron task, file watcher, dan notifikasi penyelesaian tugas.
- **Skills, Plugins & MCP**: Kelola global skills, plugins, rules, dan MCP server dengan sinkronisasi konfigurasi dua arah.

## Hasil Uji Perangkat Keras

Terverifikasi langsung di **Infinix GT 30 Pro** (ARM64, Android / Transsion XOS, tanpa root + Shizuku):

| Subsistem | Hasil Uji Lapangan |
| --- | --- |
| **Rust Engine `v1.6.0`** | 22/22 fungsi JNI aktif di `arm64-v8a`; tokenizer Markdown inline, syntax highlighter, diff engine & parser JSONL berjalan mulus |
| **Topologi & Pinning CPU** | Cluster big-core (`CPU 4-7`) terdeteksi otomatis; thread `agy acp` & `agy-daemon` ter-pin rapi |
| **Tuning Sistem Shizuku** | Phantom process killer nonaktif, Doze dikecualikan, `RUN_ANY_IN_BACKGROUND` diizinkan, Standby Bucket `ACTIVE (<=10)` |
| **`TranHiber OEM Guard`** | Readback terverifikasi (`POLICY_HIBER=false` + `appType=white` saat Baterai Aplikasi diatur ke Tidak Dibatasi) |
| **Katup Termal (Thermal Guard)** | Sensor suhu baterai (`43.0°C` / histeresis `39.5°C`) + Thermal HAL terverifikasi |

## Repo Terkait

- **[irsyadbana31/Antigravity](https://github.com/irsyadbana31/Antigravity)** — Aplikasi Android Antigravity Turbo & Rust Engine (fork ini).
- **[KuatoDev/antigravity-bootstrap](https://github.com/KuatoDev/antigravity-bootstrap)** — Rootfs Linux ARM64 yang diekstrak saat pertama kali aplikasi dibuka.
- **[KuatoDev/antigravity-catalogue](https://github.com/KuatoDev/antigravity-catalogue)** — Katalog skills dan plugins komunitas.

## Persyaratan

- Android 11 ke atas (`arm64-v8a`)
- Izin akses storage & notifikasi
- Opsional: [Shizuku](https://shizuku.rikka.app/) untuk tuning sistem tanpa root & `TranHiber OEM Guard`

## Credits

- **[Vern (KuatoDev)](https://github.com/KuatoDev/Antigravity)** — Proyek & arsitektur asli Antigravity for Android.
- **[Werdik (werdio325-png)](https://github.com/werdio325-png)** — `pkg`, `agy-daemon`, dan script userspace.
- **[Termux](https://github.com/termux)** — Base rootfs ARM64 dan `libtermux-exec`.
- **[Google DeepMind](https://deepmind.google)** — Binary inti `language_server` & CLI Antigravity.

---

<div align="center">
  <sub>Dirilis di bawah lisensi GNU Affero General Public License v3.0 (AGPL-3.0).</sub>
</div>
