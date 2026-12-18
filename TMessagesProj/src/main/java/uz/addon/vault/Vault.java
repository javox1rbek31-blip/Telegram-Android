package uz.addon.vault;

import android.app.DownloadManager;
import android.content.Context;
import android.net.Uri;
import android.os.Environment;
import android.webkit.MimeTypeMap;

import androidx.core.content.FileProvider;

import org.telegram.messenger.AccountInstance;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.SendMessagesHelper;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import uz.addon.common.Opt;

/**
 * The app's own gallery: files kept in the app's private storage, never in the phone's gallery.
 * Saved photos, videos and downloads land here while the switch is on; the files are only
 * reachable from inside the app.
 */
public final class Vault {
    private Vault() {
    }

    public static final String SAVED = "saved";
    public static final String INTRUDERS = "intruders";

    public static File dir(Context c, String kind) {
        File d = new File(new File(c.getFilesDir(), "vault"), kind);
        if (!d.isDirectory()) d.mkdirs();
        return d;
    }

    /** Where the system download manager puts mini app downloads: the app's own folder, hidden from the gallery. */
    public static File downloadsDir(Context c) {
        File base = c.getExternalFilesDir("vault");
        if (base == null) return null;
        if (!base.isDirectory()) base.mkdirs();
        try {
            File nomedia = new File(base, ".nomedia");
            if (!nomedia.exists()) nomedia.createNewFile();
        } catch (Exception ignored) {
        }
        return base;
    }

