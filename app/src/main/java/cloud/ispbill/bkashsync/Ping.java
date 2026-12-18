package cloud.ispbill.bkashsync;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.BatteryManager;
import android.os.Build;
import android.os.SystemClock;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Every 15 minutes, even while the phone sleeps (an alarm allowed while idle), the app tells the server it is alive:
 * its bKash numbers (step 2), the phone's model, battery, charging, Wi-Fi or mobile data, and how many SMS wait to be
 * sent. The server watches each number on its own and names the one that stops checking in.
 */
public class Ping extends BroadcastReceiver {
    static final long EVERY_MS = 15 * 60_000L;
    private static final String ACTION = "cloud.ispbill.bkashsync.PING";

    /** The next check-in in 15 minutes (each one sets the next; also set on app open, restart and update). */
    static void schedule(Context c) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        Intent i = new Intent(c, Ping.class).setAction(ACTION);
        PendingIntent pi = PendingIntent.getBroadcast(c, 0, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        long at = SystemClock.elapsedRealtime() + EVERY_MS;
        if (Build.VERSION.SDK_INT >= 23) am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi);
        else am.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi);
    }

    /** Check in now, on its own thread (app open, numbers or link saved). */
    static void soon(Context c) {
        Context app = c.getApplicationContext();
        new Thread(() -> send(app), "ibp-ping").start();
        schedule(app);
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        schedule(context);
        PendingResult done = goAsync();
        Context app = context.getApplicationContext();
        new Thread(() -> {
            try {
                send(app);
                Sender.flush(app); // SMS left from a time without internet go along
            } finally {
                done.finish();
            }
        }, "ibp-ping").start();
    }

    /** @return true when the server answered */
    static boolean send(Context c) {
        String url = pingUrl(Store.url(c));
        if (url.isEmpty()) return false;
        JSONObject body = new JSONObject();
        try {
            JSONArray numbers = new JSONArray();
            for (String n : Store.numbers(c)) numbers.put(n);
            body.put("numbers", numbers)
                    .put("device", (Build.MANUFACTURER + " " + Build.MODEL).trim())
                    .put("app", SmsService.BuildConfigVersion.name(c))
                    .put("network", network(c))
                    .put("queued", Store.queue(c).length());
            BatteryManager bm = c.getSystemService(BatteryManager.class);
            int level = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
            if (level >= 0 && level <= 100) body.put("battery", level);
            if (Build.VERSION.SDK_INT >= 23) body.put("charging", bm.isCharging());
        } catch (Exception ignored) {
        }
        Sender.Result r = Sender.post(url, body);
        boolean ok = r.code >= 200 && r.code < 300;
        Store.setPing(c, ok ? "ok" : r.code == 404 ? "wrong_link" : r.code == 0 ? "offline" : "http_" + r.code);
        return ok;
    }

    private static String network(Context c) {
        try {
            ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
            Network n = cm.getActiveNetwork();
            NetworkCapabilities caps = n == null ? null : cm.getNetworkCapabilities(n);
            if (caps == null) return "other";
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return "wifi";
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) return "mobile";
        } catch (Exception ignored) {
        }
        return "other";
    }

    /** .../api/bkash-sms/{token} → .../api/bkash-sms/{token}/ping */
    static String pingUrl(String url) {
        String base = SmsService.outboxUrl(url);
        return base.isEmpty() ? "" : base.substring(0, base.length() - "/outbox".length()) + "/ping";
    }
}
