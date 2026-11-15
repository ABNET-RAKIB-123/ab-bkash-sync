package cloud.ispbill.bkashsync;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.telephony.SmsManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Scanner;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Sends the website's SMS to clients from the SIM chosen in the app (Settings → SMS → Provider "Phone SIM" on the
 * website). Runs as a foreground service with a notification, so Android does not stop it: every minute it asks the
 * server what to send, sends each one from the SIM with the gap the website asks for, and reports sent or failed.
 */
public class SmsService extends Service {
    private static final String CHANNEL = "sms_gateway";
    private static final int NOTE_ID = 7;
    private static final long EVERY_MS = 60_000;

    private volatile boolean running;
    private Thread worker;

    static void start(Context c) {
        Intent i = new Intent(c, SmsService.class);
        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
        else c.startService(i);
    }

    static void stop(Context c) {
        c.stopService(new Intent(c, SmsService.class));
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!Store.smsOn(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        Notification n = note("ক্লায়েন্টদের SMS এই ফোনের সিম থেকে যাচ্ছে");
        if (Build.VERSION.SDK_INT >= 34) startForeground(NOTE_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        else startForeground(NOTE_ID, n);
        if (worker == null || !worker.isAlive()) {
            running = true;
            worker = new Thread(this::loop, "sms-gateway");
            worker.start();
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        if (worker != null) worker.interrupt();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    /**
     * The CPU is kept awake while the gateway is on: with the screen off the phone sleeps, and a sleeping phone does not
     * count the minute down (it asked the server only every few minutes). The phone stays on the charger anyway.
     */
    private void loop() {
        PowerManager.WakeLock lock = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ibp:sms");
        lock.setReferenceCounted(false);
        lock.acquire();
        try {
            work();
        } finally {
            if (lock.isHeld()) lock.release();
        }
    }

    private void work() {
        while (running) {
            long started = System.currentTimeMillis();
            try {
                round();
            } catch (InterruptedException e) {
                break;
            } catch (Exception e) {
                Store.log(this, "SMS: " + e.getMessage());
            }
            try {
                Thread.sleep(Math.max(5_000, EVERY_MS - (System.currentTimeMillis() - started)));
            } catch (InterruptedException e) {
                break;
            }
        }
    }

    /** One minute's work: ask, send each with the gap, report each. */
    private void round() throws Exception {
        String base = outboxUrl(Store.url(this));
        if (base.isEmpty()) {
            Store.setSmsServer(this, "no_link");
            return;
        }
        int subId = Store.smsSim(this);
        String sim = Store.smsSimLabel(this);
        String app = BuildConfigVersion.name(this);
        Sender.Result r = get(base + "?sim=" + URLEncoder.encode(sim, "UTF-8") + "&app=" + URLEncoder.encode(app, "UTF-8"));
        if (r.code == 404) {
            Store.setSmsServer(this, "wrong_link");
            return;
        }
        if (r.code < 200 || r.code >= 300) {
            Store.setSmsServer(this, "offline");
            return;
        }
        JSONObject res = new JSONObject(r.body);
        if (!res.optBoolean("enabled")) {
            Store.setSmsServer(this, "off");
            return;
        }
        Store.setSmsServer(this, "ok");
        JSONArray list = res.optJSONArray("messages");
        int gap = Math.max(2, res.optInt("gap", 6));
        if (list == null) return;
        for (int i = 0; i < list.length() && running; i++) {
            JSONObject m = list.getJSONObject(i);
            String error = send(subId, m.optString("to"), m.optString("text"));
            JSONObject one = new JSONObject().put("id", m.optLong("id")).put("ok", error == null).put("sim", sim);
            if (error != null) one.put("error", error);
            Sender.post(base, new JSONObject().put("results", new JSONArray().put(one)));
            Store.countSms(this, error == null);
            Store.log(this, error == null ? "SMS sent to " + m.optString("to") : "SMS to " + m.optString("to") + " failed: " + error);
            updateNote();
            if (i < list.length() - 1) Thread.sleep(gap * 1000L);
        }
    }

    /** @return null when the SIM sent every part, else why not */
    private String send(int subId, String to, String text) throws InterruptedException {
        if (to.isEmpty() || text.isEmpty()) return "no number or text";
        SmsManager sms;
        try {
            if (Build.VERSION.SDK_INT >= 31) sms = getSystemService(SmsManager.class).createForSubscriptionId(subId);
            else sms = subId >= 0 ? SmsManager.getSmsManagerForSubscriptionId(subId) : SmsManager.getDefault();
        } catch (Exception e) {
            return "SIM not found";
        }
        ArrayList<String> parts = sms.divideMessage(text);
        String action = getPackageName() + ".SMS_SENT." + System.nanoTime();
        CountDownLatch done = new CountDownLatch(parts.size());
        AtomicInteger fail = new AtomicInteger(Integer.MIN_VALUE);
        BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (getResultCode() != android.app.Activity.RESULT_OK) fail.set(getResultCode());
                done.countDown();
            }
        };
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(receiver, new IntentFilter(action), Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(receiver, new IntentFilter(action));
        try {
            ArrayList<PendingIntent> sent = new ArrayList<>();
            for (int i = 0; i < parts.size(); i++) {
                Intent in = new Intent(action).setPackage(getPackageName());
                sent.add(PendingIntent.getBroadcast(this, i, in, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_ONE_SHOT));
            }
            try {
                if (parts.size() == 1) sms.sendTextMessage(to, null, text, sent.get(0), null);
                else sms.sendMultipartTextMessage(to, null, parts, sent, null);
            } catch (SecurityException e) {
                return "no permission to send SMS";
            } catch (Exception e) {
                return "could not send: " + e.getMessage();
            }
            if (!done.await(90, TimeUnit.SECONDS)) return "no answer from the SIM";
            return fail.get() == Integer.MIN_VALUE ? null : reason(fail.get());
        } finally {
            try {
                unregisterReceiver(receiver);
            } catch (Exception ignored) {
            }
        }
    }

    private static String reason(int code) {
        switch (code) {
            case SmsManager.RESULT_ERROR_GENERIC_FAILURE: return "generic failure (balance or operator)";
            case SmsManager.RESULT_ERROR_NO_SERVICE: return "no network";
            case SmsManager.RESULT_ERROR_RADIO_OFF: return "airplane mode / radio off";
            case SmsManager.RESULT_ERROR_NULL_PDU: return "bad message";
            case 124: return "the operator refused it (no balance or SMS pack on this SIM?)";
            case 102: return "the network refused it";
            case 120: return "no SIM";
            case 122: return "SMS is barred on this SIM";
            default: return "error " + code;
        }
    }

    /** .../api/bkash-sms/{token} → .../api/bkash-sms/{token}/outbox */
    static String outboxUrl(String url) {
        String u = url.trim();
        int q = u.indexOf('?');
        if (q >= 0) u = u.substring(0, q);
        while (u.endsWith("/")) u = u.substring(0, u.length() - 1);
        return u.isEmpty() ? "" : u + "/outbox";
    }

    private static Sender.Result get(String url) {
        HttpURLConnection con = null;
        try {
            con = (HttpURLConnection) new URL(url).openConnection();
            con.setConnectTimeout(15_000);
            con.setReadTimeout(20_000);
            con.setRequestProperty("Accept", "application/json");
            int code = con.getResponseCode();
            InputStream in = code < 400 ? con.getInputStream() : con.getErrorStream();
            String body = "";
            if (in != null) {
                try (Scanner s = new Scanner(in, "UTF-8").useDelimiter("\\A")) {
                    body = s.hasNext() ? s.next() : "";
                }
            }
            return new Sender.Result(code, body);
        } catch (Exception e) {
            return new Sender.Result(0, "");
        } finally {
            if (con != null) con.disconnect();
        }
    }

    private void updateNote() {
        getSystemService(NotificationManager.class).notify(NOTE_ID,
                note("আজ পাঠানো " + Store.smsToday(this, true) + " · ব্যর্থ " + Store.smsToday(this, false)));
    }

    private Notification note(String text) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, "SMS Gateway", NotificationManager.IMPORTANCE_LOW));
        }
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
        return b.setSmallIcon(android.R.drawable.stat_notify_chat)
                .setContentTitle("I.B.P API · SMS Gateway চলছে")
                .setContentText(text)
                .setContentIntent(open)
                .setOngoing(true)
                .build();
    }

    /** Small helper so the server sees the app's version. */
    static final class BuildConfigVersion {
        static String name(Context c) {
            try {
                return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
            } catch (Exception e) {
                return "";
            }
        }
    }
}
