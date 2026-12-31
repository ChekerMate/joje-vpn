#!/bin/bash
# Manual APK build without Gradle (Gradle daemon cannot run in some sandboxes).
# Requires .toolchain/{jdk,sdk,kotlinc,deps} — see CORES.md / README.
set -euo pipefail
cd "$(dirname "$0")"
export JAVA_HOME="$PWD/.toolchain/jdk"
export PATH="$JAVA_HOME/bin:$PATH"
SDK="$PWD/.toolchain/sdk"
BT="$SDK/build-tools/34.0.0"
ANDROID_JAR="$SDK/platforms/android-34/android.jar"
OUT="$PWD/app/build/manual"
rm -rf "$OUT"; mkdir -p "$OUT"/{res,gen,classes,dex,apk/lib/arm64-v8a,apk/lib/armeabi-v7a}

# WireGuard AAR contents
python3 - <<'PY'
import zipfile
z = zipfile.ZipFile('.toolchain/deps/tunnel.aar')
z.extract('classes.jar', 'app/build/manual/wg')
for abi in ('arm64-v8a', 'armeabi-v7a'):
    for name in z.namelist():
        if name.startswith(f'jni/{abi}/') and name.endswith('.so'):
            data = z.read(name)
            open(f"app/build/manual/apk/lib/{abi}/{name.split('/')[-1]}", 'wb').write(data)
PY

# Optional libbox.aar (Phase 1A, CI-built): classes + arm64 native lib
LIBBOX_JAR=""
if [ -f app/libs/libbox.aar ]; then
  mkdir -p "$OUT/libbox"
  python3 -c "import zipfile; z=zipfile.ZipFile('app/libs/libbox.aar'); z.extract('classes.jar','app/build/manual/libbox'); [open('app/build/manual/apk/lib/arm64-v8a/'+n.split('/')[-1],'wb').write(z.read(n)) for n in z.namelist() if n.startswith('jni/arm64-v8a/') and n.endswith('.so')]"
  LIBBOX_JAR="$OUT/libbox/classes.jar"
  echo "libbox.aar bundled (arm64)"
fi

# Resources + manifest
"$BT/aapt2" compile --dir app/src/main/res -o "$OUT/res.zip"
sed 's|<manifest |<manifest package="ir.joje.vpn" |' app/src/main/AndroidManifest.xml > "$OUT/AndroidManifest.xml"
"$BT/aapt2" link -o "$OUT/base.apk" -I "$ANDROID_JAR" \
  --manifest "$OUT/AndroidManifest.xml" \
  --java "$OUT/gen" --min-sdk-version 26 --target-sdk-version 34 \
  --version-code 3 --version-name 0.3.0 "$OUT/res.zip"

# Kotlin + R.java
CP="$ANDROID_JAR:$OUT/wg/classes.jar:.toolchain/deps/coroutines-android.jar:.toolchain/deps/coroutines-core.jar:.toolchain/deps/annotations.jar"
.toolchain/kotlinc/bin/kotlinc -jvm-target 17 -cp "$CP" -d "$OUT/classes" \
  $(find app/src/main/java -name '*.kt') $(find "$OUT/gen" -name '*.java')

# Dex (app + wireguard + coroutines + kotlin stdlib)
"$BT/d8" --lib "$ANDROID_JAR" --min-api 26 --output "$OUT/dex" \
  $(find "$OUT/classes" -name '*.class') \
  "$OUT/wg/classes.jar" $LIBBOX_JAR \
  .toolchain/deps/coroutines-android.jar \
  .toolchain/deps/coroutines-core.jar \
  .toolchain/kotlinc/lib/kotlin-stdlib.jar

# Assemble APK
cd "$OUT"
python3 - <<'PY'
import zipfile, os
base = zipfile.ZipFile('base.apk')
with zipfile.ZipFile('unsigned.apk', 'w', zipfile.ZIP_DEFLATED) as apk:
    for item in base.namelist():
        apk.writestr(item, base.read(item))
    apk.write('dex/classes.dex', 'classes.dex')
    for root, _, files in os.walk('apk/lib'):
        for f in files:
            p = os.path.join(root, f)
            apk.write(p, os.path.relpath(p, 'apk'))
PY
"$BT/zipalign" -f 4 unsigned.apk aligned.apk
if [ ! -f "$HOME/.android/debug.keystore" ]; then
  mkdir -p "$HOME/.android"
  keytool -genkeypair -keystore "$HOME/.android/debug.keystore" -storepass android \
    -alias androiddebugkey -keypass android -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Android Debug,O=Android,C=US" >/dev/null 2>&1
fi
"$BT/apksigner" sign --ks "$HOME/.android/debug.keystore" --ks-pass pass:android \
  --out joje-vpn-debug.apk aligned.apk
"$BT/apksigner" verify joje-vpn-debug.apk
ls -la joje-vpn-debug.apk
