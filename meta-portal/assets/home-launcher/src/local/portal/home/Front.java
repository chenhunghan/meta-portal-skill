package local.portal.home;

import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;

final class Front {
    private Front() {}

    /** The app that came to the front last since that time, or "". Needs "usage access" (setup.sh). */
    static String app(Context c, long since) {
        UsageEvents events = c.getSystemService(UsageStatsManager.class).queryEvents(since, System.currentTimeMillis());
        UsageEvents.Event e = new UsageEvents.Event();
        String front = "";
        while (events != null && events.hasNextEvent()) {
            events.getNextEvent(e);
            if (e.getEventType() == UsageEvents.Event.MOVE_TO_FOREGROUND) front = e.getPackageName();
        }
        return front;
    }
}
