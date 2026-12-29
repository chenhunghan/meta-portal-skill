package local.portal.home;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.AudioPlaybackConfiguration;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.InputType;
import android.text.TextUtils;
import android.text.format.DateFormat;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * One page: clock, weather, the favourite apps and volume. "All apps" has every other app; so has holding the clock.
 * The lock button makes everything except the kids' apps ask for the parents' PIN. See Lock and Guard.
 */
public final class HomeActivity extends Activity {
    /** On the home page until the user adds or removes apps, by holding their icons. */
    private static final String FIRST_APPS = "com.facebook.alohaapps.contacts,com.facebook.alohaapps.settings";

    /** Icon cells grow to fill the page up to MAX, and the page scrolls rather than go below MIN. */
    private static final int MAX_CELL = 330;
    private static final int MAX_CELL_PORTRAIT = 400;
    private static final int MIN_CELL = 150;

    /** First in the "Apps and settings" list. Portal Settings holds the ADB switch. */
    private static final String[] PINNED = {"com.facebook.alohaapps.settings", "com.android.settings"};

    /** Meta apps that only open from Meta's own home screen, or do nothing. */
    private static final Set<String> HIDDEN = new HashSet<>(Arrays.asList(
            "com.android.camera2", "com.facebook.aloha.app.cameraeditor",
            "com.facebook.alohaapps.superframe",
            "com.facebook.alohaservices.abilitymanager"));

    /** Meta's Contacts page, where Messenger and WhatsApp calls start. See openCalls. */
    static final String CALLS = "com.facebook.alohaapps.contacts";
    /** With a name behind it, a person in the list of what opens without the PIN. */
    static final String CALL = "call:";
    private static final String SCREENSAVER = "screensaver_enabled";
    private static final Map<String, String> NAMES = new HashMap<>();
    static {
        NAMES.put("com.facebook.alohaapps.settings", "Portal Settings");
        NAMES.put("com.android.settings", "System Settings");
        NAMES.put("com.facebook.alohaapps.launcher", "Meta Home");
        NAMES.put("com.android.quicksearchbox", "Google Search");
        NAMES.put("com.facebook.portal.aiservice", "AI Service");
        NAMES.put(CALLS, "Messenger");
        NAMES.put("io.github.jqssun.airplay", "AirPlay");
    }

    /** Sent by Setup after it changed something this page shows. */
    static final String REFRESH = "local.portal.home.REFRESH";
    /** After the PIN, how long a parent can go on without typing it again. */
    private static final long PARENT_MS = 30_000L;
    private static final int PIN_LENGTH = 4;

    private static final long REFRESH_MS = 20 * 60_000L;
    private static final long RETRY_MS = 60_000L;
    private static final long STALE_MS = 3 * 60 * 60_000L;

    /** How long after the Portal starts to watch for Control Center's permission page. */
    private static final long STARTUP_MS = 4 * 60_000L;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService net = Executors.newSingleThreadExecutor();
    private final Runnable weatherTask = this::refreshWeather;

    private TextView clock;
    private TextView date;
    private TextView temperature;
    private TextView conditions;
    private FrameLayout tiles;
    private AudioManager audio;
    private SeekBar volume;
    private ImageView playPause;
    private ImageView lockButton;
    private FrameLayout root;
    private View pad;
    private boolean parent;
    private final Runnable parentGone = () -> parent = false;
    private boolean playing;
    /** Music has played since this page was started, so there is something to pause or go on with. */
    private boolean played;
    private View drawer;
    private GridLayout drawerGrid;
    private boolean loading;
    private boolean leaving;
    /** Meta's calling page was opened from here. */
    private boolean calling;
    private boolean startupPageClosed;
    private int request;
    private long weatherAt;
    private Weather.Now weather;
    /** Pixels per design unit. The page is drawn for a screen whose short side is 800 units. */
    private float scale;
    private boolean portrait;

    /**
     * The dim clock: instead of the screensaver, the untouched page dims to a clock (option idleClock).
     * While a screensaver runs, the Portal counts no app as on the screen and mutes its microphone, so
     * "Hey Muse" would go deaf.
     */
    private static final long IDLE_MS = 60_000L;
    private static final float DIM_BRIGHTNESS = 0.02f;
    private View dim;
    private TextView dimClock;
    private boolean dimmed;
    private final Runnable idleTask = this::enterDim;

