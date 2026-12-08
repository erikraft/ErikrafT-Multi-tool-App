# feat: Add message archive, text render lab, OSINT console, protocol advisories and Passport UX

> Pull-request draft for `erikraft/ErikrafT-Multi-tool-App`.
> Companion documents: `.github/ISSUE_TEMPLATE/`.

## 1. Title

`feat: Add message archive, text render lab, OSINT console, protocol advisories and Passport UX`

## 2. Description

This PR lands five new modules and a pass over the Passport/Settings interface:

- **Message Archive** (`whatsapp/`) — a `NotificationListenerService` captures WhatsApp
  notification text and infers deletion from the notification lifecycle, using the chat's
  notification key to tie a deletion notice to a specific record. A foreground `FileObserver`
  service copies new media into app-private storage **best-effort**: capture is capped at
  100 MiB per file and limited to the supported image/video/audio/document extensions, and a
  file deleted before its `CLOSE_WRITE`/`MOVED_TO` event fires will not be captured.
- **Text Render Lab** (`textlab/`) — builds pathological Unicode strings (ZWJ chains,
  stacked combining marks, bidi overrides, NUL separators, repeated variation selectors)
  locally, so a message renderer can be exercised on the device that owns it. Nothing is
  transmitted from the screen.
- **Bluetooth Link Control** (`bluetooth/link/`) — lists bonded devices and asks the
  Bluetooth stack to move the HFP/A2DP links. Android owns the hand-off: connecting the
  target drops the previous sink.
- **Protocol Advisories** (`vulnerabilities/ProtocolAdvisoriesScreen.kt`) — a patch-level
  assessment for KRACK and BlueBorne alongside the local Wi-Fi cipher and Bluetooth
  adapter state.
- **OSINT Console** (`osint/`) — a native `WebView` shell around the hosted OSIRIS and
  God's Eye View consoles, with an external-browser fallback.

The interface pass covers the requests in the same ticket:

- The **Features, Tools and Plugins** list leaves Settings. The Passport directory is now
  the collapsible catalog rendered inside the Passport Statistics dialog, next to the
  level counters, with every category collapsed by default.
- **Localization** — the hardcoded Portuguese strings named in the ticket
  ("Mensagens em segundo plano", "Analisador de interfaces", the Smart Plug screen and
  the tool titles on the home catalog) are moved into `strings.xml` with pt-BR and ru
  translations.
- **Settings layout** — the music-theme card no longer overlaps its track label, and the
  background-chat, interface-inspector and backup rows share one consistent card shape.

## 3. Scope decision: patch-level assessment, not live exploits

KRACK needs monitor-mode frame injection and a second radio acting as a rogue AP; BlueBorne
needs raw L2CAP sockets and a purpose-built Bluetooth stack. The public Android SDK exposes
neither. The advisories screen therefore reads `Build.VERSION.SECURITY_PATCH` and the local
radio state and reports a verdict, with the live-test requirement stated on the screen
rather than faked. The same constraint applies to the OSINT consoles: both are hosted WebGL
applications with their own servers, so the only faithful Android integration is the hosted
build inside a `WebView`.

## 4. Test plan

- `./gradlew :app:compileDebugKotlin` — Kotlin compiles clean.
- Resource merge validates the new `strings.xml` entries across `values`,
  `values-pt-rBR` and `values-ru`.
- Manual: open Passport → statistics, expand a category, confirm navigation and dialog
  dismissal; switch language to English and confirm Settings, the interface inspector and
  the Smart Plug screen render in English.
