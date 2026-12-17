package uz.addon.bugun;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.text.TextUtils;

import org.telegram.messenger.ApplicationLoader;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

import uz.addon.common.Opt;

/** Today's numbers (54): time in the app, messages sent, words translated. Kept on this phone only. */
public final class Stats {

    private static long resumedAt;

    private Stats() {
    }

    private static SharedPreferences p() {
        return ApplicationLoader.applicationContext.getSharedPreferences("addon_stats", Context.MODE_PRIVATE);
    }

    private static String today() {
        return new SimpleDateFormat("yyyyMMdd", Locale.US).format(new Date());
    }

    /** Starts a new day's numbers when the date has changed. */
    private static SharedPreferences fresh() {
        SharedPreferences p = p();
        String d = today();
        if (!d.equals(p.getString("day", ""))) {
            p.edit().clear().putString("day", d).apply();
        }
        return p;
    }

    private static synchronized void add(String key, long by) {
        if (by <= 0 || !Opt.on(Opt.DAILY_STATS)) return;
        SharedPreferences p = fresh();
        p.edit().putLong(key, p.getLong(key, 0) + by).apply();
    }

    public static synchronized void onResume() {
        resumedAt = SystemClock.elapsedRealtime();
    }

    public static synchronized void onPause() {
        if (resumedAt == 0) return;
        long ms = SystemClock.elapsedRealtime() - resumedAt;
        resumedAt = 0;
        if (ms < 6 * 60 * 60 * 1000L) add("ms", ms);
    }

    public static void sent() {
        add("sent", 1);
    }

    public static void words(String text) {
        if (TextUtils.isEmpty(text)) return;
        String t = text.trim();
        if (t.isEmpty()) return;
        add("words", t.split("\\s+").length);
    }

    /** Minutes in the app today, counting the time since it was last opened. */
    public static synchronized long minutes() {
        long ms = fresh().getLong("ms", 0);
        if (resumedAt != 0) ms += SystemClock.elapsedRealtime() - resumedAt;
        return ms / 60000;
    }

    public static long sentToday() {
        return fresh().getLong("sent", 0);
    }

    public static long wordsToday() {
        return fresh().getLong("words", 0);
    }
}
