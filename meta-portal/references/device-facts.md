# Device facts

## Models

Android level from Meta's setup page (developers.meta.com, "Set up your device" for Portal).
Codenames are from the community and partly disputed: trust `ro.product.device` on the device.

| Model | Android | Codename |
|---|---|---|
| Portal 10", first generation | 9 (API 28) | aloha |
| Portal+ first generation (15.6", rotates) | 9 (API 28) | reports aloha |
| Portal 10", second generation; Portal Mini | 10 (API 29) | omni |
| Portal Go (battery) | 10 (API 29) | terry |
| Portal+ second generation (14") | 10 (API 29) | cipher |
| Portal TV (no touch screen) | Meta says API 29, community sources say 9: check | ripley |

All are user builds with the bootloader locked. arm64 on the tested Portal+.

## Not like a tablet

- **No Google services.** Apps that need them for sign-in, purchases, maps or push fail or nag.
- **No home or back button** on the device. Meta's status bar draws a white Back and Home at the top
  left over other apps. On light apps they are nearly invisible, and full-screen apps hide them.
- **The camera apps see is not the real one.** See `calls-and-camera.md`.
- **The microphone is silent for apps that aren't on the screen**, without any error. See `voice.md`.
- **Bluetooth LE works but isn't announced** (seen on Android 9), so apps say it is missing. See `voice.md`.
- **Security patches stopped years ago.** Reasonable for a display at home; not the place for banking
  or work accounts.
- **Does ADB stay on after a restart?** It did in every restart on both tested devices, but some
  guides report the opposite. Check after the first restart, before relying on it. ADB over Wi-Fi
  (`adb tcpip 5555`) does not survive one, and leaves the device open to the home network.

## Android 9 and 10

| | 9 | 10 |
|---|---|---|
| Text size | capped at 1.3 | larger works (1.5 tested) |
| See other apps' network connections in `/proc/net` | yes | no |
| Install dialog | white on white, see below | fine |
| Apps needing Android 10+ | need an older version | run |

**Blank install dialog on Android 9:** Meta's theme overlay makes the text white. The Install button is
there, bottom right, but invisible.
```bash
adb shell cmd overlay list | grep niu
adb shell cmd overlay disable --user 0 com.facebook.aloha.rro.niu.android
adb shell cmd overlay disable --user 0 com.facebook.aloha.rro.niu.settings   # same problem in system settings
```

## Meta's packages worth knowing

| Package | What it does | Switch off? |
|---|---|---|
| `com.facebook.alohaapps.launcher` | Meta's home, screensaver, start of calls | no |
| `com.facebook.alohaapps.contacts`, `com.facebook.aloha.app.messenger`, `…app.whatsapp` | calls | no, if calls are used |
| `com.facebook.portal.aiservice`, `com.facebook.alohasdk.virtualcameramanager` | camera picture for apps | no |
| `com.facebook.alohaservices.presence` | camera watches for people, wakes the screen | possible, breaks calls unless replaced: `calls-and-camera.md` |
| `com.facebook.alohaapps.controlcenter` | pop-up panel; crashes with Apple Music | take its overlay permission instead |
| `com.facebook.alohaapps.settings` | Portal Settings, with the ADB switch | no |
| `com.facebook.alohaapps.personaluser` | the reminder to log in | done without trouble |
| `com.facebook.appverifier` | refuses apps installed on the device itself | done without trouble |
| `com.facebook.aloha.otaui`, `com.facebook.aloha.alohaotasetup` | system updates | the owner's choice: an update could undo the setup, but also fix things |
| `com.facebook.aloha.system.*`, `…state`, `…abilitymanager`, `…alohausers` | the system itself | no |

"Done without trouble" means `pm disable-user --user 0` on the tested Portals, including restarts.
