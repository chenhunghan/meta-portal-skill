#!/bin/bash
# Makes a small app out of one website, for services whose own app doesn't run on a Portal.
# Usage: ./build.sh id "Name" https://start.page site-it-may-open icon.png [tv]     Result: id.apk
# tv: says it is a smart TV, and closes when another app opens.
# The icon is drawn on black.
# YouTube for phones to play on: ./build.sh youtube "YouTube" https://www.youtube.com/tv youtube.com icons/youtube.png tv
# Any other site:               ./build.sh news "News" https://news.example/live news.example icons/news.png
# Bring your own square PNG icon. Signed with the key of ../home-launcher, so build that first.
set -euo pipefail
cd "$(dirname "$0")"; ID=$1; NAME=$2; URL=$3; SITE=$4; ICON=$5; TV=$([ "${6:-}" = tv ] && echo true || echo false)

# Android SDK with platform 34 and build-tools 34.0.0, and JDK 17. Set ANDROID_HOME and JAVA_HOME if these guesses miss.
for D in "${ANDROID_HOME:-}" /opt/homebrew/share/android-commandlinetools /usr/local/share/android-commandlinetools ~/Library/Android/sdk ~/Android/Sdk; do
  [ -n "$D" ] && [ -d "$D/build-tools/34.0.0" ] && SDK=$D && break
done
[ -n "${SDK:-}" ] || { echo "No Android SDK with build-tools 34.0.0 found. Set ANDROID_HOME."; exit 1; }
if [ -z "${JAVA_HOME:-}" ] && command -v brew >/dev/null; then JAVA_HOME=$(brew --prefix openjdk@17)/libexec/openjdk.jdk/Contents/Home; fi
[ -x "${JAVA_HOME:-}/bin/javac" ] || JAVA_HOME=$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")
export JAVA_HOME
BT=$SDK/build-tools/34.0.0; JAR=$SDK/platforms/android-34/android.jar
OUT=$(mktemp -d); trap 'rm -rf "$OUT"' EXIT; mkdir -p "$OUT/res/drawable-nodpi" "$OUT/res/values" "$OUT/gen" "$OUT/classes"
cp "$ICON" "$OUT/res/drawable-nodpi/picture.png"; mkdir "$OUT/res/drawable"
printf '<layer-list xmlns:android="http://schemas.android.com/apk/res/android"><item><color android:color="#FF000000" /></item><item android:drawable="@drawable/picture" /></layer-list>' > "$OUT/res/drawable/icon.xml"
xml() { printf %s "$1" | sed -e 's/&/\&amp;/g' -e 's/</\&lt;/g' -e "s/'/\\\\'/g"; }
printf '<resources><string name="name">%s</string><string name="url">%s</string><string name="site">%s</string><bool name="tv">%s</bool></resources>' "$(xml "$NAME")" "$(xml "$URL")" "$SITE" "$TV" > "$OUT/res/values/app.xml"
# Meta's system styling makes every pop-up white, so its text has to be dark.
cat > "$OUT/res/values/styles.xml" <<R
<resources>
    <style name="Page" parent="@android:style/Theme.Material.NoActionBar"><item name="android:alertDialogTheme">@style/Dialog</item></style>
    <style name="Dialog" parent="@android:style/Theme.Material.Light.Dialog.Alert"><item name="android:colorAccent">#FF1A73E8</item></style>
</resources>
R
cat > "$OUT/AndroidManifest.xml" <<M
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="local.portal.web.$ID">
    <uses-permission android:name="android.permission.INTERNET" />
    <application android:label="@string/name" android:icon="@drawable/icon" android:allowBackup="false"
        android:usesCleartextTraffic="false" android:theme="@style/Page">
        <activity android:name="local.portal.web.WebApp" android:exported="true" android:launchMode="singleTask"
            android:configChanges="orientation|screenSize|smallestScreenSize|screenLayout|keyboard|keyboardHidden|navigation|fontScale|uiMode">
            <intent-filter><action android:name="android.intent.action.MAIN" /><category android:name="android.intent.category.LAUNCHER" /></intent-filter>
        </activity>
    </application>
</manifest>
M
"$BT/aapt2" compile --dir "$OUT/res" -o "$OUT/res.zip"
"$BT/aapt2" link -I "$JAR" --manifest "$OUT/AndroidManifest.xml" --java "$OUT/gen" --custom-package local.portal.web --min-sdk-version 28 --target-sdk-version 29 \
  --version-code "$(date +%s)" --version-name "$(date +%Y.%m.%d)" -o "$OUT/app.apk" "$OUT/res.zip"
"$JAVA_HOME/bin/javac" --release 11 -encoding UTF-8 -Xlint:all,-options,-deprecation -cp "$JAR" -d "$OUT/classes" $(find src "$OUT/gen" -name '*.java')
"$BT/d8" --release --min-api 28 --lib "$JAR" --output "$OUT" $(find "$OUT/classes" -name '*.class')
(cd "$OUT" && zip -qj app.apk classes.dex); "$BT/zipalign" -f 4 "$OUT/app.apk" "$OUT/aligned.apk"
"$BT/apksigner" sign --ks ../home-launcher/signing.keystore --ks-pass pass:android --v4-signing-enabled false --out "$ID.apk" "$OUT/aligned.apk" 2>/dev/null
ls -l "$ID.apk"
