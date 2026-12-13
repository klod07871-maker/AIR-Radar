package ua.oral.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import org.json.JSONObject;

public class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        try {
            JSONObject cfg = new JSONObject(c.getSharedPreferences(AlertWatchService.PREFS, Context.MODE_PRIVATE).getString("cfg", "{}"));
            if (!cfg.optBoolean("on")) return;
            Intent s = new Intent(c, AlertWatchService.class);
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(s); else c.startService(s);
        } catch (Exception ignored) { }
    }
}
