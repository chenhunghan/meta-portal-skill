package local.portal.home;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.util.Base64;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/**
 * The parents' PIN. While locked, the home page opens nothing without it except the kids' apps.
 * It keeps children out of the apps; it is not protection against someone with a computer and ADB.
 */
final class Lock {
    private static final int FREE_TRIES = 5;
    private static final long WAIT_MS = 60_000L;
    /** Open without the PIN until a parent changes it, by holding an app's icon. Separate with commas. */
    private static final String FIRST_KIDS = "";

    private Lock() {}

    static boolean hasPin(Context c) {
        return store(c).contains("pin");
    }

    static boolean on(Context c) {
        return hasPin(c) && store(c).getBoolean("locked", false);
    }

    static void set(Context c, boolean locked) {
        store(c).edit().putBoolean("locked", locked).commit(); // Must survive a power cut.
    }

    static void forget(Context c) {
        store(c).edit().clear().commit();
    }

    /** The apps that open without the PIN. Kept apart from the PIN, so forgetting that keeps these. */
    static List<String> kids(Context c) {
        String saved = c.getSharedPreferences("home", Context.MODE_PRIVATE).getString("kids", FIRST_KIDS);
        List<String> apps = new ArrayList<>(Arrays.asList(saved.split(",")));
        apps.remove("");
        return apps;
    }

    static void setKids(Context c, String app, boolean may) {
        List<String> apps = kids(c);
        apps.remove(app);
        if (may) apps.add(app);
        c.getSharedPreferences("home", Context.MODE_PRIVATE).edit()
                .putString("kids", String.join(",", apps)).commit();
    }

    static void setPin(Context c, String pin) {
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        store(c).edit().putString("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
                .putString("pin", hash(pin, salt)).remove("wrong").commit();
    }

    static boolean check(Context c, String pin) {
        SharedPreferences s = store(c);
        byte[] salt = Base64.decode(s.getString("salt", ""), Base64.NO_WRAP);
        boolean right = MessageDigest.isEqual(hash(pin, salt).getBytes(), s.getString("pin", "").getBytes());
        if (right) {
            s.edit().remove("wrong").remove("until").commit();
        } else {
            int wrong = s.getInt("wrong", 0) + 1;
            SharedPreferences.Editor e = s.edit().putInt("wrong", wrong);
            if (wrong % FREE_TRIES == 0) e.putLong("until", SystemClock.elapsedRealtime() + WAIT_MS);
            e.commit();
        }
        return right;
    }

    /** Seconds to wait after too many wrong PINs, or 0. */
    static int wait(Context c) {
        long left = store(c).getLong("until", 0) - SystemClock.elapsedRealtime();
        // This clock starts again at 0 when the Portal restarts, which makes an old wait look long.
        return left <= 0 || left > WAIT_MS ? 0 : (int) (left / 1000) + 1;
    }

    private static String hash(String pin, byte[] salt) {
        try {
            byte[] key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                    .generateSecret(new PBEKeySpec(pin.toCharArray(), salt, 20_000, 256)).getEncoded();
            return Base64.encodeToString(key, Base64.NO_WRAP);
        } catch (java.security.GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static SharedPreferences store(Context c) {
        return c.getSharedPreferences("lock", Context.MODE_PRIVATE);
    }
}
