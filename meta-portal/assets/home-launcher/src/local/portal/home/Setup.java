package local.portal.home;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Settings from a computer over ADB. Only the ADB shell may send these (see the manifest):
 *   adb shell am broadcast -n local.portal.home/.Setup --es apps com.facebook.aura,com.apple.android.music
 *   adb shell am broadcast -n local.portal.home/.Setup --es contacts "'Alex Example,Sam Example'"
 *   adb shell am broadcast -n local.portal.home/.Setup --ez forgetPin true
 *   adb shell am broadcast -n local.portal.home/.Setup --es withoutPin some.app   (or --es withPin some.app)
 *   adb shell am broadcast -n local.portal.home/.Setup --ez idleClock true   (a dim clock, no screensaver)
 *   adb shell am broadcast -n local.portal.home/.Setup --es vpnApp some.app --es tunnel Name   (see Vpn)
 */
public final class Setup extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        // An update stops these until the home page is opened again. This starts them right away.
        CallCamera.start(c);
        AirPlay.start(c);
        Dial.start(c);
        Guard.update(c);
        if (i.getBooleanExtra("forgetPin", false)) {
            Lock.forget(c);
            Guard.update(c);
        }
        String free = i.getStringExtra("withoutPin");
        if (free != null) Lock.setKids(c, free, true);
        String asks = i.getStringExtra("withPin");
        if (asks != null) Lock.setKids(c, asks, false);
        if (i.hasExtra("idleClock")) HomeActivity.setIdleClock(c, i.getBooleanExtra("idleClock", false));
        String apps = i.getStringExtra("apps");
        if (apps != null) HomeActivity.saveApps(c, java.util.Arrays.asList(apps.split(",")));
        String unit = i.getStringExtra("unit");
        if (unit != null) Weather.setUnit(c, unit.equals("F"));
        String people = i.getStringExtra("contacts");
        if (people != null) {
            java.util.List<String> names = java.util.Arrays.asList(people.split(" *, *"));
            HomeActivity.saveContacts(c, names);
            // Children may call them. Hold a person's button to ask for the PIN instead.
            for (String name : names) if (!name.isEmpty()) Lock.setKids(c, HomeActivity.CALL + name, true);
        }
        String vpnApp = i.getStringExtra("vpnApp");
        if (vpnApp != null) {
            String tunnel = i.getStringExtra("tunnel");
            Vpn.set(c, vpnApp, tunnel == null ? "" : tunnel);
        }
        c.sendBroadcast(new Intent(HomeActivity.REFRESH).setPackage(c.getPackageName()));
        setResultData("pin " + (Lock.hasPin(c) ? "set" : "not set") + ", lock " + (Lock.on(c) ? "on" : "off")
                + ", without the PIN " + String.join(",", Lock.kids(c)) + ", contacts " + String.join(",", HomeActivity.contacts(c)) + ", apps " + String.join(",", HomeActivity.homeApps(c)));
    }
}
