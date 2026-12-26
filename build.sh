#!/data/user/0/ai.antigem/files/usr/bin/bash
# Build DistroDroid.apk (Java + native term JNI + bundled proot assets)
set -euo pipefail
cd "$(dirname "$0")"

ANDROID_JAR="${ANDROID_JAR:-/data/user/0/ai.antigem/files/usr/tmp/android-33.jar}"
AAPT2="${AAPT2:-aapt2}"
D8="${D8:-d8}"
APKSIGNER="${APKSIGNER:-apksigner}"
JAVAC="${JAVAC:-javac}"
KEYTOOL="${KEYTOOL:-keytool}"
CC="${CC:-aarch64-linux-android-clang}"
OUT="${OUT:-./DistroDroid.apk}"
KEYSTORE="${KEYSTORE:-keystore/debug.keystore}"
BUILD=build

for tool in "$AAPT2" "$D8" "$APKSIGNER" "$JAVAC" "$KEYTOOL" "$CC"; do
  command -v "$tool" >/dev/null 2>&1 || { echo "ERROR: '$tool' not found" >&2; exit 1; }
done
[ -f "$ANDROID_JAR" ] || { echo "ERROR: android.jar not found at $ANDROID_JAR" >&2; exit 1; }

rm -rf "$BUILD"
mkdir -p "$BUILD/gen" "$BUILD/classes" "$BUILD/apk" "$BUILD/obj" "$BUILD/native/lib/arm64-v8a"

echo "==> Build native term library"
$CC -shared -fPIC -O2 -Wall \
  -o "$BUILD/native/lib/arm64-v8a/libdistrodroid.so" \
  app/src/main/jni/term.c \
  -llog

# Bundle proot/tool binaries as native libs so Android extracts them into nativeLibraryDir (executable).
# This avoids "permission denied" when executing from app data dirs on Android 10+.
if [ -d app/src/main/jniLibs/arm64-v8a ]; then
  cp app/src/main/jniLibs/arm64-v8a/libdd*.so "$BUILD/native/lib/arm64-v8a/" 2>/dev/null || true
fi

echo "==> Compile resources"
"$AAPT2" compile --dir app/src/main/res -o "$BUILD/res.zip"

echo "==> Link resources"
"$AAPT2" link -I "$ANDROID_JAR" \
  --manifest app/src/main/AndroidManifest.xml \
  --java "$BUILD/gen" \
  -A app/src/main/assets \
  --min-sdk-version 26 \
  --target-sdk-version 33 \
  -o "$BUILD/apk/base.apk" \
  "$BUILD/res.zip"

echo "==> Compile Java"
find "$BUILD/gen" app/src/main/java -name '*.java' > "$BUILD/sources.txt"
"$JAVAC" -source 1.8 -target 1.8 -nowarn \
  -classpath "$ANDROID_JAR" \
  -d "$BUILD/classes" \
  @"$BUILD/sources.txt"

echo "==> Dex"
find "$BUILD/classes" -name '*.class' > "$BUILD/classes.txt"
"$D8" --lib "$ANDROID_JAR" --min-api 26 --output "$BUILD/apk" @"$BUILD/classes.txt"

echo "==> Package APK"
cp "$BUILD/apk/base.apk" "$BUILD/apk/unsigned.apk"
( cd "$BUILD/apk" && zip -q -u unsigned.apk classes.dex )

# add native libs
( cd "$BUILD/native" && zip -q -r "../apk/unsigned.apk" lib )

# ensure bundled proot binaries are executable in assets? (assets lose exec bit; we chmod at runtime)
# but also add them again to be safe (aapt2 -A already included them)

echo "==> Sign"
mkdir -p "$(dirname "$KEYSTORE")"
if [ ! -f "$KEYSTORE" ]; then
  "$KEYTOOL" -genkeypair \
    -keystore "$KEYSTORE" -storepass android -keypass android \
    -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=DistroDroid, OU=Dev, O=Antigem, L=NA, S=NA, C=US" 2>/dev/null
fi

"$APKSIGNER" sign --ks "$KEYSTORE" --ks-pass pass:android --key-pass pass:android \
  --out "$OUT" "$BUILD/apk/unsigned.apk"
rm -f "$OUT.idsig"

echo "==> Done: $(cd "$(dirname "$OUT")" && pwd)/$(basename "$OUT")"
ls -lh "$OUT"
