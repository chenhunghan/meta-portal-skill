package local.portal.home;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.hardware.camera2.CameraManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

/**
 * Runs Meta's camera service only while an app, such as a Messenger call, uses the camera.
 *
 * Apps get camera 0, which is not a real camera: its picture comes from Meta's camera service, and
 * that service reads the real one, which Android hides from other apps. Normally Meta's people sensing ("presence") keeps the
 * service running day and night, to light up the screen when someone is near. people-sensing.sh
 * removes it, and then nothing would start the camera for a call. This does.
 */
public final class CallCamera extends Service {
    private static final String TAG = "PortalHome";
    private static final String PEOPLE_SENSING = "com.facebook.alohaservices.presence";
    private static final String CAMERA_APP = "com.facebook.portal.aiservice";
    private static final String CAMERA_SERVICE = "com.facebook.alohaapp.app.services.CameraService";
    private static final String APPS_CAMERA = "0";

    /** Apps close and reopen the camera when a call starts or changes. */
    private static final long CLOSE_MS = 4_000L;
    /** The service closes the camera first, and then there is no need for it to keep running. */
    private static final long END_MS = 4_000L;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable close = this::close;
    private final Runnable end = () -> stopService(service());

    /** Android also calls one of these once at the start, so a camera left on is switched off. */
    private final CameraManager.AvailabilityCallback cameras = new CameraManager.AvailabilityCallback() {
        @Override public void onCameraUnavailable(String id) {
            if (!APPS_CAMERA.equals(id)) return;
            ui.removeCallbacks(close);
            ui.removeCallbacks(end);
            order("start");
        }

        @Override public void onCameraAvailable(String id) {
            if (!APPS_CAMERA.equals(id)) return;
            ui.removeCallbacks(close);
            ui.postDelayed(close, CLOSE_MS);
        }
    };

    /** Does nothing while Meta's people sensing is there: the two would undo each other's work. */
    static void start(Context c) {
        if (installed(c, CAMERA_APP) && !installed(c, PEOPLE_SENSING)) {
            c.startForegroundService(new Intent(c, CallCamera.class));
        }
    }

    private static boolean installed(Context c, String app) {
        try {
            return c.getPackageManager().getApplicationInfo(app, 0).enabled;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    @Override public void onCreate() {
        super.onCreate();
        NotificationChannel quiet = new NotificationChannel("camera", "Camera for calls",
                NotificationManager.IMPORTANCE_MIN);
        getSystemService(NotificationManager.class).createNotificationChannel(quiet);
        startForeground(1, new Notification.Builder(this, "camera")
                .setSmallIcon(R.drawable.icon)
                .setContentTitle("The camera is on only during calls")
                .build());
        getSystemService(CameraManager.class).registerAvailabilityCallback(cameras, ui);
    }

    @Override public void onDestroy() {
        getSystemService(CameraManager.class).unregisterAvailabilityCallback(cameras);
        ui.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        return START_STICKY;
    }

    @Override public IBinder onBind(Intent intent) {
        return null;
    }

    private void close() {
        order("stop");
        ui.postDelayed(end, END_MS);
    }

    private void order(String what) {
        Log.i(TAG, "camera service: " + what);
        try {
            startForegroundService(service().putExtra(CAMERA_SERVICE + "." + what, true));
        } catch (RuntimeException e) {
            Log.w(TAG, "camera service: " + e);
        }
    }

    private static Intent service() {
        return new Intent().setClassName(CAMERA_APP, CAMERA_SERVICE);
    }
}
