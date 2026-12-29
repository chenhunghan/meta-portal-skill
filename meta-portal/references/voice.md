# "Hey Muse": a voice assistant on the Portal

`assets/hey-muse/` is a small app that waits for "Hey Muse", sends the question to the owner's Muse
(Meta's assistant), and shows and speaks the answer. It is built on the open-source library
`muserooms/muse-gadget-android` (MIT), fitted to Android 9. Used daily on a first-generation Portal+
(Android 9). On Android 10 it is untested.

The microphone findings below hold for **any** app that should listen, not only this one.

## Say this to the owner first

- They need a Muse account, the Muse app on a phone, and a token from gadgets.muse.ai.
- The microphone stays open while listening is on. "Hey Muse" is recognized on the Portal itself; only
  what follows is sent to Muse. Listening is off until someone switches it on in the app.
- It hears while the home page or its dim clock shows. **Not** while another app is open or the screen is off.
- Nobody gets every "Hey Muse" without false ones. Distance, music and talk in the room cost the most.
- Where Muse's live voice isn't enabled for the account, every question is a voice note: say "Hey Muse"
  each time, and expect a few seconds before the answer. The app looks once a day whether live voice works.
- If the home app is already installed: this needs it uninstalled once, which erases its settings. See below.

## Meta mutes apps that are not on the screen

Meta changed Android's sound service: an app gets real sound only while **a page (activity) of its
user ID is visible**. Otherwise recording "works" but every sample is exactly zero, while a quiet room
never is. In the log:
```bash
adb logcat -d | grep "ProcessPolicy: onUidForeground"    # silencing for <uid> -> 1 hears, -> 0 muted
```
Tested, and **no help**: a foreground service; a screensaver (`DreamService`), also of the app itself;
granting `com.facebook.alohasdk.permission.RECORD_AUDIO_PRIVILEGED` (it says granted, the sound stays zero).

What works: the rule counts user IDs, not apps. The home page is what a Portal shows most of the time,
so the listening app shares its user ID: the same `android:sharedUserId` in both manifests, both signed
with the same key. And instead of a screensaver, the home page dims to a clock and stays on the screen.

## Install

Build tools as in `home-screen.md`, plus `git`, `cmake` and `sdkmanager "platforms;android-35" "ndk;28.2.13676358"`.

**Is the home app installed already?** Android refuses to change a user ID in an update, so it must be
uninstalled, and that erases its page, contacts, PIN, VPN links and weather place. Tell the owner all of
that and get their OK. Before uninstalling, save what it prints:
`adb shell am broadcast -n local.portal.home/.Setup`. VPN links and the weather place are not in it: ask.
Keep another home screen installed meanwhile. Afterwards put everything back (`home-screen.md`), and
remember that **nothing is locked until a parent has set the PIN again**.

```bash
cd <owner's folder>/portal-apps/home-launcher
touch with-voice && ./build.sh && ./setup.sh     # with-voice: shares its user with Hey Muse. Keep the file.
adb shell am broadcast -n local.portal.home/.Setup --ez idleClock true    # dim clock instead of a screensaver
cd ../hey-muse
./get-libraries.sh       # once: fetches the Muse library and Opus, builds Opus
./build.sh && ./setup.sh
```
Then the owner, on the Portal:
1. Enters the token in Hey Muse, or runs `./set-token.sh` on the computer. It is hidden while typing and
   not saved there. Don't ask for it in the chat.
2. Taps "Pair", and adds the device in the Muse phone app under Settings > Devices.
3. Switches on "Listen for Hey Muse", and goes back to the home page.

Check that both run as one user, and that it hears:
```bash
adb shell ps -A | grep local.portal                                     # same name in the first column
adb shell am broadcast -n local.portal.muse/.Setup --ez status true     # paired, link, ear=Listening
adb logcat -d -s HeyMuse | grep "mic level"                             # above 0, once a minute
```

## Testing without disturbing or recording anyone

`--ez asktest true` asks what is in a sound file, so the room isn't recorded. It does send a real
question, and speaks the answer aloud:
```bash
say -o q.aiff "What is two plus three?" && afconvert -f WAVE -d LEI16@24000 -c 1 q.aiff q.wav    # macOS
python3 -c "import wave;w=wave.open('q.wav');open('ask.pcm','wb').write(w.readframes(w.getnframes()))"
adb push ask.pcm /sdcard/Android/data/local.portal.muse/files/ask.pcm
adb shell am broadcast -n local.portal.muse/.Setup --ez asktest true && adb logcat -s HeyMuse
```
`--ez talk true` listens to the room and **sends what it hears**: only when the owner knows. People use the
assistant while you work, and an update cuts them off: install only when no card is open
(`adb shell dumpsys window windows | grep "Hey Muse}"` prints nothing).

## When something is wrong

| Seen | Cause |
|---|---|
| "Off: the Portal lets this app hear only while its page is open" | another app is in front, a screensaver runs, or the two apps don't share a user |
| `INSTALL_FAILED_UID_CHANGED` or `..._SHARED_USER_INCOMPATIBLE` | installed before with another user ID, or signed with another key |
| "Paused while…" | on purpose: Android 9 lets one app record at a time, so calls and the camera go first |
| Woke up, but the owner didn't notice | the dim page darkens the whole screen, other apps' windows too. Hey Muse sends `local.portal.home.TALKING` so the home page lights up |
| Stays at "Listening" | it waits for a pause; the log shows levels every second. `Pause.kt` judges quiet against the speaker's own loudness, because a fixed limit never ends in a noisy room |
| Text but no voice | Muse sometimes refuses the speech at first (HTTP 500); it asks again twice |
| Seldom hears "Hey Muse" | run "Microphone test" in the app: it compares corrections on the same speech, results in the log |

## Android 9 on a Portal: found while porting

- **Bluetooth LE looks missing.** Meta left out the feature flag, so `openGattServer` gives null although
  the chip can do it. `BleFix.kt` connects to the system's GATT service directly. Only needed for pairing.
- **No Opus encoder** before Android 10, hence the bundled libopus.
- **The microphones run at 48 kHz**, and the mode `VOICE_RECOGNITION` (6) heard the wake word best.
- **`MediaPlayer` waits for a whole MP3**, even from a `MediaDataSource`. Muse sends speech at one to two
  times the speed it is spoken, so a long answer started 10 to 17 seconds late. `Mp3Player.kt` decodes
  the pieces as they come and starts after 1 to 2 seconds.
- Voice notes need a chat ID that is a plain UUID.
