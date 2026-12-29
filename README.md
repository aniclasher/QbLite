# QbLite

**A fast, lightweight, ad-free Android BitTorrent client powered by qBittorrent's `libtorrent-rasterbar` engine.**

QbLite is built natively with Kotlin, XML Views, and ViewBinding on top of prebuilt `libtorrent4j` (`2.1.0-39`, libtorrent-rasterbar 2.1.x). There is no Compose overhead, no Room/KSP/Hilt bloat, no trackers, no analytics, and no ads — just a lean Material 3 dark UI with full BitTorrent protocol power and tiny memory footprint.

[![Release](https://img.shields.io/badge/release-v1.0.0-blue)](https://github.com/aniclasher/QbLite/releases/tag/v1.0.0)
[![Android](https://img.shields.io/badge/Android-8.0%2B%20(API%2026–35)-green)](https://developer.android.com)
[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](LICENSE)

---

## Why QbLite Is Fast & Low-RAM

- **Native C++ BitTorrent core** — uses `libtorrent-rasterbar` 2.1.x via `org.libtorrent4j`, the same battle-tested engine behind qBittorrent.
- **Lean UI stack** — Kotlin + XML Views + ViewBinding + `RecyclerView`/`ListAdapter` (no Jetpack Compose runtime, no WebView, no Qt).
- **Minimal dependencies** — no Room/KSP/kapt, no Hilt, no Retrofit/OkHttp, no Glide. Persistence uses native libtorrent `fastresume` files, atomic JSON (`org.json`), and `SharedPreferences`. RSS parsing uses stdlib `HttpURLConnection` + `XmlPullParser`.
- **16 KB page-size ready** — R8-minified and resource-shrunk with `useLegacyPackaging = false`. All `PT_LOAD` segments in `libtorrent4j.so` are 16 KB aligned (`0x4000`) for Android 15/16 compatibility.
- **Battery & memory smart** — foreground `dataSync` service with `onTimeout()` handling, deduplicated notification updates when idle, partial wake lock held only during active transfers, and Wi-Fi multicast lock acquired only when LSD is enabled on Wi-Fi.

---

## Verified Benchmarks

Measured using the R8-minified `app-arm64-v8a-release.apk` on a **mid-range Android 16 5G device** downloading the official Arch Linux ISO (`archlinux-2026.12.01-x86_64.iso`, 1.24 GiB) over 5G:

| Metric | Result |
|---|---|
| Cold launch (`am start -W`) | **360 ms** total (`370 ms` wait) |
| Idle RAM (cold, `dumpsys meminfo`) | **63.5 MB PSS** (Dalvik heap **1.8 MB**, Native heap **20.4 MB**, Graphics **24.4 MB**) |
| Active download private dirty RAM | **93.5 MB** (Java 10.1 MB, Native 52.4 MB, Graphics 25.2 MB) |
| Reclaimable mmap page cache | Automatically dropped to **25 KB** after delete |
| Peak download speed | **9.71 MiB/s** (**5–6 MiB/s** sustained, 143–193 peers, up to 629 DHT nodes) |
| Metadata resolution (magnet via DHT) | **< 2 s** |
| Stability (`logcat`) | **0** crashes, ANRs, or exceptions |
| Unit tests (`testDebugUnitTest`) | **15 / 15 passed** |

> Memory numbers for active transfers separate private dirty memory from clean, OS-reclaimable `mmap_disk_io` file page cache.

---

## Features

### Torrent Management
- Add via **magnet links** (`ACTION_VIEW` intent filter + clipboard/manual paste) or **`.torrent` files** (`ACTION_VIEW` + Storage Access Framework picker)
- Pause, resume, force-start, recheck, and delete (with optional *"Also delete downloaded files"* using `delete_files | delete_partfile`)
- Categories and tags, live search, state filter chips, and sorting (name, size, progress, speed, date added)
- **Move storage** with SAF folder picker and libtorrent `moveStorage`

### Fine-Grained Transfer Control
- **Selective file download** and per-file priorities (`SKIP`, `LOW`, `NORMAL`, `HIGH`)
- **Sequential download mode** (streaming-friendly first/last piece priority)
- **Tracker management** — add, remove, and reannounce trackers
- **5-tab Detail View** (`ViewPager2`):
  - **Stats** — transfer totals, real-time & average speeds, ETA, ratio, availability, infohash, and full save path
  - **Files** — per-file progress and priority controls
  - **Trackers** — status, peer counts, and tracker editing
  - **Peers** — clean `ip:port` endpoints, protocol/encryption/seed badges, direction, and client info
  - **Pieces** — custom `Canvas` `PiecesBarView` piece availability map

### Protocol & Mobile Controls
- BitTorrent **v1 & v2**, **DHT**, **PEX**, **LSD** (Local Service Discovery), **uTP**, **MSE/PE encryption** (`PREFER` / `REQUIRE` / `DISABLE`), and **UPnP / NAT-PMP**
- Global and per-torrent download/upload speed limits, active download/seed/total queue limits, and max connections cap
- **Wi-Fi-only mode** via `ConnectivityManager` callbacks (auto-pauses on metered/cellular connections)
- **Battery Saver mode** reacting to `PowerManager.ACTION_POWER_SAVE_MODE_CHANGED`
- Optional **start/resume on boot**
- **Persistent foreground notification** with live speeds, progress, and `Pause All` / `Resume All` / `Exit` actions (idle updates deduplicated to avoid SystemUI churn)
- **Built-in RSS Feed Reader** — add feeds, refresh, filter items, and one-tap add torrents
- **Dark Material 3 UI** (AMOLED-friendly night theme)

---

## Download — Choose the Right APK

Download the latest release from [GitHub Releases](https://github.com/aniclasher/QbLite/releases/tag/v1.0.0):

| APK File | Size | SHA-256 | When to Use |
|---|---|---|---|
| `app-arm64-v8a-release.apk` | 17.49 MB | `bde3bc7c5c985145b0cb7e76156ef54975814dd820c729c36af908f76feffe80` | **Recommended** for almost all modern Android phones & tablets (64-bit ARM) |
| `app-armeabi-v7a-release.apk` | 15.44 MB | `175375e754ff727760a74b2775c3f00d4abbf40039ab953a8aa9729deed8bbfd` | Older 32-bit ARM phones & tablets |
| `app-x86_64-release.apk` | 17.94 MB | `15bd4a228667dd11aeaa4d07f4dce4cbc5924f1db034110fc47865012f411f2e` | Android emulators, Chromebooks, and x86_64 tablets |
| `app-universal-release.apk` | 46.20 MB | `a19cffeac75a1f2df3448c8b4d6b441dd4368e3813e8ffde30754db83151c220` | Contains all 3 ABIs; use only if you're unsure of your device architecture |

> **Signing note:** The `v1.0.0` release APKs are signed with the standard Android debug certificate for convenient sideloading (no custom keystore is committed to this repository). If you plan to redistribute or maintain long-term signed upgrades, build from source and configure your own release keystore in `app/build.gradle.kts`.

---

## Build From Source (No Android Studio Required)

QbLite builds cleanly on Windows, macOS, or Linux with just **JDK 17** and the **Android SDK Command-Line Tools**. No NDK, Rust, Go, or Qt installation is needed.

### Prerequisites
- **JDK 17** (e.g. Eclipse Temurin 17)
- **Android SDK Command-Line Tools** with:
  - `platforms;android-35`
  - `build-tools;35.0.0`
  - `platform-tools`

### Steps

1. **Clone the repository**
   ```bash
   git clone https://github.com/aniclasher/QbLite.git
   cd QbLite
   ```

2. **Point Gradle to your Android SDK**
   Set `ANDROID_HOME` in your environment, or create a `local.properties` file (already gitignored):
   ```properties
   sdk.dir=/path/to/your/android-sdk
   ```
   *(On Windows, escape backslashes: `sdk.dir=C\:\\path\\to\\android-sdk`.)*

3. **Run unit tests and build release APKs**
   - Linux / macOS:
     ```bash
     ./gradlew :app:testDebugUnitTest :app:assembleRelease
     ```
   - Windows (PowerShell / cmd):
     ```powershell
     .\gradlew.bat :app:testDebugUnitTest :app:assembleRelease
     ```

4. **Find your APKs**
   - Release APKs: `app/build/outputs/apk/release/`
   - Debug APKs: `app/build/outputs/apk/debug/` (`assembleDebug`)

> Memory-conscious Gradle defaults (`-Xmx1536m`, Kotlin daemon `-Xmx1024m`) are already set in `gradle.properties` so builds run smoothly even on 8 GB RAM machines.

---

## Privacy & Permissions

QbLite collects **zero telemetry, analytics, or crash reports**, contains **no ads**, and never phones home to any developer server. Network traffic goes strictly to BitTorrent peers/trackers/DHT nodes and any RSS feeds you explicitly add.

| Permission | Why It's Used |
|---|---|
| `INTERNET` | BitTorrent peer, tracker, DHT, and user-added RSS feed connections |
| `ACCESS_NETWORK_STATE` / `ACCESS_WIFI_STATE` | Detect metered/Wi-Fi networks for Wi-Fi-only mode |
| `CHANGE_WIFI_MULTICAST_STATE` | Local Service Discovery (LSD) on Wi-Fi only |
| `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_DATA_SYNC` | Keep active downloads running reliably in the background |
| `POST_NOTIFICATIONS` | Show transfer progress, completion alerts, and Pause/Resume/Exit actions |
| `WAKE_LOCK` | Prevent CPU sleep strictly while active transfers are running |
| `RECEIVE_BOOT_COMPLETED` | Optional resume of torrents after device restart (configurable) |
| `READ_EXTERNAL_STORAGE` (max SDK 32) / `WRITE_EXTERNAL_STORAGE` (max SDK 29) | Legacy storage access on Android 12 and older |

> `android:usesCleartextTraffic="true"` is enabled solely so standard HTTP BitTorrent trackers and HTTP RSS feeds continue to work.

---

## Tech Stack

- **Language:** Kotlin `2.0.21` (JVM 17)
- **Engine:** [`org.libtorrent4j`](https://github.com/aldenml/libtorrent4j) `2.1.0-39` (`libtorrent-rasterbar` 2.1.x)
- **UI:** XML Views + ViewBinding, Material Components `1.12.0` (Material 3 dark), `ConstraintLayout`, `RecyclerView`, `ViewPager2`
- **AndroidX:** `core-ktx 1.15.0`, `appcompat 1.7.1`, `activity-ktx 1.10.1`, `fragment-ktx 1.8.6`, `lifecycle-*-ktx 2.8.7`, `documentfile 1.1.0`, `preference-ktx 1.2.1`
- **Concurrency:** `kotlinx-coroutines-android 1.9.0` + `StateFlow`
- **Build:** Gradle Wrapper `8.11.1`, Android Gradle Plugin `8.7.3`, `compileSdk 35`, `targetSdk 35`, `minSdk 26`, R8 minify + resource shrinking
- **Tests:** JUnit `4.13.2` + `org.json`

---

## Contributing & Disclaimer

Issues and pull requests are welcome! Please keep dependencies minimal and run unit tests before opening a PR.

QbLite is a general-purpose BitTorrent client intended for legal content (Linux ISOs, open-source software, Creative Commons media, etc.). Users are responsible for complying with applicable laws in their jurisdiction.

## License

Licensed under the [MIT License](LICENSE) © 2026 aniclasher.
