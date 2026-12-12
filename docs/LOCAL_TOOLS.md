# File transfer, local smart plug and certificate envelopes

This page documents three additions in the ErikrafT fork. Every feature runs on-device: there is
no companion server, no cloud round-trip and no hidden privileged dependency.

## 1. Beam and Quick Share with real files

**Screen:** Other → Vulnerabilities (also linked from Android Beam / Quick Share entries).

The payload card offers two modes:

| Mode | What is sent |
| --- | --- |
| Text | Up to 4096 characters, delivered as a single NDEF MIME record (`text/plain`) on Beam and as `EXTRA_TEXT` on the share intents. |
| File/APK | Any document returned by the system picker, copied into `cacheDir/share` and exposed through the app `FileProvider`. |

- **Android Beam** exists only on API ≤ 28. Text uses `setNdefPushMessage`; files and APKs use
  `setBeamPushUris`, so the peer performs a Bluetooth transfer of the content URI instead of
  squeezing the file into an NDEF frame. Both calls are resolved reflectively because the API is
  deprecated and hidden from recent SDK stubs.
- **Quick Share / Nearby** has no public forced-send API. The manager probes the known packages
  (`com.google.android.gms`, Samsung share targets, Files by Google) with an explicit
  `ACTION_SEND`, reports whether each target is installed and accepts the intent, and finally
  opens the system share sheet as a fallback.
- APKs keep the `application/vnd.android.package-archive` MIME type. Files larger than 256 MB are
  rejected before being copied so the app does not exhaust memory or cache.

The live log names every target and every failure; it never claims a transfer succeeded when no
component accepted the intent.

## 2. Smart Plug over the Tuya local protocol

**Screen:** Other → Smart Plug.

The repository now talks to the plug instead of flipping a local boolean. Configuration fields:

| Field | Meaning |
| --- | --- |
| Device ID | Tuya device identifier. |
| IP | LAN address of the plug (IPv4). |
| Local key | 16-character secret from the Tuya developer portal. It is stored in app preferences and never leaves the device. |
| Protocol | 3.1 or 3.3 (both use the same TCP 6668 framing; 3.3 is the default). |
| Port / DP | TCP port (default 6668) and the data point that carries the relay state (usually 1). |

Commands (`on`, `off`, `status`, `timer`) are JSON frames encrypted with AES-128-ECB and wrapped in
the classic `00 00 55 aa … 00 00 aa aa` envelope. AES, CRC32 and framing are implemented in
`app/src/main/python/tuya_local.py`, so the APK needs no extra pip package; `tinytuya` is used when
present but is not required.

Behaviour:

- On/off only reports success after the plug answers; the UI shows `busy`, the last message and
  any protocol error.
- **Atualizar** performs a real `status` read and shows the relay state reported by the DP.
- Weekly schedules are stored per day (ISO 1 = Monday … 7 = Sunday) and armed with
  `AlarmManager.setExactAndAllowWhileIdle` when exact alarms are permitted, otherwise with the
  inexact variant. The alarm receiver performs the network command in a background thread and
  then reschedules the next occurrence; deleted or disabled schedules have their pending alarm
  cancelled explicitly, and a boot/package-replaced receiver re-arms everything after a restart.
- A notification reports scheduled state changes.

Limitations: the plug must be reachable on the same LAN and must accept the local protocol; some
firmware requires protocol 3.4 or cloud-only control, which is not implemented.

## 3. Quick Settings tiles for the foreground app

Four tiles are available in the Android Quick Settings editor (pencil icon → *Edit tiles*):

| Tile | Action | Backend |
| --- | --- | --- |
| **Minimizar** | Sends HOME, leaving the app running in the background. | Accessibility service, Shizuku/root (`input keyevent KEYCODE_HOME`) or `startActivityAndCollapse`. |
| **Fechar app** | Finds the resumed package with `dumpsys activity activities`, runs `am force-stop <pkg>`, then goes home. | Shizuku or root. |
| **Matar processos** | Runs `am kill-all`, which kills background processes without touching the foreground app. | Shizuku or root. |
| **Encerrar tudo** | Force-stops the resumed app and then runs `am kill-all`, then goes home. | Shizuku or root. |

Android does not allow a normal app to stop another app. The engine therefore tries Shizuku
first, then `su -c`, and refuses to report success when neither is available. Launchers and
`com.android.systemui` are treated as protected, and the app never targets its own package.

The tile subtitle shows the real result (`App encerrado: com.example…`, `Processos em segundo
plano encerrados`, or the backend error). Results are also shown as a toast.

The app's privileged command paths are intentionally separate: Shizuku is tried first, then Root; the Accessibility service is only a HOME-action fallback. The normal in-app Terminal runs as the application user and does not elevate. ADB is a computer-side debugging tool, not an app runtime backend. See [Root, ADB and Shizuku command reference](PRIVILEGED_ACCESS.md) for the full built-in command catalog and safety boundaries.



## 4. Certificate envelopes in arbitrary files

**Screen:** Other → Certificate Tools → “Certificado em qualquer arquivo”.

1. **Carregar certificado X.509** accepts `.crt`, `.pem` or `.der`.
2. **Carregar arquivo de destino** accepts any file: PDF, TXT, JSON, ZIP, APK, images.
3. **Embutir / injetar certificado** appends a footer after the original bytes:

   ```
   <original bytes>
   %%ERIKRAFT-CERT-ENVELOPE v1%%
   <base64 JSON: subject, issuer, serial, validity, certificate PEM, payload SHA-256, timestamp>
   %%ERIKRAFT-CERT-ENVELOPE-END%%
   ```

4. **Remover certificado** strips the footer and restores the original byte sequence.
5. **Burlar com certificado** re-seals the current body with a fresh SHA-256 and `bypass = true`,
   reusing the embedded certificate when no new one is picked.

The footer is metadata: PDF readers stop at `%%EOF`, text tools ignore trailing lines and ZIP/APK
readers use the central directory, so the original content stays readable. The screen reports the
envelope subject, issuer, serial, both SHA-256 values and whether the payload still matches.

**Important limitation:** embedding bytes into an APK changes its contents and invalidates its
v1/v2/v3 signature, and this feature does not bypass Android's package signature verification or
any PKI trust decision. “Burlar” only re-seals this envelope's own integrity check so a modified
body can be exercised in a lab.
