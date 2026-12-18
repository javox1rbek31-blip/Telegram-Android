package uz.addon.ekran;

import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import uz.addon.common.Opt;

/**
 * Text copied while the app is open is cleared from the phone's clipboard a minute later.
 * The clip itself is never read; only that it changed.
 */
public final class ClipClear {

    private ClipClear() {
    }

    private static final long AFTER_MS = 60_000;
    private static final Handler H = new Handler(Looper.getMainLooper());
    private static ClipboardManager cm;
    private static boolean clearing;
    private static final Runnable CLEAR = ClipClear::clear;

    /** Main thread, once. */
    public static void install(Context context) {
        try {
            if (cm != null) return;
            cm = (ClipboardManager) context.getApplicationContext().getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm == null) return;
            cm.addPrimaryClipChangedListener(() -> {
                if (clearing) return;
                H.removeCallbacks(CLEAR);
                pending = false;
                if (!Opt.on(Opt.CLIP_CLEAR)) return;
                if (org.telegram.messenger.ApplicationLoader.mainInterfacePaused) return; // another app copied
                stamp = stampNow();
                if (stamp == 0) return; // nothing was copied (the clip was emptied)
                H.postDelayed(CLEAR, AFTER_MS);
            });
        } catch (Throwable ignore) {
        }
    }

    private static boolean pending;
    private static long stamp;

    /** When the copy happened, or 0 if the clipboard is empty or can't be seen. -1 where Android gives no time. */
    private static long stampNow() {
        try {
            ClipDescription d = cm.getPrimaryClipDescription();
            if (d == null) return 0;
            return Build.VERSION.SDK_INT >= 26 ? d.getTimestamp() : -1;
        } catch (Throwable t) {
            return 0;
        }
    }

    /** From the app's screen coming back: a clear that was due while the app was away runs now. */
    public static void resumed() {
        if (pending) {
            pending = false;
            H.removeCallbacks(CLEAR);
            H.postDelayed(CLEAR, 300);
        }
    }

    private static void clear() {
        if (cm == null || !Opt.on(Opt.CLIP_CLEAR)) return;
        // Away from the app, Android may hide what another app copied since: wait until the app is open again.
        if (org.telegram.messenger.ApplicationLoader.mainInterfacePaused) {
            pending = true;
            return;
        }
        long now = stampNow();
        if (now == 0 || (stamp > 0 && now != stamp)) return; // something else was copied since: leave it
        clearing = true;
        try {
            if (Build.VERSION.SDK_INT >= 28) cm.clearPrimaryClip();
            else cm.setPrimaryClip(ClipData.newPlainText("", ""));
        } catch (Throwable ignore) {
        } finally {
            H.post(() -> clearing = false);
        }
    }
}
