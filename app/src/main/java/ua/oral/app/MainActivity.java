package ua.oral.app;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.webkit.JavascriptInterface;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.webkit.GeolocationPermissions;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.WebResourceRequest;
import android.net.Uri;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Handler;
import android.os.Looper;
import java.util.ArrayList;

public class MainActivity extends Activity {
    private WebView web;
    private GeolocationPermissions.Callback geoCb;
    private android.speech.tts.TextToSpeech tts;
    private boolean ttsReady = false;
    private String ttsPending = null;

    private void speakNow(String text, String lang) {
        if (tts == null) {
            ttsPending = text;
            tts = new android.speech.tts.TextToSpeech(this, status -> {
                if (status != android.speech.tts.TextToSpeech.SUCCESS) return;
                int r = tts.setLanguage(new java.util.Locale("uk", "UA"));
                if (r == android.speech.tts.TextToSpeech.LANG_MISSING_DATA || r == android.speech.tts.TextToSpeech.LANG_NOT_SUPPORTED) {
                    tts.setLanguage(java.util.Locale.getDefault());
                }
                ttsReady = true;
                if (ttsPending != null) { tts.speak(ttsPending, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "oral"); ttsPending = null; }
            });
            return;
        }
        if (ttsReady) {
            tts.setLanguage("en".equals(lang) ? java.util.Locale.ENGLISH : new java.util.Locale("uk", "UA"));
            tts.speak(text, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "oral");
        } else ttsPending = text;
    }

    @Override protected void onResume() { super.onResume(); AlertWatchService.appVisible = true; }
    @Override protected void onPause() { AlertWatchService.appVisible = false; super.onPause(); }

    @Override protected void onDestroy() {
        if (tts != null) { tts.stop(); tts.shutdown(); }
        super.onDestroy();
    }
    private String geoOrigin;
    private final ArrayList<Integer> pendingGeo = new ArrayList<>();

    private void geoResult(int id, Double lat, Double lon, double accOrCode) {
        String js = lat == null ? "window.__geo&&window.__geo(" + id + ",null,null," + (int) accOrCode + ")"
            : "window.__geo&&window.__geo(" + id + "," + lat + "," + lon + "," + accOrCode + ")";
        web.evaluateJavascript(js, null);
    }

