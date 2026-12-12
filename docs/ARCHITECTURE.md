# Architecture Notes

This document records the repository baseline verified for the ErikrafT Multi-tool fork and proposes boundaries for future expansion. It does not claim that the proposed services already exist.

## Current repository baseline

The project is an Android Kotlin application using Jetpack Compose. The existing source tree is under app/src/main/java/com/erikraft/tool.

Verified feature packages include:

- chat: nearby BLE chat.
- nfc: NFC tag operations and Android host card emulation.
- nrf: BLE scanner and device inspection.
- hid: human-interface-device features.
- network: local-network utilities.
- printer: IPP/IPPS printer support.
- qr: QR and local-page features.
- tvcast: media casting.
- plugin: Python plugin runtime and extension integration.

Infrared functionality is implemented through root-level files including IrRepository.kt, IrBackend.kt, IRRemotesScreen.kt, and UsbIrManager.kt. Shared app/UI code includes MainActivity.kt, AppTheme.kt, and SpamViewModel.kt.

The build currently uses Kotlin, Jetpack Compose, Gradle 8.11.1, Android Gradle Plugin 8.9.1, Chaquopy/Python 3.11, compile/target SDK 36, and minSdk 26.

## Target architecture

New capabilities should be introduced behind reusable contracts. Keep UI screens focused on presentation and user intent; transport, protocol parsing, device state, and permission handling belong in testable components.

### 1. Capability catalog

A typed catalog should describe what the current phone and attached accessories can actually do.

A capability record should include:

- Stable capability identifier and module.
- Requirement class: MOBILE_NATIVE, EXTERNAL_HARDWARE, or PRIVILEGED.
- Required Android API level and permissions.
- Required hardware roles, transports, and optional accessory identifiers.
- Supported operations (for example receive, transmit, read, write, inspect).
- Detection status, unsupported reason, and evidence level.
- Safety category and whether confirmation is required.

Avoid relying on display-name checks or assumptions such as "USB-C means OTG."

### 2. Device and transport layer

A future Universal Device Manager should own discovery, permission requests, connection lifecycle, and diagnostics.

Suggested boundaries:

- **DeviceProvider:** enumerates devices from one transport.
- **DeviceDescriptor:** stable identity and descriptive metadata.
- **CapabilityProbe:** checks exact operations supported by a discovered device.
- **DeviceSession:** owns an active connection and exposes cancellation/close.
- **TransportBackend:** implements USB, BLE, serial, or other transport operations.
- **ProtocolAdapter:** parses/encodes a specific protocol above the transport.

A module must not assume that discovering a device means every protocol or operation is supported. Reconnect and permission revocation must be handled as normal state transitions.

### 3. Protocol and domain layer

Keep protocol parsing independent from Compose and Android UI. Parsers should accept bounded byte arrays or typed input models, validate lengths and formats, and return structured results or explicit errors.

Use deterministic tests for:

- Malformed and truncated packets.
- Unsupported protocol versions.
- Invalid lengths and numeric ranges.
- Timeout, cancellation, and disconnect behavior.
- State transitions and duplicate messages.
- Resource cleanup after interrupted sessions.

Never treat bytes received from USB, BLE, NFC, serial, network, plugins, or imported files as trusted instructions.

### 4. Session model and exports

Session Recorder should store event metadata and structured results rather than unbounded raw traffic by default.

A session may include app version, phone/Android details, device/accessory identity, operation, configuration, timestamps, annotations, and parser version. Sensitive fields should be excluded or redacted by default. Before sharing, users should be able to preview and remove data.

Start with versioned JSON and CSV schemas. Add Markdown/PDF report rendering after the event model and redaction behavior stabilize.

### 5. Plugin boundary and security

The current README documents that Python plugins execute in the application process and can access capabilities available to that process. Safe mode is a recovery aid, not an OS sandbox.

Before building an open plugin marketplace:

