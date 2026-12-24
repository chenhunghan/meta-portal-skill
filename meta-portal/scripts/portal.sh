#!/bin/bash
# Everyday commands for a Meta Portal over ADB. Works with macOS's old bash too.
#   portal.sh info                     what this Portal is and how it is set up (changes nothing)
#   portal.sh busy                     is someone using it right now? (changes nothing)
#   portal.sh save DIR                 write down the settings and apps, before the first change
#   portal.sh crashes [SECONDS]        watch for crashing apps (default 20), exit 1 if there are any
#   portal.sh crashes history          what crashed in the last days, also before a restart
#   portal.sh ui list                  every label on the screen with its position: label|x|y
#   portal.sh ui tap "LABEL"           press the first label that matches exactly
#   portal.sh shot FILE.png            screenshot
#   portal.sh faster PACKAGE...        compile apps fully, so they open faster
#   portal.sh control-center off|on    Meta's pop-up panel, see references/recovery.md
# Several devices connected? ANDROID_SERIAL=<serial from "adb devices"> portal.sh ...
set -uo pipefail
CC=com.facebook.alohaapps.controlcenter

die() { echo "$*" >&2; exit 2; }
usage() { sed -n '2,13s/^# \{0,1\}//p' "$0"; exit 2; }
# Without </dev/null, adb eats the input of the script or loop that calls it.
sh_() { adb shell "$@" </dev/null 2>/dev/null | tr -d '\r'; }

connected() {
  command -v adb >/dev/null || die "adb is missing. macOS: brew install android-platform-tools. Linux: the adb package."
  local list; list=$(adb devices | tr -d '\r' | awk 'NR>1 && NF>1')
  if [ -n "${ANDROID_SERIAL:-}" ]; then list=$(echo "$list" | awk -v s="$ANDROID_SERIAL" '$1==s'); fi
  case "$(echo "$list" | grep -c .)" in
    0) die "No Portal found. Use a data cable, and turn on Settings > Debug > ADB Enabled on the Portal." ;;
    1) ;;
    *) echo "$list" >&2; die "Several devices. Choose one: export ANDROID_SERIAL=<serial>" ;;
  esac
  case "$list" in *unauthorized*) die "Tap Allow on the Portal's screen, then try again." ;; *offline*) die "The device is offline. Reconnect the cable." ;; esac
}

front() { sh_ dumpsys activity activities | grep -m1 mResumedActivity | grep -oE '[A-Za-z][A-Za-z0-9_.]+/[A-Za-z0-9_.$]+'; }
setting() { echo "$2: $(sh_ settings get "$1" "$2")"; }

info() {
  local p
  for p in ro.product.model ro.product.device ro.build.version.release ro.build.version.sdk ro.product.cpu.abi ro.build.version.security_patch; do
    echo "$p: $(sh_ getprop $p)"
  done
  sh_ wm size; sh_ wm density
  setting system font_scale
  echo "home screen: $(sh_ cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME | tail -1)"
  setting secure screensaver_components; setting secure screensaver_enabled
  setting global policy_control
  setting secure enabled_accessibility_services
  echo "Google Play services: $(sh_ pm list packages com.google.android.gms | grep -c . | sed 's/^0$/no/;s/^[1-9].*/yes/')"
  echo "Wi-Fi: $(sh_ dumpsys wifi | grep -m1 mWifiInfo | grep -oE 'RSSI: -?[0-9]+|Link speed: [0-9]+ ?Mbps|Frequency: [0-9]+ ?MHz' | tr '\n' ' ')"
  sh_ df -h /data | tail -1 | awk '{print "storage: " $4 " free of " $2}'
  echo "Control Center may draw over apps: $(sh_ appops get $CC SYSTEM_ALERT_WINDOW | head -1)"
  echo "apps installed by the owner:"; sh_ pm list packages -3 | sed 's/package:/  /' | sort
  echo "switched-off packages:"; sh_ pm list packages -d | sed 's/package:/  /' | sort
  echo "crashes in the log: $(adb logcat -b crash -d </dev/null 2>/dev/null | grep -c 'FATAL EXCEPTION')"
}

busy() {
  local why="" sound call idle wake air f
  f=$(front); wake=$(sh_ dumpsys power | grep -m1 -oE 'mWakefulness=[A-Za-z]+' | cut -d= -f2)
  idle=$(sh_ dumpsys power | grep -m1 'mLastUserActivityTime=' | grep -oE '[0-9]+ ms ago' | cut -d' ' -f1)
  sound=$(sh_ dumpsys audio | grep -c 'ID:.*state:started')
  call=$(sh_ dumpsys audio | grep 'setMode(' | tail -1 | grep -cE 'IN_CALL|IN_COMMUNICATION|RINGTONE')
  # AirPlay receivers listen on port 7000 (1B58 in hex); 01 is an open connection.
  air=$(sh_ cat /proc/net/tcp6 /proc/net/tcp | grep -cE ':1B58 [0-9A-F]+:[0-9A-F]+ 01')
  echo "in front: ${f:-unknown}"; echo "screen: ${wake:-unknown}"; echo "last touch or wake-up: $(( ${idle:-0} / 1000 )) s ago"
  [ "${call:-0}" -gt 0 ] && why="$why a call;"
  [ "${sound:-0}" -gt 0 ] && why="$why sound is playing;"
  [ "${air:-0}" -gt 0 ] && why="$why a phone is connected to AirPlay;"
  [ "$wake" = Awake ] && [ "${idle:-0}" -lt 120000 ] && why="$why touched or woken in the last 2 minutes;"
  if [ -n "$why" ]; then echo "IN USE:$why"; return 1; fi
  echo "not in use, as far as the Portal can tell"
}

