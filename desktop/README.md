# ErikrafT Multi-tool — Linux Desktop edition

A native Linux desktop port of the offline and network tools of the
[ErikrafT Multi-tool Android app](../README.md), distributed as an installable
Debian package (`.deb`).

It is an independent implementation that coexists with the Android project: the
Android sources are untouched and the desktop code lives entirely under `desktop/`.
The package bundles its own Java runtime, so **no separate JRE or language runtime
is required** on the target machine.

```
desktop/
├── build.sh                     # builds the .deb end to end (offline)
├── src/main/java/com/erikraft/desktop/
│   ├── App.java                 # desktop entry point (also --selftest)
│   ├── SelfTest.java            # headless verification used by CI/tests
│   ├── core/                    # XDG paths, config, logging, OS integration
│   ├── music/                   # looping theme music (javax.sound, offline)
│   ├── ui/                      # Swing shell: sidebar, top bar, Material-like theme
│   └── tools/                   # one package per tool family
├── installer/                   # custom graphical installer (Java/Swing)
└── dist/                        # generated: erikraft-multitool_<version>_<arch>.deb
```

## 1. Technologies used

| Concern | Choice | Why |
| --- | --- | --- |
| Language | **Java 21** (JVM) | The Android app is Kotlin; the pure logic (HTTP Range, ZIP, crypto) ports directly to the JVM. Java keeps the build dependency-free and deterministic. |
| UI | **Swing** (custom Material-3-like theme) | No external UI toolkit to download or bundle; guaranteed to build and run offline. The dark palette and neon accents match the Android identity. |
| Audio | `javax.sound.sampled` (WAV) | Bundled JDK capability; the two MP3 theme tracks are transcoded to WAV at build time so no MP3 codec dependency is needed at runtime. |
| Packaging | `jar` + `jpackage` + `dpkg-deb` | `jpackage` bundles a trimmed JRE; `dpkg-deb` assembles the Debian package without extra tooling. |
| Certificates | `openssl` (declared dependency) | Standard, audited self-signed certificate creation instead of internal JDK APIs. |
| Plugins | system `python3` (optional, recommended) | Runs Python plugins as sandboxed-by-OS processes. |

No Android emulator, WebView or browser is used. The interface is a real desktop UI,
not an enlarged phone screen.

> **Choice rationale.** Compose Multiplatform was evaluated (the Android app is
> Jetpack Compose). It was rejected for this iteration because it requires network
> acquisition of the Compose plugin/runtime and recompiling most Android-specific
> Compose code, which would make the build non-hermetic. Swing reproduces the same
> visual language while keeping the build fully offline and reproducible. The Kotlin
> sources are not modified, so the two versions coexist.

## 2. Architecture

- **Shell (`ui/MainWindow`, `ui/Theme`)** — persistent left sidebar with categories and
  search, top bar with the active tool title/description plus theme and mute actions,
  status bar with the data location. Cards, rounded surfaces and accent colours are
  custom-painted. The window is resizable and HiDPI-aware (Java2D).
- **Tools (`tools/*`)** — each tool implements `Tool` (`id`, `category`, `title`,
  `description`, `build(context)`) and renders its own panel. The registry groups them
  by category. Long work runs off the EDT via `ToolContext.background`.
- **Core (`core/*`)** — `AppPaths` (XDG dirs), `ConfigStore` (typed preferences),
  `Log` (rotating-free append log), `Os` (notifications, links, clipboard).
- **Music (`music/MusicPlayer`)** — one shared player for both the app and the
  installer; see §6.

## 3. Feature matrix

### Reproduced on the desktop (fully working)

