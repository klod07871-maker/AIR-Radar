package ua.oral.app;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Alerts for both the screen and the background service. With the user's own token they come from
 * alerts.in.ua, otherwise (or on any error) from NEPTUN. One shared cache keeps the app at
 * about 3 requests a minute, far below the alerts.in.ua limit.
 */
final class AlertsSource {
    private static final String PREFS = "oralua_token";
    private static String cached;
    private static long cachedAt;
    private static String lastModified;
    private static String converted;
    private static long pausedUntil;
    private static volatile String status = "";

    static void setToken(Context c, String token) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("t", token == null ? "" : token.trim()).apply();
        synchronized (AlertsSource.class) { cached = null; lastModified = null; converted = null; pausedUntil = 0; status = ""; }
    }

    static String token(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("t", "");
    }

    /** "", "ok" or an error code ("401", "429", "net") of the last alerts.in.ua request. */
    static String status() { return status; }

    static synchronized String get(Context c) throws Exception {
        long now = System.currentTimeMillis();
        if (cached != null && now - cachedAt < 19000) return cached;
        String token = token(c);
        String body = null;
        if (!token.isEmpty() && now >= pausedUntil) {
            try { body = official(token); } catch (Exception e) { status = "net"; }
        }
        if (body == null) body = neptun();
        cached = body;
        cachedAt = now;
        return body;
    }

    private static String read(HttpURLConnection c) throws Exception {
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (out.size() > 3000000) throw new Exception("too big");
            }
            return out.toString("UTF-8");
        }
    }

    private static HttpURLConnection open(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(4000);
        c.setReadTimeout(5000);
        c.setRequestProperty("Accept", "application/json");
        c.setRequestProperty("User-Agent", "OralUA/4.3 (Android)");
        return c;
    }

    private static String official(String token) throws Exception {
        HttpURLConnection c = open("https://api.alerts.in.ua/v1/alerts/active.json");
        c.setInstanceFollowRedirects(false);
        c.setRequestProperty("Authorization", "Bearer " + token);
        if (converted != null && lastModified != null) c.setRequestProperty("If-Modified-Since", lastModified);
        int code = c.getResponseCode();
        if (code == 304 && converted != null) { status = "ok"; return converted; }
        if (code != 200) {
            status = String.valueOf(code);
            // do not hammer the server with a bad token or over the limit
            if (code == 401 || code == 403 || code == 429) pausedUntil = System.currentTimeMillis() + 60000;
            return null;
        }
        converted = convert(new JSONObject(read(c)).getJSONArray("alerts"));
        lastModified = c.getHeaderField("Last-Modified");
        status = "ok";
        return converted;
    }

    private static String neptun() throws Exception {
        HttpURLConnection c = open("https://neptun.in.ua/api/v1/alerts");
        JSONObject j = new JSONObject(read(c));
        j.getJSONArray("oblasts");
        j.getJSONArray("raions");
        j.put("src", "NEPTUN");
        return j.toString();
    }

    private static String name(JSONObject a, String key) {
        String v = a.isNull(key) ? "" : a.optString(key, "");
        return v.replace('ʼ', '’').replace("Автономна Республіка Крим", "АР Крим");
    }

    private static void put(Map<String, JSONObject> map, String key, JSONObject item) {
        JSONObject old = map.get(key);
        if (old == null || "yellow".equals(old.optString("level"))) map.put(key, item);
    }

    private static String convert(JSONArray alerts) throws Exception {
        Map<String, JSONObject> oblasts = new LinkedHashMap<>(), raions = new LinkedHashMap<>();
        for (int i = 0; i < alerts.length(); i++) {
            JSONObject a = alerts.getJSONObject(i);
            if (!"air_raid".equals(a.optString("alert_type")) || !a.isNull("finished_at")) continue;
            String type = a.optString("location_type"), uid = a.optString("location_uid");
            String title = name(a, "location_title"), oblast = name(a, "location_oblast");
            JSONObject item = new JSONObject()
                .put("since", a.optString("started_at"))
                .put("level", "yellow".equals(a.optString("alert_level")) ? "yellow" : "red");
            if ("oblast".equals(type) || "30".equals(uid) || "31".equals(uid)) {
                put(oblasts, title, item.put("name", title).put("oblast", title));
            } else {
                // hromada and city alerts are shown on their district: better to over-warn
                String raion = "raion".equals(type) ? title : name(a, "location_raion");
                if (!raion.isEmpty()) put(raions, oblast + "|" + raion, item.put("name", raion).put("oblast", oblast));
            }
        }
        return new JSONObject()
            .put("src", "alerts.in.ua")
            .put("oblasts", new JSONArray(oblasts.values()))
            .put("raions", new JSONArray(raions.values()))
            .toString();
    }
}
