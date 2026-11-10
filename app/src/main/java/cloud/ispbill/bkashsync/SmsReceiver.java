package cloud.ispbill.bkashsync;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.provider.Telephony;
import android.telephony.SmsMessage;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** An SMS arrived: bKash's are queued and sent to the server; every other SMS stays on the phone. */
public class SmsReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (!Telephony.Sms.Intents.SMS_RECEIVED_ACTION.equals(intent.getAction())) {
            return;
        }
        SmsMessage[] parts = Telephony.Sms.Intents.getMessagesFromIntent(intent);
        if (parts == null) {
            return;
        }
        // A long SMS comes in parts: joined per sender.
        Map<String, StringBuilder> texts = new LinkedHashMap<>();
        long sentAt = System.currentTimeMillis();
        for (SmsMessage part : parts) {
            if (part == null) continue;
            String from = String.valueOf(part.getDisplayOriginatingAddress());
            texts.computeIfAbsent(from, k -> new StringBuilder()).append(part.getDisplayMessageBody());
            sentAt = part.getTimestampMillis();
        }
        // Which SIM it came in on: our bKash number on it, so the server can show the money per number.
        int subId = intent.getIntExtra("android.telephony.extra.SUBSCRIPTION_INDEX", intent.getIntExtra("subscription", -1));
        String to = subId >= 0 ? Store.simNumber(context, subId) : "";
        // A SIM left empty after the numbers were saved is not ours to watch: its SMS stays on the phone.
        if (subId >= 0 && to.isEmpty() && Store.simsSaved(context) && !Store.onlyNumber(context).isEmpty()) {
            return;
        }
        if (to.isEmpty()) to = Store.onlyNumber(context);
        boolean queued = false;
        for (Map.Entry<String, StringBuilder> e : texts.entrySet()) {
            if (!e.getKey().toLowerCase(Locale.US).contains("bkash")) {
                continue;
            }
            Store.enqueue(context, e.getKey(), e.getValue().toString(), sentAt, to);
            Store.log(context, "bKash SMS received");
            queued = true;
        }
        if (queued) {
            SendJob.schedule(context);
        }
    }
}