| Tool | Notes |
| --- | --- |
| **Chunked Downloader** | HTTP `Range` probe, parallel work-stealing chunks, 8 MiB target (1 MiB small), retry and a 20 s read watchdog, with the **progress grid** (one square per chunk). |
| **Port Scanner** | Bounded concurrent TCP connect scan, service names, up to 5000 ports. |
| **Host Alive** | ICMP (when permitted) plus TCP fallback on common ports. |
| **DNS Lookup** | Forward and reverse resolution. |
| **LAN Scanner** | Enumerates local `/24` subnets and probes hosts. |
| **TLS Inspector** | Dumps the certificate chain, validity and SANs. |
| **HTTP Request** | Method, headers, bounded body preview, redirect and TLS handling. |
| **HTTP Stress Lab** | Bounded concurrency and duration; reports rate and errors. |
| **Hash & HMAC** | MD5/SHA-1/SHA-256/SHA-512 for text or streamed files, plus HMAC. |
| **Encoders** | Base64, hex and URL encode/decode. |
| **Hex Viewer** | Hex + ASCII dump of the first 64 KiB. |
| **Secure Erase** | Multi-pass overwrite (random + zero) then delete. |
| **ZIP Archive** | Create from a folder and extract with Zip-Slip protection. |
| **Zip Bomb** | Real DEFLATE tiers up to 10 GiB; larger tiers write a bounded nested demo. |
| **AES-GCM** | PBKDF2 (120k) key derivation, random nonce, Base64 payload. |
| **Password Generator** | `SecureRandom`, selectable character classes. |
| **Certificate Generator** | Self-signed `.crt`/`.key`/`.p12` via OpenSSL. |
| **Smart Plug** | Simulated outlet, weekly schedules, desktop notifications, JSON persistence. |
| **Tuya Plug** | Controls a real Tuya plug over the LAN (no cloud): DP 1 switch, DP 9 device timer, weekly schedules; v3.3 AES-ECB and v3.4 AES-GCM. See [docs/TUYA_LOCAL_CONTROL.md](../docs/TUYA_LOCAL_CONTROL.md). |
| **System Info / Settings / About** | Live JVM/OS data, theme + accent, music controls. |
| **Plugins** | Runs `.py` plugins and shows output (reduced API, see below). |

### Adapted (real, with a documented difference)

| Android feature | Desktop adaptation |
| --- | --- |
| BitTorrent download | Handed to the system BitTorrent client (no native libtorrent bundled). |
| Python plugins + UI bridge | Plain `python3` execution; the Compose UI renderer and DEX/Java bridge are Android-only. |
| PDF payload reports | Use system tools (e.g. LibreOffice); the reportlab+Chaquopy path is Android-only. |
| Terminal / shell | The desktop already provides shells; a reduced in-app terminal is planned. |

### Incompatible (unavailable, never simulated)

NFC / HCE / Android Beam, Infrared transmit, Bluetooth LE spam and device exploits,
BLE smart lights / contacts / chat, USB HID gadget, USB-serial hardware bridge,
Shizuku / root packet tools, Android Accessibility inspector, camera network scan,
DLNA / Chromecast casting, Wi-Fi Direct / Quick Share, Wi-Fi IPP printing.
Each reason and a possible Linux bridge (libnfc, LIRC, BlueZ, CUPS, VLC, AT-SPI) are
listed in the app under **Security Lab → Desktop Compatibility**.

## 4. Dependencies

Runtime (declared in the `.deb`):

- `openssl` — certificate generation.
- `libc6`, `libx11-6`, `libxext6`, `libxrender1`, `libxtst6`, `libxi6`,
  `libfontconfig1`, `libfreetype6` — the bundled JRE's GUI/audio surface.
- Recommended: `python3` — for the plugin runner.
- A working audio output device is optional.

Build-time (developer machine): a **full JDK 21** (`javac`, `jar`, `jpackage`),
`ffmpeg` (theme MP3 → WAV), `dpkg-deb`, and an Android SDK is **not** required.

## 5. Build, install, run

### Build the `.deb`

    cd desktop
    JDK_HOME=/path/to/jdk-21 ./build.sh

This transcodes the theme music, compiles the Java sources, packages the jar, runs
the self-test on the packaged jar, builds the `jpackage` app-image (with a second
launcher for the installer), and assembles the `.deb` into `desktop/dist/`.

### Install

    sudo apt install ./desktop/dist/erikraft-multitool_3.2_amd64.deb
    # or
    sudo dpkg -i desktop/dist/erikraft-multitool_3.2_amd64.deb

### Run

