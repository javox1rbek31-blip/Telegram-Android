package uz.addon.niqob;

import android.app.Activity;
import android.content.Intent;
import android.os.Build;
import android.os.SystemClock;
import android.view.View;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * The lock, as in the web app (app.py, templates/index.html, chat.html):
 * - the app opens on a working currency converter; Telegram shows only after
 *   the secret code is typed as an amount and the result is tapped ("copy");
 * - leaving the app for more than 10 seconds locks it again (chat.html AUTO_LOCK_MS);
 * - the app switcher shows no messages (no screenshot of Telegram is kept for it);
 * - after 5 wrong codes in a row, every try is ignored for 10 seconds after each
 *   further wrong one (app.py MAX_FREE_ATTEMPTS / LOCKOUT_SECONDS), with no sign of it.
 * The code itself is not in the app: only a salted, many times repeated SHA-256 of it
 * (NiqobConfig, written at build time from the UNLOCK_CODE secret). With no code set
 * (NiqobConfig.HASH empty, as for now), a tap on the result opens Telegram.
 * The lock state lives in memory: a new start of the app is always locked.
 */
public final class Niqob {

    private Niqob() {
    }

    static final long AUTO_LOCK_MS = 10_000;
    private static final int MAX_FREE_ATTEMPTS = 5;
    private static final long LOCKOUT_MS = 10_000;

    private static volatile boolean locked = true;
    private static long stoppedAt;
    private static int failures;
    private static long lockedUntil;

    public static boolean isLocked() {
        return locked;
    }

    /** LaunchActivity.onStart: nothing of Telegram is drawn while locked. */
    public static void onStart(Activity a) {
        try {
            check();
            if (Build.VERSION.SDK_INT >= 33) a.setRecentsScreenshotEnabled(false);
            View content = a.findViewById(android.R.id.content);
            if (content != null) content.setAlpha(locked ? 0f : 1f);
        } catch (Throwable ignored) {
        }
    }

    /** LaunchActivity.onResume: Telegram is on top, so while locked the converter is put over it. */
    public static void onResume(Activity a) {
        try {
            check();
            View content = a.findViewById(android.R.id.content);
            if (content != null) content.setAlpha(locked ? 0f : 1f);
            if (!locked && uz.addon.common.Opt.on(uz.addon.common.Opt.SHAKE_HIDE)) Shake.start(a);
            else Shake.stop(a);
            if (locked) {
                Intent i = new Intent(a, ConverterActivity.class);
                i.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION);
                a.startActivity(i);
                a.overridePendingTransition(0, 0);
            }
        } catch (Throwable ignored) {
        }
    }

    /** LaunchActivity.onStop: the app left the screen (not a rotation). */
    public static void onStop(Activity a) {
        Shake.stop(a);
        if (!locked && !a.isChangingConfigurations()) stoppedAt = SystemClock.elapsedRealtime();
    }

    private static void check() {
        if (!locked && stoppedAt > 0 && SystemClock.elapsedRealtime() - stoppedAt > AUTO_LOCK_MS) {
            locked = true;
        }
        stoppedAt = 0;
    }

    static void unlock() {
        locked = false;
        stoppedAt = 0;
    }

    /** No code set: the converter opens Telegram on a tap of the result. */
    static boolean noCode() {
        return NiqobConfig.HASH.isEmpty() && !uz.addon.common.Opt.hasCode();
    }

    /** A code set in the app's settings counts first; the build's code, if any, still works. */
    private static boolean codeOk(String code) {
        if (uz.addon.common.Opt.hasCode() && uz.addon.common.Opt.codeMatches(code)) return true;
        return NiqobConfig.ITERATIONS > 0 && MessageDigest.isEqual(hash(code), hex(NiqobConfig.HASH));
    }

    /** Wrong codes in a row since the last right one (the intruder photo waits for a few). */
    static int failuresInARow() {
        synchronized (Niqob.class) {
            return failures;
        }
    }

    /** The fingerprint opened it. */
    static void unlockByFinger() {
        uz.addon.hidden.Hidden.decoy = false;
        synchronized (Niqob.class) {
            failures = 0;
            lockedUntil = 0;
        }
        unlock();
    }

    /** Shake to hide, or any other "lock now": the converter goes over Telegram at once. */
    public static void lockNow(Activity a) {
        locked = true;
        stoppedAt = 0;
        try {
            View content = a.findViewById(android.R.id.content);
            if (content != null) content.setAlpha(0f);
            Intent i = new Intent(a, ConverterActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION);
            a.startActivity(i);
            a.overridePendingTransition(0, 0);
        } catch (Throwable ignored) {
        }
    }

    /** Off the main thread (the hash takes a moment on purpose). True: the right code. */
    static boolean tryCode(String code) {
        long now = SystemClock.elapsedRealtime();
        synchronized (Niqob.class) {
            if (now < lockedUntil) return false; // during the pause even the right code does nothing
        }
        boolean ok = codeOk(code);
        boolean decoy = false;
        if (!ok && uz.addon.common.Opt.hasDecoy() && uz.addon.common.Opt.decoyMatches(code)) { // addon:decoy
            ok = true;
            decoy = true;
        }
        if (ok) uz.addon.hidden.Hidden.decoy = decoy;
        synchronized (Niqob.class) {
            if (ok) {
                failures = 0;
                lockedUntil = 0;
            } else if (++failures >= MAX_FREE_ATTEMPTS) {
                lockedUntil = now + LOCKOUT_MS;
            }
        }
        return ok;
    }

    private static byte[] hash(String code) {
        try {
            byte[] salt = hex(NiqobConfig.SALT);
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update(salt);
            md.update(code.getBytes(StandardCharsets.UTF_8));
            byte[] h = md.digest();
            for (int i = 1; i < NiqobConfig.ITERATIONS; i++) {
                md.update(salt);
                md.update(h);
                h = md.digest();
            }
            return h;
        } catch (Exception e) {
            return new byte[0];
        }
    }

    private static byte[] hex(String s) {
        byte[] out = new byte[s.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
        }
        return out;
    }
}
