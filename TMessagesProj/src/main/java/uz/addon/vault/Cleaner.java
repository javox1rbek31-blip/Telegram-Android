package uz.addon.vault;

import android.content.SharedPreferences;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.CacheByChatsController;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.ImageLoader;
import org.telegram.messenger.MediaDataController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;

import uz.addon.common.Opt;

/**
 * Telegram's cache: photos, videos, files, voice, stories and stickers it downloaded to show chats.
 * One tap clears it all; the auto switch keeps chat media for a week only.
 * The app's own gallery, drafts and logins are never touched.
 */
public final class Cleaner {

    private static final String DONE_KEY = "addon_cleaner_applied";
    private static final int[] TYPES = {
            CacheByChatsController.KEEP_MEDIA_TYPE_USER,
            CacheByChatsController.KEEP_MEDIA_TYPE_GROUP,
            CacheByChatsController.KEEP_MEDIA_TYPE_CHANNEL
    };

    private Cleaner() {
    }

    // --- auto clean (49) ---------------------------------------------------------------------------

    /** Once, at start: the switch is on by default, so its one-week rule is set the first time. */
    public static void ensure() {
        SharedPreferences p = SharedConfig.getPreferences();
        if (p.getBoolean(DONE_KEY, false)) return;
        p.edit().putBoolean(DONE_KEY, true).apply();
        if (Opt.on(Opt.CLEANER)) apply(true);
    }

    /** On: media from chats, groups and channels is kept a week. Off: Telegram's own defaults again. */
    public static void apply(boolean on) {
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            try {
                CacheByChatsController c = MessagesController.getInstance(a).getCacheByChatsController();
                for (int type : TYPES) {
                    c.setKeepMedia(type, on ? CacheByChatsController.KEEP_MEDIA_ONE_WEEK : CacheByChatsController.getDefault(type));
                }
            } catch (Exception e) {
                FileLog.e(e);
            }
        }
        SharedConfig.getPreferences().edit().putBoolean(DONE_KEY, true).apply();
    }

    // --- one tap clear -----------------------------------------------------------------------------

    private static ArrayList<File> dirs() {
        ArrayList<File> out = new ArrayList<>();
        HashSet<String> seen = new HashSet<>();
        int[] kinds = {
                FileLoader.MEDIA_DIR_IMAGE, FileLoader.MEDIA_DIR_IMAGE_PUBLIC,
                FileLoader.MEDIA_DIR_VIDEO, FileLoader.MEDIA_DIR_VIDEO_PUBLIC,
                FileLoader.MEDIA_DIR_DOCUMENT, FileLoader.MEDIA_DIR_FILES,
                FileLoader.MEDIA_DIR_AUDIO, FileLoader.MEDIA_DIR_STORIES,
                FileLoader.MEDIA_DIR_CACHE
        };
        for (int k : kinds) {
            try {
                File d = FileLoader.checkDirectory(k);
                if (d != null && d.isDirectory() && seen.add(d.getAbsolutePath())) out.add(d);
            } catch (Exception e) {
                FileLog.e(e);
            }
        }
        try {
            File w = ApplicationLoader.getFilesDirFixed("rasterized/wallpaper");
            if (w != null && w.isDirectory() && seen.add(w.getAbsolutePath())) out.add(w);
        } catch (Exception e) {
            FileLog.e(e);
        }
        return out;
    }

    private static boolean skip(File f) {
        String n = f.getName();
        return ".".equals(n) || ".nomedia".equals(n) || (f.isDirectory() && ("drafts".equals(n) || "vault".equals(n)));
    }

    private static long sizeOf(File f) {
        if (skip(f)) return 0;
        if (f.isFile()) return f.length();
        File[] list = f.listFiles();
        if (list == null) return 0;
        long s = 0;
        for (File c : list) s += sizeOf(c);
        return s;
    }

    private static long wipe(File f) {
        if (skip(f)) return 0;
        if (f.isFile()) {
            long s = f.length();
            return f.delete() ? s : 0;
        }
        File[] list = f.listFiles();
        if (list == null) return 0;
        long s = 0;
        for (File c : list) s += wipe(c);
        return s;
    }

    /** How much the cache takes now; answered on the main thread. */
    public static void size(Utilities.Callback<Long> done) {
        Utilities.globalQueue.postRunnable(() -> {
            long s = 0;
            for (File d : dirs()) s += sizeOf(d);
            final long total = s;
            AndroidUtilities.runOnUIThread(() -> done.run(total));
        });
    }

    /** Clears it; answers with the freed bytes on the main thread. */
    public static void clear(Utilities.Callback<Long> done) {
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            if (!UserConfig.getInstance(a).isClientActivated()) continue;
            try {
                FileLoader.getInstance(a).cancelLoadAllFiles();
            } catch (Exception e) {
                FileLog.e(e);
            }
        }
        FileLoader.getInstance(UserConfig.selectedAccount).getFileLoaderQueue().postRunnable(() -> Utilities.globalQueue.postRunnable(() -> {
            long freed = 0;
            for (File d : dirs()) freed += wipe(d);
            for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
                if (!UserConfig.getInstance(a).isClientActivated()) continue;
                try {
                    FileLoader.getInstance(a).clearFilePaths();
                    FileLoader.getInstance(a).checkCurrentDownloadsFiles();
                } catch (Exception e) {
                    FileLog.e(e);
                }
            }
            final long total = freed;
            AndroidUtilities.runOnUIThread(() -> {
                ImageLoader.getInstance().clearMemory();
                for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
                    if (!UserConfig.getInstance(a).isClientActivated()) continue;
                    try {
                        MediaDataController.getInstance(a).checkAllMedia(true);
                    } catch (Exception e) {
                        FileLog.e(e);
                    }
                }
                if (done != null) done.run(total);
            });
        }));
    }
}
