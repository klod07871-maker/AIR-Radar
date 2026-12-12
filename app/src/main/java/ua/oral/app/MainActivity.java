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

public class MainActivity extends Activity {
    private WebView web;
    private GeolocationPermissions.Callback geoCb;
    private String geoOrigin;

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
        web.setWebViewClient(new WebViewClient());
        web.addJavascriptInterface(new AndroidBridge(), "AndroidBridge");
        createNotificationChannel();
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
        if (geoCb != null) { geoCb.invoke(geoOrigin, r.length > 0 && r[0] == PackageManager.PERMISSION_GRANTED, false); geoCb = null; }
    }

    @Override protected void onSaveInstanceState(Bundle o) { super.onSaveInstanceState(o); web.saveState(o); }

    @Override
    public void onBackPressed() {
        web.evaluateJavascript("(function(){var s=document.querySelector('#tsheet.on')||document.querySelector('#sheet.on');if(s){(window.closeThreat&&document.querySelector('#tsheet.on'))?closeThreat():closeSheet();return 1}if(!document.querySelector('#s-map.on')){go('s-map');return 1}return 0})()",
            v -> { if ("0".equals(v)) MainActivity.super.onBackPressed(); });
    }
}
