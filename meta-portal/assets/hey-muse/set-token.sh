#!/bin/bash
# Put the SDK token from gadgets.muse.ai on the Portal. It is not shown, saved on this Mac or kept in the shell history.
set -euo pipefail
read -rsp "Paste the token (it stays hidden), then press Enter: " T; echo
printf '%s\n' "$T" | adb shell 'read -r t; am broadcast -n local.portal.muse/.Setup --es token "$t"' | grep -o 'data=.*'
