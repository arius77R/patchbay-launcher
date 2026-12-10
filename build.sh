#!/bin/bash
# Builds Patchbay Launcher into build/:
#   build/launcher.jar                              the app itself (Java 21, Swing)
#   build/Patchbay-Launcher-<version>-macos.zip     Patchbay Launcher.app
#   build/Patchbay-Launcher-<version>-linux.tar.gz  patchbay-launcher script + app/launcher.jar
#   build/Patchbay-Launcher-<version>-windows.zip   Patchbay Launcher.exe + app/launcher.jar
#                                                   (only when MinGW-w64 is installed)
# The nicer macOS disk image is made on a Mac with macos/build-dmg.command, after this script.
set -euo pipefail
cd "$(dirname "$0")"

VERSION=$(sed -n 's/.*VERSION = "\(.*\)";.*/\1/p' src/PatchbayLauncher.java)
OUT=build
rm -rf "$OUT"
mkdir -p "$OUT/classes"

echo "Patchbay Launcher $VERSION"

# 1. launcher.jar
javac --release 21 -d "$OUT/classes" src/*.java
cp res/icon-128.png res/icon-256.png res/themes.json "$OUT/classes/"
for f in discord.png github.png; do [ -f "res/$f" ] && cp "res/$f" "$OUT/classes/"; done
mkdir -p "$OUT/classes/fonts" && cp res/fonts/* "$OUT/classes/fonts/"
mkdir -p "$OUT/classes/icons" && cp res/icons/*.png "$OUT/classes/icons/"
mkdir -p "$OUT/classes/guide" && cp res/guide/*.md "$OUT/classes/guide/"
cp CHANGELOG.md "$OUT/classes/"
jar cfm "$OUT/launcher.jar" manifest.txt -C "$OUT/classes" .
echo "  launcher.jar"

# 2. macOS app (native stub receives patchbay://; start-jar finds Bitwig's Java)
APP="$OUT/mac/Patchbay Launcher.app"
mkdir -p "$OUT/mac"
cp -R "macos/app/Patchbay Launcher.app" "$OUT/mac/"
cp "$OUT/launcher.jar" "$APP/Contents/Resources/launcher.jar"
cp macos/start-jar "$APP/Contents/MacOS/start-jar"
chmod +x "$APP/Contents/MacOS/start-jar"
# Intel slice: Command Line Tools ship libswiftCompatibility56.a as arm64/arm64e only.
# -target x86_64-apple-macos12 then fails the link with
#   Undefined symbols for architecture x86_64: __swift_FORCE_LOAD_$_swiftCompatibility56
# and, while that error was sent to /dev/null, the arm64 slice was used alone.
# -sdk alone does not add the missing slice. This stub does not use Swift concurrency,
# so -runtime-compatibility-version none keeps the macOS 12 deployment target without
# that static library. A stub that is not exactly "x86_64 arm64" aborts the build.
if ! command -v swiftc >/dev/null 2>&1; then
  echo "macOS build aborted: swiftc is missing, so the stub cannot include x86_64 and arm64" >&2
  exit 1
fi
STUB_OUT="$APP/Contents/MacOS/patchbay-launcher"
SDK=$(xcrun --show-sdk-path)
echo "  swiftc sdk: $SDK"
SWIFT_FLAGS=(-O -whole-module-optimization -parse-as-library -framework AppKit \
  -sdk "$SDK" -runtime-compatibility-version none)
if ! swiftc "${SWIFT_FLAGS[@]}" -target arm64-apple-macos12 \
    macos/patchbay-launcher.swift -o "$OUT/patchbay-launcher-arm64" \
    >"$OUT/swiftc-arm64.log" 2>&1; then
  echo "swiftc arm64 failed; log $OUT/swiftc-arm64.log:" >&2
  cat "$OUT/swiftc-arm64.log" >&2
  exit 1
fi
if ! swiftc "${SWIFT_FLAGS[@]}" -target x86_64-apple-macos12 \
    macos/patchbay-launcher.swift -o "$OUT/patchbay-launcher-x86_64" \
    >"$OUT/swiftc-x86_64.log" 2>&1; then
  echo "swiftc x86_64 failed; log $OUT/swiftc-x86_64.log:" >&2
  cat "$OUT/swiftc-x86_64.log" >&2
  exit 1
fi
lipo -create -output "$STUB_OUT" \
  "$OUT/patchbay-launcher-x86_64" "$OUT/patchbay-launcher-arm64"
rm -f "$OUT/patchbay-launcher-arm64" "$OUT/patchbay-launcher-x86_64"
chmod +x "$STUB_OUT"
ARCHS=$(lipo -archs "$STUB_OUT")
echo "  lipo -archs: $ARCHS"
printf '%s\n' "$ARCHS" > "$OUT/lipo-archs.txt"
if [ "$ARCHS" != "x86_64 arm64" ]; then
  echo "macOS build aborted: stub must contain both architectures (lipo -archs: '$ARCHS', need 'x86_64 arm64')" >&2
  exit 1
fi
# Helpers/nohup: Bitwig started from the launcher uses its own microphone permission (macos/helpers/nohup.c)
mkdir -p "$APP/Contents/Helpers"
HELPER="$APP/Contents/Helpers/nohup"
if ! xcrun clang -O2 -Wall -arch x86_64 -arch arm64 -mmacosx-version-min=12.0 \
    macos/helpers/nohup.c -o "$HELPER" >"$OUT/clang-nohup.log" 2>&1; then
  echo "clang nohup failed; log $OUT/clang-nohup.log:" >&2
  cat "$OUT/clang-nohup.log" >&2
  exit 1
fi
if [ "$(lipo -archs "$HELPER")" != "x86_64 arm64" ]; then
  echo "macOS build aborted: Helpers/nohup must contain x86_64 and arm64 (lipo -archs: '$(lipo -archs "$HELPER")')" >&2
  exit 1
fi
codesign --force -s - --identifier io.github.patchbay-launcher.nohup "$HELPER"
codesign --force --deep -s - "$APP"
codesign --verify --deep --strict "$APP"
echo "  codesign ad-hoc ok"
ditto -c -k --keepParent "$APP" "$OUT/Patchbay-Launcher-$VERSION-macos.zip"
echo "  Patchbay-Launcher-$VERSION-macos.zip"

# 3. Linux: a folder with the start script, packed as .tar.gz (keeps the script runnable)
LIN="$OUT/linux/Patchbay-Launcher"
mkdir -p "$LIN/app"
cp linux/patchbay-launcher linux/README.txt "$LIN/"
cp res/icon-256.png "$LIN/patchbay-launcher.png"
cp "$OUT/launcher.jar" "$LIN/app/launcher.jar"
chmod 755 "$LIN/patchbay-launcher"
tar -C "$OUT/linux" --owner=0 --group=0 -czf "$OUT/Patchbay-Launcher-$VERSION-linux.tar.gz" Patchbay-Launcher 2>/dev/null \
  || tar -C "$OUT/linux" -czf "$OUT/Patchbay-Launcher-$VERSION-linux.tar.gz" Patchbay-Launcher
echo "  Patchbay-Launcher-$VERSION-linux.tar.gz"

# 4. Windows .exe (cross-compiled with MinGW-w64)
if command -v x86_64-w64-mingw32-gcc >/dev/null 2>&1; then
  WIN="$OUT/win/Patchbay Launcher"
  mkdir -p "$WIN/app"
  (cd windows && x86_64-w64-mingw32-windres resources.rc -O coff -o "../$OUT/win/resources.o")
  x86_64-w64-mingw32-gcc -municode -mwindows -O2 -s windows/launcher.c windows/patchbay_arg.c "$OUT/win/resources.o" -lole32 -luuid -o "$WIN/Patchbay Launcher.exe"
  cp "$OUT/launcher.jar" "$WIN/app/launcher.jar"
  cp windows/README.txt "$WIN/"
  (cd "$OUT/win" && zip -qr -X "../Patchbay-Launcher-$VERSION-windows.zip" "Patchbay Launcher")
  echo "  Patchbay-Launcher-$VERSION-windows.zip"
else
  echo "  (Windows skipped: x86_64-w64-mingw32-gcc not found)"
fi
