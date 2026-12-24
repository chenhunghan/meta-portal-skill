package local.portal.home;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * While the parent lock is on, goes back to the home page when any other app comes to the front,
 * for example from the Apps tab on Meta's calling page. The kids' apps, a call that comes in and the
 * screensaver may stay.
 * Needs "usage access", which setup.sh grants.
 */
public final class Guard extends Service {
    private static final long EVERY_MS = 600L;
    /** The first two show the calls themselves. The pages to start one from are CALLING. */
    private static final Set<String> ALLOWED = new HashSet<>(Arrays.asList(
            CallContact.MESSENGER, "com.facebook.aloha.app.whatsapp",
            "com.immortal.launcher", "com.android.systemui", "android"));
    private static final Set<String> CALLING = new HashSet<>(Arrays.asList(
            HomeActivity.CALLS, "com.facebook.alohaapps.launcher"));

    /** A parent opened an app with the PIN: leave it alone until the home page is back. */
    private static boolean pass;

    /** A call was started from Meta's page, which stays in front for a moment until the call shows. */
    private static final long CALL_MS = 10_000L;
    private static long callUntil;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable look = this::look;
    private long seen;
    private String front = "";

    private final BroadcastReceiver idle = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            pass = false; // Whoever wakes the Portal later may not be the parent.
        }
    };

    static void update(Context c) {
        Intent me = new Intent(c, Guard.class);
        if (Lock.on(c)) c.startForegroundService(me); else c.stopService(me);
    }

    static void allow(boolean open) {
        pass = open;
        callUntil = 0;
    }

    /** From here only the call itself may stay. */
    static void callStarts() {
        pass = false;
        callUntil = SystemClock.elapsedRealtime() + CALL_MS;
    }

    @Override public void onCreate() {
        super.onCreate();
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel("lock", "Parent lock", NotificationManager.IMPORTANCE_MIN));
        startForeground(2, new Notification.Builder(this, "lock")
                .setSmallIcon(R.drawable.lock).setContentTitle("The parent lock is on").build());
        IntentFilter f = new IntentFilter(Intent.ACTION_DREAMING_STARTED);
        f.addAction(Intent.ACTION_SCREEN_OFF);
        registerReceiver(idle, f);
        seen = System.currentTimeMillis() - 60_000L;
        look();
    }

    @Override public void onDestroy() {
        ui.removeCallbacks(look);
        unregisterReceiver(idle);
        super.onDestroy();
    }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        return START_STICKY;
    }

    @Override public IBinder onBind(Intent intent) {
        return null;
    }

    private void look() {
        ui.postDelayed(look, EVERY_MS);
        if (!getSystemService(PowerManager.class).isInteractive()) return;
        long now = System.currentTimeMillis();
        // Events arrive a little late, so each look also covers the second before the last one.
        UsageEvents events = getSystemService(UsageStatsManager.class).queryEvents(seen - 1_000L, now);
        seen = now;
        UsageEvents.Event e = new UsageEvents.Event();
        while (events != null && events.hasNextEvent()) {
            events.getNextEvent(e);
            if (e.getEventType() == UsageEvents.Event.MOVE_TO_FOREGROUND) front = e.getPackageName();
        }
        if (front.equals(CallContact.MESSENGER)) callUntil = 0;
        if (CALLING.contains(front) && SystemClock.elapsedRealtime() < callUntil) return;
        if (pass || front.isEmpty() || front.equals(getPackageName()) || allowed(front)) return;
        Log.i("PortalHome", "locked: " + front);
        startActivity(new Intent(this, HomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    private boolean allowed(String app) {
        return ALLOWED.contains(app) || Lock.kids(this).contains(CALLING.contains(app) ? HomeActivity.CALLS : app);
    }
}
