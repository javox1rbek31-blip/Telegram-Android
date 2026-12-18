package uz.addon.common;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.NotificationsController;
import org.telegram.messenger.UserConfig;

/**
 * "Only inside the app": while the app is not open on screen, no message or call shows on the
 * phone at all (no banner, no lock screen, no sound, no number on the icon). Inside the app,
 * notifications work as usual, and they are cleared the moment he leaves.
 */
public final class Quiet {
    private Quiet() {}

    public static boolean on() {
        try {
            return Opt.on(Opt.INAPP_ONLY);
        } catch (Throwable e) {
            return false;
        }
    }

    /** True when nothing may show right now. */
    public static boolean hideNow() {
        return on() && (ApplicationLoader.mainInterfacePaused || !ApplicationLoader.isScreenOn);
    }

    /** He left the app: take every notification of every account off the phone. */
    public static void onLeave() {
        if (!on()) return;
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            if (!UserConfig.isValidAccount(a) || !UserConfig.getInstance(a).isClientActivated()) continue;
            NotificationsController.getInstance(a).addonHideAll();
        }
    }
}
