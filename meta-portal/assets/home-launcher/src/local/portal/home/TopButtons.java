package local.portal.home;

import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

/**
 * Coloured shapes behind Meta's Back and Home buttons while another app is open. Meta draws those
 * icons in white on nothing, so they disappear on light apps. This window sits below
 * the status bar and ignores touches: the icons on top, and what they do, are still Meta's.
 *
 * Meta shows no Back and Home on its own home page, so there this is a Home button of our own.
 */
final class TopButtons extends View {
    private static TopButtons shown;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float dp = getResources().getDisplayMetrics().density;

    private final Drawable home;

    private TopButtons(Context c, boolean ownHome) {
        super(c);
        home = ownHome ? c.getDrawable(R.drawable.home) : null;
        if (ownHome) {
            setContentDescription("Home");
            setOnClickListener(v -> c.startActivity(new Intent(c, HomeActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)));
        }
        // A full-screen app hides the status bar, and its buttons with it.
        setOnSystemUiVisibilityChangeListener(
                flags -> setAlpha((flags & SYSTEM_UI_FLAG_FULLSCREEN) != 0 ? 0 : 1));
    }

    /** Needs "display over other apps", which setup.sh grants. Without it, nothing is drawn. */
    static void show(Context context, boolean ownHome) {
        Context app = context.getApplicationContext();
        if (shown != null || !Settings.canDrawOverlays(app)) return;
        TopButtons view = new TopButtons(app, ownHome);
        WindowManager.LayoutParams at = new WindowManager.LayoutParams(
                Math.round((ownHome ? 88 : 216) * view.dp), Math.round((ownHome ? 44 : 60) * view.dp),
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | (ownHome ? WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                                : WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        at.gravity = Gravity.TOP | Gravity.LEFT;
        if (ownHome) { // The free space next to the Home and Apps tabs.
            at.x = Math.round(480 * view.dp);
            at.y = Math.round(51 * view.dp);
        }
        at.setTitle("Portal Home buttons");
        try {
            app.getSystemService(WindowManager.class).addView(view, at);
            shown = view;
        } catch (RuntimeException e) {
            android.util.Log.w("PortalHome", "top buttons: " + e);
        }
    }

    static void hide() {
        if (shown == null) return;
        shown.getContext().getSystemService(WindowManager.class).removeView(shown);
        shown = null;
    }

    @Override protected void onDraw(Canvas canvas) {
        if (home != null) {
            paint.setColor(0xFF1A73E8);
            canvas.drawRoundRect(0, 0, getWidth(), getHeight(), getHeight() / 2f, getHeight() / 2f, paint);
            int half = Math.round(13 * dp);
            home.setBounds(getWidth() / 2 - half, getHeight() / 2 - half, getWidth() / 2 + half, getHeight() / 2 + half);
            home.draw(canvas);
            return;
        }
        // The same places as Meta's buttons.
        button(canvas, 16, 0xFF3C4454);
        button(canvas, 120, 0xFF1A73E8);
    }

    private void button(Canvas canvas, int left, int colour) {
        paint.setColor(colour);
        canvas.drawRoundRect(left * dp, 8 * dp, (left + 88) * dp, 52 * dp, 22 * dp, 22 * dp, paint);
    }
}
