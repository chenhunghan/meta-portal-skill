package local.portal.home;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.wifi.WifiManager;
import android.util.Log;
import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MulticastSocket;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Makes the Portal show up as a TV in the YouTube app on phones in the same Wi-Fi. Phones ask "any
 * TVs here?" (SSDP) and then ask the TV to open YouTube (DIAL, http://www.dial-multiscreen.org),
 * with a code that connects the two. This opens our YouTube app (../web-app) with that code. The
 * phone and YouTube do the rest between them.
 *
 * It answers only devices in the home network, and it can only open YouTube, with that code.
 */
final class Dial {
    private static final String TAG = "PortalHome";
    private static final String YOUTUBE = "local.portal.web.youtube";
    private static final String NAME = "Portal";
    private static final String SERVICE = "urn:dial-multiscreen-org:service:dial:1";
    private static final int PORT = 56790;
    private static final int MOST_BYTES = 8_192;
    private static final long RETRY_MS = 10_000L;
    private static boolean running;

    private final Context app;
    private final String id;
    private final ExecutorService answers = Executors.newFixedThreadPool(4);

    private Dial(Context c) {
        app = c.getApplicationContext();
        android.content.SharedPreferences mine = app.getSharedPreferences("home", Context.MODE_PRIVATE);
        String saved = mine.getString("dial", null);
        if (saved == null) mine.edit().putString("dial", saved = UUID.randomUUID().toString()).apply();
        id = saved;
    }

    static void start(Context c) {
        if (running) return;
        running = true;
        Dial d = new Dial(c);
        // Without this, the Wi-Fi chip drops the phones' questions to save power.
        WifiManager.MulticastLock hear = d.app.getSystemService(WifiManager.class).createMulticastLock("PortalHome:tv");
        hear.setReferenceCounted(false);
        hear.acquire();
        new Thread(() -> forever(d::hearQuestions), "tv-search").start();
        new Thread(() -> forever(d::serve), "tv-server").start();
    }

    private interface Job {
        void run() throws IOException;
    }

