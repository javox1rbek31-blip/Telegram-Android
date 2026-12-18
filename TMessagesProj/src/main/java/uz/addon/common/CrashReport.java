package uz.addon.common;

import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * Crash and freeze reports, sent only to the owner's own server (POST /crash).
 * A report holds the kind (crash or freeze), the exception classes and code lines,
 * the thread, the phone model, the Android and app versions. No exception message is kept,
 * since a message can carry text from a chat; nothing else of the user's is in it.
 */
public final class CrashReport {

    private CrashReport() {
    }

    private static final int MAX = 48_000;
    private static final long FREEZE_MS = 3_000;
    private static File dir;
    private static String version = "?";

    public static void install(Context context) {
        try {
            dir = new File(context.getFilesDir(), "addon_crash");
            if (!dir.isDirectory() && !dir.mkdirs()) return;
            try {
                version = context.getPackageManager().getPackageInfo(context.getPackageName(), 0).versionName;
            } catch (Throwable ignore) {
            }
            Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
            Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
                try {
                    save("crash", t.getName(), trace(e));
                } catch (Throwable ignore) {
                }
                if (prev != null) prev.uncaughtException(t, e);
            });
            watchFreezes();
            final Context app = context.getApplicationContext();
            Thread t = new Thread(() -> { // reading exit records and sending is slow: keep it off the start-up path
                try {
                    lastExits(app);
                    sendSaved();
                } catch (Throwable ignore) {
                }
            }, "addon-crash-send");
            t.setDaemon(true);
            t.setPriority(Thread.MIN_PRIORITY);
            t.start();
        } catch (Throwable ignore) {
        }
    }

    /**
     * Android 11+: why the app's earlier runs ended (a native crash, a freeze, the system closing it),
     * which the Java handler above cannot see. Only the reason, the signal or exit code, and for a
     * freeze the main thread's code lines; no exception message, as it can carry chat text.
     */
    private static void lastExits(Context context) {
        if (android.os.Build.VERSION.SDK_INT < 30) return;
        try {
            android.app.ActivityManager am = (android.app.ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) return;
            android.content.SharedPreferences p = context.getSharedPreferences("addon_crash", Context.MODE_PRIVATE);
            long seen = p.getLong("exit_seen", 0);
            long newest = seen;
            java.util.List<android.app.ApplicationExitInfo> list = am.getHistoricalProcessExitReasons(null, 0, 5);
            String shown = null;
            for (android.app.ApplicationExitInfo x : list) {
                if (!context.getPackageName().equals(x.getProcessName())) continue;
                if (shown == null) shown = label(x); // the list is newest first
                if (x.getTimestamp() <= seen) continue;
                newest = Math.max(newest, x.getTimestamp());
                int r = x.getReason();
                boolean onScreen = x.getImportance() <= android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE;
                if (!onScreen && r != android.app.ApplicationExitInfo.REASON_ANR
                        && r != android.app.ApplicationExitInfo.REASON_CRASH_NATIVE) continue; // a closed app in the background is normal
                StringBuilder sb = new StringBuilder("exit reason ").append(r).append(" status ").append(x.getStatus())
                        .append(" importance ").append(x.getImportance())
                        .append(" pss ").append(x.getPss()).append(" rss ").append(x.getRss()).append('\n');
                if (r == android.app.ApplicationExitInfo.REASON_ANR) {
                    try (java.io.InputStream in = x.getTraceInputStream()) {
                        if (in != null) mainThread(sb, in);
                    } catch (Throwable ignore) {
                    }
                }
                save("exit", "-", sb.toString());
            }
            if (shown != null) p.edit().putString("exit_text", shown).apply();
            if (newest > seen) p.edit().putLong("exit_seen", newest).apply();
        } catch (Throwable ignore) {
        }
    }

    /** The last way the app was closed, in plain words, for the settings row; null before Android 11. */
    public static String lastExitText(Context context) {
        if (android.os.Build.VERSION.SDK_INT < 30) return null;
        return context.getSharedPreferences("addon_crash", Context.MODE_PRIVATE).getString("exit_text", null);
    }

    @android.annotation.TargetApi(30)
    private static String label(android.app.ApplicationExitInfo x) {
        String why;
        switch (x.getReason()) {
            case android.app.ApplicationExitInfo.REASON_ANR: why = "Ilova qotib qoldi va Android uni yopdi"; break;
            case android.app.ApplicationExitInfo.REASON_CRASH: why = "Ilova xatosi"; break;
            case android.app.ApplicationExitInfo.REASON_CRASH_NATIVE: why = "Ilovaning ichki xatosi (signal " + x.getStatus() + ")"; break;
            case android.app.ApplicationExitInfo.REASON_LOW_MEMORY: why = "Telefon xotirasi kam, Android yopdi"; break;
            case android.app.ApplicationExitInfo.REASON_SIGNALED: why = "Telefon tizimi yopdi (signal " + x.getStatus() + ")"; break;
            case android.app.ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE: why = "Ko‘p quvvat ishlatgani uchun tizim yopdi"; break;
            case android.app.ApplicationExitInfo.REASON_USER_REQUESTED:
            case android.app.ApplicationExitInfo.REASON_USER_STOPPED: why = "Siz yopdingiz"; break;
            case android.app.ApplicationExitInfo.REASON_EXIT_SELF: why = "Ilovaning o‘zi yopildi"; break;
            default: why = "Boshqa sabab (kod " + x.getReason() + ")";
        }
        boolean onScreen = x.getImportance() <= android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE;
        String when = new java.text.SimpleDateFormat("dd.MM HH:mm", java.util.Locale.US).format(new java.util.Date(x.getTimestamp()));
        return when + ": " + why + (onScreen ? ", ekranda ochiq turganda" : ", orqa fonda");
    }

    /** From an ANR trace: the "main" thread's code lines only. */
    private static void mainThread(StringBuilder sb, java.io.InputStream in) throws Exception {
        java.io.BufferedReader br = new java.io.BufferedReader(new java.io.InputStreamReader(in, StandardCharsets.UTF_8));
        String line;
        boolean on = false;
        int n = 0;
        while ((line = br.readLine()) != null && n < 120) {
            if (line.startsWith("\"main\"")) on = true;
            else if (on && line.trim().isEmpty()) break;
            if (on && (line.trim().startsWith("at ") || line.trim().startsWith("native:") || line.startsWith("\"main\""))) {
                sb.append(line.trim()).append('\n');
                n++;
            }
        }
    }

    /** The exception chain without its messages: class names and code lines only. */
    static String trace(Throwable e) {
        StringBuilder sb = new StringBuilder();
        int depth = 0;
        while (e != null && depth++ < 6) {
            if (depth > 1) sb.append("Caused by: ");
            sb.append(e.getClass().getName()).append('\n');
            frames(sb, e.getStackTrace(), 60);
            if (e.getCause() == e) break;
            e = e.getCause();
        }
        return sb.toString();
    }

    private static void frames(StringBuilder sb, StackTraceElement[] st, int limit) {
        for (int i = 0; i < st.length && i < limit; i++) sb.append("  at ").append(st[i]).append('\n');
        if (st.length > limit) sb.append("  ... ").append(st.length - limit).append(" more\n");
    }

    /** A main thread that does not answer for FREEZE_MS: its code line is kept, once per freeze. Checked every second. */
    private static void watchFreezes() {
        Handler main = new Handler(Looper.getMainLooper());
        Thread w = new Thread(() -> {
            final long[] answered = {SystemClock.uptimeMillis()};
            long asked = 0;
            long lastTick = SystemClock.uptimeMillis();
            boolean reported = false;
            while (true) {
                try {
                    Thread.sleep(1_000);
                } catch (InterruptedException e) {
                    return;
                }
                long now = SystemClock.uptimeMillis();
                if (now - lastTick > 2_500) { // this watcher itself was paused (the system froze the app): start over
                    lastTick = now;
                    synchronized (answered) {
                        answered[0] = now;
                    }
                    asked = 0;
                    reported = false;
                    continue;
                }
                lastTick = now;
                boolean waiting;
                synchronized (answered) {
                    waiting = asked > answered[0];
                }
                if (!waiting) {
                    asked = now;
                    reported = false;
                    main.post(() -> {
                        synchronized (answered) {
                            answered[0] = SystemClock.uptimeMillis();
                        }
                    });
                } else if (!reported && now - asked >= FREEZE_MS && !android.os.Debug.isDebuggerConnected()) {
                    reported = true;
                    try {
                        StringBuilder sb = new StringBuilder("main thread not answering for " + (now - asked) / 1000 + " s\n");
                        frames(sb, Looper.getMainLooper().getThread().getStackTrace(), 80);
                        save("freeze", "main", sb.toString());
                        sendSaved();
                    } catch (Throwable ignore) {
                    }
                }
            }
        }, "addon-freeze-watch");
        w.setDaemon(true);
        w.setPriority(Thread.MIN_PRIORITY);
        w.start();
    }

    private static synchronized void save(String kind, String thread, String trace) throws Exception {
        if (dir == null) return;
        File[] old = dir.listFiles();
        if (old != null && old.length >= 10) { // the server has not been reached yet: drop the oldest, keep the newest
            java.util.Arrays.sort(old, (a, b) -> Long.compare(a.lastModified(), b.lastModified()));
            for (int i = 0; i <= old.length - 10; i++) old[i].delete();
        }
        JSONObject j = new JSONObject()
                .put("kind", kind)
                .put("time", System.currentTimeMillis())
                .put("uptimeSec", SystemClock.elapsedRealtime() / 1000)
                .put("thread", thread)
                .put("device", Build.MANUFACTURER + " " + Build.MODEL)
                .put("android", Build.VERSION.RELEASE + " (SDK " + Build.VERSION.SDK_INT + ")")
                .put("app", version)
                .put("trace", trace.length() > MAX ? trace.substring(0, MAX) : trace);
        File f = new File(dir, kind + "_" + System.currentTimeMillis() + ".json");
        try (OutputStream o = new FileOutputStream(f)) {
            o.write(j.toString().getBytes(StandardCharsets.UTF_8));
        }
    }

    /** Sends the saved reports in the background; each one is deleted once the server has it. */
    private static final Object SEND_LOCK = new Object();

    private static void sendSaved() {
        String base = AddonKeys.aiServer().trim();
        String token = AddonKeys.openrouterKey().trim();
        if (base.isEmpty() || token.isEmpty() || dir == null) return;
        Thread t = new Thread(() -> {
            synchronized (SEND_LOCK) { // one sender at a time, so no report goes twice
                File[] files = dir.listFiles();
                if (files == null) return;
                for (File f : files) {
                    try {
                        if (!f.isFile()) continue;
                        byte[] body = Files.readAllBytes(f.toPath());
                        if (post(base + "/crash", token, body)) f.delete();
                    } catch (Throwable ignore) {
                        return;
                    }
                }
            }
        }, "addon-crash-send");
        t.setDaemon(true);
        t.start();
    }

    private static boolean post(String url, String token, byte[] body) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setRequestMethod("POST");
            c.setConnectTimeout(10_000);
            c.setReadTimeout(10_000);
            c.setDoOutput(true);
            c.setUseCaches(false);
            c.setRequestProperty("Authorization", "Bearer " + token);
            c.setRequestProperty("Content-Type", "application/json");
            c.setFixedLengthStreamingMode(body.length);
            try (OutputStream o = c.getOutputStream()) {
                o.write(body);
            }
            int code = c.getResponseCode();
            return code == 200 || code == 204 || code == 413;
        } finally {
            c.disconnect();
        }
    }
}
