#!/usr/bin/env bash
# Fetches the offline Android build toolchain into ./.toolchain
# Requires: node/npm, git, a Java runtime (java on PATH or JAVA_HOME)
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
TOOLCHAIN="$ROOT/.toolchain"
mkdir -p "$TOOLCHAIN"

fetch_npm() {
  local pkg="$1" dest="$2"
  if [ -e "$dest/.ok" ]; then echo "[tools] $dest present"; return; fi
  echo "[tools] npm pack $pkg"
  local tgz
  tgz="$(cd "$TOOLCHAIN" && npm pack "$pkg" 2>/dev/null | tail -1)"
  mkdir -p "$dest"
  tar -xzf "$TOOLCHAIN/$tgz" -C "$dest"
  rm -f "$TOOLCHAIN/$tgz"
  touch "$dest/.ok"
}

# aapt2 (linux x64) from aaptjs3
fetch_npm aaptjs3 "$TOOLCHAIN/aaptjs3"
if [ ! -e "$TOOLCHAIN/aapt2" ]; then
  cp "$TOOLCHAIN/aaptjs3/package/bin/x64/linux/aapt2" "$TOOLCHAIN/aapt2"
  chmod +x "$TOOLCHAIN/aapt2"
fi
echo "[tools] aapt2: $($TOOLCHAIN/aapt2 version)"

# OpenJDK 8 javac (tools.jar with com.sun.tools.javac.Main)
fetch_npm dataslope-tools-jar "$TOOLCHAIN/javac8"
echo "[tools] javac8 ready"

# d8 + apksigner from minapk
fetch_npm @drxiaozhi/minapk "$TOOLCHAIN/minapk"
for f in d8.jar apksigner.jar; do
  cp -n "$TOOLCHAIN/minapk/package/tools/$f" "$TOOLCHAIN/$f" 2>/dev/null || true
done
echo "[tools] d8: $($JAVA_HOME/bin/java -cp "$TOOLCHAIN/d8.jar" com.android.tools.r8.D8 --version 2>/dev/null || java -cp "$TOOLCHAIN/d8.jar" com.android.tools.r8.D8 --version)"

# android.jar (API 34) — sparse checkout of Sable/android-platforms
if [ ! -e "$TOOLCHAIN/android.jar" ]; then
  echo "[tools] cloning android.jar (API 34)"
  rm -rf "$TOOLCHAIN/android-platforms"
  git clone --filter=blob:none --sparse --depth 1 https://github.com/Sable/android-platforms.git "$TOOLCHAIN/android-platforms" >/dev/null 2>&1
  git -C "$TOOLCHAIN/android-platforms" sparse-checkout set android-34 >/dev/null 2>&1
  cp "$TOOLCHAIN/android-platforms/android-34/android.jar" "$TOOLCHAIN/android.jar"
  rm -rf "$TOOLCHAIN/android-platforms"
fi
echo "[tools] android.jar ready"

# debug keystore (generated once, kept in repo keys/ so rebuilds are consistent)
KEYSTORE="$ROOT/keys/debug.keystore"
if [ ! -e "$KEYSTORE" ]; then
  mkdir -p "$ROOT/keys"
  KEYTOOL="${JAVA_HOME:+$JAVA_HOME/bin/}keytool"
  "$KEYTOOL" -genkeypair -keystore "$KEYSTORE" -storepass android -keypass android \
    -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10950 \
    -dname "CN=Android Debug,O=Android,C=US" >/dev/null 2>&1
  echo "[tools] generated keys/debug.keystore"
fi

echo "[tools] toolchain OK -> $TOOLCHAIN"
