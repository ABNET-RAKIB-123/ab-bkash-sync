package cloud.ispbill.bkashsync;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * One screen: the server link (from Billing > bKash Personal), the SMS permission, battery settings so the phone never
 * stops the app, and what was sent. The work itself runs without the app open (SmsReceiver, SendJob).
 */
public class MainActivity extends Activity {
    private static final int BLUE = Color.rgb(37, 99, 235);
    private static final int GREEN = Color.rgb(22, 163, 74);
    private static final int RED = Color.rgb(220, 38, 38);

    private final Handler ui = new Handler(Looper.getMainLooper());
    private TextView smsState, batteryState, linkState, queueState, logView;
    private EditText urlInput;
    private Button smsButton, batteryButton;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(28), dp(18), dp(24));
        root.setBackgroundColor(Color.rgb(243, 246, 251));

        TextView title = text("AB bKash Sync", 24, Color.rgb(15, 23, 42));
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);
        root.addView(text("bKash Personal-এ টাকা আসলে SMS সার্ভারে যায়, বিল অটো রিসিভ হয়। অন্য কোনো SMS যায় না।", 14, Color.GRAY));

        // 1. the server link
        LinearLayout link = card(root, "১. সার্ভার লিংক");
        link.addView(text("ওয়েবসাইটে Billing → bKash Personal → Copy করে এখানে বসান।", 13, Color.GRAY));
        urlInput = new EditText(this);
        urlInput.setHint("লিংক Paste করুন");
        // the link is a secret (anyone with it could post SMS): shown as dots, pasting still works
        urlInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        urlInput.setTextSize(13);
        urlInput.setText(Store.url(this));
        link.addView(urlInput);
        LinearLayout row = new LinearLayout(this);
        row.addView(button("Save ও Test", BLUE, v -> saveAndTest()), weight());
        link.addView(row);
        linkState = text("", 14, Color.GRAY);
        link.addView(linkState);

        // 2. SMS permission
        LinearLayout sms = card(root, "২. SMS পারমিশন");
        smsState = text("", 14, Color.GRAY);
        sms.addView(smsState);
        smsButton = button("SMS পারমিশন দিন", BLUE, v -> requestPermissions(new String[]{Manifest.permission.RECEIVE_SMS}, 1));
        sms.addView(smsButton);

        // 3. keep running
        LinearLayout battery = card(root, "৩. সবসময় চালু রাখা");
        batteryState = text("", 14, Color.GRAY);
        battery.addView(batteryState);
        batteryButton = button("Battery optimization বন্ধ করুন", BLUE, v -> askBattery());
        battery.addView(batteryButton);
        battery.addView(text("Xiaomi / Vivo / Oppo / Realme: App info থেকে Autostart চালু আর Battery saver \"No restrictions\" করুন।", 13, Color.GRAY));
        battery.addView(button("App info খুলুন", Color.rgb(100, 116, 139), v ->
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())))));

        // 4. what was sent
        LinearLayout log = card(root, "৪. সর্বশেষ");
        queueState = text("", 14, Color.GRAY);
        log.addView(queueState);
        log.addView(button("এখনই পাঠান", GREEN, v -> new Thread(() -> {
            Sender.flush(getApplicationContext());
            ui.post(this::refresh);
        }).start()));
        logView = text("", 12, Color.rgb(51, 65, 85));
        logView.setTypeface(Typeface.MONOSPACE);
        log.addView(logView);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        refresh();
    }

    private void refresh() {
        boolean smsOk = checkSelfPermission(Manifest.permission.RECEIVE_SMS) == PackageManager.PERMISSION_GRANTED;
        smsState.setText(smsOk ? "✓ পারমিশন আছে" : "✗ পারমিশন নেই: bKash SMS পড়া যাবে না");
        smsState.setTextColor(smsOk ? GREEN : RED);
        smsButton.setVisibility(smsOk ? View.GONE : View.VISIBLE);

        boolean batteryOk = getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName());
        batteryState.setText(batteryOk ? "✓ Battery optimization বন্ধ" : "✗ Battery optimization চালু: ফোন অ্যাপটা থামিয়ে দিতে পারে");
        batteryState.setTextColor(batteryOk ? GREEN : RED);
        batteryButton.setVisibility(batteryOk ? View.GONE : View.VISIBLE);

        if (Store.url(this).isEmpty()) {
            linkState.setText("✗ লিংক বসানো হয়নি");
            linkState.setTextColor(RED);
        } else if (linkState.getText().length() == 0) {
            linkState.setText("লিংক বসানো আছে");
        }

        int waiting = Store.queue(this).length();
        queueState.setText(waiting == 0 ? "✓ পাঠানোর মতো কিছু বাকি নেই" : waiting + "টা SMS পাঠানো বাকি (নেট আসলে যাবে)");
        queueState.setTextColor(waiting == 0 ? GREEN : Color.rgb(217, 119, 6));
        JSONArray lines = Store.log(this);
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < lines.length(); i++) b.append(lines.optString(i)).append('\n');
        logView.setText(b.length() == 0 ? "এখনো কিছু নেই" : b.toString().trim());
    }

    private void saveAndTest() {
        String url = urlInput.getText().toString().trim();
        if (!url.startsWith("https://") && !url.startsWith("http://")) {
            Toast.makeText(this, "পুরো লিংকটা বসান (https://…)", Toast.LENGTH_LONG).show();
            return;
        }
        Store.setUrl(this, url);
        linkState.setText("পরীক্ষা হচ্ছে…");
        linkState.setTextColor(Color.GRAY);
        new Thread(() -> {
            JSONObject probe = new JSONObject();
            try {
                probe.put("from", "AB bKash Sync").put("text", "connection test");
            } catch (Exception ignored) {
            }
            Sender.Result r = Sender.post(url, probe);
            ui.post(() -> {
                if (r.code >= 200 && r.code < 300) {
                    linkState.setText("✓ সার্ভারের সাথে সংযোগ ঠিক আছে");
                    linkState.setTextColor(GREEN);
                    Store.log(this, "Link saved and tested");
                    SendJob.schedule(this);
                } else {
                    linkState.setText(r.code == 404 ? "✗ লিংক ভুল বা বন্ধ (404)" : r.code == 0 ? "✗ সার্ভারে যাওয়া যাচ্ছে না (নেট দেখুন)" : "✗ সার্ভার উত্তর দিল HTTP " + r.code);
                    linkState.setTextColor(RED);
                }
                refresh();
            });
        }).start();
    }

    private void askBattery() {
        try {
            startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName())));
        } catch (Exception e) {
            startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
        }
    }

    private LinearLayout card(LinearLayout root, String heading) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.WHITE);
        bg.setCornerRadius(dp(14));
        card.setBackground(bg);
        card.setElevation(dp(2));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(14);
        root.addView(card, lp);
        TextView h = text(heading, 17, Color.rgb(15, 23, 42));
        h.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(h);
        return card;
    }

    private TextView text(String s, int sp, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setPadding(0, dp(4), 0, dp(4));
        return t;
    }

    private Button button(String label, int color, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(10));
        b.setBackground(bg);
        b.setOnClickListener(click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46));
        lp.topMargin = dp(8);
        b.setLayoutParams(lp);
        return b;
    }

    private LinearLayout.LayoutParams weight() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(46), 1);
        lp.topMargin = dp(8);
        return lp;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
