package uz.addon.niqob;

import android.app.ActivityManager;
import android.content.Context;
import android.os.Process;

import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;

import java.io.File;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * "Erase after 5 wrong codes": every signed-in account is logged out on Telegram's side
 * (when the internet lets it within a few seconds), then Android erases all of the app's
 * data, which also closes the app. Runs off the main thread.
 */
final class Wipe {

    private Wipe() {
    }

    static void now(Context c) {
        try {
            int n = 0;
            for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
                if (UserConfig.getInstance(a).isClientActivated()) n++;
            }
            if (n > 0) {
                CountDownLatch done = new CountDownLatch(n);
                for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
                    if (!UserConfig.getInstance(a).isClientActivated()) continue;
                    ConnectionsManager.getInstance(a).sendRequest(new TLRPC.TL_auth_logOut(), (response, error) -> done.countDown());
                }
                done.await(4, TimeUnit.SECONDS);
            }
        } catch (Throwable ignored) {
        }
        boolean cleared = false;
        try {
            ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
            cleared = am != null && am.clearApplicationUserData();
        } catch (Throwable ignored) {
        }
        if (!cleared) { // should not happen; erase what we can and stop
            erase(c.getFilesDir().getParentFile());
            File ext = c.getExternalFilesDir(null);
            if (ext != null) erase(ext.getParentFile());
            Process.killProcess(Process.myPid());
        }
    }

    private static void erase(File f) {
        if (f == null) return;
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) erase(k);
        f.delete();
    }
}
