#!/usr/bin/env bash
# Builds the ErikrafT Multi-tool Linux Desktop edition as an installable .deb.
# Fully offline: no Maven/Central downloads, only the local JDK, ffmpeg and dpkg.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
REPO="$(cd "$ROOT/.." && pwd)"
# Prefer an explicit JDK_HOME; otherwise derive it from javac on PATH (CI keeps
# the toolchain there); the bundled path is only a local convenience fallback.
JDK="${JDK_HOME:-}"
if [[ -z "${JDK}" ]]; then
  if command -v javac >/dev/null 2>&1; then
    JDK="$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")"
  else
    JDK="/home/erikraft/.cache/opencode-tools/jdk21"
  fi
fi
VERSION="3.2"
ARCH="$(dpkg --print-architecture)"
BUILD="$ROOT/build"
DIST="$ROOT/dist"
NAME="erikraft-multitool"
APPDIR="ErikrafT-Multi-tool"

export PATH="$JDK/bin:$PATH"
command -v javac >/dev/null || { echo "javac not found (set JDK_HOME)"; exit 1; }
command -v jpackage >/dev/null || { echo "jpackage not found (need a full JDK)"; exit 1; }
command -v ffmpeg >/dev/null || { echo "ffmpeg is required for the theme audio conversion"; exit 1; }

echo "== clean =="
rm -rf "$BUILD" "$DIST"
mkdir -p "$BUILD/classes" "$BUILD/audio" "$BUILD/app-input" "$BUILD/image" "$DIST"

echo "== transcode theme music (mp3 -> wav, offline playback) =="
ffmpeg -y -loglevel error -i "$REPO/app/src/main/assets/music_theme_main_erikraft_multi-tool.mp3" \
    -ac 1 -ar 44100 -c:a pcm_s16le "$BUILD/audio/theme-main.wav"
ffmpeg -y -loglevel error -i "$REPO/app/src/main/assets/music_theme_erikraft_multi-tool.mp3" \
    -ac 1 -ar 44100 -c:a pcm_s16le "$BUILD/audio/theme-classic.wav"
du -h "$BUILD/audio/"*.wav

echo "== icon =="
ffmpeg -y -loglevel error -f lavfi -i "color=c=0x0E1116:s=256x256" \
    -i "$REPO/app/src/main/res/drawable-nodpi/ic_launcher_foreground_image.png" \
    -filter_complex "[1:v]scale=200:200[fg];[0:v][fg]overlay=(W-w)/2:(H-h)/2" \
    -frames:v 1 "$BUILD/icon.png"

echo "== compile =="
find "$ROOT/src/main/java" "$ROOT/installer" -name '*.java' > "$BUILD/sources.txt"
javac -encoding UTF-8 -d "$BUILD/classes" @"$BUILD/sources.txt"

echo "== package jar (audio embedded) =="
jar --create --file "$BUILD/app-input/erikraft-desktop.jar" \
    --main-class com.erikraft.desktop.App \
    -C "$BUILD/classes" . \
    -C "$BUILD" audio

echo "== self test on the packaged jar =="
java -cp "$BUILD/app-input/erikraft-desktop.jar" com.erikraft.desktop.App --selftest

echo "== jpackage app-image =="
cat > "$BUILD/setup.properties" <<EOF
main-jar=erikraft-desktop.jar
main-class=com.erikraft.installer.InstallerApp
EOF
jpackage --type app-image \
    --name "$APPDIR" \
    --app-version "$VERSION" \
    --input "$BUILD/app-input" \
    --main-jar erikraft-desktop.jar \
    --main-class com.erikraft.desktop.App \
    --icon "$BUILD/icon.png" \
    --dest "$BUILD/image" \
    --add-launcher "$NAME-setup=$BUILD/setup.properties" \
    --java-options "-Dfile.encoding=UTF-8"

APPIMG="$BUILD/image/$APPDIR"
mkdir -p "$APPIMG/share/audio"
cp "$BUILD/icon.png" "$APPIMG/share/erikraft-multitool.png"
cp "$BUILD/audio/"*.wav "$APPIMG/share/audio/"

echo "== assemble .deb tree =="
DEB="$BUILD/deb"
mkdir -p "$DEB/DEBIAN" "$DEB/opt/$NAME" "$DEB/usr/bin" \
         "$DEB/usr/share/applications" "$DEB/usr/share/icons/hicolor/256x256/apps" \
         "$DEB/usr/share/doc/$NAME"
