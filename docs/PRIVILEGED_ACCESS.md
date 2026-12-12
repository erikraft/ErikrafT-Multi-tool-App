# Root, ADB and Shizuku command reference

This guide records the privileged command paths implemented by the Android application. It complements [Permissions onboarding](PERMISSIONS_ONBOARDING.md), [Local tools](LOCAL_TOOLS.md), and the [plugin API reference](assets/plugin-api-reference.js).

## Access models

| Access path | How it is used | Important boundary |
| --- | --- | --- |
| **Root (su)** | RootUtils probes su -c id and runs approved requests as a superuser through the device's root manager. Root-only HID and Ethernet helpers also start su processes directly. | The device must already be rooted. The app cannot unlock the bootloader, install root, or guarantee that a command is compatible with a vendor kernel. |
| **ADB** | A developer runs adb from Android SDK Platform-Tools on a trusted computer to connect, install builds, copy the Ethernet helper, or start Shizuku. | The app does not bundle or launch the adb executable. adb shell normally runs as Android's shell user (uid=2000), not root. |
| **Shizuku** | ShizukuHelper checks that the service is running and the user granted this app access, then starts a remote sh -c process. The app uses it for compatible shell tools and Quick Settings actions. | The effective identity depends on how Shizuku was started. ADB-started Shizuku normally has shell privileges, not root. The service may need to be started again after a reboot. |
| **App terminal** | TerminalScreen runs Android shell commands as the normal application process user with bounded execution time and output. | It does not elevate automatically to root or Shizuku. |

Root and ADB are not Android runtime permissions. The onboarding cards are optional setup guides and do not add fictitious su or adb entries to the manifest. Shizuku has its own service and user-granted access flow.

## Root command catalog

The onboarding Root card exposes the following built-in templates. Run a command only after replacing its placeholders and reviewing the operation. The app uses su -c to request execution; the root manager may ask the device owner to approve it.

### Identity, paths and files

```sh
su -c id
su -c 'id; whoami; echo ---; which su'
su -c 'which <COMMAND>; type <COMMAND>; command -v <COMMAND>'
su -c 'test -e <PATH> && ls -ld <PATH>'
su -c 'ls -la <PATH>'
su -c 'stat <PATH>; wc -c < <PATH>'
su -c 'head -c <MAX_BYTES> <FILE>'
su -c 'base64 <FILE> 2>/dev/null || toybox base64 <FILE>'
su -c 'echo <BASE64> | base64 -d > <FILE>'
su -c 'mkdir -p <DIRECTORY>'
su -c 'rm -f <FILE>'
su -c 'rm -rf <DIRECTORY>'
su -c 'cp -a <SOURCE> <DESTINATION>'
su -c 'mv <SOURCE> <DESTINATION>'
su -c 'chmod <MODE> <PATH>'
su -c 'chown <OWNER> <PATH>'
```

The app's plugin bridge also bounds read sizes, uses Base64 for binary file transfers and supports copy, move, delete, directory creation and ownership/mode operations.

### Android properties, radios and diagnostics

```sh
su -c 'getprop'
su -c 'getprop <KEY>'
su -c 'setprop <KEY> <VALUE>'
su -c 'svc wifi enable'
su -c 'svc wifi disable'
su -c 'svc bluetooth enable'
su -c 'svc bluetooth disable'
su -c 'svc nfc enable; cmd nfc enable; settings put global nfc_on 1'
su -c 'svc nfc disable; cmd nfc disable; settings put global nfc_on 0'
su -c 'dumpsys wifi; cmd wifi status'
su -c 'cmd wifi connect-network <SSID> wpa2 <PASSPHRASE>'
su -c 'cmd wifi list-networks'
su -c 'cmd wifi forget-network <NETWORK_ID>'
su -c 'dumpsys bluetooth_manager'
su -c 'dumpsys nfc; settings get global nfc_on'
su -c 'iw dev <INTERFACE> scan 2>&1 | head -n 200 || iwlist <INTERFACE> scan 2>&1 | head -n 200'
su -c 'hciconfig -a; btmgmt info'
```

These operations depend on Android version, vendor services, available binaries and the Wi-Fi/Bluetooth/NFC hardware. A successful shell start does not guarantee that the requested subsystem accepts the operation. The Wi-Fi passphrase test uses cmd wifi connect-network, reads cmd wifi status and removes profile IDs created by that test with cmd wifi forget-network. Use the test only against a network you own or are authorized to assess; the supplied SSID and passphrase are passed as shell-quoted values.

### Packages, activities and settings

```sh
su -c 'pm list packages'
su -c 'pm path <PACKAGE>; dumpsys package <PACKAGE>'
su -c 'pm install -r <APK_PATH>'
su -c 'pm uninstall <PACKAGE>'
su -c 'pm disable-user <PACKAGE> || pm disable <PACKAGE>'
su -c 'pm enable <PACKAGE>'
su -c 'pm clear <PACKAGE>'
su -c 'pm grant <PACKAGE> <PERMISSION>'
su -c 'pm revoke <PACKAGE> <PERMISSION>'
su -c 'dumpsys activity activities'
su -c 'am force-stop <PACKAGE>'
su -c 'am kill-all'
su -c 'input keyevent KEYCODE_HOME'
su -c 'am start <COMPONENT_OR_ACTION>'
su -c 'am broadcast -a <ACTION>'
su -c 'settings get <NAMESPACE> <KEY>'
su -c 'settings put <NAMESPACE> <KEY> <VALUE>'
```

