package uz.addon.oyin;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

import org.telegram.messenger.ApplicationLoader;

import java.util.ArrayList;
import java.util.Random;

/** An original throwing game: send darts into a turning planet without touching the ones already there. */
public class NishonView extends View {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final ArrayList<Float> stuck = new ArrayList<>(); // angles relative to the planet, degrees
    private final Random random = new Random();
    private final float[] stars = new float[90];

    private float rotation;
    private float speed;
    private long last;
    private int level = 1;
    private int left;
    private int score;
    private int best;
    private float flyY = -1;      // flying dart's tip, px from top; -1 when none
    private boolean over;
    private long flash;
    private float wobble;
    private Shader sky;

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        sky = null;
    }

    public NishonView(Context c) {
        super(c);
        text.setColor(0xffffffff);
        text.setTextAlign(Paint.Align.CENTER);
        text.setTypeface(org.telegram.messenger.AndroidUtilities.bold());
        best = prefs().getInt("nishon_best", 0);
        for (int i = 0; i < stars.length; i++) stars[i] = random.nextFloat();
        startLevel();
    }

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences("addon_games", Context.MODE_PRIVATE);
    }

    private void startLevel() {
        stuck.clear();
        int pre = Math.min(level / 2, 5);
        for (int i = 0; i < pre; i++) stuck.add(random.nextFloat() * 360f);
        left = 5 + Math.min(level, 7);
        speed = 70f + level * 12f;
        over = false;
        flyY = -1;
    }

    private float cx() {
        return getWidth() / 2f;
    }

    private float cy() {
        return getHeight() * 0.36f;
    }

    private float radius() {
        return Math.min(getWidth(), getHeight()) * 0.2f;
    }

    private float dartLen() {
        return dp(58);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getAction() != MotionEvent.ACTION_DOWN) return true;
        if (over) {
            level = 1;
            score = 0;
            startLevel();
        } else if (flyY < 0) {
            flyY = getHeight() * 0.86f - dartLen();
        }
        invalidate();
        return true;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        long now = SystemClock.uptimeMillis();
        float dt = last == 0 ? 0 : Math.min(0.05f, (now - last) / 1000f);
        last = now;
        int w = getWidth(), h = getHeight();

        if (sky == null) sky = new LinearGradient(0, 0, 0, h, 0xff0b1026, 0xff2a1b4d, Shader.TileMode.CLAMP);
        paint.setShader(sky);
        canvas.drawRect(0, 0, w, h, paint);
        paint.setShader(null);
        for (int i = 0; i < stars.length; i += 3) {
            paint.setColor(0x66ffffff);
            canvas.drawCircle(stars[i] * w, stars[i + 1] * h, 1 + stars[i + 2] * dp(1.5f), paint);
        }

        if (!over) {
            float s = speed * (level % 3 == 0 ? (float) Math.sin(now / 900.0) * 1.6f : 1f) * (level % 2 == 0 ? -1 : 1);
            rotation = (rotation + s * dt) % 360f;
        }

        // flying dart
        float hitY = cy() + radius();
        if (flyY >= 0 && !over) {
            flyY -= dt * dp(2600);
            if (flyY <= hitY) {
                float angle = ((90f - rotation) % 360f + 360f) % 360f;
                boolean clash = false;
                float gap = (float) Math.toDegrees(2 * Math.asin(Math.min(1, dp(9) / (radius() + dartLen())))) ;
                for (float a : stuck) {
                    float d = Math.abs(((a - angle) % 360f + 540f) % 360f - 180f);
                    if (d < gap) clash = true;
                }
                if (clash) {
                    over = true;
                    flash = now;
                    performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                    if (score > best) {
                        best = score;
                        prefs().edit().putInt("nishon_best", best).apply();
                    }
                } else {
                    stuck.add(angle);
                    score++;
                    left--;
                    wobble = 1f;
                    performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    if (left <= 0) {
                        level++;
                        flash = now;
                        startLevel();
                    }
                }
                flyY = -1;
            }
        }
        wobble = Math.max(0, wobble - dt * 5);

        // stuck darts
        for (float a : stuck) {
            double r = Math.toRadians(a + rotation);
            float x0 = cx() + (float) Math.cos(r) * radius();
            float y0 = cy() + (float) Math.sin(r) * radius();
            float x1 = cx() + (float) Math.cos(r) * (radius() + dartLen());
            float y1 = cy() + (float) Math.sin(r) * (radius() + dartLen());
            drawDart(canvas, x1, y1, x0, y0);
        }

        // planet
        float rr = radius() * (1 + wobble * 0.04f);
        paint.setShader(new RadialGradient(cx() - rr * 0.35f, cy() - rr * 0.35f, rr * 1.4f, new int[]{0xffffd29a, 0xffff7a59, 0xff8e2d6b}, null, Shader.TileMode.CLAMP));
        canvas.drawCircle(cx(), cy(), rr, paint);
        paint.setShader(null);
        paint.setColor(0x33ffffff);
        for (int i = 0; i < 3; i++) {
            double r = Math.toRadians(rotation + i * 120);
            canvas.drawCircle(cx() + (float) Math.cos(r) * rr * 0.5f, cy() + (float) Math.sin(r) * rr * 0.5f, rr * 0.16f, paint);
        }
        text.setTextSize(dp(30));
        canvas.drawText(String.valueOf(level), cx(), cy() + dp(10), text);

        // dart ready / flying
        if (!over) {
            float tip = flyY >= 0 ? flyY : h * 0.86f - dartLen();
            drawDart(canvas, cx(), tip + dartLen(), cx(), tip);
        }

        // darts left
        paint.setColor(0xccffffff);
        for (int i = 0; i < left; i++) {
            canvas.drawCircle(dp(24), h - dp(30) - i * dp(16), dp(4.5f), paint);
        }
        text.setTextSize(dp(18));
        canvas.drawText(score + "   ·   rekord " + best, cx(), dp(40), text);

        if (now - flash < 300) {
            paint.setColor(over ? 0x55ff453a : 0x4434c759);
            canvas.drawRect(0, 0, w, h, paint);
        }
        if (over) {
            text.setTextSize(dp(26));
            canvas.drawText("Tegib ketdi!", cx(), h * 0.72f, text);
            text.setTextSize(dp(16));
            canvas.drawText("Qayta boshlash uchun bosing", cx(), h * 0.72f + dp(30), text);
        }
        postInvalidateOnAnimation();
    }

    private void drawDart(Canvas canvas, float tailX, float tailY, float tipX, float tipY) {
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(dp(3));
        paint.setColor(0xffe8ecff);
        canvas.drawLine(tailX, tailY, tipX, tipY, paint);
        paint.setColor(0xff5ac8fa);
        canvas.drawCircle(tailX, tailY, dp(7), paint);
        paint.setColor(0xffffffff);
        canvas.drawCircle(tailX, tailY, dp(3), paint);
    }
}
