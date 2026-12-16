package uz.addon.ai;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.os.SystemClock;
import android.view.View;

/** The AI's face on the empty screen: a slowly turning, softly breathing colour orb. */
class OrbView extends View {
    private static final int[] COLORS = {0xFF6C5CE7, 0xFF00C6FF, 0xFF2BD9A8, 0xFFFFB84D, 0xFFFF5E8A, 0xFF6C5CE7};
    private final Paint orb = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix m = new Matrix();
    private SweepGradient sweep;
    private final long start = SystemClock.uptimeMillis();
    private boolean running;

    OrbView(Context c) {
        super(c);
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        float cx = w / 2f, cy = h / 2f, r = Math.min(w, h) * 0.30f;
        sweep = new SweepGradient(cx, cy, COLORS, null);
        orb.setShader(sweep);
        glow.setShader(new RadialGradient(cx, cy, r * 1.7f, new int[]{0x806C5CE7, 0x4000C6FF, 0x00000000}, new float[]{0.45f, 0.7f, 1f}, Shader.TileMode.CLAMP));
        shine.setShader(new RadialGradient(cx - r * 0.35f, cy - r * 0.4f, r * 0.9f, new int[]{0x99FFFFFF, 0x00FFFFFF}, null, Shader.TileMode.CLAMP));
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        running = true;
        postInvalidateOnAnimation();
    }

    @Override
    protected void onDetachedFromWindow() {
        running = false;
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (sweep == null) return;
        float t = (SystemClock.uptimeMillis() - start) / 1000f;
        float cx = getWidth() / 2f, cy = getHeight() / 2f;
        float base = Math.min(getWidth(), getHeight()) * 0.30f;
        float r = base * (1f + 0.04f * (float) Math.sin(t * 1.6f));
        m.setRotate((t * 40f) % 360f, cx, cy);
        sweep.setLocalMatrix(m);
        canvas.drawCircle(cx, cy, r * 1.7f, glow);
        canvas.drawCircle(cx, cy, r, orb);
        canvas.drawCircle(cx, cy, r, shine);
        if (running && getVisibility() == VISIBLE) postInvalidateOnAnimation();
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == VISIBLE && running) postInvalidateOnAnimation();
    }

    static int textOn(int bg) {
        return Color.luminance(bg) > 0.5f ? 0xFF000000 : 0xFFFFFFFF;
    }
}
