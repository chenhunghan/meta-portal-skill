# From the phone to the Portal

Two ways, and they complement each other. The Portal can't be a Chromecast: apps that only know Google
Cast will not see it.

## AirPlay (video, music, screen mirroring from Apple devices)

`io.github.jqssun.airplay` from F-Droid makes the Portal an AirPlay receiver. In its settings turn on
start at boot and open on connection, and give the Portal a name. After that it need not be opened by
hand. Films with copy protection (most rental and subscription video) stay black; that can't be fixed.

What the receiver doesn't do, and `AirPlay.java` in the bundled home app adds:
- pause the music that is already playing (it never asks for the sound),
- end the screensaver, which otherwise covers the video while the sound plays,
- return to the home page when the phone has gone.

It notices a phone by looking at connections to port 7000 in `/proc/net/tcp6` once a second. Only
Android 9 lets apps read that. On Android 10 it does nothing, so another sign is needed there, such as
the receiver coming to the front.

Phones open short connections just to ask the name, so wait for two looks in a row before acting, and
three before believing it has ended.

Test without a phone: `(sleep 8 | nc <portal-ip> 7000) &` and watch the page in front. Start the
screensaver first to test waking.

## YouTube with "connect to a device" (iPhone and Android)

The YouTube app needs Google services, but YouTube's page for TVs doesn't:

1. Build it as an app: `./build.sh youtube "YouTube" https://www.youtube.com/tv youtube.com icon.png tv`.
   The package must be `local.portal.web.youtube`, because the home app looks for that.
2. `Dial.java` in the bundled home app then answers phones that search for TVs (SSDP on port 1900, DIAL
   on port 56790) and opens the page with the phone's pairing code.
3. On the phone: YouTube app, cast icon, choose the Portal. Phone and Portal must be on the same
   network, without guest or client isolation.

What took time to find out:
- YouTube sends anything whose user agent says "Android" or "Mobile" to its phone page. The `tv`
  option removes those words.
- The page counts on a white background and normal text size, or the cookie page is unreadable and the
  bottom is cut off.
- First start: choose "Watch as guest", or let the owner sign in.
- The page's address contains `/watch` while a video shows, also a paused one. That is how the app knows
  when to go full screen and when to return home.
- Only answer devices from the home network, and refuse web pages from other sites (`Origin` header).

Test from a computer on the same network by sending an SSDP search for
`urn:dial-multiscreen-org:service:dial:1`. No answer at all can be the computer's firewall dropping UDP
replies, not the Portal. If a phone doesn't find it, "Link with TV code" in YouTube's settings works
without discovery.
