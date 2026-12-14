package ua.oral.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.speech.tts.TextToSpeech;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;

/** Polls the NEPTUN alerts feed in the background and notifies when a watched district changes state. */
public class AlertWatchService extends Service {
    static final String PREFS = "oralua_watch";
    static volatile boolean appVisible = false;

    private volatile boolean running = false;
    private Thread worker;
    private TextToSpeech tts;
    private boolean ttsReady = false;

    static String norm(String s) {
        if (s == null) return "";
        return s.toLowerCase(new Locale("uk"))
            .replaceAll("(область|обл\\.?|район|district|oblast)", "")
            .replaceAll("[^\\p{L}\\p{N}]", "");
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        ensureChannels(this);
        Notification n = ongoing();
        try {
            if (Build.VERSION.SDK_INT >= 34) startForeground(7, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            else startForeground(7, n);
        } catch (Exception e) { stopSelf(); return START_NOT_STICKY; }
        if (!running) {
            running = true;
            worker = new Thread(this::loop);
            worker.start();
        }
        return START_STICKY;
    }

    @Override public void onDestroy() {
        running = false;
        if (worker != null) worker.interrupt();
        if (tts != null) { try { tts.shutdown(); } catch (Exception ignored) { } }
        super.onDestroy();
    }

    static void ensureChannels(Context c) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager m = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        m.createNotificationChannel(new NotificationChannel("oralua_alerts", "Повітряні тривоги", NotificationManager.IMPORTANCE_HIGH));
        m.createNotificationChannel(new NotificationChannel("oralua_watch", "Фоновий моніторинг", NotificationManager.IMPORTANCE_MIN));
    }

    private PendingIntent openApp() {
        Intent i = new Intent(this, MainActivity.class);
        return PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0));
    }

    private Notification ongoing() {
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, "oralua_watch") : new Notification.Builder(this);
        return b.setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle("OralUA")
            .setContentText("Стежу за тривогами у фоні")
            .setContentIntent(openApp()).setOngoing(true).build();
    }

    private String http(String u) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(u).openConnection();
        c.setConnectTimeout(10000); c.setReadTimeout(15000);
        c.setRequestProperty("Accept", "application/json");
        c.setRequestProperty("User-Agent", "OralUA/4.0 (Android)");
        InputStream in = c.getInputStream();
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[8192]; int n; int tot = 0;
        while ((n = in.read(buf)) > 0 && tot < 3000000) { bo.write(buf, 0, n); tot += n; }
        return bo.toString("UTF-8");
    }

    /** alerts.in.ua through our proxy, NEPTUN as backup. */
    private JSONObject alerts() throws Exception {
        try {
            JSONObject j = new JSONObject(http("https://oralua-proxy.netlify.app/alerts"));
            if (j.has("oblasts") && j.has("raions")) return j;
        } catch (Exception ignored) { }
        return new JSONObject(http("https://neptun.in.ua/api/v1/alerts"));
    }

    private void loop() {
        Map<String, Boolean> last = new HashMap<>();
        while (running) {
            try {
                SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
                JSONObject cfg = new JSONObject(sp.getString("cfg", "{}"));
                if (!cfg.optBoolean("on")) { stopSelf(); return; }
                JSONObject j = alerts();
                JSONArray raions = j.getJSONArray("raions"), obl = j.getJSONArray("oblasts");
                HashSet<String> oblSet = new HashSet<>();
                for (int i = 0; i < obl.length(); i++) {
                    JSONObject o = obl.getJSONObject(i);
                    String nm = o.optString("name", ""); String ob = o.optString("oblast", "");
                    oblSet.add(norm(nm.isEmpty() ? ob : nm)); oblSet.add(norm(ob));
                }
                JSONArray items = cfg.getJSONArray("items");
                for (int i = 0; i < items.length(); i++) {
                    JSONObject it = items.getJSONObject(i);
                    String id = it.getString("id"), un = it.optString("n");
                    HashSet<String> on = new HashSet<>();
                    JSONArray oa = it.optJSONArray("on");
                    if (oa != null) for (int k = 0; k < oa.length(); k++) on.add(oa.getString(k));
                    boolean al = false;
                    for (String s : on) if (oblSet.contains(s)) { al = true; break; }
                    if (!al) {
                        for (int r = 0; r < raions.length() && !al; r++) {
                            JSONObject ri = raions.getJSONObject(r);
                            if (!norm(ri.optString("name")).equals(un)) continue;
                            String ro = ri.optString("oblast", "");
                            if (ro.isEmpty() || on.contains(norm(ro))) al = true;
                        }
                    }
                    Boolean was = last.get(id);
                    last.put(id, al);
                    if (was != null && was != al && !appVisible) {
                        if (al && cfg.optBoolean("alert")) notifyChange(true, it, cfg);
                        if (!al && cfg.optBoolean("clear")) notifyChange(false, it, cfg);
                    }
                }
            } catch (InterruptedException e) {
                return;
            } catch (Exception ignored) { }
            try { Thread.sleep(20000); } catch (InterruptedException e) { return; }
        }
    }

    private void notifyChange(boolean alert, JSONObject it, JSONObject cfg) {
        try {
            String title = (alert ? cfg.optString("tA") : cfg.optString("tC")) + ": " + it.optString("label");
            Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, "oralua_alerts")
                : new Notification.Builder(this).setPriority(Notification.PRIORITY_HIGH).setDefaults(Notification.DEFAULT_ALL);
            Notification n = b.setSmallIcon(android.R.drawable.ic_dialog_alert).setContentTitle(title)
                .setContentText(it.optString("u")).setContentIntent(openApp()).setAutoCancel(true).build();
            ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).notify((int) (System.currentTimeMillis() & 0x7fffffff), n);
            if (cfg.optBoolean("voice")) speak(alert ? cfg.optString("vA") : cfg.optString("vC"), cfg.optString("lang"));
        } catch (Exception ignored) { }
    }

    private void speak(final String text, final String lang) {
        final Locale loc = "en".equals(lang) ? Locale.ENGLISH : new Locale("uk", "UA");
        if (tts == null) {
            tts = new TextToSpeech(this, status -> {
                if (status != TextToSpeech.SUCCESS) return;
                ttsReady = true;
                tts.setLanguage(loc);
                tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "oral");
            });
        } else if (ttsReady) {
            tts.setLanguage(loc);
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "oral");
        }
    }
}
