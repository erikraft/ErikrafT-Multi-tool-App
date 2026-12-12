# Permissions onboarding

The app asks for many Android permissions across Bluetooth, Wi-Fi, camera, contacts and
media tools. The first-run wizard explains every request and lets the user enable what
they need instead of being surprised by a system dialog inside a feature screen.

## Files

| File | Role |
| --- | --- |
| `app/src/main/java/com/erikraft/tool/onboarding/AppPermissionCatalog.kt` | Single source of truth: permission groups, copy, API windows, runtime vs special access. |
| `app/src/main/java/com/erikraft/tool/onboarding/PermissionsOnboardingScreen.kt` | Compose wizard: progress, per-group cards, enable one, enable recommended, refresh, skip. |
| `app/src/test/java/com/erikraft/tool/onboarding/AppPermissionCatalogTest.kt` | Verifies API windows, uniqueness, optional-runtime separation and group shape. |
| `MainActivity.kt` | Registers `permissions_onboarding` as the start destination until the wizard is completed, plus an `other/permissions_onboarding` route for reopening. |
| `SpamViewModel.kt` | Persists `permissions_onboarding_v1_completed` in `DolphyPrefs`. |
| `FunctionCatalog.kt` | Adds the **Permissions and onboarding** card under *Other*. |
| `res/values/strings.xml`, `res/values-pt-rBR/strings.xml` | English and Brazilian Portuguese copy. |

## Design rules

1. **Explain before requesting.** Nothing is requested until the user taps a card or the
   recommended button.
2. **Group by feature, not by manifest line.** Each card maps to something the user can
   recognise (Nearby devices, Location, Camera, …).
3. **Respect API windows.** `minSdk` / `maxSdk` hide groups that do not exist on the
   running Android version:
   - `BLUETOOTH_SCAN/CONNECT/ADVERTISE` → API 31+
   - `NEARBY_WIFI_DEVICES`, `POST_NOTIFICATIONS`, `READ_MEDIA_*` → API 33+
   - `READ_EXTERNAL_STORAGE` → up to API 32
   - `ACTIVITY_RECOGNITION` → API 29+
4. **Do not block the user.** "Continue" and "Remind me later" both leave the wizard; the
   flag is only set when the user finishes it.
5. **Special access is opt-in.** `WRITE_SETTINGS` opens
   `Settings.ACTION_MANAGE_WRITE_SETTINGS` and is never batched with runtime requests.
6. **Recovery path.** If Android stops showing a dialog (permanently denied), the screen
   links to the app's Settings page and offers a refresh button.
7. **Return from Settings refreshes.** A lifecycle observer re-checks state on
   `ON_RESUME`.

## Recommended vs optional

The progress bar and the "Enable recommended permissions" button cover non-optional
runtime groups only. Microphone, Activity recognition, Body sensors and Modify system
settings are marked *Optional* and keep their own button. This keeps the one-tap flow from
prompting for sensors a user may never use.

## Testing

```bash
./gradlew :app:testDebugUnitTest --tests 'com.erikraft.tool.onboarding.*'
```

Manual checks:

1. Fresh install (or clear app data): the wizard is the first screen.
2. Confirm Android 13+ shows Nearby Wi-Fi, Notifications and Media; Android 12 shows
   Files instead of Media.
3. Deny a request, tap **Open app settings**, grant it, return: the card flips to
   *Enabled* after **Refresh status**.
4. Grant `WRITE_SETTINGS` from its card and confirm the status updates on return.
5. Tap **Continue**: the app lands on its normal home section and the wizard does not
   reappear on the next cold start.
6. Reopen the wizard from **Other → Permissions and onboarding**.


## Root, ADB and Shizuku guidance

The wizard includes three optional access guides in addition to Android runtime and special-access groups:

- **Root / su** lists the built-in Root command templates used by the app's diagnostics, file/package operations, radio controls, system tools, USB HID and Ethernet helper. The app requests Root through su and the existing root manager. Root is not granted by Android's runtime permission dialog.
- **ADB** lists commands for USB/wireless debugging, package installation and the Ethernet helper. They are run from Android SDK Platform-Tools on a trusted computer; the Android app does not bundle the adb executable. An adb shell normally has uid=2000(shell), not uid=0(root).
- **Shizuku** lists its documented startup command and built-in shell operations used by Quick Settings and diagnostics. The app requests Shizuku access only after the service is running and the user explicitly approves it.

The three cards remain optional. Root and ADB have no runtime permission entries and do not contribute to permission progress. Shizuku service availability and the app's Shizuku grant are checked separately. Long command catalogs show a short preview first; the user can expand the card to copy the complete list.

The onboarding commands are templates, not a script to run all at once. Replace placeholders, review root-manager prompts and use only operations you understand. Some package, file, process, mount and reboot commands can change or remove data or system state. Imported plugins can supply additional command strings through privileged plugin APIs, so the built-in catalog cannot enumerate every command a plugin might request.

For the exact built-in Root, ADB, Shizuku, plugin API and helper-process list, see [Root, ADB and Shizuku command reference](PRIVILEGED_ACCESS.md). Official Shizuku setup guide: https://shizuku.rikka.app/guide/setup/.
