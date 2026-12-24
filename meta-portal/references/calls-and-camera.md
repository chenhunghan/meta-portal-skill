# Calls and the camera

## What works

Messenger and WhatsApp video calls work from Meta's own pages, if the owner is signed in there. Meta's
contact list, contact card and `START_CALL` screen refuse callers that Meta didn't sign. Don't try to
get around that check. Open the page a person would use:

```bash
adb shell am start -a android.intent.action.VIEW -d portal://launcher/home -p com.facebook.alohaapps.launcher
```

**Flashing screen:** with another home app and its screensaver in place, Meta's page and the screensaver
fight for the screen. Set `screensaver_enabled` (secure) to 0 while Meta's page is open and back to 1
afterwards. The bundled home app does.

## One-tap call buttons

`CallContact.java` places a call the way a person would: opens Meta's home, taps the person among the
favourites, checks that the card shows exactly the wanted name, and presses the video button. It is an
accessibility service, which could read the screen, so it is switched on for one call and off again
within seconds.

- The person must be a favourite on Meta's home page.
- The name must be written exactly as on Meta's card. It can differ from what the owner says, for
  example with family name first: look at the card.
- `homeAfterCall` returns to the owner's home page after hanging up; Meta would leave them on the
  contact page.
- An update of Meta's apps could rename the buttons it looks for (`peopleRow`, `contact_card_text`,
  `videoCallContainer`). It then gives up after 15 s with a message.

**Test calls ring a real person.** Ask who may be called, use only that person, keep it to seconds, and
finish by checking that the call ended even if the call screen is gone:
```bash
adb shell dumpsys audio | grep setMode | tail -1                 # should say MODE_NORMAL
adb shell dumpsys media.camera | grep -E "Device [0-9]+ is"      # should say closed
adb shell input keyevent KEYCODE_ENDCALL                         # hangs up if not
```

## The camera that is always on

Meta's "people sensing" (`com.facebook.alohaservices.presence`) keeps the camera running day and night to
light up the screen when someone comes near. Many owners want that off.

The catch: apps get camera 0, which is virtual. Its picture comes from `com.facebook.portal.aiservice`,
and people sensing is what keeps that service running. Remove people sensing alone, and calls connect
with **a black picture**.

What works is to let something else start the service just for calls:
```bash
cd <owner's folder>/portal-apps/home-launcher
./setup.sh                    # its CallCamera starts the service when an app opens camera 0
./people-sensing.sh off       # refuses if CallCamera isn't there
adb reboot                    # when nobody uses it
```
Undo: `./people-sensing.sh on`, then restart. Without the bundled app, leave people sensing alone and
point the owner to the physical camera cover or switch.

Check both sides: outside a call cameras 0 and 1 are closed, and in a call the *other person* sees the
picture. A closed camera alone proves nothing about calls.

## Poor quality

Measure before promising anything. In one measured call the Portal sent 1.9 Mbit/s at 30 frames, but
received only 0.1 to 0.7 Mbit/s at 15: the weak side was the other person's app or Meta's servers, and
nothing on the Portal changes that. What the owner can do: 5 GHz Wi-Fi, call volume up (it is
separate from media volume and often low), and a better connection at the other end.