    /** Hey Muse says when its card opens and closes. The dimmed page would leave the card too dark to notice. */
    private static final String TALKING = "local.portal.home.TALKING";
    /** In case Hey Muse stops without saying so. Its conversations are shorter. */
    private static final long LONGEST_TALK_MS = 11 * 60_000L;
    private long talkingUntil;
    private final BroadcastReceiver talking = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            talkingUntil = i.getBooleanExtra("on", false) ? SystemClock.elapsedRealtime() + LONGEST_TALK_MS : 0;
            wake();
            scheduleIdle();
        }
    };

    private final BroadcastReceiver timeChanged = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            Vpn.remember(c);
            showTime();
        }
    };
    /** Also sent when the buttons on top of the Portal are pressed, so the slider follows them. */
    private static final String VOLUME_CHANGED = "android.media.VOLUME_CHANGED_ACTION";
    private final BroadcastReceiver volumeChanged = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            showVolume();
        }
    };
    /** Android tells every app that sound is playing, but not whose or what. That is enough here. */
    private final AudioManager.AudioPlaybackCallback soundChanged = new AudioManager.AudioPlaybackCallback() {
        @Override public void onPlaybackConfigChanged(List<AudioPlaybackConfiguration> sounds) {
            showPlayback(sounds);
        }
    };
    private final BroadcastReceiver appsChanged = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            boolean added = Intent.ACTION_PACKAGE_ADDED.equals(i.getAction())
                    && !i.getBooleanExtra(Intent.EXTRA_REPLACING, false);
            if (added && i.getData() != null) putOnHomePage(i.getData().getSchemeSpecificPart());
            showTiles();
            if (drawerOpen()) fillDrawer();
        }
    };
    private final BroadcastReceiver refresh = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            showTiles();
            showLock();
            showWeather();
            keepAwakeNoDream();
        }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        CallCamera.start(this);
        AirPlay.start(this);
        Dial.start(this);
        Guard.update(this);
        audio = getSystemService(AudioManager.class);
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        render();

        IntentFilter apps = new IntentFilter();
        apps.addAction(Intent.ACTION_PACKAGE_ADDED);
        apps.addAction(Intent.ACTION_PACKAGE_REMOVED);
        apps.addAction(Intent.ACTION_PACKAGE_CHANGED);
        apps.addDataScheme("package");
        registerReceiver(appsChanged, apps);
        registerReceiver(refresh, new IntentFilter(REFRESH));
    }

    /** The screen was turned (Portal+), or its size changed: lay the page out again. */
    @Override public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        boolean open = drawerOpen();
        render();
        if (open) openDrawer();
    }

    private void render() {
        DisplayMetrics m = getResources().getDisplayMetrics();
        scale = Math.min(m.widthPixels, m.heightPixels) / 800f;
        portrait = m.heightPixels > m.widthPixels;
        root = new FrameLayout(this);
        pad = null;
        root.addView(buildHome());
        drawer = buildDrawer();
        drawer.setVisibility(View.GONE);
        root.addView(drawer);
        dim = buildDim();
        dim.setVisibility(dimmed ? View.VISIBLE : View.GONE);
        root.addView(dim);
        // Always draw under the status bar, so the page doesn't jump when Meta hides it.
        root.setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
        setContentView(root);
        showTime();
        showTiles();
        showVolume();
        showLock();
        showPlayback(audio.getActivePlaybackConfigurations());
        showWeather();
    }

    @Override protected void onStart() {
        super.onStart();
        TopButtons.hide();
        Guard.allow(false);
        Vpn.remember(this);
        Vpn.down(this);
        calling = false;
        screensaverBack();
        IntentFilter time = new IntentFilter(Intent.ACTION_TIME_TICK);
        time.addAction(Intent.ACTION_TIME_CHANGED);
        time.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        registerReceiver(timeChanged, time);
        registerReceiver(volumeChanged, new IntentFilter(VOLUME_CHANGED));
        talkingUntil = 0;
        registerReceiver(talking, new IntentFilter(TALKING));
        audio.registerAudioPlaybackCallback(soundChanged, ui);
        showTime();
        showVolume();
        showPlayback(audio.getActivePlaybackConfigurations());
        refreshWeather();
        keepAwakeNoDream();
    }

    @Override protected void onResume() {
        super.onResume();
        leaving = false;
        wake();
        scheduleIdle();
    }

    /**
     * Control Center's panel is off because it crashes with Apple Music (see setup.sh). At every
     * start it answers by opening "Display over other apps", where one tap would undo that. So if
     * something covers this page soon after a start, and not because of a tap here, come back once.
     */
    @Override protected void onPause() {
        super.onPause();
        if (leaving || startupPageClosed || SystemClock.elapsedRealtime() > STARTUP_MS) return;
        if (!getSystemService(PowerManager.class).isInteractive()) return;
        startupPageClosed = true;
        startActivity(new Intent(this, HomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    @Override protected void onStop() {
        unregisterReceiver(timeChanged);
        unregisterReceiver(volumeChanged);
        unregisterReceiver(talking);
        audio.unregisterAudioPlaybackCallback(soundChanged);
        ui.removeCallbacks(weatherTask);
        wake(); // Leave no dim brightness on the window for the next app.
        parent = false;
        closePad();
        TopButtons.show(this, calling);
        super.onStop();
    }

    @Override protected void onDestroy() {
        unregisterReceiver(appsChanged);
        unregisterReceiver(refresh);
        net.shutdownNow();
        super.onDestroy();
    }

    /** The Home button always lands on the main page. */
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        closePad();
        closeDrawer();
    }

    @Override public void onBackPressed() {
        // Nothing sits behind a home screen, so never finish.
        if (pad != null) closePad(); else closeDrawer();
    }

    // --- main page ---------------------------------------------------------------

    private View buildHome() {
        LinearLayout page = column();
        page.setPadding(u(56), top(), u(56), u(28));

        LinearLayout header = new LinearLayout(this);
        LinearLayout left = column();
        clock = text(112, Color.WHITE);
        clock.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        clock.setIncludeFontPadding(false);
        date = text(28, 0xFFC4C9D4);
        left.addView(clock);
        left.addView(date);
        left.setOnLongClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            parentsOnly(this::openDrawer);
            return true;
        });
        left.setContentDescription("Clock. Hold for apps and settings.");
        header.addView(left, new LinearLayout.LayoutParams(0, -2, 1));

        LinearLayout right = column();
        right.setPadding(u(20), u(12), u(20), u(12));
        right.setBackground(pressable(Color.TRANSPARENT, 24));
        temperature = text(60, Color.WHITE);
        temperature.setIncludeFontPadding(false);
        temperature.setSingleLine();
        conditions = text(24, 0xFFC4C9D4);
        conditions.setGravity(Gravity.END);
        conditions.setMaxWidth(u(320));
        conditions.setMaxLines(2);
        conditions.setEllipsize(TextUtils.TruncateAt.END);
        right.setGravity(Gravity.END);
        right.addView(temperature, new LinearLayout.LayoutParams(-2, -2));
        right.addView(conditions, new LinearLayout.LayoutParams(-2, -2));
        right.setOnClickListener(v -> parentsOnly(this::askCity));
        header.addView(right, new LinearLayout.LayoutParams(-2, -2));
        page.addView(header, new LinearLayout.LayoutParams(-1, -2));

        tiles = new FrameLayout(this);
        tiles.addOnLayoutChangeListener((v, l, t, rt, b, ol, ot, or, ob) -> {
            if (rt - l != or - ol || b - t != ob - ot) v.post(this::showTiles);
        });
        page.addView(tiles, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(u(portrait ? 600 : 700), u(72));
        at.gravity = Gravity.CENTER_HORIZONTAL;
        page.addView(buildVolume(), at);
        return page;
    }

    private View buildVolume() {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        playPause = new ImageView(this);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(0x33FFFFFF);
        playPause.setBackground(circle);
        playPause.setPadding(u(16), u(16), u(16), u(16));
        playPause.setOnClickListener(v -> {
            int key = playing ? KeyEvent.KEYCODE_MEDIA_PAUSE : KeyEvent.KEYCODE_MEDIA_PLAY;
            audio.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, key));
            audio.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, key));
        });
        LinearLayout.LayoutParams left = new LinearLayout.LayoutParams(u(72), u(72));
        left.setMarginEnd(u(28));
        row.addView(playPause, left);
        ImageView speaker = new ImageView(this);
        speaker.setImageResource(R.drawable.volume);
        row.addView(speaker, new LinearLayout.LayoutParams(u(40), u(40)));
        volume = new SeekBar(this);
        volume.setContentDescription("Volume");
        volume.setMax(audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
        volume.setSplitTrack(false);
        GradientDrawable thumb = new GradientDrawable();
        thumb.setShape(GradientDrawable.OVAL);
        thumb.setColor(Color.WHITE);
        thumb.setSize(u(36), u(36));
        volume.setThumb(thumb);
        volume.setPadding(u(28), 0, u(28), 0);
        volume.setProgressTintList(ColorStateList.valueOf(Color.WHITE));
        volume.setProgressBackgroundTintList(ColorStateList.valueOf(0xFF8A93A8));
        volume.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int level, boolean byUser) {
                if (byUser) audio.setStreamVolume(AudioManager.STREAM_MUSIC, level, 0);
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
        row.addView(volume, new LinearLayout.LayoutParams(0, -1, 1));

        lockButton = new ImageView(this);
        lockButton.setPadding(u(18), u(18), u(18), u(18));
        lockButton.setOnClickListener(v -> lockPressed());
        lockButton.setOnLongClickListener(v -> {
            if (Lock.hasPin(this)) enterPin("The PIN now", pin -> choosePin());
            return true;
        });
        LinearLayout.LayoutParams end = new LinearLayout.LayoutParams(u(72), u(72));
        end.setMarginStart(u(28));
        row.addView(lockButton, end);
        return row;
    }

    // --- parent lock ---------------------------------------------------------------

    private void showLock() {
        boolean on = Lock.on(this);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(on ? 0xFF1A73E8 : 0x33FFFFFF);
        lockButton.setBackground(circle);
        lockButton.setImageResource(on ? R.drawable.lock : R.drawable.unlock);
        lockButton.setContentDescription(on ? "Parent lock is on" : "Parent lock is off");
    }

    private void lockPressed() {
        if (Lock.on(this)) {
            enterPin("Parents' PIN to unlock", pin -> setLock(false));
        } else if (Lock.hasPin(this)) {
            setLock(true);
        } else {
            choosePin();
        }
    }

    private void setLock(boolean on) {
        parent = false;
        Lock.set(this, on);
        Guard.update(this);
        showLock();
        Toast.makeText(this, on ? "Locked. " + kidsApps() : "Unlocked", Toast.LENGTH_LONG).show();
    }

    private String kidsApps() {
        PackageManager pm = getPackageManager();
        List<String> names = new ArrayList<>();
        for (String pkg : Lock.kids(this)) {
            if (pkg.startsWith(CALL)) names.add(pkg.substring(CALL.length()));
            Intent launch = pm.getLaunchIntentForPackage(pkg);
            ResolveInfo ri = launch == null ? null : pm.resolveActivity(launch, 0);
            if (ri != null) names.add(name(ri));
        }
        return names.isEmpty() ? "Every app needs the PIN." : "Open without the PIN: " + TextUtils.join(", ", names);
    }

    private void choosePin() {
        showPad("Choose a PIN for parents", first -> showPad("The same PIN again", second -> {
            if (!first.equals(second)) {
                choosePin();
                Toast.makeText(this, "Those were not the same. Try again.", Toast.LENGTH_LONG).show();
                return;
            }
            closePad();
            Lock.setPin(this, first);
            setLock(true);
        }));
    }

    /** Runs this now, or after the PIN while the lock is on. */
    private void parentsOnly(Runnable what) {
        if (!Lock.on(this) || parent) {
            what.run();
            return;
        }
        enterPin("Parents' PIN", pin -> {
            parent = true;
            ui.removeCallbacks(parentGone);
            ui.postDelayed(parentGone, PARENT_MS);
            what.run();
        });
    }

    private interface Entered {
        void pin(String pin);
    }

    private void enterPin(String title, Entered then) {
        int wait = Lock.wait(this);
        if (wait > 0) {
            Toast.makeText(this, "Too many wrong PINs. Wait " + wait + " seconds.", Toast.LENGTH_LONG).show();
            return;
        }
        showPad(title, pin -> {
            if (Lock.check(this, pin)) {
                closePad();
                then.pin(pin);
            } else if (Lock.wait(this) > 0) {
                closePad();
                enterPin(title, then); // Says how long to wait.
            } else {
                enterPin("Wrong PIN. Try again.", then);
            }
        });
    }

    private void showPad(String title, Entered then) {
        closePad();
        FrameLayout shade = new FrameLayout(this);
        shade.setBackgroundColor(0xF0101420);
        shade.setClickable(true); // Keep touches from reaching the page underneath.
        LinearLayout box = column();
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView heading = text(34, Color.WHITE);
        heading.setText(title);
        box.addView(heading, new LinearLayout.LayoutParams(-2, -2));
        TextView dots = text(48, Color.WHITE);
        dots.setText(dots(0));
        dots.setLetterSpacing(0.4f);
        box.addView(dots, new LinearLayout.LayoutParams(-2, -2));

        StringBuilder typed = new StringBuilder();
        GridLayout keys = new GridLayout(this);
        keys.setColumnCount(3);
        for (String key : new String[] {"1", "2", "3", "4", "5", "6", "7", "8", "9", "Cancel", "0", "Delete"}) {
            boolean digit = key.length() == 1;
            TextView k = text(digit ? 44 : 24, Color.WHITE);
            k.setText(key);
            k.setGravity(Gravity.CENTER);
            k.setBackground(pressable(digit ? 0xFF343B50 : Color.TRANSPARENT, 48));
            k.setOnClickListener(v -> {
                if (key.equals("Cancel")) {
                    closePad();
                    return;
                }
                if (typed.length() == PIN_LENGTH) return; // Already being checked.
                if (digit) typed.append(key);
                else if (typed.length() > 0) typed.setLength(typed.length() - 1);
                dots.setText(dots(typed.length()));
                if (typed.length() == PIN_LENGTH) ui.postDelayed(() -> {
                    if (pad == shade) then.pin(typed.toString());
                }, 120);
            });
            GridLayout.LayoutParams at = new GridLayout.LayoutParams();
            at.width = u(140);
            at.height = u(96);
            at.setMargins(u(10), u(10), u(10), u(10));
            keys.addView(k, at);
        }
        box.addView(keys, new LinearLayout.LayoutParams(-2, -2));
        shade.addView(box, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        pad = shade;
        root.addView(shade, new FrameLayout.LayoutParams(-1, -1));
    }

    private static String dots(int typed) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < PIN_LENGTH; i++) b.append(i < typed ? '●' : '○');
        return b.toString();
    }

    private void closePad() {
        if (pad != null) root.removeView(pad);
        pad = null;
    }

    // --- main page, continued --------------------------------------------------------

    private void showVolume() {
        volume.setProgress(audio.getStreamVolume(AudioManager.STREAM_MUSIC));
    }

    private void showPlayback(List<AudioPlaybackConfiguration> sounds) {
        playing = false;
        for (AudioPlaybackConfiguration sound : sounds) {
            int usage = sound.getAudioAttributes().getUsage();
            playing |= usage == AudioAttributes.USAGE_MEDIA || usage == AudioAttributes.USAGE_UNKNOWN;
        }
        played |= playing;
        playPause.setVisibility(played ? View.VISIBLE : View.GONE);
        playPause.setImageResource(playing ? R.drawable.pause : R.drawable.play);
        playPause.setContentDescription(playing ? "Pause music" : "Play music");
    }

    private void showTime() {
        Date now = new Date();
        Locale l = Locale.getDefault();
        boolean h24 = DateFormat.is24HourFormat(this);
        clock.setText(DateFormat.format(h24 ? "HH:mm" : "h:mm", now));
        date.setText(DateFormat.format(DateFormat.getBestDateTimePattern(l, "EEEEMMMMd"), now));
        if (dimClock != null) dimClock.setText(DateFormat.format(h24 ? "HH:mm" : "h:mm", now));
    }

    // --- idle screen -------------------------------------------------------------

    private View buildDim() {
        FrameLayout d = new FrameLayout(this);
        d.setBackgroundColor(Color.BLACK);
        d.setClickable(true); // swallow the first touch that wakes it, so it doesn't open an app
        dimClock = text(150, 0xFF8894A6);
        dimClock.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        dimClock.setIncludeFontPadding(false);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.CENTER;
        d.addView(dimClock, lp);
        return d;
    }

    private void scheduleIdle() {
        ui.removeCallbacks(idleTask);
        if (!idleClock(this)) return;
        ui.postDelayed(idleTask, IDLE_MS);
    }

    private void enterDim() {
        if (SystemClock.elapsedRealtime() < talkingUntil) {
            scheduleIdle();
            return;
        }
        if (dimmed || drawerOpen() || pad != null) return;
        dimmed = true;
        showTime();
        if (dim != null) dim.setVisibility(View.VISIBLE);
        setBrightness(DIM_BRIGHTNESS);
    }

    private void wake() {
        ui.removeCallbacks(idleTask);
        if (dimmed) {
            dimmed = false;
            if (dim != null) dim.setVisibility(View.GONE);
            setBrightness(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE);
        }
    }

    private void setBrightness(float value) {
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        lp.screenBrightness = value;
        getWindow().setAttributes(lp);
    }

    @Override public void onUserInteraction() {
        super.onUserInteraction();
        wake();
        scheduleIdle();
    }

    static boolean idleClock(Context c) {
        return c.getSharedPreferences("home", MODE_PRIVATE).getBoolean("idleClock", false);
    }

    static void setIdleClock(Context c, boolean on) {
        c.getSharedPreferences("home", MODE_PRIVATE).edit().putBoolean("idleClock", on).commit();
        try { Settings.Secure.putInt(c.getContentResolver(), SCREENSAVER, on ? 0 : 1); } catch (RuntimeException ignored) {}
    }

    private void keepAwakeNoDream() {
        if (!idleClock(this)) {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            wake();
            return;
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        try { Settings.Secure.putInt(getContentResolver(), SCREENSAVER, 0); } catch (RuntimeException ignored) {}
        scheduleIdle();
    }

    /** Lay the chosen apps out in whichever grid gives the biggest icons. */
    private void showTiles() {
        int wide = tiles.getWidth();
        int high = tiles.getHeight();
        if (wide == 0 || high == 0) return; // Runs again once the page has a size.
        tiles.removeAllViews();
        PackageManager pm = getPackageManager();
        List<ResolveInfo> apps = new ArrayList<>();
        for (String pkg : homeApps(this)) {
            Intent launch = pm.getLaunchIntentForPackage(pkg);
            ResolveInfo ri = launch == null ? null : pm.resolveActivity(launch, 0);
            if (ri != null) apps.add(ri);
        }
        List<String> people = contacts(this);
        int count = people.size() + apps.size() + 1; // And "All apps".
        int columns = 1;
        int cell = 0;
        for (int c = 1; c <= count; c++) {
            int rows = (count + c - 1) / c;
            int fits = Math.min(wide / c, high / rows);
            if (fits > cell) {
                cell = fits;
                columns = c;
            }
        }
        if (cell < u(MIN_CELL)) {
            cell = u(MIN_CELL);
            columns = Math.max(1, wide / cell);
        }
        cell = Math.min(cell, u(portrait ? MAX_CELL_PORTRAIT : MAX_CELL));

        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(columns);
        int size = Math.round(cell / scale);
        for (String person : people) {
            GridLayout.LayoutParams at = new GridLayout.LayoutParams();
            at.width = cell;
            at.height = cell;
            grid.addView(person(person, size * 62 / 100, Math.max(20, size / 11)), at);
        }
        for (ResolveInfo ri : apps) {
            GridLayout.LayoutParams at = new GridLayout.LayoutParams();
            at.width = cell;
            at.height = cell;
            grid.addView(tile(ri, size * 62 / 100, Math.max(20, size / 11)), at);
        }
        GridLayout.LayoutParams last = new GridLayout.LayoutParams();
        last.width = cell;
        last.height = cell;
        View all = tile(getDrawable(R.drawable.apps), "All apps", 0.22f, size * 62 / 100, Math.max(20, size / 11));
        all.setOnClickListener(v -> parentsOnly(this::openDrawer));
        grid.addView(all, last);
        FrameLayout centre = new FrameLayout(this);
        centre.addView(grid, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalFadingEdgeEnabled(true); // More below fades out instead of being cut.
        scroll.setFadingEdgeLength(u(60));
        scroll.addView(centre);
        tiles.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
    }

    /** People to call with one tap, by the full name on Meta's contact card. Set over ADB, see Setup. */
    static List<String> contacts(Context c) {
        List<String> people = new ArrayList<>(Arrays.asList(
                c.getSharedPreferences("home", MODE_PRIVATE).getString("contacts", "").split(",")));
        people.remove("");
        return people;
    }

    static void saveContacts(Context c, List<String> people) {
        c.getSharedPreferences("home", MODE_PRIVATE).edit()
                .putString("contacts", TextUtils.join(",", people)).commit();
    }

    static List<String> homeApps(Context c) {
        String saved = c.getSharedPreferences("home", MODE_PRIVATE).getString("apps", FIRST_APPS);
        List<String> apps = new ArrayList<>();
        for (String pkg : saved.split(",")) if (!pkg.isEmpty()) apps.add(pkg);
        return apps;
    }

    static void saveApps(Context c, List<String> apps) {
        c.getSharedPreferences("home", MODE_PRIVATE).edit()
                .putString("apps", TextUtils.join(",", apps)).commit();
    }

    /** Newly installed apps show up here by themselves. Hold an icon to take it off. */
    private void putOnHomePage(String pkg) {
        List<String> apps = homeApps(this);
        if (apps.contains(pkg) || HIDDEN.contains(pkg)
                || getPackageManager().getLaunchIntentForPackage(pkg) == null) return;
        apps.add(pkg);
        saveApps(this, apps);
    }

    /** Holding an icon, here or in the list: on the home page or not, and open to kids or not. */
    private void offerHomePage(ResolveInfo ri) {
        String pkg = ri.activityInfo.packageName;
        List<String> apps = homeApps(this);
        boolean there = apps.contains(pkg);
        boolean kids = Lock.kids(this).contains(pkg);
        new AlertDialog.Builder(this, R.style.Dialog)
                .setTitle(name(ri))
                .setMessage((there ? "Take this off the home page? The app stays installed."
                        : "Show this on the home page?") + "\n\n" + (kids
                        ? "With the parent lock on, this opens without the PIN."
                        : "With the parent lock on, this needs the PIN."))
                .setNeutralButton(kids ? "Ask for the PIN" : "Open without PIN",
                        (d, w) -> Lock.setKids(this, pkg, !kids))
                .setPositiveButton(there ? "Take off" : "Add", (d, w) -> {
                    if (there) apps.remove(pkg); else apps.add(pkg);
                    saveApps(this, apps);
                    showTiles();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    // --- apps and settings ---------------------------------------------------------

    private View buildDrawer() {
        LinearLayout page = column();
        page.setBackgroundResource(R.drawable.background);
        page.setClickable(true); // Keep touches from reaching the page underneath.
        page.setPadding(u(56), top(), u(56), 0);

        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text(40, Color.WHITE);
        title.setText("All apps");
        bar.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        TextView close = text(26, Color.WHITE);
        close.setText("Close");
        close.setPadding(u(32), u(14), u(32), u(14));
        close.setBackground(pressable(0xFF343B50, 32));
        close.setOnClickListener(v -> closeDrawer());
        bar.addView(close);
        page.addView(bar);
        TextView how = text(24, 0xFFC4C9D4);
        how.setText("Hold an app to put it on the home page or take it off.");
        page.addView(how);

        drawerGrid = new GridLayout(this);
        ScrollView scroll = new ScrollView(this);
        scroll.setPadding(0, u(24), 0, u(24));
        scroll.setClipToPadding(false);
        scroll.addView(drawerGrid);
        page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        return page;
    }

    private void fillDrawer() {
        PackageManager pm = getPackageManager();
        Set<String> seen = new HashSet<>(HIDDEN);
        seen.add(getPackageName());
        List<ResolveInfo> apps = new ArrayList<>();
        for (ResolveInfo ri : pm.queryIntentActivities(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) {
            if (seen.add(ri.activityInfo.packageName)) apps.add(ri);
        }
        List<String> pinned = Arrays.asList(PINNED);
        Collections.sort(apps, (a, b) -> {
            int pa = pinned.indexOf(a.activityInfo.packageName);
            int pb = pinned.indexOf(b.activityInfo.packageName);
            if (pa != pb) return pa < 0 ? 1 : pb < 0 ? -1 : pa - pb;
            return name(a).compareToIgnoreCase(name(b));
        });

        int width = getResources().getDisplayMetrics().widthPixels - 2 * u(56);
        int columns = Math.max(2, width / u(190));
        drawerGrid.removeAllViews();
        drawerGrid.setColumnCount(columns);
        for (ResolveInfo ri : apps) {
            GridLayout.LayoutParams at = new GridLayout.LayoutParams();
            at.width = width / columns;
            at.height = u(180);
            drawerGrid.addView(tile(ri, 96, 22), at);
        }
    }

    private boolean drawerOpen() {
        return drawer.getVisibility() == View.VISIBLE;
    }

    private void openDrawer() {
        fillDrawer();
        drawer.setVisibility(View.VISIBLE);
    }

    private void closeDrawer() {
        drawer.setVisibility(View.GONE);
        drawerGrid.removeAllViews();
    }

    // --- app tiles -----------------------------------------------------------------

    private View tile(ResolveInfo ri, int iconSize, int labelSize) {
        View box = tile(icon(ri), name(ri), 0.22f, iconSize, labelSize);
        box.setOnClickListener(v -> {
            String pkg = ri.activityInfo.packageName;
            boolean kids = Lock.kids(this).contains(pkg);
            Runnable go = () -> {
                Guard.allow(!kids); // Only a parent gets this far with the others while the lock is on.
                if (pkg.equals(CALLS)) openCalls(); else open(ri);
            };
            if (kids) go.run(); else parentsOnly(go);
        });
        box.setOnLongClickListener(v -> {
            parentsOnly(() -> offerHomePage(ri));
            return true;
        });
        return box;
    }

    /** A round button that starts a video call. See CallContact. */
    private View person(String name, int iconSize, int labelSize) {
        View box = tile(new Face(name), name, 0.5f, iconSize, labelSize);
        String key = CALL + name;
        box.setContentDescription("Video call " + name);
        box.setOnClickListener(v -> {
            Runnable go = () -> {
                Guard.allow(true); // Until the call starts. CallContact takes it back.
                CallContact.start(this, name);
                openCalls();
            };
            if (Lock.kids(this).contains(key)) go.run(); else parentsOnly(go);
        });
        box.setOnLongClickListener(v -> {
            parentsOnly(() -> {
                boolean kids = Lock.kids(this).contains(key);
                new AlertDialog.Builder(this, R.style.Dialog)
                        .setTitle(name)
                        .setMessage("Take this button off the home page? The contact stays in Messenger.\n\n"
                                + (kids ? "With the parent lock on, this calls without the PIN."
                                : "With the parent lock on, this needs the PIN."))
                        .setNeutralButton(kids ? "Ask for the PIN" : "Call without PIN",
                                (d, w) -> Lock.setKids(this, key, !kids))
                        .setPositiveButton("Take off", (d, w) -> {
                            List<String> people = contacts(this);
                            people.remove(name);
                            saveContacts(this, people);
                            showTiles();
                        })
                        .setNegativeButton("Cancel", null)
                        .show();
            });
            return true;
        });
        return box;
    }

    private View tile(Drawable picture, String name, float round, int iconSize, int labelSize) {
        LinearLayout box = column();
        box.setGravity(Gravity.CENTER);
        ImageView icon = new ImageView(this);
        icon.setImageDrawable(picture);
        // Draw at full size. The default draws at the icon's own small size, then stretches it.
        icon.setScaleType(ImageView.ScaleType.FIT_XY);
        icon.setClipToOutline(true);
        // Darken the icon itself while the tile is pressed.
        icon.setForeground(new RippleDrawable(ColorStateList.valueOf(0x66000000), null,
                new ColorDrawable(Color.WHITE)));
        icon.setDuplicateParentStateEnabled(true);
        icon.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline out) {
                out.setRoundRect(0, 0, v.getWidth(), v.getHeight(), v.getWidth() * round);
            }
        });
        box.addView(icon, new LinearLayout.LayoutParams(u(iconSize), u(iconSize)));
        TextView label = text(labelSize, Color.WHITE);
        label.setText(name);
        label.setGravity(Gravity.CENTER);
        label.setSingleLine();
        label.setEllipsize(TextUtils.TruncateAt.END);
        label.setPadding(u(8), u(iconSize / 8), u(8), 0);
        box.addView(label, new LinearLayout.LayoutParams(-1, -2));
        return box;
    }

    /** The largest icon the app ships: this screen's own density gives a tiny one. */
    private Drawable icon(ResolveInfo ri) {
        PackageManager pm = getPackageManager();
        try {
            Drawable d = pm.getResourcesForApplication(ri.activityInfo.applicationInfo)
                    .getDrawableForDensity(ri.getIconResource(), 640, null);
            if (d != null) return d;
        } catch (Exception e) {
            // Fall through to the standard icon.
        }
        return ri.loadIcon(pm);
    }

    private String name(ResolveInfo ri) {
        String given = NAMES.get(ri.activityInfo.packageName);
        return given != null ? given : ri.loadLabel(getPackageManager()).toString();
    }

    /**
     * Only Meta's own home page may open Contacts, so show that page: it lists the people to call.
     * It keeps starting the screensaver by itself, and Immortal's screensaver then covers it, over
     * and over. So the screensaver is off until this page is back (see onStart).
     */
    private void openCalls() {
        try {
            if (Settings.Secure.getInt(getContentResolver(), SCREENSAVER, 0) == 1) {
                Settings.Secure.putInt(getContentResolver(), SCREENSAVER, 0);
                getSharedPreferences("home", MODE_PRIVATE).edit().putBoolean("saverOff", true).commit();
            }
            leaving = calling = true;
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("portal://launcher/home"))
                    .setPackage("com.facebook.alohaapps.launcher")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            CallContact.homeAfterCall(this);
        } catch (RuntimeException e) {
            leaving = calling = false;
            screensaverBack();
            Toast.makeText(this, "Can't open Messenger. Run setup.sh again.", Toast.LENGTH_LONG).show();
        }
    }

    private void screensaverBack() {
        SharedPreferences mine = getSharedPreferences("home", MODE_PRIVATE);
        if (!mine.getBoolean("saverOff", false)) return;
        Settings.Secure.putInt(getContentResolver(), SCREENSAVER, 1);
        mine.edit().remove("saverOff").apply();
    }

    private void open(ResolveInfo ri) {
        String tunnel = Vpn.tunnel(this, ri.activityInfo.packageName);
        if (tunnel.isEmpty()) {
            start(ri, false);
            return;
        }
        if (Vpn.on()) {
            start(ri, false);
            return;
        }
        Toast.makeText(this, "Connecting the VPN for " + name(ri), Toast.LENGTH_SHORT).show();
        Vpn.up(this, tunnel, ok -> {
            if (!ok) Toast.makeText(this, "The VPN didn't connect. Try it in WireGuard.", Toast.LENGTH_LONG).show();
            start(ri, true);
        });
    }

    /** fresh: its VPN was off meanwhile, so a page it still has open should load again. See WebApp. */
    private void start(ResolveInfo ri, boolean fresh) {
        leaving = true;
        try {
            startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                    .setClassName(ri.activityInfo.packageName, ri.activityInfo.name)
                    .putExtra("fresh", fresh)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED));
        } catch (RuntimeException e) {
            leaving = false;
            Toast.makeText(this, "Can't open " + name(ri), Toast.LENGTH_LONG).show();
        }
    }

    // --- weather ---------------------------------------------------------------------

    private void refreshWeather() {
        ui.removeCallbacks(weatherTask);
        long age = SystemClock.elapsedRealtime() - weatherAt;
        if (weatherAt != 0 && age < REFRESH_MS) {
            ui.postDelayed(weatherTask, REFRESH_MS - age);
            return;
        }
        if (loading) return;
        loading = true;
        int mine = ++request;
        net.execute(() -> {
            Weather.Now now = null;
            try {
                now = Weather.fetch(getApplicationContext());
            } catch (Exception e) {
                android.util.Log.w("PortalHome", "weather: " + e);
            }
            Weather.Now result = now;
            ui.post(() -> {
                if (mine == request && !isDestroyed()) weatherLoaded(result);
            });
        });
    }

    private void weatherLoaded(Weather.Now now) {
        loading = false;
        if (now != null) {
            weather = now;
            weatherAt = SystemClock.elapsedRealtime();
        } else if (SystemClock.elapsedRealtime() - weatherAt > STALE_MS) {
            weather = null;
        }
        showWeather();
        ui.removeCallbacks(weatherTask);
        ui.postDelayed(weatherTask, now != null ? REFRESH_MS : RETRY_MS);
    }

    private void showWeather() {
        if (weather != null) {
            String sky = Weather.describe(weather.code);
            temperature.setText(Weather.emoji(weather.code, weather.day) + " " + Weather.degrees(this, weather.celsius));
            conditions.setText(weather.city.isEmpty() ? sky : sky + " · " + weather.city);
        } else {
            temperature.setText("");
            conditions.setText(loading ? "" : "No weather. Tap to set your city.");
        }
    }

    private void askCity() {
        EditText box = new EditText(new ContextThemeWrapper(this, R.style.Dialog));
        box.setHint("City");
        box.setSingleLine();
        box.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        box.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        FrameLayout pad = new FrameLayout(this);
        pad.setPadding(u(24), u(12), u(24), 0);
        pad.addView(box);
        AlertDialog dialog = new AlertDialog.Builder(this, R.style.Dialog)
                .setTitle("Weather for which city?")
                .setView(pad)
                .setPositiveButton("Search", (d, w) -> findCity(box.getText().toString().trim()))
                .setNegativeButton("Cancel", null)
                .create();
        box.setOnEditorActionListener((v, action, event) -> {
            dialog.dismiss();
            findCity(box.getText().toString().trim());
            return true;
        });
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        dialog.show();
        box.requestFocus();
    }

    private void findCity(String city) {
        if (city.isEmpty()) return;
        net.execute(() -> {
            List<Weather.Place> found = null;
            try {
                found = Weather.search(city);
            } catch (Exception e) {
                android.util.Log.w("PortalHome", "city search: " + e);
            }
            List<Weather.Place> places = found;
            ui.post(() -> pickCity(city, places));
        });
    }

    private void pickCity(String city, List<Weather.Place> places) {
        if (isFinishing() || isDestroyed()) return;
        if (places == null || places.isEmpty()) {
            Toast.makeText(this, places == null ? "Can't reach the weather service"
                    : "No city called " + city, Toast.LENGTH_LONG).show();
            return;
        }
        String[] labels = new String[places.size()];
        for (int i = 0; i < labels.length; i++) labels[i] = places.get(i).label;
        new AlertDialog.Builder(this, R.style.Dialog)
                .setTitle("Choose your city")
                .setItems(labels, (d, which) -> {
                    Weather.save(this, places.get(which));
                    weatherAt = 0;
                    loading = false;
                    refreshWeather();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    // --- small helpers -----------------------------------------------------------------

    private int u(int v) {
        return Math.round(v * scale);
    }

    /** Clear of Meta's 60dp status bar, which swallows touches. */
    private int top() {
        return Math.round(60 * getResources().getDisplayMetrics().density) + u(8);
    }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    /** Ignores the system font size: these are already large, and 1.5x would overflow them. */
    private TextView text(int size, int colour) {
        TextView t = new TextView(this);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, u(size));
        t.setTextColor(colour);
        return t;
    }

    private Drawable pressable(int colour, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(colour);
        shape.setCornerRadius(u(radius));
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(u(radius));
        return new RippleDrawable(ColorStateList.valueOf(0x40FFFFFF), shape, mask);
    }
}
