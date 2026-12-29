# Home screen, Home button, parent lock

## Choose one

- **Meta's home.** Keeps calls simple, but nags to log in and hides sideloaded apps behind a tab.
- **Immortal** (github.com/starbrightlab/immortal): a community home screen and photo screensaver with
  its own setup kit. Quick, much more in it. Check its activity and permissions with the owner.
- **The bundled home app**, `assets/home-launcher`: one page, large touch targets, readable source, no
  accounts. Best when the owner wants exactly these apps and nothing else.

They can be installed together; only one is the home screen at a time.

## Build and install the bundled one

Needs JDK 17 and the Android SDK (platform 34, build-tools 34.0.0). macOS: `brew install openjdk@17
android-commandlinetools`, then `sdkmanager "platforms;android-34" "build-tools;34.0.0"`.

```bash
cp -R <skill>/assets <owner's folder>/portal-apps && cd <owner's folder>/portal-apps/home-launcher
./build.sh && ./setup.sh       # setup.sh installs, grants what it needs, makes it the home screen
```
`setup.sh` presses Home on the device and also applies the Control Center fix from `recovery.md`; if it
says to restart, do so before playing music.

Later updates without disturbing anyone, and the options:
```bash
./build.sh && adb install -r portal-home.apk
adb shell am broadcast -n local.portal.home/.Setup       # restarts its helpers, prints the state
#   --es apps com.example.one,com.example.two            which apps, in this order
#   --es contacts "'Alex Example,Sam Example'"           one-tap video calls, names as on Meta's card
#   --es unit F                                          Fahrenheit (C is standard)
#   --es vpnApp com.example.one --es tunnel Name         this app needs a WireGuard tunnel, see below
#   --es withoutPin com.example.one                      opens while locked (withPin: asks again)
#   --ez idleClock true                                  after a minute the page dims to a clock, no screensaver
#   --ez forgetPin true                                  the parents forgot the PIN
```
Thinking of hands-free voice, now or later? Read `voice.md` **before the first install**: it needs a file
named `with-voice` at build time, and adding it afterwards means uninstalling, which erases the settings.

On the device: "All apps" shows everything, hold an icon to remove it or to open it
without the PIN, tap the weather to choose the city. New apps appear by themselves.

With the lock on, apps need the PIN and the contact buttons don't: children may call the people chosen
for them. Both can be changed per icon by holding it. The options above are complete; the source only
needs reading to change something.

## Where to change what

| File | Holds |
|---|---|
| `HomeActivity.java` | the page: layout, tiles, volume, lock button, app list (`FIRST_APPS`, `NAMES`, `HIDDEN`) |
| `Weather.java` | weather from Open-Meteo. National weather services often have open data that is more accurate at home: replace `fetch` |
| `TopButtons.java` | coloured shapes behind Meta's white Back and Home, and an own Home button on Meta's page |
| `Lock.java`, `Guard.java` | PIN, and sending other apps back home while locked |
| `CallContact.java`, `CallCamera.java` | one-tap calls, camera only during calls: `calls-and-camera.md` |
| `AirPlay.java`, `Dial.java`, `Screen.java` | casting: `phone-to-portal.md` |
| `Vpn.java` | a WireGuard tunnel only while an app that needs it is open |
| `Setup.java` | options over ADB |

It sends nothing about the owner except the place for the weather. Until a city is chosen, it asks
`ipwho.is` once for the rough location of the internet address. Tell owners who care about that.

Bigger clock: `clock = text(112, ...)` in `HomeActivity.java`.

The layout is drawn in units of a screen whose short side is 800, so it fits every model. Test both
directions: `adb shell wm size 1080x1920`, then `wm size reset`.

## Owners get stuck without a Home button

This is the most common complaint. Causes, in order:
1. Something hides the status bar: `adb shell settings get global policy_control`. If it says
   `immersive...`, run `adb shell settings delete global policy_control`, and switch off "hide status bar"
   in the home app that set it, or it comes back at the next start.
2. The buttons are there, but white on white. `TopButtons` solves this; it needs "display over other apps".
3. A full-screen app hides them: swipe down from the top edge.

4. Meta's white house icon can go missing while its button still works (seen once, cause unknown).
   Press where it should be; the icon came back after going home.

`adb shell input keyevent KEYCODE_HOME` always helps in the meantime.

## A VPN only for the app that needs it

Android runs one VPN at a time, so a WireGuard tunnel for one streaming app cuts off Tailscale, and
remote ADB with it. `Vpn.java` raises the tunnel when that app is opened from the home page, waits
until it is up, and on the way home lowers it and reconnects Tailscale. Tested both ways on Android 9.

- Once, on the device: WireGuard > Settings > Advanced > "Allow remote control apps". It is off by
  default, and then nothing answers the commands.
- WireGuard must be free of battery limits: `adb shell cmd deviceidle whitelist +com.wireguard.android`
  (in `setup.sh`). Otherwise it works while testing and fails later with "Not allowed to start service",
  once WireGuard has been in the background a while. Reproduce with `am make-uid-idle com.wireguard.android`.
- Tailscale doesn't connect by itself after a restart. `Vpn.remember` does it if it was connected before.
- A page left open loses its connection when the tunnel goes, and complains when it is opened again.
  The home app sends the extra `fresh`, and `web-app` then loads the page again.
- If WireGuard was installed after the home app, run `setup.sh` again: the permission to control
  tunnels can only be granted once WireGuard is there.
- Tailscale reconnects without a new consent question after `com.tailscale.ipn.CONNECT_VPN`, sent to
  its `.IPNReceiver`. Turning WireGuard off by itself doesn't bring it back.
- The tunnel stays up if the Portal falls asleep inside the app. Only the home page lowers it.

## Parent lock

With a PIN set, every app asks for it except the ones chosen for children. `Guard` looks which app is in
front (usage access) and goes home if it isn't allowed, so other ways into an app don't work either.
Calls that come in may stay. It keeps children out; it is no protection against someone with ADB.

Things found by testing, worth keeping in mind when changing it:
- Nothing is locked until the owner chooses a PIN on the device. Say so clearly.
- Starting a call passes through Meta's contact page. The lock must tolerate that page until the call
  shows, or it hides a call that keeps running with the camera on. `Guard.callStarts()` does this.
- Casting counts as opening an app: while locked, phones can't start YouTube.
- Test it with a temporary PIN, every app on the page plus a call, then remove that PIN with `forgetPin`.
- New apps should be locked by default.
