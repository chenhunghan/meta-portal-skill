# Rescue, crash loops and undo

## The reset screen: "Cancel / Try again" and "Factory data reset"

Android's RescueParty shows this after a system app crashed again and again within seconds, or the
system restarted several times in minutes. The device is usually fine and nothing is lost yet.

1. Choose **Cancel** or **Try again** (volume buttons if touch does nothing), not the factory reset. A reset wipes accounts, apps and
   settings, and turns ADB off.
2. When it has started, don't open the app that was in use. Connect ADB and read what crashed:
   ```bash
   scripts/portal.sh crashes history                 # survives the restart; the normal log does not
   scripts/portal.sh crashes 20                      # is it still going on?
   adb shell dumpsys package messages | tail -40     # names the package rescue blamed
   ```
3. Remove the trigger: force-stop or uninstall the app that was in use, or undo the last change.
4. Restart, use the device for a minute with `portal.sh crashes 60` running, and only then go on.

Only if it comes back to this screen every time, and ADB can't be reached in between, is a factory
reset the way out. Tell the owner what is lost before they choose it.

## Known loop: Apple Music and Meta's Control Center

While Apple Music plays, `com.facebook.alohaapps.controlcenter` (the pop-up panel) crashes about once
a second, because it can't read a private object in Apple Music's playback information. That is
enough to reach the reset screen. Seen on Android 10; the same fix is in use on Android 9. Any other
media app might do the same.

```bash
scripts/portal.sh control-center off     # takes away its "display over other apps"
adb reboot                               # it reads this only when it starts
```

The cost is Meta's pop-up panel, so offer volume elsewhere (the bundled home app has it, and the
Portal's own buttons still work). At each start Control Center opens the settings page asking for the
permission back: close that page, don't allow it. The bundled home app closes it by itself.
Undo: `portal.sh control-center on`, then restart. Don't undo it while Apple Music is installed.

## Restarts over and over, or a black screen

- **After a display size change:** `adb shell wm density reset` as soon as ADB answers. A changed
  "Display size" in the Portal's own settings put a second-generation Portal+ in a boot loop, and
  without ADB only a factory reset helped. So change size over ADB, not in that menu, and test a
  restart straight away. See `speed-and-display.md`.
- **After a home screen change:** `adb shell cmd package set-home-activity
  com.facebook.alohaapps.launcher/com.facebook.aloha.app.home.touch.HomeActivity`, then
  `adb shell input keyevent KEYCODE_HOME`. If Meta's home was disabled: `adb shell pm enable
  com.facebook.alohaapps.launcher`. The original is in `home.txt` of the saved state.
- **After switching off packages:** compare `adb shell pm list packages -d` with `disabled.txt`, and
  enable the newest ones first.
- `adb wait-for-device shell ...` runs a command in the short time a looping device answers.

## Undo

| Changed with | Undone with |
|---|---|
| `pm disable-user --user 0 X` | `pm enable X` |
| `pm uninstall -k --user 0 X` (system app) | `cmd package install-existing X` |
| `settings put NAMESPACE KEY V` | `settings put` the saved value, or `settings delete` if it wasn't there |
| `appops set X OP deny` | `appops set X OP default` |
| `cmd overlay disable X` | `cmd overlay enable X` |
| `wm density N` / `wm size WxH` | `wm density reset` / `wm size reset` |
| `cmd package compile -m speed -f X` | `cmd package compile --reset X` |

`settings` changes made in a hurry before a power cut can be lost; `appops` changes too, unless
followed by `appops write-settings`.