The package-management commands can change installed apps, clear their local data and change runtime grants. Use them only on packages and permissions you control. Android may reject operations that are protected or disallowed on the current build.

### Processes, mounts and system diagnostics

```sh
su -c 'mount -o remount,rw /system; mount -o remount,rw /'
su -c 'mount -o remount,ro /system; mount -o remount,ro /'
su -c 'mount'
su -c 'df -h'
su -c 'ps -A 2>/dev/null | head -n 120 || ps'
su -c 'kill -9 <PID>'
su -c 'pkill -9 <PROCESS_NAME> || killall <PROCESS_NAME>'
su -c 'dmesg 2>/dev/null | tail -n <COUNT>'
su -c 'logcat -d -t <COUNT>'
su -c 'service list'
su -c 'iptables <ARGUMENTS>'
su -c 'ip <ARGUMENTS>'
su -c 'ifconfig 2>/dev/null || ip addr'
su -c 'sysctl -a'
su -c 'sysctl -w <KEY>=<VALUE>'
su -c 'reboot'
su -c 'reboot recovery'
su -c 'reboot bootloader'
su -c 'reboot download'
su -c 'setprop ctl.restart zygote 2>&1 || killall system_server'
```

These templates can disconnect the device, restart Android services, change mount state, kill processes, alter packet-filter rules or reboot the phone. They are not routine setup steps.

### Built-in helper processes

- **USB HID gadget:** RootHidController invokes su and runs an app-managed ConfigFS script. It mounts ConfigFS when necessary, creates a USB gadget and HID functions, binds an available UDC, then checks /dev/hidg0 and related nodes. This is device/kernel-specific; the script is not a universal command to paste into another device.
- **Ethernet raw-frame helper:** RootPacketSink starts the bundled or installed helper through su -c '<ETHDOS_HELPER_PATH> --iface <INTERFACE>'. The helper must exist and be executable. See [tools/ethdos](../tools/ethdos/README.md) for its build and installation paths.
- **Quick Settings:** AppControlEngine uses dumpsys activity activities to identify the foreground app, input keyevent KEYCODE_HOME to minimize, am force-stop <PACKAGE> to close an app, and am kill-all to stop background processes. It tries Shizuku first, then Root; accessibility is a separate fallback for the HOME action only.

## ADB commands (run on a computer)

Install Android SDK Platform-Tools on a trusted computer. The onboarding card copies these examples:

```sh
adb devices
adb shell id
adb pair IP:PAIRING_PORT
adb connect IP:DEBUG_PORT
adb install -r <APK_PATH>
adb push <LOCAL_FILE> <DEVICE_PATH>
adb shell chmod 755 /data/local/tmp/ethdos
adb shell sh /sdcard/Android/data/moe.shizuku.privileged.api/start.sh
```

For USB debugging, enable Developer options and USB debugging on your own phone, connect a data cable, run adb devices and approve the RSA fingerprint shown on the phone. For wireless debugging on Android 11+, pair with the IP/port Android shows under **Wireless debugging → Pair device with pairing code**, then connect with the separate IP/port shown for the wireless debugging endpoint. Do not substitute one port for the other.

The final command starts Shizuku from an authorized ADB shell and applies to the Shizuku version documented by its upstream guide (v11.2.0+). When the installed Shizuku app shows a different command, use the command in that app. See the [official Shizuku setup guide](https://shizuku.rikka.app/guide/setup/).

ADB commands are not executed by the Android app's terminal. The app does not package adb; the user runs it on a computer. ADB shell is not a root shell.

## Shizuku commands used by built-in features

The onboarding Shizuku card lists the startup command and shell operations used by Quick Settings and diagnostics:

```sh
adb shell sh /sdcard/Android/data/moe.shizuku.privileged.api/start.sh
dumpsys activity activities
input keyevent KEYCODE_HOME
am force-stop <PACKAGE>
am kill-all
dumpsys wifi; cmd wifi status
dumpsys bluetooth_manager
dumpsys nfc; settings get global nfc_on
```

ShizukuHelper requires both a live binder and explicit user-granted permission before it starts a shell process. PluginDeviceApis.shellExecSmart() selects Shizuku first, then Root if available. A plugin can also call shizukuExec() with its own command string; therefore no static list can enumerate every command an imported plugin might request.

## Plugin command APIs and trust boundary

The app exposes the following privileged plugin entry points:

- rootAvailable(), rootExec(command), and rootExecScript(script).
- shizukuAvailable(), shizukuHasPermission(), shizukuRequestPermission(), and shizukuExec(command).
- shellExecSmart(command), which prefers Shizuku, then Root, and reports failure if neither is available.

The command and script arguments are supplied by the plugin. They are not limited to the fixed onboarding templates. Plugins run in the app process and are **not an operating-system sandbox**; install only source code you have reviewed and trust. Do not give a plugin Root or Shizuku access unless you understand what its code does.

## Backend and service dependencies

The Android project does **not** use Upstash Redis: there is no Upstash Redis client or Redis datastore required by the app. Some individual features use their own HTTP endpoints, local network protocols or device services; that does not make Upstash Redis a dependency. No Redis credentials or Upstash account are needed to build or run the Android app.
