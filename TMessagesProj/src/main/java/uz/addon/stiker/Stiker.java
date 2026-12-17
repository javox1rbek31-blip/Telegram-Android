package uz.addon.stiker;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.Build;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.view.Gravity;
import android.widget.ImageView;
import android.widget.LinearLayout;

import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.Components.LayoutHelper;

import java.io.File;
import java.io.FileOutputStream;

/** 67: typed text becomes a sticker (512×512 WebP, see-through background). */
public final class Stiker {

    public static final int STYLES = 3;

    private Stiker() {
    }

    /** Shows the three looks; the tapped one is saved and handed back as a .webp file. */
    public static void pick(Context c, String text, Utilities.Callback<File> done) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);
        row.setPadding(dp(12), dp(8), dp(12), dp(4));
        AlertDialog.Builder b = new AlertDialog.Builder(c);
        b.setTitle("Stiker ko‘rinishini tanlang");
        b.setView(row);
        b.setNegativeButton("Bekor", null);
        AlertDialog dialog = b.create();
        for (int s = 0; s < STYLES; s++) {
            final int style = s;
            ImageView iv = new ImageView(c);
            iv.setImageBitmap(render(text, style, 256));
            iv.setOnClickListener(v -> {
                dialog.dismiss();
                Utilities.globalQueue.postRunnable(() -> {
                    File f = save(render(text, style, 512));
                    org.telegram.messenger.AndroidUtilities.runOnUIThread(() -> done.run(f));
                });
            });
            uz.addon.common.Press.apply(iv, 0.92f);
            row.addView(iv, LayoutHelper.createLinear(0, 96, 1f, 4, 0, 4, 0));
        }
        dialog.show();
    }

    public static Bitmap render(String text, int style, int size) {
        Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bmp);
        float pad = size * 0.07f;
        int width = (int) (size - pad * 2 - (style == 1 ? size * 0.08f : 0));
        TextPaint fill = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        fill.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        StaticLayout layout = null;
        float textSize = size * 0.28f;
        while (textSize > size * 0.06f) {
            fill.setTextSize(textSize);
            layout = new StaticLayout(text, fill, width, Layout.Alignment.ALIGN_CENTER, 1f, 0f, false);
            if (layout.getHeight() <= size - pad * 2 - (style == 1 ? size * 0.08f : 0) && maxLine(layout) <= width) break;
            textSize *= 0.9f;
        }
        if (layout == null) return bmp;
        float top = (size - layout.getHeight()) / 2f;
        float left = (size - width) / 2f;

        if (style == 1) {
            // a soft speech bubble
            Paint bubble = new Paint(Paint.ANTI_ALIAS_FLAG);
            float w = Math.min(width, maxLine(layout)) + size * 0.12f;
            float h = layout.getHeight() + size * 0.1f;
            RectF r = new RectF((size - w) / 2f, (size - h) / 2f, (size + w) / 2f, (size + h) / 2f);
            bubble.setShader(new LinearGradient(r.left, r.top, r.right, r.bottom, 0xff7b61ff, 0xff32a8ff, Shader.TileMode.CLAMP));
            canvas.drawRoundRect(r, size * 0.08f, size * 0.08f, bubble);
            fill.setColor(0xffffffff);
        } else if (style == 0) {
            TextPaint stroke = new TextPaint(fill);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeJoin(Paint.Join.ROUND);
            stroke.setStrokeWidth(fill.getTextSize() * 0.22f);
            stroke.setColor(0xff111111);
            StaticLayout outline = new StaticLayout(text, stroke, width, Layout.Alignment.ALIGN_CENTER, 1f, 0f, false);
            canvas.save();
            canvas.translate(left, top);
            outline.draw(canvas);
            canvas.restore();
            fill.setColor(0xffffffff);
        } else {
            fill.setShader(new LinearGradient(0, top, 0, top + layout.getHeight(), 0xffffd60a, 0xffff375f, Shader.TileMode.CLAMP));
            fill.setShadowLayer(size * 0.02f, 0, size * 0.012f, 0x66000000);
        }
        canvas.save();
        canvas.translate(left, top);
        layout.draw(canvas);
        canvas.restore();
        return bmp;
    }

    private static float maxLine(StaticLayout l) {
        float m = 0;
        for (int i = 0; i < l.getLineCount(); i++) m = Math.max(m, l.getLineWidth(i));
        return m;
    }

    private static File save(Bitmap bmp) {
        try {
            File f = new File(FileLoader.getDirectory(FileLoader.MEDIA_DIR_CACHE), "sticker_" + System.currentTimeMillis() + ".webp");
            try (FileOutputStream out = new FileOutputStream(f)) {
                if (Build.VERSION.SDK_INT >= 30) bmp.compress(Bitmap.CompressFormat.WEBP_LOSSLESS, 100, out);
                else bmp.compress(Bitmap.CompressFormat.WEBP, 100, out);
            }
            return f;
        } catch (Throwable t) {
            FileLog.e(t);
            return null;
        }
    }
}