1. Write a threat model for malicious and compromised plugins.
2. Define a typed manifest with plugin identity, version, publisher, entry points, requested permissions, and declared capabilities.
3. Validate package size, paths, metadata, and all imported content.
4. Introduce enforceable isolation, preferably a separate process with a narrow IPC API, or keep third-party marketplace installation disabled.
5. Add signing/integrity checks, revocation, audit history, and clear publisher identity.
6. Ensure sensitive operations require explicit host-side confirmation; a plugin must not grant itself permissions.
7. Add fuzzing and regression fixtures for package parsing and API boundaries.

A signature proves package origin/integrity, not that plugin code is safe. A permission manifest is useful only when the host enforces it.

Keep the existing .dolphyplugin identifier and format compatible until a versioned migration is designed.

### 6. Presentation layer

The UI should derive availability from capability state, not duplicate hardware detection in every screen.

Each module should explain:
- What the feature does.
- Which operations are available on the current device.
- What accessory, permission, or privilege is missing.
- Whether the current operation receives, transmits, reads, writes, or modifies a target.
- What data is stored or exported.

Do not display active controls for unsupported hardware. Keep an explanatory disabled state and an exact reason.

## Branding and compatibility boundaries

The installed Android application ID is now **`com.erikraft.tool`**. The Gradle `namespace` and Kotlin source packages intentionally remain **`com.erikraft.tool`**. This separates the new install identity from inherited internal component/resource names without rewriting the entire Android source package tree in this migration.

The following identifiers are preserved:

- Kotlin namespace and source package: `com.erikraft.tool`.
- Existing component class names and relative manifest component declarations.
- Legacy manifest action names under `com.erikraft.tool.action.*`.
- Plugin extension `.dolphyplugin`, intent filters, and plugin MIME type.
- Existing plugin API identifiers and class entry points.

Authorities built from the Gradle `${applicationId}` placeholder resolve to the new application ID. They are app-local provider identifiers rather than the legacy broadcast action names.

**Installation impact:** Android uses the application ID as the installed package identity. A build with `com.erikraft.tool` is a separate app from an older `com.erikraft.tool` build. It can coexist with the old app, but it will not update it or automatically inherit its private app data. Users should export or back up data before changing to the new package.

The release signing key must remain consistent for future updates of `com.erikraft.tool`. This change does not require renaming `.dolphyplugin` files or changing the legacy action strings.

## Implementation order

1. Add capability/status contracts and hardware compatibility records.
2. Move device discovery/connection ownership into shared provider interfaces.
3. Add session metadata and redacted export.
4. Harden plugin boundaries before expanding plugin distribution.
5. Add one hardware backend at a time with unit tests and a real-device compatibility record.


## Implemented privileged command backends

The current Android app has three distinct privileged or developer-access paths; they are not interchangeable:

- **Root:** RootUtils probes and invokes su. Features such as RootHidController and RootPacketSink start their own su-backed helpers when the device and kernel support them.
- **Shizuku:** ShizukuHelper checks the running service and explicit app grant before launching a remote shell. PluginDeviceApis exposes Root, Shizuku and smart-fallback APIs to trusted plugins. AppControlEngine tries Shizuku before Root for privileged Quick Settings operations; Accessibility can perform the HOME action without either backend.
- **ADB:** The developer/user runs the adb executable from Android SDK Platform-Tools on a trusted computer. The Android application does not package adb. ADB is used for development/setup operations such as install, device pairing, copying the Ethernet helper and starting Shizuku.

TerminalScreen is the normal app-process shell with bounded execution and no automatic privilege elevation. Root/ADB guides are informational and must not be modelled as Android runtime permissions. Shizuku is separately installed, started and authorized by the user.

The Android app does not use Upstash Redis or require a Redis datastore. The app may communicate with feature-specific HTTP endpoints, devices and local network services; those are separate integrations and do not imply an Upstash dependency. See [the privileged access command reference](PRIVILEGED_ACCESS.md) for the built-in templates and trust boundaries.
