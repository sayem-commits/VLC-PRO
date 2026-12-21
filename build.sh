#!/usr/bin/env bash
# Offline Android build pipeline: aapt2 -> javac -> d8 -> merge -> apksigner
# Usage: ./build.sh            (uses ./.toolchain, create it with scripts/fetch-tools.sh)
#        TOOLCHAIN_DIR=... ./build.sh
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
TOOLCHAIN="${TOOLCHAIN_DIR:-$ROOT/.toolchain}"
[ -d "$TOOLCHAIN" ] || { echo "toolchain missing: run scripts/fetch-tools.sh first" >&2; exit 1; }

JAVA_BIN="${JAVA_HOME:+$JAVA_HOME/bin/}java"
JAVAC_BIN="$JAVA_BIN" # javac via tools.jar (com.sun.tools.javac.Main)
AAPT2="$TOOLCHAIN/aapt2"
ANDROID_JAR="$TOOLCHAIN/android.jar"
D8_JAR="$TOOLCHAIN/d8.jar"
APKSIGNER_JAR="$TOOLCHAIN/apksigner.jar"
JAVAC8_JAR="$TOOLCHAIN/javac8/package/tools.jar"
KEYSTORE="$ROOT/keys/debug.keystore"

[ -f "$KEYSTORE" ] || { echo "missing keys/debug.keystore (scripts/fetch-tools.sh generates it)" >&2; exit 1; }

BUILD="$ROOT/build"
GEN="$BUILD/gen"
CLASSES="$BUILD/classes"
DEX="$BUILD/dex"
DIST="$ROOT/dist"
mkdir -p "$BUILD" "$GEN" "$CLASSES" "$DEX" "$DIST"

APP_VERSION="1.0.0"
VERSION_CODE=1
PKG_PATH="com/vlcpro/player"
APK_NAME="VLC-Pro-v${APP_VERSION}.apk"

echo "== [1/6] aapt2 compile resources"
rm -rf "$BUILD/res.zip" "$BUILD/base.apk" "$BUILD/merged.apk"
"$AAPT2" compile --dir "$ROOT/app/res" -o "$BUILD/res.zip"

echo "== [2/6] aapt2 link (manifest + resources + R.java)"
"$AAPT2" link -o "$BUILD/base.apk" -I "$ANDROID_JAR" \
  --manifest "$ROOT/app/AndroidManifest.xml" \
  --min-sdk-version 21 --target-sdk-version 34 \
  --version-code "$VERSION_CODE" --version-name "$APP_VERSION" \
  --auto-add-overlay --java "$GEN" \
  "$BUILD/res.zip"

echo "== [3/6] javac (against android.jar)"
find "$ROOT/app/src" "$GEN" -name '*.java' > "$BUILD/sources.list"
rm -rf "$CLASSES" && mkdir -p "$CLASSES"
"$JAVA_BIN" -Xshare:off -cp "$JAVAC8_JAR" com.sun.tools.javac.Main \
  -source 1.8 -target 1.8 -encoding UTF-8 \
  -bootclasspath "$ANDROID_JAR" \
  -classpath "$ANDROID_JAR:$GEN" \
  -d "$CLASSES" @"$BUILD/sources.list"

echo "== [4/6] package classes -> jar -> d8 dex"
python3 - "$CLASSES" "$BUILD/classes.jar" <<'PYEOF'
import os, sys, zipfile
src, out = sys.argv[1], sys.argv[2]
with zipfile.ZipFile(out, 'w', zipfile.ZIP_DEFLATED) as z:
    for root, _, files in os.walk(src):
        for f in files:
            if f.endswith('.class'):
                p = os.path.join(root, f)
                z.write(p, os.path.relpath(p, src))
PYEOF
rm -rf "$DEX"/* 2>/dev/null || true
"$JAVA_BIN" -cp "$D8_JAR" com.android.tools.r8.D8 \
  --lib "$ANDROID_JAR" --min-api 21 --output "$DEX" "$BUILD/classes.jar"

echo "== [5/6] merge classes.dex into APK"
python3 - "$BUILD/base.apk" "$DEX/classes.dex" "$BUILD/merged.apk" <<'PYEOF'
import sys, zipfile
base, dex, out = sys.argv[1:4]
with zipfile.ZipFile(base) as zin, zipfile.ZipFile(out, 'w') as zout:
    for item in zin.infolist():
        zout.writestr(item, zin.read(item.filename))
    zout.write(dex, 'classes.dex')
PYEOF

echo "== [6/6] sign APK (v1+v2+v3)"
"$JAVA_BIN" -jar "$APKSIGNER_JAR" sign \
  --ks "$KEYSTORE" --ks-pass pass:android --key-pass pass:android \
  --out "$DIST/$APK_NAME" "$BUILD/merged.apk"

"$JAVA_BIN" -jar "$APKSIGNER_JAR" verify --verbose "$DIST/$APK_NAME" | head -8 || true
echo "OK -> $DIST/$APK_NAME ($(du -h "$DIST/$APK_NAME" | cut -f1))"
