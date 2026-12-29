#!/bin/bash
# Build hey-muse.apk. Run get-libraries.sh once before, and build ../home-launcher first: both must have the same key.
set -euo pipefail
cd "$(dirname "$0")"
. ./env.sh
[ -d muse-gadget-android ] || { echo "Run ./get-libraries.sh first."; exit 1; }
KEY=../home-launcher/signing.keystore
[ -f $KEY ] || { echo "Build ../home-launcher first: Hey Muse is signed with its key."; exit 1; }
[ -f ../home-launcher/with-voice ] || echo "Warning: without ../home-launcher/with-voice, Hey Muse only hears while its own page is open."
muse-gadget-android/gradlew -q -p . :app:assembleRelease
cp app/build/outputs/apk/release/app-release.apk hey-muse.apk && ls -l hey-muse.apk
