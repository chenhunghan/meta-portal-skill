#!/bin/bash
# Meta's people sensing keeps the camera on day and night, and lights up the screen when someone is near.
#   ./people-sensing.sh off   camera on only during calls (needs the home app from setup.sh)
#   ./people-sensing.sh on    back to how Meta made it
# Several Portals connected? Pick one: ANDROID_SERIAL=<serial from "adb devices"> ./people-sensing.sh off
set -euo pipefail
SENSING=com.facebook.alohaservices.presence
case "${1:-}" in
  off)
    HOME_APP=$(adb shell dumpsys package local.portal.home)
    [[ $HOME_APP == *"START_CAMERA_SERVICE: granted=true"* ]] ||
      { echo "Run setup.sh first: without the new home app, calls have no picture."; exit 1; }
    adb shell pm uninstall -k --user 0 $SENSING ;;
  on)
    adb shell cmd package install-existing $SENSING
    adb shell pm enable $SENSING ;;
  *) echo "Usage: $0 off|on"; exit 1 ;;
esac
echo "Now restart the Portal: adb reboot"
