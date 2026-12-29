---
name: meta-portal
description: Set up, customize and repair Meta/Facebook Portal smart displays (Portal, Portal Mini, Portal Go, Portal+, Portal TV) over ADB. Covers sideloading apps without Google Play, a new home screen or launcher, a parent lock, one-tap video calls, AirPlay and YouTube casting from a phone, a hands-free voice assistant ("Hey Muse"), apps that get only silence from the microphone, screensaver, weather, camera privacy, larger text, speed, VPN, and recovery from crash loops or the "Factory data reset" screen. Use this whenever someone mentions a Portal device, an "aloha", "omni" or "terry" Android device, or com.facebook.aloha* packages, or wants to reuse, de-Facebook, kiosk or revive an old Facebook or Meta video-calling display, even if they don't mention ADB. Not for the Portal video games, web portals or Quest headsets.
license: MIT
---

# Meta Portal

A Portal is an Android 9 or 10 device with Meta's own home screen, no Google services, no root and no
home button. Meta stopped selling it but lets owners use ADB, so most things can be changed: apps,
home screen, screensaver, what the camera does. Everything here uses plain ADB and ordinary apps.

Tested on a first-generation Portal+ (Android 9) and a Portal on Android 10 (`omni`). Other models are
close relatives, not copies: check a claim on the device in front of you before building on it.

Paths below are relative to this skill's folder.

## What can go wrong, and why it shapes the work

**Crash loops can end in a factory reset.** When a system app keeps crashing, Android tries stronger
and stronger repairs, and the last one is the recovery screen that offers "Factory data reset". Merely
playing music in the wrong app has caused this. So after every new app or system change, use the
thing for a moment while `scripts/portal.sh crashes` watches. Details: `references/recovery.md`.

**ADB is the only way back in.** Without it, a black home screen or a boot loop leaves only a factory
reset. Keep ADB on, keep a working home screen installed at all times, and leave Meta's own home app
in place (calls need it).

**Meta's services depend on each other in ways the names don't show.** Removing "people sensing", for
example, also removed the picture from video calls. Switch off one package at a time, for a reason,
and test calls, sound and a restart afterwards. Bulk debloat lists written for phones do harm here.

**It is a device in someone's home.** People watch, listen and call on it while you work. Run
`scripts/portal.sh busy` and *read the answer* before you tap, start apps or restart; chain nothing
after it, or you will restart the film someone is watching. Get the owner's OK for each person you
place a test call to, and check afterwards that the call has really ended. Screenshots can show the
room and other people: delete them when done.

## Start

1. **Connect.** On the Portal: Settings > Debug > ADB Enabled (it may ask for the device's PIN), a USB-C
   *data* cable, then Allow on its screen. Portal Go hides the port under a rubber cover.
2. **Look:** `scripts/portal.sh info`. Android 9 or 10 decides which apps run and which tricks work.
3. **Save the original state once**, before the first change: `scripts/portal.sh save <folder>`. Put
   every later change with its undo command in the `UNDO.txt` it makes.
4. **Ask what the device is for**, and by whom: kitchen music, calls with grandparents, kids, a TV for
   the phone. Also ask whether Messenger or WhatsApp calls must keep working, because that limits what
   can be switched off.

Read only the pages the wish needs. The pages give the commands in full; the source under `assets/` is
worth opening only to change it.

If the Portal shows a recovery or reset screen, or is crashing or restarting, go to
`references/recovery.md` first and change nothing else.

## Where to read on

| The owner wants | Read |
|---|---|
| Rescue: reset screen, crash loop, boot loop, blank home, undo | `references/recovery.md` |
| To know models, Android differences, what a Meta package does | `references/device-facts.md` |
| Apps: installing, versions, checking downloads, keyboards, VPN, websites as apps | `references/apps.md` |
| A better home screen, a Home button that can be seen, a parent lock, weather | `references/home-screen.md` |
| Messenger/WhatsApp calls, one-tap call buttons, the always-on camera | `references/calls-and-camera.md` |
| AirPlay, "connect to a device" from the YouTube app, screensaver in the way | `references/phone-to-portal.md` |
| "Hey Muse", hands-free voice, any app that must listen, microphone gives silence | `references/voice.md` |
| Faster, larger text, smoother | `references/speed-and-display.md` |

## What is in the box

- `scripts/portal.sh`: device check, in-use check, saved state, crash watch and history, reading and tapping the
  screen by label, screenshots, compiling apps. Run it with `bash`, without arguments for the list.
- `assets/home-launcher/`: complete source of a small home app (Java, no libraries): clock, weather, app
  and contact tiles, volume, visible Back/Home buttons, parent lock, camera only during calls, AirPlay
  helper, "connect to a device" for YouTube, and a dim clock when idle. Made to be changed.
- `assets/hey-muse/`: source of a voice assistant app for Muse that hears "Hey Muse" from the home page.
- `assets/web-app/`: turns one website into an app, for services whose own app won't run.

Copy the asset folders side by side into the owner's own folder before building. The first build makes
a signing key there; Android accepts updates only with that same key, so it must be kept, and kept
private.

## Working rhythm

Change one thing, install, then check the real effect on the device, not only that the command
succeeded: open the app, see the picture, hear the sound, make the call. Then watch for crashes, and
after system changes restart once (when nobody uses it) and check again. A change that works until the
next restart is the most common false success.

- `portal.sh ui list` and `ui tap "Label"` beat guessing coordinates. Pages that keep moving can't be
  read that way; take a screenshot.
- In scripts give every `adb shell` a `</dev/null`, or it swallows the rest of the script's input.
- Force-stopping an app also stops its music.
- Uninstalling an app, or clearing it, erases its settings. List for the owner what will be lost, for *every*
  app it touches, and save what can be saved, before you do it.
- Restarting is the only way to apply some settings (marked in the references).

## Limits to respect

- Meta's own screens check that the caller is signed by Meta. Don't fake that; use the page a person
  would use (`references/calls-and-camera.md` shows how to do it with one tap).
- The owner types Wi-Fi passwords, PINs and account logins on the device. VPN files hold private keys:
  hide the key lines when looking at one, and delete copies from the Portal after importing.
- Accepting an app's terms, and signing in, is the owner's step.
- Prefer apps with as few permissions as possible (`adb install` without `-g`), and say what data an app
  sends if you know.

## Telling the owner

Say what now works, what was tested and how, what was not tested, and what they must do themselves
(choose a PIN, sign in, join Wi-Fi). Mention side effects they would otherwise discover later, such as
"with the lock on, phones can't cast either".
