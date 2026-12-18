package cloud.ispbill.bkashsync;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** The server link, the SMS waiting to be sent (kept until the server has them) and a short log. */
final class Store {
    private static final Object LOCK = new Object();
    private static final int LOG_SIZE = 40;

    private Store() {}

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("sync", Context.MODE_PRIVATE);
    }

    static String url(Context c) {
        return prefs(c).getString("url", "");
    }

    static void setUrl(Context c, String url) {
        prefs(c).edit().putString("url", url.trim()).apply();
    }

    /** Our bKash number on a SIM (by subscription id), as set in the app; "" if not set. */
    static String simNumber(Context c, int subId) {
        return prefs(c).getString("sim_" + subId, "");
    }

    static void setSimNumber(Context c, int subId, String number) {
        prefs(c).edit().putString("sim_" + subId, number.trim()).apply();
    }

    /** The numbers were saved once by hand: from then on an empty SIM stays empty (no auto-fill) and its SMS is not sent. */
    static boolean simsSaved(Context c) {
        return prefs(c).getBoolean("sims_saved", false);
    }

    static void markSimsSaved(Context c) {
        prefs(c).edit().putBoolean("sims_saved", true).apply();
    }

    /** The number for an SMS whose SIM is unknown: the only one set, else "". */
    static String onlyNumber(Context c) {
        String found = "";
        for (java.util.Map.Entry<String, ?> e : prefs(c).getAll().entrySet()) {
            if (!e.getKey().startsWith("sim_") || String.valueOf(e.getValue()).isEmpty()) continue;
            if (!found.isEmpty() && !found.equals(e.getValue())) return "";
            found = String.valueOf(e.getValue());
        }
        return found;
    }

    /** Every bKash number set on this phone's SIMs (step 2), each once. */
    static java.util.List<String> numbers(Context c) {
        java.util.List<String> out = new java.util.ArrayList<>();
        for (java.util.Map.Entry<String, ?> e : prefs(c).getAll().entrySet()) {
            String v = String.valueOf(e.getValue());
            if (e.getKey().startsWith("sim_") && !v.isEmpty() && !out.contains(v)) out.add(v);
        }
        return out;
    }

    /** The last check-in: ok, offline, wrong_link, http_NNN; and when. */
    static void setPing(Context c, String state) {
        prefs(c).edit().putString("ping", state).putLong("ping_at", System.currentTimeMillis()).apply();
    }

    static String ping(Context c) {
        return prefs(c).getString("ping", "");
    }

    static long pingAt(Context c) {
        return prefs(c).getLong("ping_at", 0);
    }

    /** Sending the website's SMS from this phone's SIM: on, the SIM (subscription id) and its label. */
    static boolean smsOn(Context c) {
        return prefs(c).getBoolean("sms_on", false);
    }

    static void setSmsOn(Context c, boolean on) {
        prefs(c).edit().putBoolean("sms_on", on).commit();
    }

    static int smsSim(Context c) {
        return prefs(c).getInt("sms_sim", -1);
    }

    static String smsSimLabel(Context c) {
        return prefs(c).getString("sms_sim_label", "");
    }

    static void setSmsSim(Context c, int subId, String label) {
        prefs(c).edit().putInt("sms_sim", subId).putString("sms_sim_label", label).commit();
    }

    /** What the server last said: ok, off (Provider is not Phone SIM), offline, wrong_link, no_link. */
    static String smsServer(Context c) {
        return prefs(c).getString("sms_server", "");
    }

    static void setSmsServer(Context c, String state) {
        prefs(c).edit().putString("sms_server", state).putLong("sms_server_at", System.currentTimeMillis()).commit();
    }

    static long smsServerAt(Context c) {
        return prefs(c).getLong("sms_server_at", 0);
    }

    private static String today() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
    }

    /** Today's sent / failed SMS from this phone. */
    static void countSms(Context c, boolean ok) {
        synchronized (LOCK) {
            SharedPreferences p = prefs(c);
            String key = (ok ? "sms_sent_" : "sms_failed_") + today();
            SharedPreferences.Editor e = p.edit();
            for (String k : p.getAll().keySet()) {
                if ((k.startsWith("sms_sent_") || k.startsWith("sms_failed_")) && !k.endsWith(today())) e.remove(k);
            }
            e.putInt(key, p.getInt(key, 0) + 1).commit();
        }
    }

    static int smsToday(Context c, boolean ok) {
        return prefs(c).getInt((ok ? "sms_sent_" : "sms_failed_") + today(), 0);
    }

    static JSONArray queue(Context c) {
        synchronized (LOCK) {
            return array(prefs(c).getString("queue", "[]"));
        }
    }

    static void enqueue(Context c, String from, String text, long sentAt, String to) {
        synchronized (LOCK) {
            JSONArray q = array(prefs(c).getString("queue", "[]"));
            try {
                q.put(new JSONObject().put("from", from).put("text", text).put("sent_at", sentAt).put("to", to));
            } catch (JSONException ignored) {
                return;
            }
            prefs(c).edit().putString("queue", q.toString()).commit();
        }
    }

    /** Takes a sent SMS out of the queue. */
    static void drop(Context c, String text) {
        synchronized (LOCK) {
            JSONArray q = array(prefs(c).getString("queue", "[]"));
            JSONArray rest = new JSONArray();
            boolean dropped = false;
            for (int i = 0; i < q.length(); i++) {
                JSONObject o = q.optJSONObject(i);
                if (o == null) continue;
                if (!dropped && text.equals(o.optString("text"))) {
                    dropped = true;
                    continue;
                }
                rest.put(o);
            }
            prefs(c).edit().putString("queue", rest.toString()).commit();
        }
    }

    static void log(Context c, String line) {
        synchronized (LOCK) {
            JSONArray old = array(prefs(c).getString("log", "[]"));
            JSONArray log = new JSONArray();
            log.put(new SimpleDateFormat("dd MMM, hh:mm a", Locale.US).format(new Date()) + "   " + line);
            for (int i = 0; i < old.length() && log.length() < LOG_SIZE; i++) {
                log.put(old.optString(i));
            }
            prefs(c).edit().putString("log", log.toString()).commit();
        }
    }

    static JSONArray log(Context c) {
        synchronized (LOCK) {
            return array(prefs(c).getString("log", "[]"));
        }
    }

    private static JSONArray array(String json) {
        try {
            return new JSONArray(json);
        } catch (JSONException e) {
            return new JSONArray();
        }
    }
}