- Application menu → **ErikrafT Multi-tool**
- Application menu → **ErikrafT Multi-tool Setup** (the graphical installer)
- Or from a terminal: `erikraft-multitool` / `erikraft-multitool-setup`
- Headless verification: `erikraft-multitool --selftest`

### Verify a build without installing

    dpkg-deb --info desktop/dist/*.deb
    dpkg-deb -x desktop/dist/*.deb /tmp/erikraft-check
    /tmp/erikraft-check/opt/erikraft-multitool/bin/ErikrafT-Multi-tool --selftest

## 6. Custom graphical installer and the music system

The `.deb` ships a **custom graphical installer** (`erikraft-multitool-setup`) so the
audio experience is inside our own window, not the system app manager.

- Music starts automatically when the installer opens and loops until it closes.
- The header shows an **always-visible sound/mute control**: 🔊 when playing, 🔇 when
  muted. Toggling mute changes the gain only, so unmuting resumes without restarting
  the track.
- A volume slider (initial volume ≈ **35%**, matching the Android `MusicThemePlayback`)
  and a **track selector** for the two bundled themes (Main / Classic).
- A single `javax.sound` `Clip` is ever created, so two players can never overlap.
- Audio is bundled (WAV) and works **completely offline**.
- If there is no audio device or any decoding error, playback degrades to silence and
  **never blocks the installation**.
- The installer copies the application bundle to the chosen prefix, writes a launcher
  and a desktop entry, and persists the data directory. A headless mode
  (`erikraft-multitool-setup --silent-install <prefix> <dataDir>`) exercises the same
  code for automated tests.

## 7. Data locations (XDG Base Directory)

| Purpose | Location |
| --- | --- |
| Config | `$XDG_CONFIG_HOME/erikraft-multitool/config.properties` (default `~/.config/...`) |
| Data | `$XDG_DATA_HOME/erikraft-multitool/` (default `~/.local/share/...`); override with `ERIKRAFT_DATA_DIR` |
| Plugins | `…/erikraft-multitool/plugins/` |
| Certificates | `…/erikraft-multitool/certificates/` |
| Cache | `$XDG_CACHE_HOME/erikraft-multitool/` |
| Logs | `$XDG_STATE_HOME/erikraft-multitool/erikraft.log` |

Downloads default to `$XDG_DOWNLOAD_DIR` (usually `~/Downloads`).

## 8. Update procedure

    sudo apt install ./erikraft-multitool_<new>.deb    # upgrades in place

User configuration and data are preserved because they live outside the package.

## 9. Uninstall procedure (keeps personal data)

    sudo apt remove erikraft-multitool

The package removes only its own files under `/opt`, `/usr/bin` and
`/usr/share`. Your data under `~/.local/share/erikraft-multitool`, config under
`~/.config/erikraft-multitool` and logs under `~/.local/state` are **never deleted**.
Remove them manually only if you intend to erase everything.

## 10. Android vs Desktop differences

| Aspect | Android | Desktop |
| --- | --- | --- |
| UI toolkit | Jetpack Compose, Material 3 | Swing, custom Material-like theme |
| Python | Chaquopy (bundled CPython) | system `python3` (optional) |
| Storage | Room + SharedPreferences | files under XDG dirs |
| Hardware | NFC/IR/BLE/USB/camera | network, files and CPU only (see §3) |
| Theme music | `MediaPlayer`, lifecycle-gated | `javax.sound` Clip, background window |
| Distribution | APK / AAB | `.deb` with a bundled runtime |

## 11. Pending / known limitations

- BitTorrent, casting, NFC/IR/BLE/USB and accessibility inspection are not available
  on the desktop; a Linux bridge (libtorrent, VLC, libnfc, LIRC, BlueZ, CUPS) is the
  intended path and is documented in-app.
- The plugin runner executes Python plugins without reproducing the Android Compose UI
  bridge or the DEX/Java interop API.
- The desktop UI is English; the Android localization packs are not yet ported.
- The Tuya local client is verified against the AES-128 vector and the framing
  round-trip, but not against a physical plug in this environment; pick version 3.3
  or 3.4 to match your device.
- System-wide `.deb` installation was validated by extracting the package and running
  the bundled launcher; a real `dpkg -i` requires the operator's `sudo`.
