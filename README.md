<div align="center">

  <img src="app/src/main/res/drawable-nodpi/ic_launcher_logo.png" alt="Antigravity Turbo Logo" width="88" height="88" style="border-radius: 18px;" />

  # Antigravity Turbo for Android

  <p align="center">
    <a href="README.md"><img src="https://img.shields.io/badge/English-007ACC?style=for-the-badge" alt="English" /></a>
    &nbsp;
    <a href="README.id.md"><img src="https://img.shields.io/badge/Bahasa%20Indonesia-DC3545?style=for-the-badge" alt="Bahasa Indonesia" /></a>
  </p>

  [![Android](https://img.shields.io/badge/Android-11.0%2B-3DDC84?style=flat-square&logo=android&logoColor=white)](https://android.com)
  [![Architecture](https://img.shields.io/badge/Architecture-ARM64-blue?style=flat-square)](https://arm.com)
  [![Rust Engine](https://img.shields.io/badge/Rust%20Engine-v1.6.0%20(22%20JNI)-DEA584?style=flat-square&logo=rust&logoColor=white)](https://www.rust-lang.org)
  [![UI](https://img.shields.io/badge/UI-Jetpack%20Compose-4285F4?style=flat-square&logo=jetpackcompose&logoColor=white)](https://developer.android.com/jetpack/compose)
  [![Language](https://img.shields.io/badge/Kotlin-2.0.21-7F52FF?style=flat-square&logo=kotlin&logoColor=white)](https://kotlinlang.org)
  [![License](https://img.shields.io/badge/License-AGPL_3.0-blue?style=flat-square)](LICENSE)

  <br /><br />

  <img src="assets/banner.png" alt="Antigravity Turbo Showcase" width="100%" />

</div>

**Antigravity Turbo** (`id.vern.antigravity.turbo`) is a performance-focused fork of [KuatoDev/Antigravity](https://github.com/KuatoDev/Antigravity) that runs Google Antigravity AI coding agents natively on ARM64 Android devices. It combines a standalone ARM64 Linux userspace, a native Jetpack Compose UI, and an embedded **Rust Native Engine (`v1.6.0`, 22 JNI exports)** so you can inspect codebases, review Git diffs, run terminal commands (`git`, `bash`, `python3`, `pkg`), and run long background agent sessions directly from your phone without a PC.

## What's New in Antigravity Turbo

- **Rust Native Engine `v1.6.0` (22 JNI Exports)**: Offloads heavy hot-paths to native ARM64 Rust (`libantigravity_turbo.so`), including unified diffing, syntax highlighting, JSONL transcript parsing, inline Markdown tokenization, CPU cluster topology detection, big-core thread affinity pinning, and `/proc` process telemetry.
- **Performance Mode + Android Quick Settings Tile**:
  - Toggle Performance Mode in 1 tap directly from the Android Quick Settings panel (`Turbo Perf` tile with live Android 10+ subtitle: `Active · CPU 4-7`, `Cooling`, or `Off`).
  - Keeps the ACP daemon warm (skips 6-minute idle reap), pins `agy acp` and `agy-daemon` threads to the big-core CPU cluster (`freq > min_freq`), and protects hardware with a dual Thermal Guard (`43.0°C` trigger / `39.5°C` hysteresis + Android Thermal HAL `SEVERE`).
- **`TranHiber OEM Guard` & Auto-Notice Banner**:
  - Live Shizuku readback for Phantom Process Killer, Doze exemption, `RUN_ANY_IN_BACKGROUND`, Standby Bucket, and Transsion XOS hibernation (`Usf_Hiber` / `POLICY_HIBER=false`, `appType=white`).
  - Non-intrusive warning banner in Chat & Settings if Performance Mode is ON but Shizuku disconnects after reboot or `TranHiber` reverts to `third` after an XOS update, with 1-tap **Re-apply** and **Battery Usage** shortcuts.
- **Search in Chat + 1-Tap Markdown Export**:
  - Search across messages, thinking blocks, and execution steps with live match counter, prev/next jump, and active bubble highlight.
  - Export any conversation directly to `/storage/emulated/0/Download/Antigravity_<title>_<timestamp>.md` in 1 tap.
- **Mini Git Panel in Workspace**:
  - Built-in Git panel (available in both portrait and landscape/wide-screen rail) showing the active branch, changed files with status badges (`M`, `A`, `D`, `??`), 1-tap `DiffViewer` against `HEAD`, and quick `git pull` / `git diff` actions.

## Core Features

- **Jetpack Compose UI**: Responsive portrait & landscape immersive layout with chat, file tree, code editor, diff viewer, Git panel, and terminal.
- **Local Linux Userspace**: Standalone ARM64 environment with `bash`, `python3`, `git`, and CLI tools.
- **Official Agent Core**: Runs the official Antigravity `language_server` / `agy` daemon authenticated via Google OAuth 2.0 PKCE.
- **Package Manager (`pkg`)**: Built-in Bash/AWK package manager for installing CLI tools.
- **Background Daemon (`agy-daemon`)**: Persistent background service for cron tasks, file watchers, and completion notifications.
- **Skills, Plugins & MCP**: Manage global skills, plugins, rules, and MCP servers with bidirectional config sync.

## Hardware Validation Results

Verified on **Infinix GT 30 Pro** (ARM64, Android / Transsion XOS, root-free + Shizuku):

| Subsystem | Observed Result |
| --- | --- |
| **Rust Engine `v1.6.0`** | 22/22 JNI exports loaded on `arm64-v8a`; inline Markdown tokenizer, syntax highlighter, diff engine & JSONL parser active |
| **CPU Topology & Affinity** | Big-core cluster (`CPU 4-7`) detected automatically; `agy acp` & `agy-daemon` threads pinned cleanly |
| **Shizuku System Tuning** | Phantom process limit disabled, Doze whitelisted, `RUN_ANY_IN_BACKGROUND` allowed, Standby Bucket `ACTIVE (<=10)` |
| **`TranHiber OEM Guard`** | Live readback verified (`POLICY_HIBER=false` + `appType=white` with App Battery set to Unrestricted) |
| **Thermal Guard** | Dual battery temp (`43.0°C` / `39.5°C` hysteresis) + Thermal HAL guard verified |

## Related Repositories

- **[irsyadbana31/Antigravity](https://github.com/irsyadbana31/Antigravity)** — Antigravity Turbo Android client & Rust Engine (this fork).
- **[KuatoDev/antigravity-bootstrap](https://github.com/KuatoDev/antigravity-bootstrap)** — Pre-built Linux ARM64 rootfs extracted on first run.
- **[KuatoDev/antigravity-catalogue](https://github.com/KuatoDev/antigravity-catalogue)** — Community skills and plugins catalogue.

## Requirements

- Android 11+ (`arm64-v8a`)
- Storage & notification permissions
- Optional: [Shizuku](https://shizuku.rikka.app/) for root-free system tuning & `TranHiber OEM Guard`

## Credits

- **[Vern (KuatoDev)](https://github.com/KuatoDev/Antigravity)** — Original Antigravity for Android project & architecture.
- **[Werdik (werdio325-png)](https://github.com/werdio325-png)** — `pkg`, `agy-daemon`, and userspace scripts.
- **[Termux](https://github.com/termux)** — Android ARM64 rootfs base and `libtermux-exec`.
- **[Google DeepMind](https://deepmind.google)** — Antigravity core `language_server` & CLI.

---

<div align="center">
  <sub>Licensed under the GNU Affero General Public License v3.0 (AGPL-3.0).</sub>
</div>
