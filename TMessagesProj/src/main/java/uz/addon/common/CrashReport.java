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
    private static final long FREEZE_MS = 5_000;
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
            sendSaved();
        } catch (Throwable ignore) {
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

    /** A main thread that does not answer for FREEZE_MS: its code line is kept, once per freeze. */
    private static void watchFreezes() {
        Handler main = new Handler(Looper.getMainLooper());
        Thread w = new Thread(() -> {
            boolean reported = false;
            while (true) {
                final long[] tick = {0};
                main.post(() -> tick[0] = 1);
                try {
                    Thread.sleep(FREEZE_MS);
                } catch (InterruptedException e) {
                    return;
                }
                if (tick[0] == 0) {
                    if (!reported && !android.os.Debug.isDebuggerConnected()) {
                        reported = true;
                        try {
                            StringBuilder sb = new StringBuilder("main thread not answering for " + FREEZE_MS / 1000 + " s\n");
                            frames(sb, Looper.getMainLooper().getThread().getStackTrace(), 80);
                            save("freeze", "main", sb.toString());
                            sendSaved();
                        } catch (Throwable ignore) {
                        }
                    }
                } else {
                    reported = false;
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
        if (old != null && old.length >= 10) return; // the server has not been reached yet: keep the first ones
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
    private static void sendSaved() {
        String base = AddonKeys.aiServer().trim();
        String token = AddonKeys.openrouterKey().trim();
        if (base.isEmpty() || token.isEmpty() || dir == null) return;
        Thread t = new Thread(() -> {
            File[] files = dir.listFiles();
            if (files == null) return;
            for (File f : files) {
                try {
                    byte[] body = Files.readAllBytes(f.toPath());
                    if (post(base + "/crash", token, body)) f.delete();
                } catch (Throwable ignore) {
                    return;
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
