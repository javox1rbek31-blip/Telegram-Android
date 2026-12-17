package uz.addon.vault;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.media.ThumbnailUtils;
import android.os.Build;
import android.provider.MediaStore;
import android.util.LruCache;
import android.util.Size;

import org.telegram.messenger.AndroidUtilities;

import java.io.File;
import java.util.HashSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Small pictures for the gallery grid, made off the main thread and kept in memory. */
final class Thumbs {
    private Thumbs() {
    }

    private static final LruCache<String, Bitmap> cache = new LruCache<String, Bitmap>((int) Math.min(Runtime.getRuntime().maxMemory() / 10, 48L * 1024 * 1024)) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return value.getByteCount();
        }
    };
    private static final ExecutorService pool = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "vault-thumbs");
        t.setPriority(Thread.MIN_PRIORITY);
        return t;
    });
    private static final HashSet<String> pending = new HashSet<>();

    private static String key(File f) {
        return f.getAbsolutePath() + "#" + f.lastModified();
    }

    static Bitmap get(File f) {
        return cache.get(key(f));
    }

    /** Makes the picture once; done runs on the main thread when it is ready. */
    static void load(File f, int size, Runnable done) {
        String k = key(f);
        synchronized (pending) {
            if (!pending.add(k)) return;
        }
        pool.execute(() -> {
            Bitmap b = null;
            try {
                b = make(f, size);
            } catch (Throwable ignored) {
            }
            if (b != null) cache.put(k, b);
            synchronized (pending) {
                pending.remove(k);
            }
            if (b != null && done != null) AndroidUtilities.runOnUIThread(done);
        });
    }

    static void forget(File f) {
        cache.remove(key(f));
    }

    private static Bitmap make(File f, int size) throws Exception {
        boolean video = Vault.isVideo(f);
        if (!video && !Vault.isImage(f)) return null;
        if (Build.VERSION.SDK_INT >= 29) {
            Size s = new Size(size, size);
            return video ? ThumbnailUtils.createVideoThumbnail(f, s, null) : ThumbnailUtils.createImageThumbnail(f, s, null);
        }
        if (video) {
            return ThumbnailUtils.createVideoThumbnail(f.getAbsolutePath(), MediaStore.Images.Thumbnails.MINI_KIND);
        }
        return decode(f, size);
    }

    /** A picture no larger than about target pixels across, turned the right way up. */
    static Bitmap decode(File f, int target) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getAbsolutePath(), o);
        if (o.outWidth <= 0 || o.outHeight <= 0) return null;
        int sample = 1;
        while (Math.min(o.outWidth, o.outHeight) / (sample * 2) >= target) sample *= 2;
        o = new BitmapFactory.Options();
        o.inSampleSize = sample;
        Bitmap b = BitmapFactory.decodeFile(f.getAbsolutePath(), o);
        if (b == null) return null;
        int degrees = 0;
        try {
            int or = new ExifInterface(f.getAbsolutePath()).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            if (or == ExifInterface.ORIENTATION_ROTATE_90) degrees = 90;
            else if (or == ExifInterface.ORIENTATION_ROTATE_180) degrees = 180;
            else if (or == ExifInterface.ORIENTATION_ROTATE_270) degrees = 270;
        } catch (Exception ignored) {
        }
        if (degrees != 0) {
            Matrix m = new Matrix();
            m.postRotate(degrees);
            Bitmap r = Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
            if (r != b) b.recycle();
            b = r;
        }
        return b;
    }
}
