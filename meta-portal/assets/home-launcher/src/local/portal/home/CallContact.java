package local.portal.home;

import android.accessibilityservice.AccessibilityService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Toast;
import java.util.List;

/**
 * One tap to a video call. Messenger takes calls only from Meta's own pages, so this taps through
 * them as a person would: the favourite on Meta's home page, then "Start video call" on the card.
 * It calls only when the card shows exactly the name on our button.
 *
 * It is an accessibility service, which can read the screen, so it is switched on for one call at a
 * time and off again as soon as the call starts, or after MOST_MS.
 */
public final class CallContact extends AccessibilityService {
    private static final String TAG = "PortalHome";
    private static final String HOME = "com.facebook.alohaapps.launcher:id/";
    private static final String CARD = "com.facebook.alohaapps.contacts:id/";
    private static final long EVERY_MS = 250L;
    private static final long MOST_MS = 15_000L;
    /** Meta's page needs a moment between showing a button and answering to it. */
    private static final long SETTLE_MS = 500L;

    static final String MESSENGER = "com.facebook.aloha.app.messenger";
    private static final long WATCH_MS = 1_500L;

    private static String wanted;
    private static long until;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable look = this::look;

    /** Call this and then open Meta's home page. Needs WRITE_SECURE_SETTINGS, which setup.sh grants. */
    static void start(Context c, String name) {
        wanted = name;
        until = System.currentTimeMillis() + MOST_MS;
        String me = new ComponentName(c, CallContact.class).flattenToString();
        String on = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (on == null || on.isEmpty()) on = me;
        else if (!(":" + on + ":").contains(":" + me + ":")) on += ":" + me;
        Settings.Secure.putString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, on);
        Settings.Secure.putInt(c.getContentResolver(), Settings.Secure.ACCESSIBILITY_ENABLED, 1);
    }

    private static final Handler AFTER = new Handler(Looper.getMainLooper());

    /** A call ends on Meta's pages. Goes back to our home page from there. Start this when those open. */
    static void homeAfterCall(Context c) {
        AFTER.removeCallbacksAndMessages(null);
        watch(c.getApplicationContext(), System.currentTimeMillis(), false);
    }

    private static void watch(Context app, long since, boolean called) {
        AFTER.postDelayed(() -> {
            String front = Front.app(app, since);
            boolean inCall = front.equals(MESSENGER);
            boolean metaPage = !front.isEmpty() && (HOME + CARD).contains(front + ":");
            // Adding someone to a call opens a page of Meta's too, but then the call goes on.
            boolean over = app.getSystemService(AudioManager.class).getMode() == AudioManager.MODE_NORMAL;
            if (called && metaPage && over) {
                app.startActivity(new Intent(app, HomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } else if (inCall || metaPage || front.isEmpty() && System.currentTimeMillis() < since + MOST_MS) {
                watch(app, since, called || inCall); // Anything else: someone went elsewhere, leave them there.
            }
        }, WATCH_MS);
    }

    @Override protected void onServiceConnected() {
        ui.post(look);
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent e) {}

    @Override public void onInterrupt() {}

    @Override public void onDestroy() {
        ui.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    private void look() {
        if (wanted == null) { // For example after a restart in the middle of this.
            disableSelf();
            return;
        }
        if (System.currentTimeMillis() > until) {
            Toast.makeText(this, "Couldn't start the call to " + wanted + ". Tap the person here instead.",
                    Toast.LENGTH_LONG).show();
            done("gave up");
            return;
        }
        ui.postDelayed(look, step() ? SETTLE_MS : EVERY_MS);
    }

    /** Taps the next button if it is there. */
    private boolean step() {
        AccessibilityNodeInfo page = getRootInActiveWindow();
        if (page == null || page.getPackageName() == null) return false;
        String app = page.getPackageName() + ":id/";
        if (app.equals(CARD)) {
            AccessibilityNodeInfo name = first(page, CARD + "contact_card_text");
            AccessibilityNodeInfo call = first(page, CARD + "videoCallContainer");
            if (name == null || call == null || name.getText() == null) return false;
            if (!wanted.contentEquals(name.getText())) {
                performGlobalAction(GLOBAL_ACTION_BACK); // Someone else's card was still open.
                return true;
            }
            if (!call.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return false;
            done("calling");
            Guard.callStarts();
            return false;
        }
        if (!app.equals(HOME)) return false;
        AccessibilityNodeInfo idle = first(page, HOME + "slideshow");
        if (idle != null && idle.isVisibleToUser()) return idle.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        AccessibilityNodeInfo people = first(page, HOME + "peopleRow");
        if (people == null) return false;
        for (int i = 0; i < people.getChildCount(); i++) {
            AccessibilityNodeInfo p = people.getChild(i);
            // "Alex Example, Favorite"
            if (p != null && p.getContentDescription() != null
                    && p.getContentDescription().toString().startsWith(wanted + ",")) {
                return p.performAction(AccessibilityNodeInfo.ACTION_CLICK);
            }
        }
        return people.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD);
    }

    private static AccessibilityNodeInfo first(AccessibilityNodeInfo page, String id) {
        List<AccessibilityNodeInfo> all = page.findAccessibilityNodeInfosByViewId(id);
        return all == null || all.isEmpty() ? null : all.get(0);
    }

    private void done(String how) {
        Log.i(TAG, "contact call: " + how);
        wanted = null;
        ui.removeCallbacksAndMessages(null);
        Guard.allow(false);
        disableSelf();
    }
}
