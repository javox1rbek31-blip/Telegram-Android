package uz.addon.tuzoq;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.provider.Telephony;
import android.telephony.SmsMessage;

import java.util.HashMap;

/** An SMS with the secret word, from any phone, sets the trap off. */
public class TuzoqSms extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        try {
            if (!Telephony.Sms.Intents.SMS_RECEIVED_ACTION.equals(intent.getAction()) || !Tuzoq.active()) return;
            SmsMessage[] parts = Telephony.Sms.Intents.getMessagesFromIntent(intent);
            if (parts == null) return;
            HashMap<String, StringBuilder> bySender = new HashMap<>();
            for (SmsMessage m : parts) {
                if (m == null || m.getOriginatingAddress() == null) continue;
                StringBuilder sb = bySender.get(m.getOriginatingAddress());
                if (sb == null) bySender.put(m.getOriginatingAddress(), sb = new StringBuilder());
                sb.append(m.getMessageBody());
            }
            for (String from : bySender.keySet()) {
                if (Tuzoq.matches(bySender.get(from).toString())) {
                    Tuzoq.fire(-1, from);
                    return;
                }
            }
        } catch (Throwable ignore) {
        }
    }
}
