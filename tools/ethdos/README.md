# ethdos helper

`ethdos` is the small native frame injector behind the app's Ethernet DoS module. It opens
`AF_PACKET`, reads length-prefixed frames from stdin and transmits them on one interface.

The app looks for the binary at, in order:

1. `<app nativeLibraryDir>/libethdos.so`
2. `/data/local/tmp/ethdos`
3. `/data/data/com.termux/files/usr/bin/ethdos`

## Build with the Android NDK

```sh
export NDK=$ANDROID_HOME/ndk/26.1.10909125
$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android26-clang \
  -O2 -Wall -Wextra -Werror -std=c11 -o libethdos.so ethdos.c
```

Copy it into `app/src/main/jniLibs/arm64-v8a/libethdos.so`, or push it directly:

```sh
adb push libethdos.so /data/local/tmp/ethdos
adb shell chmod 755 /data/local/tmp/ethdos
```

## Build with Termux clang (no NDK)

```sh
pkg install clang
clang -O2 -Wall -Wextra -Werror -std=c11 -o ethdos ethdos.c
cp ethdos "$PREFIX/bin/ethdos"
```

## Run

The app starts it as `su -c '<path> --iface eth0'` and writes `uint32 length | frame` records
to stdin. Running it by hand needs root:

```sh
su -c '/data/local/tmp/ethdos --iface eth0' < frames.bin
```

Stats are printed to stderr every 1000 frames (`STAT sent failed`) and once on exit
(`DONE sent failed`).

## Why root

`AF_PACKET` requires `CAP_NET_RAW`. A normal Android app is unprivileged, so raw injection
cannot happen in-process. Two alternatives exist and both are worse for this use: a rooted
kernel module (unstable, vendor-specific) or a userspace USB NIC driver (adapter-specific and
untestable without the exact silicon). The helper stays small and auditable instead.
