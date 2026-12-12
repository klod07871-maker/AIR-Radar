package ua.oral.app;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.widget.RemoteViews;
import org.json.JSONArray;
import org.json.JSONObject;
import java.text.DateFormat;
import java.util.Date;
import java.util.Locale;

public class AirRadarWidgetProvider extends AppWidgetProvider {
    private static final String PREFS = "air_radar_widget";
    private static final String KEY_DATA = "snapshot";

    public static void updateAll(Context context, String json) {
        try {
            JSONObject obj = new JSONObject(json);
            String img = obj.optString("img", "");
            if (img.length() > 0) {
                byte[] raw = android.util.Base64.decode(img, android.util.Base64.DEFAULT);
                java.io.FileOutputStream fo = new java.io.FileOutputStream(new java.io.File(context.getFilesDir(), "widget_map.png"));
                fo.write(raw); fo.close();
            }
            obj.remove("img");
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_DATA, obj.toString()).apply();
            AppWidgetManager manager = AppWidgetManager.getInstance(context);
            ComponentName component = new ComponentName(context, AirRadarWidgetProvider.class);
            int[] ids = manager.getAppWidgetIds(component);
            if (ids != null && ids.length > 0) new AirRadarWidgetProvider().onUpdate(context, manager, ids);
        } catch (Exception ignored) { }
    }

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String raw = prefs.getString(KEY_DATA, "");
        for (int id : ids) {
            RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.widget_air_radar);
            try {
                java.io.File mf = new java.io.File(context.getFilesDir(), "widget_map.png");
                if (mf.exists()) {
                    android.graphics.Bitmap bm = android.graphics.BitmapFactory.decodeFile(mf.getAbsolutePath());
                    if (bm != null) views.setImageViewBitmap(R.id.widget_map, bm);
                }
                JSONObject data = new JSONObject(raw);
                JSONArray counts = data.optJSONArray("counts");
                StringBuilder sb = new StringBuilder();
                if (counts != null) for (int i = 0; i < counts.length(); i++) {
                    JSONObject c = counts.optJSONObject(i);
                    if (c == null) continue;
                    if (sb.length() > 0) sb.append("  ·  ");
                    sb.append(c.optString("name")).append(' ').append(c.optInt("n"));
                }
                boolean en = "en".equals(data.optString("lang"));
                views.setTextViewText(R.id.widget_threats, sb.length() > 0 ? sb.toString() : (en ? "No threats on the map" : "Загроз на карті немає"));
                boolean stale = data.optBoolean("stale", true);
                int active = data.optInt("active", 0);
                long updatedAt = data.optLong("updatedAt", 0L);
                views.setTextViewText(R.id.widget_status, stale ? "ДАНІ ЗАСТАРІЛІ" : (active > 0 ? "Є АКТИВНІ ТРИВОГИ" : "АКТИВНИХ ТРИВОГ НЕМАЄ"));
                views.setTextViewText(R.id.widget_count, String.valueOf(active));
                views.setTextViewText(R.id.widget_updated, updatedAt > 0
                    ? "Оновлено: " + DateFormat.getTimeInstance(DateFormat.SHORT, Locale.getDefault()).format(new Date(updatedAt))
                    : "Ще не оновлювалося");
                JSONArray regions = data.optJSONArray("regions");
                String first = "Місця не вибрані";
                String second = "";
                if (regions != null && regions.length() > 0) {
                    JSONObject a = regions.optJSONObject(0);
                    if (a != null) first = a.optString("name", "Мій регіон") + (a.optBoolean("alert") ? " · ТРИВОГА" : " · спокійно");
                    if (regions.length() > 1) {
                        JSONObject b = regions.optJSONObject(1);
                        if (b != null) second = b.optString("name", "") + (b.optBoolean("alert") ? " · ТРИВОГА" : " · спокійно");
                    }
                }
                views.setTextViewText(R.id.widget_region1, first);
                views.setTextViewText(R.id.widget_region2, second);
            } catch (Exception ignored) {
                views.setTextViewText(R.id.widget_status, "ВІДКРИЙ ORALUA");
                views.setTextViewText(R.id.widget_count, "—");
                views.setTextViewText(R.id.widget_updated, "Немає збережених даних");
                views.setTextViewText(R.id.widget_region1, "Дані з’являться після синхронізації");
                views.setTextViewText(R.id.widget_region2, "");
            }
            Intent launch = new Intent(context, MainActivity.class);
            PendingIntent pending = PendingIntent.getActivity(context, 0, launch,
                PendingIntent.FLAG_UPDATE_CURRENT | (android.os.Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0));
            views.setOnClickPendingIntent(R.id.widget_root, pending);
            manager.updateAppWidget(id, views);
        }
    }
}