package uz.addon.ekran;

import android.app.Activity;
import android.view.Window;
import android.view.WindowManager;

import uz.addon.common.Opt;

/**
 * Screenshots and screen video show the app's windows black, and the recent-apps list shows no preview.
 * Telegram clears FLAG_SECURE in a few places when it no longer needs it; keep() puts it back.
 */
public final class Secure {

    private Secure() {
    }

    public static boolean on() {
        try {
            return Opt.on(Opt.NO_SCREENSHOT);
        } catch (Throwable t) {
            return false;
        }
    }

    public static void apply(Window w) {
        if (w != null && on()) w.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    }

    /** From onWindowAttributesChanged: re-adds the flag if something took it off. */
    public static void keep(Window w, WindowManager.LayoutParams p) {
        if (w != null && p != null && (p.flags & WindowManager.LayoutParams.FLAG_SECURE) == 0 && on()) {
            w.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        }
    }

    /** For windows added straight to the window manager (photo and story viewers). */
    public static int flags(int flags) {
        return on() ? flags | WindowManager.LayoutParams.FLAG_SECURE : flags;
    }

    /** Every activity of the app, the small ones too (popup reply, call screens, pickers). */
    public static void install(android.app.Application app) {
        try {
            app.registerActivityLifecycleCallbacks(new android.app.Application.ActivityLifecycleCallbacks() {
                @Override public void onActivityCreated(Activity a, android.os.Bundle b) { apply(a.getWindow()); }
                @Override public void onActivityStarted(Activity a) { }
                @Override public void onActivityResumed(Activity a) { apply(a.getWindow()); }
                @Override public void onActivityPaused(Activity a) { }
                @Override public void onActivityStopped(Activity a) { }
                @Override public void onActivitySaveInstanceState(Activity a, android.os.Bundle b) { }
                @Override public void onActivityDestroyed(Activity a) { }
            });
        } catch (Throwable ignore) {
        }
    }

    /** For dialogs that set their own window flags: keeps the screen hidden from screenshots. */
    public static WindowManager.LayoutParams params(WindowManager.LayoutParams p) {
        if (p != null && on()) p.flags |= WindowManager.LayoutParams.FLAG_SECURE;
        return p;
    }

    /** The setting was switched: applies to the open screen at once. */
    public static void changed(Activity a, boolean now) {
        if (a == null) return;
        Window w = a.getWindow();
        if (w == null) return;
        if (now) w.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        else if (!org.telegram.messenger.FlagSecureReason.isSecuredNow(w)) w.clearFlags(WindowManager.LayoutParams.FLAG_SECURE); // a secret chat still keeps it
    }
}
