package uz.addon.ai;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;

import org.telegram.messenger.AndroidUtilities;

/** Three dots that rise in turn while the answer is on its way. */
class TypingDots extends Drawable {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

    TypingDots(int color) {
        p.setColor(color);
    }

    @Override
    public void draw(Canvas c) {
        float t = (SystemClock.uptimeMillis() % 1200) / 1200f;
        float r = AndroidUtilities.dp(3.2f), gap = AndroidUtilities.dp(10);
        float cy = getBounds().exactCenterY(), x0 = getBounds().exactCenterX() - gap;
        for (int i = 0; i < 3; i++) {
            float ph = (t - i * 0.16f + 1f) % 1f;
            float lift = ph < 0.5f ? (float) Math.sin(ph * 2 * Math.PI) : 0f;
            p.setAlpha((int) (110 + 145 * Math.max(0f, lift)));
            c.drawCircle(x0 + i * gap, cy - lift * AndroidUtilities.dp(3), r, p);
        }
        invalidateSelf();
    }

    @Override
    public int getIntrinsicWidth() {
        return AndroidUtilities.dp(40);
    }

    @Override
    public int getIntrinsicHeight() {
        return AndroidUtilities.dp(22);
    }

    @Override
    public void setAlpha(int alpha) {
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
