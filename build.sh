#!/usr/bin/env bash
# 无 Gradle 构建：aapt2 + javac + d8 + zipalign + apksigner
set -e
SDK="${ANDROID_HOME:-/c/Users/hjz666/AppData/Local/Android/Sdk}"
BT="$SDK/build-tools/34.0.0"
AJ="$SDK/platforms/android-34/android.jar"
ROOT="$(cd "$(dirname "$0")" && pwd)"
KS="$ROOT/debug.keystore"

if [ ! -f "$KS" ]; then
  keytool -genkeypair -keystore "$KS" -alias padremote -keyalg RSA -keysize 2048 \
    -validity 10000 -storepass android -keypass android -dname "CN=PadRemote, O=Local, C=CN" >/dev/null 2>&1
fi

build_app() {
  local name="$1" dir="$2"
  local out="$ROOT/dist/$name.apk"
  local b="$dir/build"
  rm -rf "$b"; mkdir -p "$b/gen" "$b/classes" "$b/dex"

  "$BT/aapt2.exe" compile --dir "$dir/res" -o "$b/res.zip"
  "$BT/aapt2.exe" link -I "$AJ" --manifest "$dir/AndroidManifest.xml" -o "$b/base.apk" \
    -R "$b/res.zip" --java "$b/gen" --min-sdk-version 26 --target-sdk-version 34 --auto-add-overlay

  local srcs
  srcs=$(find "$dir/src" "$b/gen" -name "*.java")
  javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options -bootclasspath "$AJ" \
    -d "$b/classes" $srcs 2> "$b/javac.log" || { cat "$b/javac.log"; exit 1; }

  java -cp "$BT/lib/d8.jar" com.android.tools.r8.D8 --min-api 26 --lib "$AJ" \
    --output "$b/dex" $(find "$b/classes" -name "*.class")

  python - "$b/base.apk" "$b/dex/classes.dex" "$b/pack.apk" <<'PY'
import sys, zipfile
base, dex, out = sys.argv[1], sys.argv[2], sys.argv[3]
with zipfile.ZipFile(base) as zin, zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as zout:
    for item in zin.infolist():
        data = zin.read(item.filename)
        if item.filename == "classes.dex":
            continue
        zout.writestr(item, data)
    zout.write(dex, "classes.dex")
PY

  "$BT/zipalign.exe" -p -f 4 "$b/pack.apk" "$b/aligned.apk"
  java -jar "$BT/lib/apksigner.jar" sign --ks "$KS" --ks-key-alias padremote \
    --ks-pass pass:android --key-pass pass:android \
    --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true \
    --out "$out" "$b/aligned.apk"
  echo "built: $out"
}

build_app "PadRemote-Agent" "$ROOT/agent"
build_app "PadRemote-Remote" "$ROOT/remote"
ls -l "$ROOT/dist"
