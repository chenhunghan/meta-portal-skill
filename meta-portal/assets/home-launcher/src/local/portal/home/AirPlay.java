package local.portal.home;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Paths;

/**
 * What the AirPlay receiver doesn't do itself: end the screensaver and pause the music when a phone
 * connects, and go back to the home page when the phone has gone.
 *
 * It tells nobody about either, so this looks for a phone's connection in Android's own list, once a
 * second. Apps can't read that list from Android 10 on: then nothing happens.
 * Needs "usage access", which setup.sh grants, to see whether AirPlay is in front.
 */
final class AirPlay implements Runnable {
    private static final String RECEIVER = "io.github.jqssun.airplay";
    private static final int PORT = 7000;
    private static final String CONNECTED = "01";
    private static final long EVERY_MS = 1_000L;
    /** Looks in a row before believing it. Phones also connect for a moment only to ask its name. */
    private static final int LOOKS_ON = 2;
    /** Phones close and reopen connections between videos. */
    private static final int LOOKS_OFF = 3;
    private static final long DAY_MS = 24 * 60 * 60_000L;
    private static AirPlay running;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Context app;
    private boolean on;
    private int looks;

    private AirPlay(Context c) {
        app = c.getApplicationContext();
    }

    static void start(Context c) {
        if (running != null) return;
        try {
            c.getPackageManager().getPackageInfo(RECEIVER, 0);
        } catch (PackageManager.NameNotFoundException e) {
            return;
        }
        running = new AirPlay(c);
        running.run();
    }

    @Override public void run() {
        try {
            look();
        } catch (IOException e) {
            Log.w("PortalHome", "can't see AirPlay connections: " + e);
            return; // It won't work later either.
        }
        ui.postDelayed(this, EVERY_MS);
    }

    private void look() throws IOException {
        if ((connected("/proc/net/tcp6") || connected("/proc/net/tcp")) == on) {
            looks = 0;
        } else if (++looks >= (on ? LOOKS_OFF : LOOKS_ON)) {
            looks = 0;
            on = !on;
            Log.i("PortalHome", "AirPlay " + (on ? "started" : "ended"));
            if (on) {
                Screen.wake(app);
                pauseMusic();
            } else if (RECEIVER.equals(Front.app(app, System.currentTimeMillis() - DAY_MS))) {
                app.startActivity(new Intent(app, HomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            }
        }
    }

    /** A line is: number, own address:port, other address:port, state, ... with the port in hex. */
    private static boolean connected(String list) throws IOException {
        String port = String.format(":%04X", PORT);
        for (String line : Files.readAllLines(Paths.get(list))) {
            String[] part = line.trim().split("\\s+");
            if (part.length > 3 && part[1].endsWith(port) && part[3].equals(CONNECTED)) return true;
        }
        return false;
    }

    /** Taking the sound tells the app that has it to pause. It can be started again right after. */
    private void pauseMusic() {
        AudioManager audio = app.getSystemService(AudioManager.class);
        AudioFocusRequest ask = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
                .setOnAudioFocusChangeListener(change -> {}, ui).build();
        audio.requestAudioFocus(ask);
        audio.abandonAudioFocusRequest(ask);
    }
}
