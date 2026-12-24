package local.portal.home;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

/** Current weather from Open-Meteo (no account or key). A national weather service is often more accurate. */
final class Weather {
    static final class Now {
        final int celsius;
        final int code;
        final boolean day;
        final String city;

        Now(int celsius, int code, boolean day, String city) {
            this.celsius = celsius;
            this.code = code;
            this.day = day;
            this.city = city;
        }
    }

    static final class Place {
        final String name;
        final String label;
        final double lat;
        final double lon;

        Place(String name, String label, double lat, double lon) {
            this.name = name;
            this.label = label;
            this.lat = lat;
            this.lon = lon;
        }
    }

    private static final int MAX_BYTES = 256 * 1024;

    private Weather() {}

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("weather", Context.MODE_PRIVATE);
    }

    static void setUnit(Context c, boolean fahrenheit) {
        prefs(c).edit().putBoolean("fahrenheit", fahrenheit).commit();
    }

    static String degrees(Context c, int celsius) {
        return prefs(c).getBoolean("fahrenheit", false) ? Math.round(celsius * 9 / 5f + 32) + "°F" : celsius + "°C";
    }

    /** Uses the network, like search. Call both away from the main thread. */
    static Now fetch(Context c) throws Exception {
        Place p = place(c);
        JSONObject now = get(String.format(Locale.US,
                "https://api.open-meteo.com/v1/forecast?latitude=%.2f&longitude=%.2f"
                        + "&current=temperature_2m,weather_code,is_day&temperature_unit=celsius",
                p.lat, p.lon)).getJSONObject("current");
        return new Now((int) Math.round(now.getDouble("temperature_2m")),
                now.getInt("weather_code"), now.optInt("is_day", 1) == 1, p.name);
    }

    /** The saved place, or a one-time guess from the internet address, which is then saved. */
    private static Place place(Context c) throws Exception {
        SharedPreferences s = prefs(c);
        if (s.contains("lat") && s.contains("lon")) {
            String name = s.getString("name", "");
            return new Place(name, name, s.getFloat("lat", 0), s.getFloat("lon", 0));
        }
        JSONObject j = get("https://ipwho.is/?fields=success,city,latitude,longitude");
        if (!j.optBoolean("success")) throw new IOException("location lookup failed");
        String city = j.optString("city", "");
        Place p = new Place(city, city, j.getDouble("latitude"), j.getDouble("longitude"));
        save(c, p);
        return p;
    }

    static void save(Context c, Place p) {
        prefs(c).edit().putString("name", p.name)
                .putFloat("lat", (float) p.lat).putFloat("lon", (float) p.lon).apply();
    }

    static List<Place> search(String city) throws Exception {
        JSONArray found = get("https://geocoding-api.open-meteo.com/v1/search?count=6&language=en&name="
                + URLEncoder.encode(city, "UTF-8")).optJSONArray("results");
        List<Place> out = new ArrayList<>();
        for (int i = 0; found != null && i < found.length(); i++) {
            JSONObject j = found.getJSONObject(i);
            String name = j.getString("name");
            StringBuilder label = new StringBuilder(name);
            for (String key : new String[] {"admin1", "country"}) {
                String part = j.optString(key, "");
                if (!part.isEmpty() && !part.equals(name)) label.append(", ").append(part);
            }
            out.add(new Place(name, label.toString(), j.getDouble("latitude"), j.getDouble("longitude")));
        }
        return out;
    }

    private static JSONObject get(String url) throws Exception {
        return new JSONObject(text(url));
    }

    private static String text(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(8000);
        try {
            if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            try (InputStream in = c.getInputStream()) {
                for (int n; (n = in.read(buf)) > 0; ) {
                    out.write(buf, 0, n);
                    if (out.size() > MAX_BYTES) throw new IOException("reply too large");
                }
            }
            return out.toString("UTF-8");
        } finally {
            c.disconnect();
        }
    }

    /** Emoji for a WMO weather code. */
    static String emoji(int code, boolean day) {
        if (code == 0) return day ? "☀️" : "🌙";
        if (code <= 2) return day ? "🌤️" : "☁️";
        if (code == 3) return "☁️";
        if (code <= 48) return "🌫️";
        if (code <= 67) return "🌧️";
        if (code <= 77) return "🌨️";
        if (code <= 82) return "🌧️";
        if (code <= 86) return "🌨️";
        return "⛈️";
    }

    static String describe(int code) {
        if (code == 0) return "Clear";
        if (code <= 2) return "Partly cloudy";
        if (code == 3) return "Cloudy";
        if (code <= 48) return "Fog";
        if (code <= 57) return "Drizzle";
        if (code <= 67) return "Rain";
        if (code <= 77) return "Snow";
        if (code <= 82) return "Showers";
        if (code <= 86) return "Snow showers";
        return "Thunderstorm";
    }
}
