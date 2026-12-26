#!/bin/bash
# Put Portal Home on the connected Portal and make it the home screen.
# Several Portals connected? Pick one: ANDROID_SERIAL=<serial from "adb devices"> ./setup.sh
# To go back to another home screen: adb shell cmd package set-home-activity <package>/<activity>
# Forgot the parents' PIN: adb shell am broadcast -n local.portal.home/.Setup --ez forgetPin true
set -euo pipefail
cd "$(dirname "$0")"
[ -f portal-home.apk ] || ./build.sh
adb install -r portal-home.apk
adb shell cmd package compile -m speed -f local.portal.home # opens faster
adb shell appops set local.portal.home SYSTEM_ALERT_WINDOW allow # coloured Back and Home buttons
adb shell pm grant local.portal.home android.permission.WRITE_SECURE_SETTINGS # pause the screensaver for calls
adb shell appops set local.portal.home GET_USAGE_STATS allow # parent lock, AirPlay: see which app is in front
adb shell pm grant local.portal.home com.wireguard.android.permission.CONTROL_TUNNELS 2>/dev/null || true # VPN for the apps that need it
adb shell cmd deviceidle whitelist +com.wireguard.android >/dev/null # lets it start the VPN from the background

# Meta's Control Center crashes over and over while Apple Music plays, until Android offers a
# factory reset. Without its pop-up panel it doesn't. It reads this setting only when it starts,
# so restart the Portal afterwards. Undo: the same command with "default" instead of "deny".
CC=com.facebook.alohaapps.controlcenter
if adb shell pm path $CC | grep -q package:; then
  adb shell appops get $CC SYSTEM_ALERT_WINDOW | grep -q deny || RESTART=yes
  adb shell appops set $CC SYSTEM_ALERT_WINDOW deny
  adb shell appops write-settings
fi

adb shell cmd package set-home-activity local.portal.home/.HomeActivity
adb shell input keyevent KEYCODE_HOME
if [ "${RESTART:-}" = yes ]; then
  echo "Restart the Portal before playing Apple Music: adb reboot"
fi
