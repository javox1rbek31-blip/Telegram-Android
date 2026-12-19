package uz.addon.fon;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;

import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.Theme;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;

/**
 * Backgrounds: four national patterns drawn for this app, and his own pictures. The chosen one
 * stands behind the chats, and, dimmed so that text stays easy to read, behind the chat list
 * and the settings pages. The choice is remembered; "" means none (Telegram's own background).
 */
public final class Fon {
    private Fon() {}

    public static final String[] BUILT_IN_IDS = {"b1", "b2", "b3", "b4"};
    public static final String[] BUILT_IN_NAMES = {"Atlas", "Rishton", "Registon", "So‘zana"};
    private static final int[] BUILT_IN_RES = {R.drawable.fon_atlas, R.drawable.fon_rishton, R.drawable.fon_registon, R.drawable.fon_sozana};

    private static Bitmap cached;
    private static String cachedFor;
    private static BitmapDrawable cachedDrawable; // one object, so screens that compare drawables see no change

    private static SharedPreferences p() {
        return ApplicationLoader.applicationContext.getSharedPreferences("addon_fon", Context.MODE_PRIVATE);
    }

    /** The chosen background: "b1".."b4", "o:<file name>" for his own picture, "" for none. */
    public static String selected() {
        return p().getString("sel", "");
    }

    public static boolean active() {
        return !selected().isEmpty() && bitmap() != null;
    }

