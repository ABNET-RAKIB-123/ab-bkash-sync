package cloud.ispbill.bkashsync;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** After a restart of the phone (or an update of the app): the check-in starts again, and the SMS gateway if it was on. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        String a = intent.getAction();
        if (!Intent.ACTION_BOOT_COMPLETED.equals(a) && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(a)) {
            return;
        }
        Ping.soon(context); // the server hears at once that the phone is back, then every 15 minutes
        if (Store.smsOn(context)) {
            try {
                SmsService.start(context);
            } catch (Exception e) {
                Store.log(context, "SMS gateway could not start after restart: open the app");
            }
        }
    }
}
