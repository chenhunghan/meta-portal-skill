package local.portal.home;

import android.content.Context;
import android.os.PowerManager;

final class Screen {
    private Screen() {}

    /** Turns the screen on, or ends the screensaver. After that the usual waiting time applies. */
    @SuppressWarnings("deprecation") // Its replacement only works for an app's own page.
    static void wake(Context c) {
        c.getSystemService(PowerManager.class).newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP, "PortalHome:wake")
                .acquire(1_000L);
    }
}