    private void doLocate(final int id) {
        final LocationManager lm = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
        Location best = null;
        try {
            for (String pv : new String[]{LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER}) {
                if (!lm.isProviderEnabled(pv)) continue;
                Location l = lm.getLastKnownLocation(pv);
                if (l != null && (best == null || l.getTime() > best.getTime())) best = l;
            }
        } catch (SecurityException e) { geoResult(id, null, null, 1); return; }
        if (best != null && System.currentTimeMillis() - best.getTime() < 120000) {
            geoResult(id, best.getLatitude(), best.getLongitude(), best.getAccuracy()); return;
        }
        final Location fallback = best;
        final boolean[] done = {false};
        final ArrayList<LocationListener> ls = new ArrayList<>();
        final Handler hd = new Handler(Looper.getMainLooper());
        final Runnable finish = () -> {
            if (done[0]) return; done[0] = true;
            for (LocationListener l : ls) { try { lm.removeUpdates(l); } catch (Exception ignored) { } }
            if (fallback != null) geoResult(id, fallback.getLatitude(), fallback.getLongitude(), fallback.getAccuracy());
            else geoResult(id, null, null, 3);
        };
        boolean any = false;
        try {
            for (String pv : new String[]{LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER}) {
                if (!lm.isProviderEnabled(pv)) continue;
                any = true;
                LocationListener l = new LocationListener() {
                    @Override public void onLocationChanged(Location loc) {
                        if (done[0]) return; done[0] = true; hd.removeCallbacksAndMessages(null);
                        for (LocationListener x : ls) { try { lm.removeUpdates(x); } catch (Exception ignored) { } }
                        geoResult(id, loc.getLatitude(), loc.getLongitude(), loc.getAccuracy());
                    }
                    @Override public void onStatusChanged(String p, int st, Bundle e) { }
                    @Override public void onProviderEnabled(String p) { }
                    @Override public void onProviderDisabled(String p) { }
                };
                ls.add(l);
                lm.requestLocationUpdates(pv, 0, 0, l, Looper.getMainLooper());
            }
        } catch (SecurityException e) { geoResult(id, null, null, 1); return; }
        if (!any) { geoResult(id, null, null, 2); return; }
        hd.postDelayed(finish, 15000);
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel("oralua_alerts", "Повітряні тривоги", NotificationManager.IMPORTANCE_HIGH);
            channel.setDescription("Сповіщення про зміну офіційного статусу тривоги у вибраному регіоні");
            NotificationManager manager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            manager.createNotificationChannel(channel);
        }
    }

    private class AndroidBridge {
        @JavascriptInterface public void requestNotificationPermission() {
            runOnUiThread(() -> {
                if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 2);
                }
            });
        }
        @JavascriptInterface public void getLocation(final int id) {
            runOnUiThread(() -> {
                if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED
                    && checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                    pendingGeo.add(id);
                    requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, 3);
                } else doLocate(id);
            });
        }
        @JavascriptInterface public void setWatch(final String json) {
            runOnUiThread(() -> {
                try {
                    getSharedPreferences(AlertWatchService.PREFS, MODE_PRIVATE).edit().putString("cfg", json).apply();
                    boolean on = new org.json.JSONObject(json).optBoolean("on");
                    Intent svc = new Intent(MainActivity.this, AlertWatchService.class);
                    if (on) { if (Build.VERSION.SDK_INT >= 26) startForegroundService(svc); else startService(svc); }
                    else stopService(svc);
                } catch (Exception ignored) { }
            });
        }
        @JavascriptInterface public void openBatterySettings() {
            runOnUiThread(() -> {
                try {
                    Intent i = new Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS);
                    startActivity(i);
                } catch (Exception e) {
                    try { startActivity(new Intent(android.provider.Settings.ACTION_SETTINGS)); } catch (Exception ignored) { }
                }
            });
        }
        @JavascriptInterface public void speak(final String text, final String lang) {
            runOnUiThread(() -> speakNow(text, lang));
        }
        @JavascriptInterface public void share(final String text) {
            runOnUiThread(() -> {
                Intent i = new Intent(Intent.ACTION_SEND);
                i.setType("text/plain"); i.putExtra(Intent.EXTRA_TEXT, text);
                startActivity(Intent.createChooser(i, "OralUA"));
            });
        }
        @JavascriptInterface public void httpGet(final int id, final String url) {
            new Thread(() -> {
                String body = null; int code = 0;
                try {
                    java.net.URL u = new java.net.URL(url);
                    String h = u.getHost();
                    if (!"https".equals(u.getProtocol()) || !(h.equals("mapa.ua") || h.endsWith(".mapa.ua") || h.equals("neptun.in.ua"))) throw new Exception("host");
                    java.net.HttpURLConnection c = (java.net.HttpURLConnection) u.openConnection();
                    c.setConnectTimeout(10000); c.setReadTimeout(15000);
                    c.setRequestProperty("Accept", "application/json");
                    c.setRequestProperty("User-Agent", "OralUA/0.6 (Android)");
                    code = c.getResponseCode();
                    java.io.InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
                    java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                    byte[] buf = new byte[8192]; int n; int tot = 0;
                    while (in != null && (n = in.read(buf)) > 0 && tot < 3000000) { bo.write(buf, 0, n); tot += n; }
                    body = bo.toString("UTF-8");
                } catch (Exception e) { body = null; }
                final String b = body == null ? "null" : org.json.JSONObject.quote(body);
                final int cd = code;
                runOnUiThread(() -> web.evaluateJavascript("window.__nf&&window.__nf(" + id + "," + b + "," + cd + ")", null));
            }).start();
        }
        @JavascriptInterface public void setToken(String token) {
            AlertsSource.setToken(MainActivity.this, token);
        }
        @JavascriptInterface public boolean hasToken() {
            return !AlertsSource.token(MainActivity.this).isEmpty();
        }
        @JavascriptInterface public String tokenStatus() {
            return AlertsSource.status();
        }
        @JavascriptInterface public void getAlerts(final int id) {
            new Thread(() -> {
                String body = null;
                try { body = AlertsSource.get(MainActivity.this); } catch (Exception ignored) { }
                final String b = body == null ? "null" : org.json.JSONObject.quote(body);
                final int code = body == null ? 0 : 200;
                runOnUiThread(() -> web.evaluateJavascript("window.__nf&&window.__nf(" + id + "," + b + "," + code + ")", null));
            }).start();
        }
        @JavascriptInterface public void updateWidget(String data) {
            AirRadarWidgetProvider.updateAll(MainActivity.this, data);
        }
        @JavascriptInterface public void notifyAlert(String title, String message) {
            runOnUiThread(() -> {
                if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return;
                Intent intent = new Intent(MainActivity.this, MainActivity.class);
                PendingIntent pending = PendingIntent.getActivity(MainActivity.this, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0));
                Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    ? new Notification.Builder(MainActivity.this, "oralua_alerts")
                    : new Notification.Builder(MainActivity.this).setPriority(Notification.PRIORITY_HIGH);
                Notification notification = builder.setSmallIcon(android.R.drawable.ic_dialog_alert).setContentTitle(title).setContentText(message).setContentIntent(pending).setAutoCancel(true).build();
                NotificationManager manager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
                manager.notify((int) (System.currentTimeMillis() & 0x7fffffff), notification);
            });
        }
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        web = new WebView(this);
        web.setBackgroundColor(0xFF0A0C0F);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setGeolocationEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(true);
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                String u = r.getUrl().toString();
                if (u.startsWith("file:")) return false;
                try {
                    Intent i = new Intent(u.startsWith("tel:") ? Intent.ACTION_DIAL : Intent.ACTION_VIEW, Uri.parse(u));
                    startActivity(i);
                } catch (Exception ignored) { }
                return true;
            }
        });
        web.addJavascriptInterface(new AndroidBridge(), "AndroidBridge");
        createNotificationChannel();
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 2);
        }
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onGeolocationPermissionsShowPrompt(String origin, GeolocationPermissions.Callback cb) {
                if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                    geoCb = cb; geoOrigin = origin;
                    requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, 1);
                } else cb.invoke(origin, true, false);
            }
        });
        setContentView(web);
        if (b != null) web.restoreState(b); else web.loadUrl("file:///android_asset/index.html");
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] p, int[] r) {
        boolean ok = false;
        for (int g : r) if (g == PackageManager.PERMISSION_GRANTED) ok = true;
        if (code == 1 && geoCb != null) { geoCb.invoke(geoOrigin, ok, false); geoCb = null; }
        if (code == 3) {
            ArrayList<Integer> ids = new ArrayList<>(pendingGeo); pendingGeo.clear();
            for (int id : ids) { if (ok) doLocate(id); else geoResult(id, null, null, 1); }
        }
    }

    @Override protected void onSaveInstanceState(Bundle o) { super.onSaveInstanceState(o); web.saveState(o); }

    @Override
    public void onBackPressed() {
        web.evaluateJavascript("(function(){var s=document.querySelector('#tsheet.on')||document.querySelector('#sheet.on');if(s){(window.closeThreat&&document.querySelector('#tsheet.on'))?closeThreat():closeSheet();return 1}if(!document.querySelector('#s-map.on')){go('s-map');return 1}return 0})()",
            v -> { if ("0".equals(v)) MainActivity.super.onBackPressed(); });
    }
}
