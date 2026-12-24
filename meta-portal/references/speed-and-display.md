# Speed, text size, display

## Faster

Measure before changing, and tell the owner what the numbers say. On the tested Portal+ the processor
was idle and 1.5 of 3.8 GB memory available, so removing background services would have gained
nothing and risked crash loops. Two harmless things did help:

1. **Compile the apps in use fully.** After installing, Android has translated only part of an app and
   does the rest while you wait. `scripts/portal.sh faster <package>...` does it once, in seconds to
   half a minute per app. First start of a music app went from 1.9 to 1.3 s, small apps from 0.55 to
   0.35 s. Repeat after installing or updating an app.
2. **Halve the animations.**
   ```bash
   for s in window_animation_scale transition_animation_scale animator_duration_scale; do
     adb shell settings put global $s 0.5 </dev/null; done
   ```
   0 is possible, but some apps then jump confusingly.

Measuring: `adb shell am force-stop X`, then `adb shell am start -W -n X/ACTIVITY` and read `TotalTime`;
three times each, because the first is often an outlier. This stops the app's music.

Leave alone: `ksmd` using part of a core (Android's memory saver, needs root), and a load average of
about 7 with an idle processor (normal here).

## Larger text

- Text only: `adb shell settings put system font_scale 1.3`. Android 9 goes no higher.
- Everything, also in apps that ignore the text size: `adb shell wm density N`. `wm density` shows the
  physical value; 1.5 times that worked well on a Portal+ (160 to 240) and survived restarts.

Do this over ADB only, never with "Display size" in the Portal's settings: that has caused a boot loop
(see `recovery.md`). Go up in steps, restart once while ADB is at hand, and keep
`adb shell wm density reset` ready. Check every app afterwards: TV-style pages and full-screen dialogs
can get cut off, and overlays placed in pixels move.

## Screensaver

`settings get secure screensaver_components` is the one in use, `screen_off_timeout` (system) the wait
in milliseconds. Opening Meta's home page may set Meta's screensaver again: found on one Portal+ after
calls, cause not proven. If the owner's photo screensaver is gone, look there first.
A display that should always show its home page instead: `settings put global stay_on_while_plugged_in 3`
(standard Android, not tried here; 0 undoes it). Start the screensaver for a test:
`adb shell am start -n com.android.systemui/.Somnambulator`.

## Network

Portals support 5 GHz, and video calls and casting gain from it. `portal.sh info` shows frequency and
signal. The owner chooses the network and types the password in Portal Settings; phones must be on the
same home network for casting.