    public static void select(String id) {
        p().edit().putString("sel", id == null ? "" : id).apply();
        synchronized (Fon.class) {
            cached = null;
            cachedFor = null;
            cachedDrawable = null;
        }
        new Thread(() -> {
            bitmap(); // read the picture here, not on the screen's thread
            AndroidUtilities.runOnUIThread(() -> {
                applyServiceColors();
                NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.didSetNewWallpapper);
            });
        }, "addon-fon").start();
    }

    /** The small date and info labels in chats take their colour from the background. */
    private static void applyServiceColors() {
        try {
            Drawable d = wallpaper();
            if (d != null) {
                Theme.applyChatServiceMessageColor(AndroidUtilities.calcDrawableColor(d), d);
            } else {
                Theme.applyChatServiceMessageColor();
            }
        } catch (Throwable e) {
            FileLog.e(e);
        }
    }

    /** At start, off the main thread: read the chosen picture once so no screen waits for it. */
    public static void warm() {
        if (selected().isEmpty()) return;
        new Thread(() -> {
            if (bitmap() != null) AndroidUtilities.runOnUIThread(Fon::applyServiceColors, 500);
        }, "addon-fon").start();
    }

    // --- his own pictures ---------------------------------------------------------------------

    public static File dir() {
        File d = new File(ApplicationLoader.applicationContext.getFilesDir(), "fonlar");
        if (!d.isDirectory()) d.mkdirs();
        return d;
    }

    /** His own pictures, newest first. */
    public static ArrayList<File> own() {
        File[] fs = dir().listFiles((f) -> f.isFile() && f.getName().endsWith(".jpg"));
        ArrayList<File> out = new ArrayList<>();
        if (fs == null) return out;
        Arrays.sort(fs, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        out.addAll(Arrays.asList(fs));
        return out;
    }

    /** Off the main thread: makes a phone-sized copy of a picked picture; null if it can't be read. */
    public static File addOwn(Uri uri) {
        try {
            Context c = ApplicationLoader.applicationContext;
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            try (InputStream in = c.getContentResolver().openInputStream(uri)) {
                BitmapFactory.decodeStream(in, null, o);
            }
            if (o.outWidth <= 0 || o.outHeight <= 0) return null;
            int target = Math.max(AndroidUtilities.displaySize.x, AndroidUtilities.displaySize.y);
            if (target <= 0) target = 2400;
            int sample = 1;
            while (Math.max(o.outWidth, o.outHeight) / (sample * 2) >= target) sample *= 2;
            BitmapFactory.Options d = new BitmapFactory.Options();
            d.inSampleSize = sample;
            Bitmap b;
            try (InputStream in = c.getContentResolver().openInputStream(uri)) {
                b = BitmapFactory.decodeStream(in, null, d);
            }
            if (b == null) return null;
            b = rotated(c, uri, b);
            File f = new File(dir(), "fon_" + System.currentTimeMillis() + ".jpg");
            try (FileOutputStream out = new FileOutputStream(f)) {
                b.compress(Bitmap.CompressFormat.JPEG, 90, out);
            }
            b.recycle();
            return f;
        } catch (Throwable e) {
            FileLog.e(e);
            return null;
        }
    }

    private static Bitmap rotated(Context c, Uri uri, Bitmap b) {
        try (InputStream in = c.getContentResolver().openInputStream(uri)) {
            if (in == null) return b;
            androidx.exifinterface.media.ExifInterface ex = new androidx.exifinterface.media.ExifInterface(in);
            int or = ex.getAttributeInt(androidx.exifinterface.media.ExifInterface.TAG_ORIENTATION, 1);
            int deg = or == 6 ? 90 : or == 3 ? 180 : or == 8 ? 270 : 0;
            if (deg == 0) return b;
            Matrix m = new Matrix();
            m.postRotate(deg);
            Bitmap r = Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
            if (r != b) b.recycle();
            return r;
        } catch (Throwable e) {
            return b;
        }
    }

    public static void deleteOwn(File f) {
        if (f == null) return;
        if (("o:" + f.getName()).equals(selected())) select("");
        f.delete();
    }

    // --- drawing ------------------------------------------------------------------------------

    /** The chosen picture, decoded once and kept; null when none is chosen or it can't be read. */
    public static synchronized Bitmap bitmap() {
        String sel = selected();
        if (sel.isEmpty()) return null;
        if (sel.equals(cachedFor) && cached != null && !cached.isRecycled()) return cached;
        cached = null;
        cachedDrawable = null;
        cachedFor = sel;
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inPreferredConfig = Bitmap.Config.ARGB_8888;
            if (sel.startsWith("o:")) {
                File f = new File(dir(), sel.substring(2));
                if (f.isFile()) cached = BitmapFactory.decodeFile(f.getAbsolutePath(), o);
            } else {
                for (int i = 0; i < BUILT_IN_IDS.length; i++) {
                    if (BUILT_IN_IDS[i].equals(sel)) {
                        cached = BitmapFactory.decodeResource(ApplicationLoader.applicationContext.getResources(), BUILT_IN_RES[i], o);
                    }
                }
            }
        } catch (Throwable e) {
            FileLog.e(e);
            cached = null;
        }
        return cached;
    }

    /** A small picture for the chooser. */
    public static Bitmap preview(String id, int maxSide) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inSampleSize = 4;
            Bitmap b = null;
            if (id.startsWith("o:")) {
                b = BitmapFactory.decodeFile(new File(dir(), id.substring(2)).getAbsolutePath(), o);
            } else {
                for (int i = 0; i < BUILT_IN_IDS.length; i++) {
                    if (BUILT_IN_IDS[i].equals(id)) b = BitmapFactory.decodeResource(ApplicationLoader.applicationContext.getResources(), BUILT_IN_RES[i], o);
                }
            }
            return b;
        } catch (Throwable e) {
            return null;
        }
    }

    /** Behind the messages of a chat; null: Telegram's own background. */
    public static synchronized Drawable wallpaper() {
        Bitmap b = bitmap();
        if (b == null) return null;
        if (cachedDrawable == null || cachedDrawable.getBitmap() != b) {
            cachedDrawable = new BitmapDrawable(ApplicationLoader.applicationContext.getResources(), b);
        }
        return cachedDrawable;
    }

    /** Behind a list page (chat list, settings): the picture filling the page, under a veil of the page colour. */
    public static Drawable screen() {
        Bitmap b = bitmap();
        return b == null ? null : new Screen(b, Theme.getColor(Theme.key_windowBackgroundWhite), 0.74f);
    }

    /** The chat list: the chosen background behind it, or nothing (as before). */
    public static void applyPage(android.view.View page) {
        if (page == null) return;
        Drawable d = screen();
        Object was = page.getTag(R.id.addon_fon_tag);
        String now = selected();
        if (now.equals(was)) return;
        page.setTag(R.id.addon_fon_tag, now);
        page.setBackground(d);
    }

    /**
     * Telegram's settings page: its list normally paints the grey page itself. With a background
     * chosen, the list paints only its rounded cards, and the page shows the background between them.
     */
    public static void applySections(org.telegram.ui.Components.RecyclerListView list, android.view.View page) {
        if (list == null || page == null) return;
        String now = selected();
        if (now.equals(page.getTag(R.id.addon_fon_tag))) return;
        page.setTag(R.id.addon_fon_tag, now);
        Drawable d = screen();
        if (d != null) {
            list.setSectionsDrawBackground(false);
            list.setLegacySections(true);
            page.setBackground(d);
        } else {
            list.setSectionsDrawBackground(true);
            page.setBackground(null);
        }
        list.invalidate();
    }

    /** A card of a list page: the page colour, a little see-through so the pattern shows at the edges. */
    public static Drawable card(int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(AndroidUtilities.dp(radiusDp));
        g.setColor(ColorUtils.setAlphaComponent(Theme.getColor(Theme.key_windowBackgroundWhite), 0xE6));
        return g;
    }

    /** The picture scaled to fill, centred, with a veil over it. */
    public static final class Screen extends Drawable {
        private final Bitmap bitmap;
        private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        private final Paint veil = new Paint();
        private final Matrix matrix = new Matrix();

        Screen(Bitmap bitmap, int color, float amount) {
            this.bitmap = bitmap;
            veil.setColor(ColorUtils.setAlphaComponent(color, Math.round(255 * amount)));
        }

        @Override
        protected void onBoundsChange(Rect r) {
            float s = Math.max(r.width() / (float) bitmap.getWidth(), r.height() / (float) bitmap.getHeight());
            matrix.reset();
            matrix.setScale(s, s);
            matrix.postTranslate(r.left + (r.width() - bitmap.getWidth() * s) / 2f, r.top + (r.height() - bitmap.getHeight() * s) / 2f);
        }

        @Override
        public void draw(Canvas canvas) {
            if (bitmap.isRecycled()) return;
            canvas.drawBitmap(bitmap, matrix, paint);
            canvas.drawRect(getBounds(), veil);
        }

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter cf) { paint.setColorFilter(cf); }
        @Override public int getOpacity() { return PixelFormat.OPAQUE; }
    }
}
