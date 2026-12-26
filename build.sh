#!/usr/bin/env bash
# Builds tiny-tv-launcher.apk without Gradle.
# Needs: JAVA_HOME (JDK 11+), BUILD_TOOLS (Android build-tools dir), PLATFORM (dir containing android.jar). Optional: KEYSTORE, OUT.
set -euo pipefail
cd "$(dirname "$0")"
: "${JAVA_HOME:?}" "${BUILD_TOOLS:?}" "${PLATFORM:?}"
KEYSTORE=${KEYSTORE:-$PWD/debug.jks} OUT=${OUT:-$PWD/tiny-tv-launcher.apk}
export PATH="$JAVA_HOME/bin:$BUILD_TOOLS:$PATH"
w=$(mktemp -d); trap 'rm -rf "${w:?}"' EXIT
[ -f "$KEYSTORE" ] || keytool -genkeypair -keystore "$KEYSTORE" -storepass android -keypass android -alias k -keyalg RSA -keysize 2048 -validity 10000 -dname CN=local 2>/dev/null
aapt2 compile --dir res -o "$w/res.zip"
aapt2 link -o "$w/a.apk" -I "$PLATFORM/android.jar" --manifest AndroidManifest.xml --java "$w/gen" "$w/res.zip"
mkdir "$w/classes"
javac -nowarn -Xlint:-options -source 8 -target 8 -bootclasspath "$PLATFORM/android.jar" -d "$w/classes" $(find src "$w/gen" -name '*.java')
d8 --release --min-api 21 --lib "$PLATFORM/android.jar" --output "$w" $(find "$w/classes" -name '*.class')
(cd "$w" && zip -qj a.apk classes.dex)
zipalign -f 4 "$w/a.apk" "$w/b.apk"
apksigner sign --ks "$KEYSTORE" --ks-pass pass:android --out "$OUT" "$w/b.apk"
rm -f "$OUT.idsig"; ls -l "$OUT"
