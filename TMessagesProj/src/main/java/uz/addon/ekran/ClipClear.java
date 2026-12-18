package uz.addon.ekran;

import android.content.ClipData;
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
                if (!Opt.on(Opt.CLIP_CLEAR)) return;
                if (org.telegram.messenger.ApplicationLoader.mainInterfacePaused) return; // another app copied
                H.postDelayed(CLEAR, AFTER_MS);
            });
        } catch (Throwable ignore) {
        }
    }

    private static void clear() {
        if (cm == null || !Opt.on(Opt.CLIP_CLEAR)) return;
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
