#!/usr/bin/env bash
# Build APK Music Player Frizz secara manual (tanpa Gradle):
# aapt2 compile/link -> javac -> d8 -> zipalign -> apksigner (debug key)
#
# Jalan di lokal maupun GitHub Actions:
# - JAVA_HOME: dipakai bila sudah ter-set; lokal fallback ke tools godhand-prototype.
# - ANDROID_HOME / ANDROID_SDK_ROOT: dipakai bila ter-set (runner GitHub);
#   lokal fallback ke tools godhand-prototype.
# - KEYSTORE_PATH: lokasi debug keystore (default build/debug.keystore,
#   digenerate otomatis bila belum ada — di CI keystore dibuat runner).
# - APK_OUT: path APK hasil (default build/MusicPlayer-Frizz.apk).
set -euo pipefail
cd "$(dirname "$0")"

LOCAL_TOOLS="$HOME/workspace/godhand-prototype/tools"

if [ -z "${JAVA_HOME:-}" ] && [ -d "$LOCAL_TOOLS/jdk17" ]; then
  export JAVA_HOME="$LOCAL_TOOLS/jdk17"
fi
if [ -n "${JAVA_HOME:-}" ]; then
  export PATH="$JAVA_HOME/bin:$PATH"
fi

SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [ -z "$SDK" ] && [ -d "$LOCAL_TOOLS/android-sdk" ]; then
  SDK="$LOCAL_TOOLS/android-sdk"
fi
if [ -z "$SDK" ] || [ ! -d "$SDK" ]; then
  echo "ERROR: Android SDK tidak ditemukan. Set ANDROID_HOME atau ANDROID_SDK_ROOT." >&2
  exit 1
fi

# Pilih build-tools dan platform tertinggi yang terinstall.
BT="$(ls -d "$SDK"/build-tools/* 2>/dev/null | sort -V | tail -n 1 || true)"
PLATFORM="$(ls -d "$SDK"/platforms/android-* 2>/dev/null | sort -V | tail -n 1 || true)"
if [ -z "$BT" ] || [ -z "$PLATFORM" ]; then
  echo "ERROR: build-tools/platform Android tidak ditemukan di $SDK" >&2
  exit 1
fi
ANDROID_JAR="$PLATFORM/android.jar"
echo "SDK: $SDK"
echo "Build-tools: $BT"
echo "Platform: $PLATFORM"

OUT="$PWD/build"
APK_OUT="${APK_OUT:-$OUT/MusicPlayer-Frizz.apk}"
KEYSTORE_PATH="${KEYSTORE_PATH:-$OUT/debug.keystore}"
mkdir -p "$OUT/classes" "$OUT/compiled-res" "$(dirname "$APK_OUT")" "$(dirname "$KEYSTORE_PATH")"
rm -f "$OUT"/compiled-res/*.flat "$OUT/classes.dex"

echo "== siapkan struktur dari file flat (upload dari HP) =="
mkdir -p "$OUT/stage/res/values" "$OUT/stage/src"
cp strings.xml "$OUT/stage/res/values/strings.xml"
cp MainActivity.java PlayerService.java "$OUT/stage/src/"

echo "== aapt2 compile resources =="
"$BT/aapt2" compile --dir "$OUT/stage/res" -o "$OUT/compiled-res"

echo "== aapt2 link =="
"$BT/aapt2" link -o "$OUT/unsigned.apk" \
  -I "$ANDROID_JAR" \
  --manifest AndroidManifest.xml \
  "$OUT"/compiled-res/*.flat

echo "== javac =="
find "$OUT/stage/src" -name '*.java' > "$OUT/sources.txt"
# -cp (bukan -bootclasspath) supaya lambda Java 8 ter-compile; d8 yang men-desugar.
javac -encoding UTF-8 -source 8 -target 8 -cp "$ANDROID_JAR" \
  -d "$OUT/classes" @"$OUT/sources.txt"

echo "== d8 =="
"$BT/d8" --lib "$ANDROID_JAR" --min-api 26 \
  --output "$OUT" $(find "$OUT/classes" -name '*.class')

echo "== masukkan classes.dex =="
cp "$OUT/unsigned.apk" "$OUT/with-dex.apk"
(cd "$OUT" && zip -q with-dex.apk classes.dex)

echo "== zipalign =="
"$BT/zipalign" -f 4 "$OUT/with-dex.apk" "$OUT/aligned.apk"

if [ ! -f "$KEYSTORE_PATH" ]; then
  echo "== buat debug keystore =="
  keytool -genkeypair -keystore "$KEYSTORE_PATH" \
    -storepass android -keypass android \
    -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Android Debug,O=Music Player Frizz,C=ID"
fi

echo "== apksigner sign =="
"$BT/apksigner" sign --ks "$KEYSTORE_PATH" \
  --ks-pass pass:android --key-pass pass:android \
  --out "$APK_OUT" "$OUT/aligned.apk"

echo "== apksigner verify =="
"$BT/apksigner" verify --verbose "$APK_OUT"
echo "== aapt2 dump badging =="
"$BT/aapt2" dump badging "$APK_OUT"

echo "APK final: $APK_OUT"
ls -lh "$APK_OUT"
sha256sum "$APK_OUT" || shasum -a 256 "$APK_OUT"
