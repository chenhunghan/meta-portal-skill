#!/bin/bash
# Install Hey Muse on the Portal and give it what it needs. ANDROID_SERIAL picks the Portal.
set -euo pipefail
cd "$(dirname "$0")"
A=local.portal.muse
adb install -r hey-muse.apk
adb shell pm grant $A android.permission.RECORD_AUDIO
adb shell appops set $A SYSTEM_ALERT_WINDOW allow   # the conversation card
adb shell appops set $A GET_USAGE_STATS allow       # lets go of the microphone when a calling app is in front
adb shell dumpsys deviceidle whitelist +$A > /dev/null
adb shell cmd package compile -m speed -f $A
