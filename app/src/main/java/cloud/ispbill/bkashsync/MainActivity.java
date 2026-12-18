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
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * One screen: the server link (from Billing > bKash Personal), the SMS permission, battery settings so the phone never
 * stops the app, and what was sent. The work itself runs without the app open (SmsReceiver, SendJob).
 */
public class MainActivity extends Activity {
    private static final int BLUE = Color.rgb(37, 99, 235);
    private static final int GREEN = Color.rgb(22, 163, 74);
    private static final int RED = Color.rgb(220, 38, 38);

    private final Handler ui = new Handler(Looper.getMainLooper());
    private TextView smsState, batteryState, linkState, pingState, queueState, logView, gwState;
    private EditText urlInput;
    private Button smsButton, batteryButton, gwButton;
    private LinearLayout simBox, gwSimBox;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(28), dp(18), dp(24));
        root.setBackgroundColor(Color.rgb(243, 246, 251));

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.ibp_logo);
        head.addView(logo, new LinearLayout.LayoutParams(dp(52), dp(52)));
        TextView title = text("I.B.P API", 24, Color.rgb(15, 23, 42));
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setPadding(dp(12), 0, 0, 0);
        head.addView(title);
        root.addView(head);
        root.addView(text("bKash Personal-এ টাকা আসলে SMS সার্ভারে যায়, বিল অটো রিসিভ হয়। অন্য কোনো SMS সার্ভারে যায় না। চালু করলে ক্লায়েন্টদের SMS এই ফোনের সিম থেকে যায় (৫ নম্বর)।", 14, Color.GRAY));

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
        pingState = text("", 13, Color.GRAY);
        link.addView(pingState);

        // 2. our bKash number on each SIM: the website shows the money per number
        LinearLayout numbers = card(root, "২. এই ফোনের bKash নম্বর");
        numbers.addView(text("কোন নম্বরে কত টাকা আসলো, ওয়েবসাইটে আলাদা দেখাবে।", 13, Color.GRAY));
        simBox = new LinearLayout(this);
        simBox.setOrientation(LinearLayout.VERTICAL);
        numbers.addView(simBox);

        // 3. SMS permission
        LinearLayout sms = card(root, "৩. SMS পারমিশন");
        smsState = text("", 14, Color.GRAY);
        sms.addView(smsState);
        smsButton = button("SMS পারমিশন দিন", BLUE, v -> requestPermissions(new String[]{Manifest.permission.RECEIVE_SMS}, 1));
        sms.addView(smsButton);

        // 3. keep running
        LinearLayout battery = card(root, "৪. সবসময় চালু রাখা");
        batteryState = text("", 14, Color.GRAY);
        battery.addView(batteryState);
        batteryButton = button("Battery optimization বন্ধ করুন", BLUE, v -> askBattery());
        battery.addView(batteryButton);
        battery.addView(text("Xiaomi / Vivo / Oppo / Realme: App info থেকে Autostart চালু আর Battery saver \"No restrictions\" করুন।", 13, Color.GRAY));
        battery.addView(button("App info খুলুন", Color.rgb(100, 116, 139), v ->
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())))));

        // 5. the website's SMS to clients from this phone's SIM
        LinearLayout gw = card(root, "৫. ক্লায়েন্টকে SMS (এই ফোনের সিম থেকে)");
        gw.addView(text("চালু করলে বিল রিসিভ, ডিউ, এক্সপায়ারি, Bulk SMS — ওয়েবসাইটের সব SMS এই ফোনের নির্বাচিত সিম থেকে যাবে। ওয়েবসাইটে Settings → SMS → Provider: \"Phone SIM\" দিতে হবে। মিনিটে ও দিনে কয়টা যাবে, ওয়েবসাইটে ঠিক করা।", 13, Color.GRAY));
        gwSimBox = new LinearLayout(this);
        gwSimBox.setOrientation(LinearLayout.VERTICAL);
        gw.addView(gwSimBox);
        gwState = text("", 14, Color.GRAY);
        gw.addView(gwState);
        gwButton = button("", GREEN, v -> toggleGateway());
        gw.addView(gwButton);

        // 6. what was sent
        LinearLayout log = card(root, "৬. সর্বশেষ");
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
        if (Store.smsOn(this) && checkSelfPermission(Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED) {
            try {
                SmsService.start(this);
            } catch (Exception ignored) {
            }
        }
        // check in now when the last one is over a minute old (and set the 15-minute alarm again)
        if (System.currentTimeMillis() - Store.pingAt(this) > 60_000) Ping.soon(this);
        else Ping.schedule(this);
        refresh();
        ui.removeCallbacksAndMessages(null);
        ui.postDelayed(tick, 15_000);
    }

    @Override
    protected void onPause() {
        ui.removeCallbacksAndMessages(null);
        super.onPause();
    }

    /** The screen shows the counts as the SMS go out. */
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            refresh();
            ui.postDelayed(this, 15_000);
        }
    };

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code == 3 && checkSelfPermission(Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED) {
            toggleGateway(); // the permission was what was missing: turn it on now
            return;
        }
        if (code == 3) Toast.makeText(this, "SMS পাঠানোর পারমিশন ছাড়া চালু হবে না", Toast.LENGTH_LONG).show();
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
        // the 15-minute check-in: the website names a SIM that stops checking in
        long pingAt = Store.pingAt(this);
        String ping = Store.ping(this);
        String when = pingAt > 0 ? android.text.format.DateFormat.format("hh:mm a", pingAt).toString() : "";
        switch (ping) {
            case "ok":
                pingState.setText("✓ সার্ভারে শেষ চেক-ইন " + when + " (প্রতি ১৫ মিনিটে)" + (Store.numbers(this).isEmpty() ? "\n✗ bKash নম্বর দেওয়া নেই (২ নম্বর): কোন সিম বন্ধ, ওয়েবসাইট বুঝবে না" : ""));
                pingState.setTextColor(Store.numbers(this).isEmpty() ? Color.rgb(217, 119, 6) : GREEN);
                break;
            case "":
                pingState.setText("");
                break;
            default:
                pingState.setText("✗ চেক-ইন হয়নি " + when + (ping.equals("offline") ? " (নেট নেই)" : ping.equals("wrong_link") ? " (লিংক ভুল)" : " (" + ping + ")"));
                pingState.setTextColor(RED);
        }

        renderSims();
        renderGateway();

        int waiting = Store.queue(this).length();
        queueState.setText(waiting == 0 ? "✓ পাঠানোর মতো কিছু বাকি নেই" : waiting + "টা SMS পাঠানো বাকি (নেট আসলে যাবে)");
        queueState.setTextColor(waiting == 0 ? GREEN : Color.rgb(217, 119, 6));
        JSONArray lines = Store.log(this);
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < lines.length(); i++) b.append(lines.optString(i)).append('\n');
        logView.setText(b.length() == 0 ? "এখনো কিছু নেই" : b.toString().trim());
    }

    /** One number field per SIM (filled from the SIM when Android knows it); without the phone permission, a button asking for it. */
    private void renderSims() {
        simBox.removeAllViews();
        boolean canRead = checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED;
        if (!canRead) {
            simBox.addView(text("SIM দেখতে ফোনের পারমিশন লাগবে।", 14, RED));
            simBox.addView(button("SIM পড়ার পারমিশন দিন", BLUE, v -> requestPermissions(
                    new String[]{Manifest.permission.READ_PHONE_STATE, Manifest.permission.READ_PHONE_NUMBERS}, 2)));
            return;
        }
        SubscriptionManager sm = getSystemService(SubscriptionManager.class);
        List<SubscriptionInfo> sims = null;
        try {
            sims = sm.getActiveSubscriptionInfoList();
        } catch (SecurityException ignored) {
        }
        if (sims == null || sims.isEmpty()) {
            simBox.addView(text("কোনো SIM পাওয়া যায়নি।", 14, RED));
            return;
        }
        List<int[]> ids = new ArrayList<>();
        List<EditText> fields = new ArrayList<>();
        for (SubscriptionInfo sim : sims) {
            int subId = sim.getSubscriptionId();
            String saved = Store.simNumber(this, subId);
            simBox.addView(text("SIM " + (sim.getSimSlotIndex() + 1) + " · " + sim.getCarrierName(), 14, Color.rgb(15, 23, 42)));
            EditText field = new EditText(this);
            field.setInputType(InputType.TYPE_CLASS_PHONE);
            field.setHint("01XXXXXXXXX (খালি রাখলে এই SIM-এর SMS পাঠানো হবে না)");
            field.setText(saved.isEmpty() && !Store.simsSaved(this) ? detected(sm, sim) : saved);
            simBox.addView(field);
            ids.add(new int[]{subId});
            fields.add(field);
        }
        simBox.addView(button("নম্বর Save করুন", BLUE, v -> {
            for (int i = 0; i < fields.size(); i++) {
                String n = fields.get(i).getText().toString().replaceAll("\\D", "");
                if (n.length() > 11) n = n.substring(n.length() - 11);
                if (!n.isEmpty() && !n.matches("01\\d{9}")) {
                    Toast.makeText(this, "নম্বর ঠিক নয়: " + n, Toast.LENGTH_LONG).show();
                    return;
                }
                Store.setSimNumber(this, ids.get(i)[0], n);
            }
            Store.markSimsSaved(this);
            Store.log(this, "bKash numbers saved");
            Ping.soon(this); // the website learns the numbers now
            Toast.makeText(this, "Save হয়েছে", Toast.LENGTH_SHORT).show();
            refresh();
        }));
    }

    /** Section 5: the SIM to send from, on/off, and what the server said last. */
    private void renderGateway() {
        gwSimBox.removeAllViews();
        boolean on = Store.smsOn(this);
        List<SubscriptionInfo> sims = null;
        if (checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED) {
            try {
                sims = getSystemService(SubscriptionManager.class).getActiveSubscriptionInfoList();
            } catch (SecurityException ignored) {
            }
        }
        if (sims == null || sims.isEmpty()) {
            gwSimBox.addView(text("SIM দেখা যাচ্ছে না (২ নম্বরে SIM পড়ার পারমিশন দিন)।", 14, RED));
        } else {
            gwSimBox.addView(text("কোন সিম থেকে যাবে:", 14, Color.rgb(15, 23, 42)));
            RadioGroup group = new RadioGroup(this);
            int chosen = Store.smsSim(this);
            boolean found = false;
            for (SubscriptionInfo sim : sims) {
                RadioButton r = new RadioButton(this);
                String label = "SIM " + (sim.getSimSlotIndex() + 1) + " · " + sim.getCarrierName();
                r.setText(label);
                r.setTextSize(15);
                r.setId(View.generateViewId());
                int subId = sim.getSubscriptionId();
                group.addView(r);
                if (subId == chosen) {
                    r.setChecked(true);
                    found = true;
                    if (!label.equals(Store.smsSimLabel(this))) Store.setSmsSim(this, subId, label);
                }
                r.setOnCheckedChangeListener((b, checked) -> {
                    if (!checked) return;
                    Store.setSmsSim(this, subId, label);
                    Store.log(this, "SMS from " + label);
                    refresh();
                });
            }
            gwSimBox.addView(group);
            if (chosen >= 0 && !found) gwSimBox.addView(text("আগে বাছাই করা SIM-টা আর নেই: আবার বাছাই করুন।", 14, RED));
        }

        StringBuilder st = new StringBuilder();
        int color = Color.GRAY;
        if (!on) {
            st.append("বন্ধ আছে");
        } else if (checkSelfPermission(Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
            st.append("✗ SMS পাঠানোর পারমিশন নেই");
            color = RED;
        } else {
            String server = Store.smsServer(this);
            switch (server) {
                case "ok": st.append("✓ চালু: ওয়েবসাইট থেকে SMS নিচ্ছে"); color = GREEN; break;
                case "off": st.append("চালু, কিন্তু ওয়েবসাইটে Provider \"Phone SIM\" দেওয়া নেই (বা SMS বন্ধ): কিছু পাঠাচ্ছে না"); color = Color.rgb(217, 119, 6); break;
                case "offline": st.append("✗ সার্ভারে যাওয়া যাচ্ছে না (নেট দেখুন)"); color = RED; break;
                case "wrong_link": st.append("✗ লিংক ভুল (১ নম্বর দেখুন)"); color = RED; break;
                case "no_link": st.append("✗ লিংক বসানো হয়নি (১ নম্বর)"); color = RED; break;
                default: st.append("চালু হচ্ছে…");
            }
            long at = Store.smsServerAt(this);
            if (at > 0) st.append("\nশেষ খোঁজ: ").append(android.text.format.DateFormat.format("hh:mm a", at));
        }
        st.append("\nআজ পাঠানো ").append(Store.smsToday(this, true)).append(" · ব্যর্থ ").append(Store.smsToday(this, false));
        gwState.setText(st.toString());
        gwState.setTextColor(color);

        gwButton.setText(on ? "SMS পাঠানো বন্ধ করুন" : "SMS পাঠানো চালু করুন");
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(on ? RED : GREEN);
        bg.setCornerRadius(dp(10));
        gwButton.setBackground(bg);
    }

    private void toggleGateway() {
        if (Store.smsOn(this)) {
            Store.setSmsOn(this, false);
            SmsService.stop(this);
            Store.log(this, "SMS gateway off");
            refresh();
            return;
        }
        if (Store.url(this).isEmpty()) {
            Toast.makeText(this, "আগে ১ নম্বরে সার্ভার লিংক বসান", Toast.LENGTH_LONG).show();
            return;
        }
        if (Store.smsSim(this) < 0) {
            Toast.makeText(this, "কোন সিম থেকে যাবে, বাছাই করুন", Toast.LENGTH_LONG).show();
            return;
        }
        List<String> need = new ArrayList<>();
        if (checkSelfPermission(Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) need.add(Manifest.permission.SEND_SMS);
        if (android.os.Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) need.add(Manifest.permission.POST_NOTIFICATIONS);
        if (!need.isEmpty()) {
            requestPermissions(need.toArray(new String[0]), 3);
            return;
        }
        Store.setSmsOn(this, true);
        Store.setSmsServer(this, "");
        SmsService.start(this);
        Store.log(this, "SMS gateway on (" + Store.smsSimLabel(this) + ")");
        refresh();
    }

    /** The SIM's own number, when the operator put it on the SIM (often not in Bangladesh: then typed by hand). */
    private String detected(SubscriptionManager sm, SubscriptionInfo sim) {
        String n = "";
        try {
            n = android.os.Build.VERSION.SDK_INT >= 33 ? sm.getPhoneNumber(sim.getSubscriptionId()) : sim.getNumber();
        } catch (Exception ignored) {
        }
        n = n == null ? "" : n.replaceAll("\\D", "");
        return n.length() >= 11 ? n.substring(n.length() - 11) : "";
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
                probe.put("from", "I.B.P API").put("text", "connection test");
            } catch (Exception ignored) {
            }
            Sender.Result r = Sender.post(url, probe);
            ui.post(() -> {
                if (r.code >= 200 && r.code < 300) {
                    linkState.setText("✓ সার্ভারের সাথে সংযোগ ঠিক আছে");
                    linkState.setTextColor(GREEN);
                    Store.log(this, "Link saved and tested");
                    SendJob.schedule(this);
                    Ping.soon(this);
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