    /** The network goes away and comes back, for example at a start. */
    private static void forever(Job job) {
        while (true) {
            try {
                job.run();
            } catch (IOException | RuntimeException e) {
                Log.i(TAG, "tv: " + e);
            }
            try {
                Thread.sleep(RETRY_MS);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    /** With the parent lock on, the Portal is no TV, unless YouTube opens without the PIN. */
    private boolean available() {
        try {
            app.getPackageManager().getPackageInfo(YOUTUBE, 0);
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
        return !Lock.on(app) || Lock.kids(app).contains(YOUTUBE);
    }

    // --- "any TVs here?" ---------------------------------------------------------------

    private void hearQuestions() throws IOException {
        InetAddress group = InetAddress.getByName("239.255.255.250");
        NetworkInterface wifi = NetworkInterface.getByName("wlan0");
        if (wifi == null || Collections.list(wifi.getInetAddresses()).isEmpty()) throw new IOException("no Wi-Fi yet");
        try (MulticastSocket in = new MulticastSocket(null)) {
            in.setReuseAddress(true);
            in.bind(new InetSocketAddress(1900));
            in.joinGroup(new InetSocketAddress(group, 1900), wifi);
            in.setSoTimeout(60_000);
            byte[] b = new byte[2_048];
            String joined = addresses(wifi);
            while (true) {
                DatagramPacket p = new DatagramPacket(b, b.length);
                try {
                    in.receive(p);
                } catch (java.net.SocketTimeoutException e) {
                    // Another network has other addresses, and this has to join again there.
                    NetworkInterface now = NetworkInterface.getByName("wlan0");
                    if (now == null || !addresses(now).equals(joined)) return;
                    continue;
                }
                String q = new String(p.getData(), 0, p.getLength(), StandardCharsets.US_ASCII);
                if (!q.startsWith("M-SEARCH") || !q.contains(SERVICE) && !q.contains("ssdp:all")) continue;
                if (home(p.getAddress()) && available()) answer(p);
            }
        }
    }

    private static String addresses(NetworkInterface n) {
        return Collections.list(n.getInetAddresses()).toString();
    }

    private void answer(DatagramPacket question) {
        try (DatagramSocket out = new DatagramSocket()) {
            out.connect(question.getSocketAddress()); // Picks our address on the phone's network.
            byte[] a = ("HTTP/1.1 200 OK\r\nCACHE-CONTROL: max-age=1800\r\nEXT:\r\n"
                    + "LOCATION: http://" + out.getLocalAddress().getHostAddress() + ":" + PORT + "/dd.xml\r\n"
                    + "SERVER: Android/9 UPnP/1.1 PortalHome/1.0\r\nST: " + SERVICE + "\r\n"
                    + "USN: uuid:" + id + "::" + SERVICE + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII);
            out.send(new DatagramPacket(a, a.length));
        } catch (IOException e) {
            Log.i(TAG, "tv answer: " + e);
        }
    }

    private static boolean home(InetAddress a) {
        return a.isSiteLocalAddress() || a.isLinkLocalAddress();
    }

    // --- "open YouTube" ------------------------------------------------------------------

    private void serve() throws IOException {
        try (ServerSocket s = new ServerSocket()) {
            s.setReuseAddress(true);
            s.bind(new InetSocketAddress(PORT));
            while (true) {
                Socket phone = s.accept();
                answers.execute(() -> {
                    try (Socket p = phone) {
                        p.setSoTimeout(5_000);
                        if (home(p.getInetAddress())) reply(p);
                    } catch (IOException | RuntimeException e) {
                        Log.i(TAG, "tv request: " + e);
                    }
                });
            }
        }
    }

    private void reply(Socket phone) throws IOException {
        InputStream in = new BufferedInputStream(phone.getInputStream());
        String[] request = line(in).split(" ");
        int length = 0;
        boolean fromPage = false;
        for (String h = line(in); !h.isEmpty(); h = line(in)) {
            String low = h.toLowerCase(Locale.ROOT);
            if (low.startsWith("content-length:")) length = Integer.parseInt(low.substring(15).trim());
            if (low.startsWith("origin:")) fromPage = !low.matches("origin: *(https://www\\.youtube\\.com|package:.*)");
        }
        if (request.length < 2 || length < 0 || length > MOST_BYTES) {
            send(phone, "400 Bad Request", "", "");
            return;
        }
        String what = request[0] + " " + request[1];
        String here = "http://" + phone.getLocalAddress().getHostAddress() + ":" + PORT;
        if (fromPage || !available()) { // A web page in someone's browser must not open things here.
            send(phone, "403 Forbidden", "", "");
        } else if (what.equals("GET /dd.xml")) {
            send(phone, "200 OK", "Application-URL: " + here + "/apps/\r\n", "<?xml version=\"1.0\"?>"
                    + "<root xmlns=\"urn:schemas-upnp-org:device-1-0\"><specVersion><major>1</major><minor>0</minor>"
                    + "</specVersion><device><deviceType>urn:schemas-upnp-org:device:tvdevice:1</deviceType>"
                    + "<friendlyName>" + NAME + "</friendlyName><manufacturer>Portal Home</manufacturer>"
                    + "<modelName>" + NAME + "</modelName><UDN>uuid:" + id + "</UDN></device></root>");
        } else if (what.matches("GET /apps/YouTube([?].*)?")) {
            send(phone, "200 OK", "", "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                    + "<service xmlns=\"urn:dial-multiscreen-org:schemas:dial\" dialVer=\"1.7\"><name>YouTube</name>"
                    + "<options allowStop=\"false\"/><state>stopped</state></service>");
        } else if (what.matches("POST /apps/YouTube([?].*)?")) {
            byte[] body = new byte[length];
            for (int n = 0, r; n < length; n += r) {
                if ((r = in.read(body, n, length - n)) < 0) throw new IOException("cut short");
            }
            open(new String(body, StandardCharsets.US_ASCII));
            send(phone, "201 Created", "LOCATION: " + here + "/apps/YouTube/run\r\n", "");
        } else {
            send(phone, "404 Not Found", "", "");
        }
    }

    /** Passes on only what YouTube needs to connect the phone and to start its video. */
    private void open(String body) {
        StringBuilder query = new StringBuilder();
        for (String part : body.trim().split("&")) {
            if (!part.matches("(pairingCode|theme|v|t|launch|list)=[A-Za-z0-9_.%-]{1,300}")) continue;
            query.append(query.length() == 0 ? "" : "&").append(part);
        }
        Log.i(TAG, "tv: a phone opens YouTube");
        Intent i = new Intent().setClassName(YOUTUBE, "local.portal.web.WebApp")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (query.length() > 0) i.putExtra("query", query.toString());
        Screen.wake(app);
        app.startActivity(i);
    }

    private static String line(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        for (int c = in.read(); c != '\n'; c = in.read()) {
            if (c < 0 || b.size() > MOST_BYTES) throw new IOException("not a request");
            if (c != '\r') b.write(c);
        }
        return b.toString("US-ASCII");
    }

    private static void send(Socket to, String status, String headers, String xml) throws IOException {
        byte[] b = xml.getBytes(StandardCharsets.UTF_8);
        to.getOutputStream().write(("HTTP/1.1 " + status + "\r\n" + headers + "Content-Type: text/xml; charset=utf-8\r\n"
                + "Content-Length: " + b.length + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        to.getOutputStream().write(b);
        to.getOutputStream().flush();
    }
}