save() {
  [ -n "${1:-}" ] || usage
  [ -e "$1/packages.txt" ] && die "$1 already holds a saved state. Keep that one: it is the original."
  mkdir -p "$1" || exit 2
  local t
  for t in system secure global; do sh_ settings list $t | sort > "$1/settings-$t.txt"; done
  sh_ pm list packages -f | sort > "$1/packages.txt"
  sh_ pm list packages -d | sort > "$1/disabled.txt"
  sh_ cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME | tail -1 > "$1/home.txt"
  sh_ cmd overlay list > "$1/overlays.txt"
  sh_ ime list -s > "$1/keyboards.txt"
  sh_ appops get $CC > "$1/controlcenter-appops.txt"
  { sh_ wm size; sh_ wm density; } > "$1/display.txt"
  printf 'Every change that the other files do not show, with the command that undoes it.\n\n' > "$1/UNDO.txt"
  [ -s "$1/packages.txt" ] || die "The app list is empty. Something went wrong, don't rely on this copy."
  echo "Saved in $1. The settings files can hold personal details: don't publish them."
}

crashes() {
  local s=${1:-20} from new t
  if [ "$s" = history ]; then
    for t in system_app_crash data_app_crash system_server_crash; do
      echo "$t:"; sh_ dumpsys dropbox --print $t | grep '^Process:' | sort | uniq -c | sort -rn
    done
    return 0
  fi
  from=$(sh_ date '+%m-%d %H:%M:%S.000'); sleep "$s"
  new=$(adb logcat -b crash -d -v time -T "$from" </dev/null 2>/dev/null | grep -A1 'FATAL EXCEPTION' | grep -oE 'Process: [^,]+' | sort | uniq -c)
  [ -z "$new" ] && { echo "no crashes in $s s"; return 0; }
  echo "crashed in the last $s s:"; echo "$new"
  echo "$new" | awk '$1>=3 && /com\.(facebook|android)/{x=1} END{exit !x}' &&
    echo "A system app keeps crashing: close what you just started now. Android can answer this with a factory reset."
  return 1
}

ui() {
  local all
  all=$(sh_ 'uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; cat /sdcard/ui.xml; rm -f /sdcard/ui.xml' | tr '>' '\n' |
    sed -nE 's/.*[ ]text="([^"]*)".*content-desc="([^"]*)".*bounds="\[(-?[0-9]+),(-?[0-9]+)\]\[(-?[0-9]+),(-?[0-9]+)\]".*/\1|\2|\3|\4|\5|\6/p' |
    awk -F'|' '($1!=""||$2!=""){print ($1!=""?$1:$2)"|"int(($3+$5)/2)"|"int(($4+$6)/2)}')
  case "${1:-}" in
    list) [ -n "$all" ] && echo "$all" || die "Nothing readable. Moving pages and videos can't be read: use a screenshot." ;;
    tap) local at; at=$(echo "$all" | awk -F'|' -v t="${2:-}" '$1==t{print $2,$3; exit}')
      [ -n "$at" ] || die "Not on the screen: ${2:-}"
      sh_ input tap $at; echo "tapped ${2:-} at $at" ;;
    *) usage ;;
  esac
}

control_center() {
  case "${1:-}" in off) sh_ appops set $CC SYSTEM_ALERT_WINDOW deny ;; on) sh_ appops set $CC SYSTEM_ALERT_WINDOW default ;; *) usage ;; esac
  sh_ appops write-settings # Otherwise a quick restart can lose it.
  sh_ appops get $CC SYSTEM_ALERT_WINDOW; echo "It reads this only when it starts. Restart when nobody uses the Portal: adb reboot"
}

case "${1:-}" in info|busy|save|crashes|ui|shot|faster|control-center) ;; *) usage ;; esac
connected
case "$1" in
  info) info ;;
  busy) busy ;;
  save) save "${2:-}" ;;
  crashes) crashes "${2:-20}" ;;
  ui) shift; ui "$@" ;;
  shot) [ -n "${2:-}" ] || usage; adb exec-out screencap -p </dev/null > "$2" && echo "$2" ;;
  faster) shift; [ $# -gt 0 ] || usage; for p in "$@"; do echo "$p: $(sh_ cmd package compile -m speed -f "$p" | tail -1)"; done ;;
  control-center) control_center "${2:-}" ;;
esac
