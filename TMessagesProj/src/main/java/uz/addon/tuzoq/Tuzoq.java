package uz.addon.tuzoq;

import android.Manifest;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Looper;
import android.os.PowerManager;
import android.telephony.SmsManager;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.SendMessagesHelper;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.Locale;

import uz.addon.common.Opt;

/**
 * 72: thief trap. A secret word sent from another phone (by SMS, or into Saved Messages from his
 * account on another device) makes this phone ring at full volume and send back where it is.
 */
public final class Tuzoq {

    private static final String PREFS = "addon_tuzoq";
    private static final long RING_MS = 2 * 60 * 1000;
    private static MediaPlayer player;
    private static PowerManager.WakeLock wake;
    private static final int[] lastHandled = new int[UserConfig.MAX_ACCOUNT_COUNT];

    private Tuzoq() {
    }

    static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static String secret() {
        return prefs().getString("word", "");
    }

    static void setSecret(String word) {
        prefs().edit().putString("word", word.trim()).apply();
    }

    public static boolean active() {
        return Opt.on(Opt.THIEF_TRAP) && secret().length() >= 4;
    }

    static boolean matches(String text) {
        if (text == null) return false;
        String s = secret();
        return s.length() >= 4 && text.trim().toLowerCase(Locale.ROOT).equals(s.toLowerCase(Locale.ROOT));
    }

    public static boolean ringing() {
        return player != null;
    }

    /** MessagesController.updateInterfaceWithMessages: a new message in Saved Messages from his other device. */
    public static void onMessages(int account, long dialogId, ArrayList<MessageObject> messages, boolean scheduled) {
        try {
            if (scheduled || messages == null || !active()) return;
            if (dialogId != UserConfig.getInstance(account).getClientUserId()) return;
            int now = ConnectionsManager.getInstance(account).getCurrentTime();
            for (MessageObject m : messages) {
                if (m.getId() <= 0 || m.getId() <= lastHandled[account]) continue;
                if (Math.abs(now - m.messageOwner.date) > 600) continue;
                if (!matches(m.messageText == null ? null : m.messageText.toString())) continue;
                lastHandled[account] = m.getId();
                AndroidUtilities.runOnUIThread(() -> fire(account, null));
                return;
            }
        } catch (Throwable t) {
            FileLog.e(t);
        }
    }

    /** Ring loud and send the location back: by SMS when smsFrom is set, otherwise into Saved Messages. */
    public static void fire(int account, String smsFrom) {
        Context c = ApplicationLoader.applicationContext;
        ring(c);
        locate(c, loc -> {
            String where = loc == null ? null : String.format(Locale.ROOT, "https://maps.google.com/?q=%.6f,%.6f", loc.getLatitude(), loc.getLongitude());
            if (smsFrom != null) {
                sendSms(c, smsFrom, where == null ? "Telefon topildi, lekin joylashuvni aniqlab bo‘lmadi. Hozir baland ovozda jiringlayapti." : "Telefon shu yerda: " + where);
            } else if (account >= 0) {
                sendToSaved(account, loc);
            }
        });
    }

    private static void ring(Context c) {
        try {
            stop();
            AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
            if (am != null) am.setStreamVolume(AudioManager.STREAM_ALARM, am.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0);
            Uri uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
            if (uri == null) uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE);
            MediaPlayer mp = new MediaPlayer();
            mp.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
            mp.setDataSource(c, uri);
            mp.setLooping(true);
            mp.prepare();
            mp.start();
            player = mp;
            PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
            if (pm != null) {
                wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "addon:tuzoq");
                wake.acquire(RING_MS + 5000);
            }
            keepLoud(c, System.currentTimeMillis() + RING_MS);
        } catch (Throwable t) {
            FileLog.e(t);
        }
    }

    /** The volume keys can't quiet it: it goes back to full every two seconds until it stops. */
    private static void keepLoud(Context c, long until) {
        AndroidUtilities.runOnUIThread(() -> {
            if (player == null) return;
            if (System.currentTimeMillis() > until) {
                stop();
                return;
            }
            AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
            if (am != null) am.setStreamVolume(AudioManager.STREAM_ALARM, am.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0);
            keepLoud(c, until);
        }, 2000);
    }

    public static void stop() {
        try {
            if (player != null) {
                player.stop();
                player.release();
            }
        } catch (Throwable ignore) {
        }
        player = null;
        try {
            if (wake != null && wake.isHeld()) wake.release();
        } catch (Throwable ignore) {
        }
        wake = null;
    }

    interface Got {
        void got(Location loc);
    }

    private static void locate(Context c, Got cb) {
        if (c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED
                && c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            cb.got(null);
            return;
        }
        LocationManager lm = (LocationManager) c.getSystemService(Context.LOCATION_SERVICE);
        if (lm == null) {
            cb.got(null);
            return;
        }
        final boolean[] done = {false};
        final Location[] best = {null};
        try {
            for (String p : new String[]{LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER}) {
                Location l = lm.isProviderEnabled(p) ? lm.getLastKnownLocation(p) : null;
                if (l != null && (best[0] == null || l.getTime() > best[0].getTime())) best[0] = l;
            }
        } catch (Throwable ignore) {
        }
        LocationListener listener = new LocationListener() {
            @Override
            public void onLocationChanged(Location location) {
                if (done[0]) return;
                done[0] = true;
                try {
                    lm.removeUpdates(this);
                } catch (Throwable ignore) {
                }
                cb.got(location);
            }

            @Override
            public void onStatusChanged(String provider, int status, Bundle extras) {
            }

            @Override
            public void onProviderEnabled(String provider) {
            }

            @Override
            public void onProviderDisabled(String provider) {
            }
        };
        try {
            for (String p : new String[]{LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER}) {
                if (lm.isProviderEnabled(p)) lm.requestLocationUpdates(p, 0, 0, listener, Looper.getMainLooper());
            }
        } catch (Throwable t) {
            FileLog.e(t);
        }
        AndroidUtilities.runOnUIThread(() -> {
            if (done[0]) return;
            done[0] = true;
            try {
                lm.removeUpdates(listener);
            } catch (Throwable ignore) {
            }
            cb.got(best[0]);
        }, 25000);
    }

    private static void sendSms(Context c, String to, String text) {
        try {
            if (c.checkSelfPermission(Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) return;
            SmsManager sms = Build.VERSION.SDK_INT >= 31 ? c.getSystemService(SmsManager.class) : SmsManager.getDefault();
            if (sms != null) sms.sendMultipartTextMessage(to, null, sms.divideMessage(text), null, null);
        } catch (Throwable t) {
            FileLog.e(t);
        }
    }

    private static void sendToSaved(int account, Location loc) {
        try {
            long self = UserConfig.getInstance(account).getClientUserId();
            if (loc == null) {
                SendMessagesHelper.getInstance(account).sendMessage(SendMessagesHelper.SendMessageParams.of("Telefon jiringlayapti, lekin joylashuvni aniqlab bo‘lmadi.", self));
                return;
            }
            TLRPC.TL_messageMediaGeo geo = new TLRPC.TL_messageMediaGeo();
            geo.geo = new TLRPC.TL_geoPoint();
            geo.geo.lat = AndroidUtilities.fixLocationCoord(loc.getLatitude());
            geo.geo._long = AndroidUtilities.fixLocationCoord(loc.getLongitude());
            SendMessagesHelper.getInstance(account).sendMessage(SendMessagesHelper.SendMessageParams.of(geo, self, null, null, null, null, true, 0, 0));
        } catch (Throwable t) {
            FileLog.e(t);
        }
    }
}
