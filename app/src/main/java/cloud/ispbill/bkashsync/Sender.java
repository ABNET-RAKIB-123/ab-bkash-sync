package cloud.ispbill.bkashsync;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Scanner;

/** Posts each queued SMS to the server link as {from, text}; kept in the queue until the server answers 2xx. */
final class Sender {
    private static final Object LOCK = new Object();

    private Sender() {}

    /** @return true when nothing is left to send */
    static boolean flush(Context c) {
        synchronized (LOCK) {
            String url = Store.url(c);
            JSONArray q = Store.queue(c);
            if (q.length() == 0) return true;
            if (url.isEmpty()) {
                Store.log(c, "No server link: set it in the app");
                return false;
            }
            for (int i = 0; i < q.length(); i++) {
                JSONObject sms = q.optJSONObject(i);
                if (sms == null) continue;
                Result r = post(url, sms);
                if (r.code >= 200 && r.code < 300) {
                    Store.drop(c, sms.optString("text"));
                    Store.log(c, "Sent: " + status(r.body));
                } else {
                    Store.log(c, r.code == 404 ? "Wrong server link (404)" : "Not sent (" + (r.code == 0 ? "no internet" : "HTTP " + r.code) + "), will retry");
                    return false;
                }
            }
            return true;
        }
    }

    /** The server's answer in words. */
    private static String status(String body) {
        String s = "";
        try {
            s = new JSONObject(body).optString("status");
        } catch (Exception ignored) {
        }
        switch (s) {
            case "paid": return "bill received";
            case "pending": return "waiting on the bKash Personal page";
            case "ignored": return "TrxID already received";
            case "skipped": return "not a money-received SMS";
            default: return "ok";
        }
    }

    static final class Result {
        final int code;
        final String body;

        Result(int code, String body) {
            this.code = code;
            this.body = body;
        }
    }

    static Result post(String url, JSONObject sms) {
        HttpURLConnection con = null;
        try {
            con = (HttpURLConnection) new URL(url).openConnection();
            con.setConnectTimeout(15_000);
            con.setReadTimeout(20_000);
            con.setRequestMethod("POST");
            con.setDoOutput(true);
            con.setRequestProperty("Content-Type", "application/json");
            con.setRequestProperty("Accept", "application/json");
            try (OutputStream os = con.getOutputStream()) {
                os.write(sms.toString().getBytes(StandardCharsets.UTF_8));
            }
            int code = con.getResponseCode();
            InputStream in = code < 400 ? con.getInputStream() : con.getErrorStream();
            String body = "";
            if (in != null) {
                try (Scanner s = new Scanner(in, "UTF-8").useDelimiter("\\A")) {
                    body = s.hasNext() ? s.next() : "";
                }
            }
            return new Result(code, body);
        } catch (Exception e) {
            return new Result(0, "");
        } finally {
            if (con != null) con.disconnect();
        }
    }
}
