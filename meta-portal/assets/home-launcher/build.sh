#!/bin/bash
# Build portal-home.apk.
set -euo pipefail
cd "$(dirname "$0")"
# Android SDK with platform 34 and build-tools 34.0.0, and JDK 17. Set ANDROID_HOME and JAVA_HOME if these guesses miss.
for D in "${ANDROID_HOME:-}" /opt/homebrew/share/android-commandlinetools /usr/local/share/android-commandlinetools ~/Library/Android/sdk ~/Android/Sdk; do
  [ -n "$D" ] && [ -d "$D/build-tools/34.0.0" ] && SDK=$D && break
done
[ -n "${SDK:-}" ] || { echo "No Android SDK with build-tools 34.0.0 found. Set ANDROID_HOME."; exit 1; }
if [ -z "${JAVA_HOME:-}" ] && command -v brew >/dev/null; then JAVA_HOME=$(brew --prefix openjdk@17)/libexec/openjdk.jdk/Contents/Home; fi
[ -x "${JAVA_HOME:-}/bin/javac" ] || JAVA_HOME=$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")
export JAVA_HOME
BT=$SDK/build-tools/34.0.0; JAR=$SDK/platforms/android-34/android.jar
OUT=$(mktemp -d); trap 'rm -rf "$OUT"' EXIT
mkdir "$OUT/gen" "$OUT/classes"

"$BT/aapt2" compile --dir res -o "$OUT/res.zip"
# With a file named "with-voice" here, Hey Muse may hear while the home page shows. See references/voice.md: decide
# before the first install, because changing it later means uninstalling, which erases the settings.
cp AndroidManifest.xml "$OUT/AndroidManifest.xml"
if [ -f with-voice ]; then
  perl -pi -e 's/(package="local\.portal\.home")/$1 android:sharedUserId="local.portal.shared"/' "$OUT/AndroidManifest.xml"
fi
"$BT/aapt2" link -I "$JAR" --manifest "$OUT/AndroidManifest.xml" --java "$OUT/gen" \
  --min-sdk-version 28 --target-sdk-version 29 \
  --version-code "$(date +%s)" --version-name "$(date +%Y.%m.%d)" -o "$OUT/app.apk" "$OUT/res.zip"
"$JAVA_HOME/bin/javac" --release 11 -encoding UTF-8 -Xlint:all,-options,-deprecation -cp "$JAR" -d "$OUT/classes" \
  $(find src "$OUT/gen" -name '*.java')
"$BT/d8" --release --min-api 28 --lib "$JAR" --output "$OUT" $(find "$OUT/classes" -name '*.class')
(cd "$OUT" && zip -qj app.apk classes.dex)
"$BT/zipalign" -f 4 "$OUT/app.apk" "$OUT/aligned.apk"

# Signing key, made at the first build. Keep it and never publish it: updates must be signed with the same key.
if [ ! -f signing.keystore ]; then
  "$JAVA_HOME/bin/keytool" -genkeypair -keystore signing.keystore -storepass android -keypass android \
    -alias portal -keyalg RSA -keysize 2048 -validity 10950 -dname "CN=Portal Home" 2>/dev/null
  chmod 600 signing.keystore
fi
"$BT/apksigner" sign --ks signing.keystore --ks-pass pass:android --out portal-home.apk "$OUT/aligned.apk"
rm -f portal-home.apk.idsig
"$BT/apksigner" verify portal-home.apk && ls -l portal-home.apk
