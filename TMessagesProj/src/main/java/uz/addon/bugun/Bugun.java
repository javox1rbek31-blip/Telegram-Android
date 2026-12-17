package uz.addon.bugun;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The "Today" card's data: currency rates (56), weather and prayer times (57).
 * The region is picked from a list, never from GPS. Answers are kept for a while so the card opens at once.
 */
public final class Bugun {

    public static final String[] REGIONS = {
            "Toshkent", "Andijon", "Buxoro", "Farg‘ona", "Jizzax", "Namangan", "Navoiy",
            "Nukus", "Qarshi", "Samarqand", "Guliston", "Termiz", "Urganch", "Xiva"
    };
    private static final double[][] COORDS = {
            {41.3111, 69.2797}, {40.7821, 72.3442}, {39.7747, 64.4286}, {40.3864, 71.7864}, {40.1158, 67.8422},
            {40.9983, 71.6726}, {40.0844, 65.3792}, {42.4531, 59.6103}, {38.8606, 65.7891}, {39.6542, 66.9597},
            {40.4897, 68.7842}, {37.2242, 67.2783}, {41.5500, 60.6333}, {41.3783, 60.3639}
    };

    private static final ExecutorService NET = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "addon-bugun");
        t.setPriority(Thread.MIN_PRIORITY);
        return t;
    });
    private static final long RATES_TTL = 30 * 60 * 1000L, WEATHER_TTL = 30 * 60 * 1000L;

    private Bugun() {
    }

    private static SharedPreferences p() {
        return ApplicationLoader.applicationContext.getSharedPreferences("addon_bugun", Context.MODE_PRIVATE);
    }

    public static int region() {
        int r = p().getInt("region", 0);
        return r >= 0 && r < REGIONS.length ? r : 0;
    }

    public static void setRegion(int r) {
        p().edit().putInt("region", r).remove("weather").remove("weather_at").remove("prayer").remove("prayer_day").apply();
    }

    // --- cached answers (main thread reads) ---------------------------------------------------------

    /** {"USD": uzs, "EUR": uzs, "RUB": uzs} or null. */
    public static JSONObject rates() {
        return parse(p().getString("rates", null));
    }

    /** {"t": 3.2, "code": 61, "max": 5, "min": -1} or null. */
    public static JSONObject weather() {
        return parse(p().getString("weather", null));
    }

    /** {"Fajr": "06:21", ...} for today, or null. */
    public static JSONObject prayer() {
        if (!day().equals(p().getString("prayer_day", ""))) return null;
        return parse(p().getString("prayer", null));
    }

    private static JSONObject parse(String s) {
        if (s == null) return null;
        try {
            return new JSONObject(s);
        } catch (Exception e) {
            return null;
        }
    }

    private static String day() {
        return new SimpleDateFormat("dd-MM-yyyy", Locale.US).format(new Date());
    }

    // --- refresh -----------------------------------------------------------------------------------

    /** Fetches what is old or missing, then runs done on the main thread (only if something changed). */
    public static void refresh(boolean rates, boolean weatherAndPrayer, Runnable done) {
        NET.execute(() -> {
            boolean changed = false;
            SharedPreferences p = p();
            long now = System.currentTimeMillis();
            if (rates && now - p.getLong("rates_at", 0) > RATES_TTL) {
                try {
                    JSONObject r = new JSONObject(get("https://open.er-api.com/v6/latest/USD")).getJSONObject("rates");
                    double uzs = r.getDouble("UZS");
                    JSONObject out = new JSONObject();
                    out.put("USD", uzs);
                    out.put("EUR", uzs / r.getDouble("EUR"));
                    out.put("RUB", uzs / r.getDouble("RUB"));
                    p.edit().putString("rates", out.toString()).putLong("rates_at", now).apply();
                    changed = true;
                } catch (Throwable e) {
                    FileLog.e(e);
                }
            }
            if (weatherAndPrayer) {
                double[] c = COORDS[region()];
                if (now - p.getLong("weather_at", 0) > WEATHER_TTL || p.getString("weather", null) == null) {
                    try {
                        JSONObject w = new JSONObject(get("https://api.open-meteo.com/v1/forecast?latitude=" + c[0] + "&longitude=" + c[1]
                                + "&current=temperature_2m,weather_code&daily=temperature_2m_max,temperature_2m_min&forecast_days=1&timezone=auto"));
                        JSONObject cur = w.getJSONObject("current");
                        JSONObject daily = w.getJSONObject("daily");
                        JSONArray max = daily.getJSONArray("temperature_2m_max"), min = daily.getJSONArray("temperature_2m_min");
                        JSONObject out = new JSONObject();
                        out.put("t", cur.getDouble("temperature_2m"));
                        out.put("code", cur.getInt("weather_code"));
                        out.put("max", max.getDouble(0));
                        out.put("min", min.getDouble(0));
                        p.edit().putString("weather", out.toString()).putLong("weather_at", now).apply();
                        changed = true;
                    } catch (Throwable e) {
                        FileLog.e(e);
                    }
                }
                String d = day();
                if (!d.equals(p.getString("prayer_day", ""))) {
                    try {
                        // MWL angles with the Hanafi Asr used in Uzbekistan
                        JSONObject t = new JSONObject(get("https://api.aladhan.com/v1/timings/" + d + "?latitude=" + c[0] + "&longitude=" + c[1] + "&method=3&school=1"))
                                .getJSONObject("data").getJSONObject("timings");
                        JSONObject out = new JSONObject();
                        for (String k : new String[]{"Fajr", "Sunrise", "Dhuhr", "Asr", "Maghrib", "Isha"}) {
                            String v = t.optString(k, "");
                            if (v.length() > 5) v = v.substring(0, 5);
                            out.put(k, v);
                        }
                        p.edit().putString("prayer", out.toString()).putString("prayer_day", d).apply();
                        changed = true;
                    } catch (Throwable e) {
                        FileLog.e(e);
                    }
                }
            }
            if (changed && done != null) AndroidUtilities.runOnUIThread(done);
        });
    }

    private static String get(String address) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(address).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(15000);
        c.setRequestProperty("Accept", "application/json");
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (out.size() > 512 * 1024) break;
            }
            return out.toString("UTF-8");
        } finally {
            c.disconnect();
        }
    }

    /** WMO weather code in plain Uzbek. */
    public static String sky(int code) {
        if (code == 0) return "Ochiq osmon";
        if (code == 1) return "Asosan ochiq";
        if (code == 2) return "Qisman bulutli";
        if (code == 3) return "Bulutli";
        if (code == 45 || code == 48) return "Tuman";
        if (code >= 51 && code <= 57) return "Mayda yomg‘ir";
        if (code >= 61 && code <= 67) return "Yomg‘ir";
        if (code >= 71 && code <= 77) return "Qor";
        if (code >= 80 && code <= 82) return "Jala";
        if (code == 85 || code == 86) return "Qor yog‘moqda";
        if (code >= 95) return "Momaqaldiroq";
        return "";
    }

    public static final String[] PRAYER_KEYS = {"Fajr", "Sunrise", "Dhuhr", "Asr", "Maghrib", "Isha"};
    public static final String[] PRAYER_NAMES = {"Bomdod", "Quyosh", "Peshin", "Asr", "Shom", "Xufton"};
}
