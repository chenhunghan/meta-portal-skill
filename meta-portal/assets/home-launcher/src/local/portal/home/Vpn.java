package local.portal.home;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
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
 * permission, and "Allow remote control apps" in WireGuard's advanced settings.
 */
final class Vpn {
    private static final String WIREGUARD = "com.wireguard.android";
    private static final String TAILSCALE = "com.tailscale.ipn";
    private static final long LOOK_MS = 300L;
    private static final long WAIT_MS = 10_000L;
    private static final Handler UI = new Handler(Looper.getMainLooper());
    /** Counts the switches, so that a newer one ends the waiting of an older one. */
    private static int turn;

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

    /** Switches the tunnel on and waits until it is there. */
    static void up(Context c, String tunnel, Done done) {
        int mine = ++turn;
        if (running(false)) {
            done.ready(true);
            return;
        }
        saved(c).edit().putString("ours", tunnel).putBoolean("tailscale", running(true)).commit();
        wireguard(c, "SET_TUNNEL_UP", tunnel);
        await(mine, true, done);
    }

    /** Back on the home page: undo what up() did. */
    static void down(Context c) {
        String tunnel = saved(c).getString("ours", "");
        if (tunnel.isEmpty()) return;
        int mine = ++turn;
        boolean tailscale = saved(c).getBoolean("tailscale", false);
        wireguard(c, "SET_TUNNEL_DOWN", tunnel);
        await(mine, false, off -> {
            Log.i("PortalHome", "tunnel off: " + off + ", Tailscale again: " + tailscale);
            if (!off) return; // Tried again the next time the home page opens.
            saved(c).edit().remove("ours").remove("tailscale").commit();
            if (tailscale) c.sendBroadcast(new Intent(TAILSCALE + ".CONNECT_VPN")
                    .setClassName(TAILSCALE, TAILSCALE + ".IPNReceiver")
                    .addFlags(Intent.FLAG_RECEIVER_FOREGROUND));
        });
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
