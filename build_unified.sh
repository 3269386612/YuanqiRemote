#!/usr/bin/env bash
# 合并版构建：一个 APK 包含遥控端 + 接收端 + 启动选择页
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

OUT="$ROOT/dist/PadRemote-Unified.apk"
B="$ROOT/unified/build"
rm -rf "$B"; mkdir -p "$B/gen" "$B/classes" "$B/dex"

"$BT/aapt2.exe" compile --dir "$ROOT/unified/res" -o "$B/res.zip"
"$BT/aapt2.exe" link -I "$AJ" --manifest "$ROOT/unified/AndroidManifest.xml" -o "$B/base.apk" \
  -R "$B/res.zip" --java "$B/gen" --min-sdk-version 26 --target-sdk-version 34 --auto-add-overlay

mapfile -t SRCS < <(find "$ROOT/agent/src" "$ROOT/remote/src" "$ROOT/unified/src" "$B/gen" -name "*.java")
javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options -bootclasspath "$AJ" \
  -d "$B/classes" "${SRCS[@]}" 2> "$B/javac.log" || { cat "$B/javac.log"; exit 1; }

java -cp "$BT/lib/d8.jar" com.android.tools.r8.D8 --min-api 26 --lib "$AJ" \
  --output "$B/dex" $(find "$B/classes" -name "*.class")

python - "$B/base.apk" "$B/dex/classes.dex" "$B/pack.apk" <<'PY'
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

"$BT/zipalign.exe" -p -f 4 "$B/pack.apk" "$B/aligned.apk"
java -jar "$BT/lib/apksigner.jar" sign --ks "$KS" --ks-key-alias padremote \
  --ks-pass pass:android --key-pass pass:android \
  --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true \
  --out "$OUT" "$B/aligned.apk"
echo "built: $OUT"
ls -l "$OUT"