cp -a "$APPIMG/." "$DEB/opt/$NAME/"
cp "$BUILD/icon.png" "$DEB/usr/share/icons/hicolor/256x256/apps/$NAME.png"

cat > "$DEB/usr/bin/$NAME" <<EOF
#!/bin/sh
export ERIKRAFT_HOME=/opt/$NAME
export ERIKRAFT_AUDIO_DIR=/opt/$NAME/share/audio
exec /opt/$NAME/bin/$APPDIR "\$@"
EOF
chmod 0755 "$DEB/usr/bin/$NAME"

cat > "$DEB/usr/bin/$NAME-setup" <<EOF
#!/bin/sh
export ERIKRAFT_HOME=/opt/$NAME
export ERIKRAFT_AUDIO_DIR=/opt/$NAME/share/audio
exec /opt/$NAME/bin/$NAME-setup "\$@"
EOF
chmod 0755 "$DEB/usr/bin/$NAME-setup"

cat > "$DEB/usr/share/applications/$NAME.desktop" <<EOF
[Desktop Entry]
Type=Application
Name=ErikrafT Multi-tool
Comment=Offline and network security tools
Exec=$NAME %U
Icon=$NAME
Terminal=false
Categories=Utility;
Keywords=security;network;downloads;tools;
EOF

cat > "$DEB/usr/share/applications/$NAME-setup.desktop" <<EOF
[Desktop Entry]
Type=Application
Name=ErikrafT Multi-tool Setup
Comment=Graphical installer with looping theme music
Exec=$NAME-setup
Icon=$NAME
Terminal=false
Categories=Utility;
EOF

cp "$ROOT/README.md" "$DEB/usr/share/doc/$NAME/README.md" 2>/dev/null || true

INSTALLED=$(du -sk "$DEB/opt/$NAME" | cut -f1)
cat > "$DEB/DEBIAN/control" <<EOF
Package: $NAME
Version: $VERSION
Section: utils
Priority: optional
Architecture: $ARCH
Installed-Size: $INSTALLED
Depends: openssl, libc6 (>= 2.31), libx11-6, libxext6, libxrender1, libxtst6, libxi6, libfontconfig1, libfreetype6
Recommends: python3
Maintainer: ErikrafT <erikraft@users.noreply.github.com>
Homepage: https://github.com/erikraft/ErikrafT-Multi-tool-App
Description: ErikrafT Multi-tool (Linux Desktop edition)
 Ports the offline and network tools of the ErikrafT Multi-tool Android app
 to the Linux desktop: chunked downloads, port/DNS/HTTP network tools, hash
 and crypto utilities, ZIP and Zip Bomb tools, a simulated Smart Plug and a
 custom graphical installer with looping theme music.
 .
 The package bundles its own Java runtime; no separate JRE is required.
EOF

cat > "$DEB/DEBIAN/postinst" <<'EOF'
#!/bin/sh
set -e
if [ "$1" = "configure" ]; then
  if command -v update-desktop-database >/dev/null 2>&1; then
    update-desktop-database -q /usr/share/applications || true
  fi
  if command -v gtk-update-icon-cache >/dev/null 2>&1; then
    gtk-update-icon-cache -q -t -f /usr/share/icons/hicolor 2>/dev/null || true
  fi
fi
exit 0
EOF
chmod 0755 "$DEB/DEBIAN/postinst"

cat > "$DEB/DEBIAN/prerm" <<'EOF'
#!/bin/sh
set -e
exit 0
EOF
chmod 0755 "$DEB/DEBIAN/prerm"

cat > "$DEB/DEBIAN/postrm" <<'EOF'
#!/bin/sh
set -e
if command -v update-desktop-database >/dev/null 2>&1; then
  update-desktop-database -q /usr/share/applications || true
fi
# User data under ~/.local and ~/.config is intentionally left untouched.
exit 0
EOF
chmod 0755 "$DEB/DEBIAN/postrm"

echo "== build .deb =="
dpkg-deb --build --root-owner-group "$DEB" "$DIST/${NAME}_${VERSION}_${ARCH}.deb"
echo "== done =="
ls -la "$DIST"
