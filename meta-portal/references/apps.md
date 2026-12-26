# Apps

## Choose the way in

1. **Does it need Google services?** Look for `com.google.android.gms` in the maker's requirements or
   simply try. Sign-in with Google, in-app purchases, Google Maps and many TV broadcasters' apps fail.
   Then use the website as an app (below).
2. **Which Android does it need?** `aapt2 dump badging app.apk | grep -i sdkVersion`. On Android 9,
   take the newest version that still says 28 or lower. Examples from late 2026: Apple Music 4.9.5.1
   ran on Android 9, 5.x needs 10.
3. **Where from?** Best first: the maker's own download, F-Droid, Aurora Store (gets apps straight from
   Google Play, anonymous login possible), APKMirror. APKPure last, and only if the signature matches
   the maker's published one: `apkeep` refuses it without `-o acknowledge_dangers=true`, because it has
   served altered apps. That risk is the owner's to accept.

**Aurora's own puzzles:**
- *A `market://details?id=...` link keeps spinning:* force-stop Aurora, open it from its icon, wait for
  the app lists, then send the link again. A link alone doesn't seem to renew an expired session.
- *"App not purchased / unavailable in your country":* find out whether the limit is real before trying
  other accounts. Open `https://play.google.com/store/apps/details?id=PACKAGE&gl=XX` signed out, with
  the owner's country and then the maker's: where the app isn't offered, the Install button is missing.
  If it is real, try the website as an app (below). The site can open while its videos are still
  limited by region, so play one before calling it done.

## Check a download before installing it

```bash
apksigner verify --print-certs app.apk        # SHA-256 of the signer
curl -s https://MAKER-SITE/.well-known/assetlinks.json | grep -A3 sha256
```
The fingerprints should match. If the maker publishes none, compare the same app from two independent
sources, or prefer Aurora Store. The signer's name alone proves nothing.

## Install

```bash
adb install -r app.apk                                  # one file; -r keeps data on updates
adb install-multiple -r base.apk config.*.apk           # split apps: base, arm64, density, language
scripts/portal.sh faster <package>                      # opens faster
```
Leave out `-g`, which grants every permission unasked. Then open it, use its main function, and watch
`portal.sh crashes`. On Android 9 a blank install dialog is a theme problem, see `device-facts.md`.

Apps installed this way don't update themselves. Tell the owner which ones, and where updates come from.

**An app that insists on a newer Android** can sometimes be rebuilt with a lower minimum version. That
is a last resort for the owner's personal use: calls to newer system functions must be replaced, it
loses automatic updates and the maker's signature (logins and purchases may stop), and the result must
not be passed on. An older official version or the website is nearly always better.

## A website as an app

`assets/web-app/build.sh` makes one: full screen, own icon, no address bar, stays on its site, stops the
sound when left, and plays protected video if the Portal's Chromium can. Live TV from a broadcaster
whose app needs Google services worked this way.

```bash
cd web-app && ./build.sh news "News" https://news.example/live news.example icon.png
adb install -r news.apk
```
The last text is the site it may open, subdomains included; everything else is ignored. If sign-in
goes through another domain, `ours()` in `WebApp.java` has to allow it.

## Keyboard

Meta's keyboard has few languages. Gboard works without Google services, including Chinese and other
word lists:
```bash
adb shell ime list -a -s                      # find its id after installing
adb shell ime enable <id>; adb shell ime set <id>
```
Languages are added in its own settings. Turn off usage statistics, personalisation, voice and
clipboard there if the owner wants privacy. Keep Meta's keyboard installed as a backup.

## WireGuard VPN

Official APK: download.wireguard.com. The Portal has no file picker, so "Import from file" leads
nowhere. Either scan a QR code, or use WireGuard's TV screen, which lists files itself:
```bash
adb push tunnel.conf /sdcard/Download/home.conf          # name: at most 15 letters, digits, - or _
adb shell am start -n com.wireguard.android/.activity.TvMainActivity
# press import, allow storage, open Download, choose the file. Then clean up:
adb shell rm /sdcard/Download/home.conf
adb shell pm revoke com.wireguard.android android.permission.READ_EXTERNAL_STORAGE
```
`AllowedIPs = 0.0.0.0/0` also sends home traffic into the tunnel, and phones may no longer find the
Portal. In the Portal's copy, replace it with the public ranges (everything except 10/8, 172.16/12,
192.168/16, 169.254/16 and 224/3) plus the VPN's own subnet. AirPlay and YouTube discovery then kept
working with the VPN on. Say that calls get slower, that regional video may refuse, and that one
tunnel file works on one device at a time.

## ADB from anywhere, over Tailscale

The universal APK from pkgs.tailscale.com/stable runs on Android 9 without Google services. After the
owner has signed in on both devices: `adb tcpip 5555` over USB, then `adb connect <Tailscale address>:5555`.
- Tell the owner that the port is then open on the home Wi-Fi too (`adb usb` closes it), and that a
  restart ends it, so the cable is needed once more.
- With cable and network both connected, every command needs `ANDROID_SERIAL`.
- Another VPN cuts it off. `Vpn.java` in the home app switches between the two, see `home-screen.md`.

## Privacy defaults

Before first use: no permissions the function doesn't need, usage statistics and personalisation off,
location denied where a typed city does. Say what can't be switched off.
