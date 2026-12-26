package local.portal.home;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.Collections;

/**
 * Some apps only work through a WireGuard tunnel. Opening one from the home page switches its tunnel
 * on, and the home page switches it off again. Android runs one VPN at a time, so a Tailscale that
 * was connected is cut off meanwhile and connected again afterwards.
 *
 * A tunnel that was already on is not ours, and stays on. Needs WireGuard's "control tunnels"
 * permission, "Allow remote control apps" in WireGuard's advanced settings, and no battery limits for
 * WireGuard: otherwise Android doesn't let it start its VPN once it has been in the background a while.
 */
final class Vpn {
    private static final String WIREGUARD = "com.wireguard.android";
    private static final String TAILSCALE = "com.tailscale.ipn";
    private static final long LOOK_MS = 300L;
    private static final long WAIT_MS = 10_000L;
    private static final Handler UI = new Handler(Looper.getMainLooper());
    /** Counts the switches, so that a newer one ends the waiting of an older one. */
    private static int turn;
    /** Tailscale was told to connect, and may need until then. Counts as connected. */
    private static final long CONNECT_MS = 30_000L;
    private static long connectingUntil;

    /** The tunnel was told to go down and may still look connected. */
    private static boolean lowering;

    interface Done {
        void ready(boolean ok);
    }

    private Vpn() {}

    private static SharedPreferences saved(Context c) {
        return c.getSharedPreferences("vpn", Context.MODE_PRIVATE);
    }

    /** Which tunnel an app needs. An empty name: none. */
    static void set(Context c, String pkg, String tunnel) {
        saved(c).edit().putString("app:" + pkg, tunnel).commit();
    }

    static String tunnel(Context c, String pkg) {
        return saved(c).getString("app:" + pkg, "");
    }

    /** A VPN other than Tailscale is connected. */
    static boolean on() {
        return !lowering && running(false);
    }

    /** Switches the tunnel on and waits until it is there. */
    static void up(Context c, String tunnel, Done done) {
        int mine = ++turn;
        if (lowering) { // Opened again right away: let it go down first, or it would go down later.
            await(mine, false, off -> {
                lowering = false;
                up(c, tunnel, done);
            });
            return;
        }
        if (running(false)) {
            done.ready(true);
            return;
        }
        boolean tailscale = running(true) || SystemClock.elapsedRealtime() < connectingUntil
                || saved(c).getBoolean("tailscale", false); // The last switch back wasn't finished.
        saved(c).edit().putString("ours", tunnel).putBoolean("tailscale", tailscale).commit();
        wireguard(c, "SET_TUNNEL_UP", tunnel);
        await(mine, true, done);
    }

    /** Back on the home page: undo what up() did. */
    static void down(Context c) {
        String tunnel = saved(c).getString("ours", "");
        if (tunnel.isEmpty()) return;
        int mine = ++turn;
        boolean tailscale = saved(c).getBoolean("tailscale", false);
        lowering = true;
        wireguard(c, "SET_TUNNEL_DOWN", tunnel);
        await(mine, false, off -> {
            lowering = false;
            Log.i("PortalHome", "tunnel off: " + off + ", Tailscale again: " + tailscale);
            if (!off) return; // Tried again the next time the home page opens.
            saved(c).edit().remove("ours").remove("tailscale").commit();
            if (!tailscale) return;
            connect(c);
        });
    }

    private static void connect(Context c) {
        connectingUntil = SystemClock.elapsedRealtime() + CONNECT_MS;
        c.sendBroadcast(new Intent(TAILSCALE + ".CONNECT_VPN")
                .setClassName(TAILSCALE, TAILSCALE + ".IPNReceiver")
                .addFlags(Intent.FLAG_RECEIVER_FOREGROUND));
    }

    /**
     * Tailscale doesn't connect by itself after the Portal has restarted. If it was connected when the
     * home page last looked, connect it again, once for each start. The page looks every minute.
     */
    static void remember(Context c) {
        SharedPreferences s = saved(c);
        int boot = Settings.Global.getInt(c.getContentResolver(), Settings.Global.BOOT_COUNT, 0);
        if (s.getInt("boot", -1) != boot) {
            s.edit().putInt("boot", boot).commit();
            if (s.getBoolean("last", false) && s.getString("ours", "").isEmpty()) connect(c);
        } else if (s.getString("ours", "").isEmpty() && SystemClock.elapsedRealtime() > connectingUntil
                && s.getBoolean("last", false) != running(true)) {
            s.edit().putBoolean("last", running(true)).commit();
        }
    }

    private static void wireguard(Context c, String action, String tunnel) {
        c.sendBroadcast(new Intent(WIREGUARD + ".action." + action)
                .setClassName(WIREGUARD, WIREGUARD + ".model.TunnelManager$IntentReceiver")
                .putExtra("tunnel", tunnel).addFlags(Intent.FLAG_RECEIVER_FOREGROUND));
    }

    private static void await(int mine, boolean on, Done done) {
        long end = SystemClock.elapsedRealtime() + WAIT_MS;
        UI.postDelayed(new Runnable() {
            @Override public void run() {
                if (mine != turn) return;
                boolean ok = running(false) == on;
                if (ok || SystemClock.elapsedRealtime() > end) done.ready(ok);
                else UI.postDelayed(this, LOOK_MS);
            }
        }, LOOK_MS);
    }

    /** Is Tailscale's network there, or another VPN's? Tailscale's addresses are 100.64.0.0/10. */
    private static boolean running(boolean tailscale) {
        try {
            for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!n.getName().startsWith("tun") || !n.isUp()) continue;
                for (InetAddress a : Collections.list(n.getInetAddresses())) {
                    if (!(a instanceof Inet4Address)) continue;
                    byte[] b = a.getAddress();
                    if ((b[0] == 100 && (b[1] & 0xC0) == 64) == tailscale) return true;
                }
            }
        } catch (SocketException | NullPointerException e) {
            Log.w("PortalHome", "vpn: " + e);
        }
        return false;
    }
}