    /** All files, newest first. */
    public static List<File> list(Context c) {
        List<File> out = new ArrayList<>();
        for (String k : new String[]{SAVED, INTRUDERS}) {
            File[] fs = dir(c, k).listFiles();
            if (fs != null) out.addAll(Arrays.asList(fs));
        }
        File dl = downloadsDir(c);
        if (dl != null) {
            File[] fs = dl.listFiles();
            if (fs != null) {
                for (File f : fs) {
                    if (f.isFile() && !f.getName().startsWith(".")) out.add(f);
                }
            }
        }
        out.removeIf(f -> !f.isFile() || f.length() == 0);
        out.sort((a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        return out;
    }

    public static long size(Context c) {
        long n = 0;
        for (File f : list(c)) n += f.length();
        return n;
    }

    public static void clear(Context c) {
        for (File f : list(c)) f.delete();
    }

    public static boolean isImage(File f) {
        String n = f.getName().toLowerCase();
        return n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png") || n.endsWith(".webp") || n.endsWith(".gif") || n.endsWith(".heic");
    }

    public static boolean isVideo(File f) {
        String n = f.getName().toLowerCase();
        return n.endsWith(".mp4") || n.endsWith(".mov") || n.endsWith(".webm") || n.endsWith(".mkv") || n.endsWith(".3gp");
    }

    public static String mime(File f) {
        String n = f.getName();
        int dot = n.lastIndexOf('.');
        String m = dot >= 0 ? MimeTypeMap.getSingleton().getMimeTypeFromExtension(n.substring(dot + 1).toLowerCase()) : null;
        return m != null ? m : "application/octet-stream";
    }

    /** A content address other parts of the app (a mini app's file picker) can read. */
    public static Uri uri(Context c, File f) {
        try {
            return FileProvider.getUriForFile(c, ApplicationLoader.getApplicationId() + ".provider", f);
        } catch (Exception e) {
            FileLog.e(e);
            return Uri.fromFile(f);
        }
    }

    // --- saving ----------------------------------------------------------------------------------

    /** Photos (0), videos (1) and downloads (2) go here instead of the phone while the switch is on. */
    public static boolean redirect(int type) {
        if (System.currentTimeMillis() < phoneUntil) return false; // "save to the phone's gallery" was chosen
        return (type == 0 || type == 1 || type == 2) && Opt.on(Opt.PRIVATE_GALLERY);
    }

    public static final int OPTION_PHONE = 97001;
    public static final int OPTION_PHONE2 = 97002;
    private static volatile long phoneUntil;

    /** The next save (it starts within seconds) goes to the phone's own gallery. */
    public static void phoneOnce() {
        phoneUntil = System.currentTimeMillis() + 15_000;
    }

    /**
     * With the app's gallery on, a message's menu shows two rows in place of "Save to gallery":
     * one for the app's gallery, one for the phone's.
     */
    public static void splitSaveOptions(List<CharSequence> items, List<Integer> options, List<Integer> icons, int save, int save2) {
        if (!Opt.on(Opt.PRIVATE_GALLERY)) return;
        for (int i = 0; i < options.size(); i++) {
            int o = options.get(i);
            if (o != save && o != save2) continue;
            items.set(i, "Ilova galereyasiga saqlash");
            items.add(i + 1, "Telefon galereyasiga saqlash");
            options.add(i + 1, o == save ? OPTION_PHONE : OPTION_PHONE2);
            icons.add(i + 1, icons.get(i));
            i++;
        }
    }

    /** Copies a file into the gallery. Off the main thread. Returns its address, or null. */
    public static Uri keep(File src, String name) {
        Context c = ApplicationLoader.applicationContext;
        if (src == null || !src.exists()) return null;
        if (name == null || name.isEmpty()) name = src.getName();
        name = name.replaceAll("[\\\\/:*?\"<>|]", "_");
        File d = dir(c, SAVED);
        File dest = new File(d, name);
        if (dest.exists()) {
            int dot = name.lastIndexOf('.');
            String base = dot > 0 ? name.substring(0, dot) : name, ext = dot > 0 ? name.substring(dot) : "";
            for (int i = 1; dest.exists() && i < 1000; i++) dest = new File(d, base + " (" + i + ")" + ext);
        }
        try (InputStream in = new FileInputStream(src); OutputStream out = new FileOutputStream(dest)) {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        } catch (Exception e) {
            FileLog.e(e);
            dest.delete();
            return null;
        }
        return Uri.fromFile(dest);
    }

    /** Points a mini app or web download at the gallery while the switch is on. */
    public static void target(Context c, DownloadManager.Request request, String filename) {
        if (filename == null || filename.isEmpty()) filename = "file";
        if (Opt.on(Opt.PRIVATE_GALLERY) && downloadsDir(c) != null) {
            request.setDestinationInExternalFilesDir(c, "vault", filename);
        } else {
            request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, filename);
        }
    }

    // --- sending ---------------------------------------------------------------------------------

    /** Photos and videos as media, everything else as files. */
    public static void send(int account, long dialogId, List<File> files) {
        prepare(files, (media, docs) -> {
            AccountInstance ai = AccountInstance.getInstance(account);
            if (!media.isEmpty()) {
                SendMessagesHelper.prepareSendingMedia(ai, media, dialogId, null, null, null, null, false, media.size() > 1, null, true, 0, 0, 0, false, null, null, 0, false, 0, 0, null);
            }
            if (!docs.isEmpty()) {
                SendMessagesHelper.prepareSendingDocuments(ai, docs, docs, null, (String) null, null, dialogId, null, null, null, null, null, true, 0, null, null, 0, false, 0);
            }
        });
    }

    public interface Ready {
        void run(ArrayList<SendMessagesHelper.SendingMediaInfo> media, ArrayList<String> docs);
    }

    /**
     * Telegram refuses to send a file from the app's own private folder, where the gallery is.
     * So the picked files are copied, off the main thread, to the app's folder on the phone's
     * storage (only this app can open it), and those copies are sent. Copies older than a day go.
     */
    public static void prepare(List<File> files, Ready ready) {
        final ArrayList<File> picked = new ArrayList<>(files);
        new Thread(() -> {
            ArrayList<File> out = new ArrayList<>();
            File dir = sendDir();
            for (File f : picked) {
                File c = dir == null ? null : copyForSend(dir, f);
                if (c != null) out.add(c);
            }
            ArrayList<SendMessagesHelper.SendingMediaInfo> media = mediaOf(out);
            ArrayList<String> docs = filesOf(out);
            org.telegram.messenger.AndroidUtilities.runOnUIThread(() -> ready.run(media, docs));
        }, "addon-vault-send").start();
    }

    private static File sendDir() {
        File base = ApplicationLoader.applicationContext.getExternalCacheDir();
        if (base == null) return null;
        File dir = new File(base, "vault_send");
        if (!dir.isDirectory() && !dir.mkdirs()) return null;
        File[] old = dir.listFiles();
        long day = System.currentTimeMillis() - 24L * 3600_000L;
        if (old != null) for (File o : old) if (o.lastModified() < day) o.delete();
        return dir;
    }

    private static File copyForSend(File dir, File src) {
        File dest = new File(dir, System.nanoTime() + "_" + src.getName());
        try (InputStream in = new FileInputStream(src); OutputStream o = new FileOutputStream(dest)) {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
            return dest;
        } catch (Exception e) {
            FileLog.e(e);
            dest.delete();
            return null;
        }
    }

    /** The photos and videos among picked files, ready to send as media. */
    public static ArrayList<SendMessagesHelper.SendingMediaInfo> mediaOf(List<File> files) {
        ArrayList<SendMessagesHelper.SendingMediaInfo> out = new ArrayList<>();
        for (File f : files) {
            if (!isImage(f) && !isVideo(f)) continue;
            SendMessagesHelper.SendingMediaInfo info = new SendMessagesHelper.SendingMediaInfo();
            info.path = f.getAbsolutePath();
            info.isVideo = isVideo(f);
            out.add(info);
        }
        return out;
    }

    /** The other picked files, sent as files. */
    public static ArrayList<String> filesOf(List<File> files) {
        ArrayList<String> out = new ArrayList<>();
        for (File f : files) if (!isImage(f) && !isVideo(f)) out.add(f.getAbsolutePath());
        return out;
    }
}
