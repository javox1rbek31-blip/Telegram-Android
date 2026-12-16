package uz.addon.vault;

import android.content.Context;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** The app's own gallery: files kept in the app's private storage, never in the phone's gallery. */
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

    /** All files, newest first. */
    public static List<File> list(Context c) {
        List<File> out = new ArrayList<>();
        for (String k : new String[]{SAVED, INTRUDERS}) {
            File[] fs = dir(c, k).listFiles();
            if (fs != null) out.addAll(Arrays.asList(fs));
        }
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
        return n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png") || n.endsWith(".webp") || n.endsWith(".gif");
    }

    public static boolean isVideo(File f) {
        String n = f.getName().toLowerCase();
        return n.endsWith(".mp4") || n.endsWith(".mov") || n.endsWith(".webm") || n.endsWith(".mkv");
    }
}
