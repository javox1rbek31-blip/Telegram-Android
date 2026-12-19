package uz.addon.common;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.OvershootInterpolator;

import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.DialogCell;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.RecyclerListView;

/**
 * Chat list look: every chat, channel and group sits on its own soft card with oval ends,
 * inset from the screen's edges. A pressed chat gets a slightly deeper oval that fades in
 * at once, stays long enough to be seen on a quick tap and fades out gently, while the chat
 * sinks a little and springs back. The list's own square highlight is turned off, and the
 * thin lines between chats are not drawn.
 */
public final class SoftList {

    /** True: chats are drawn on cards, so DialogCell draws no separator line. */
    public static boolean CARDS = true;

    private static final float PRESSED_SCALE = 0.982f;
    private static final long SHOW_DELAY = 45;  // a scroll that starts at once shows no press
    private static final long MIN_SHOWN = 170;  // a quick tap still shows the press this long
    private static final int MAX_RADIUS_DP = 28, INSET_X_DP = 8, INSET_Y_DP = 3;

    private SoftList() {}

    public static void apply(RecyclerListView list) {
        if (list == null) return;
        list.setSelectorType(9); // no built-in highlight: the oval press below replaces it
        list.setSelectorDrawableColor(0);
        Ovals ovals = new Ovals(list);
        list.addItemDecoration(ovals);
        list.addOnItemTouchListener(ovals);
        list.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(RecyclerView rv, int state) {
                if (state == RecyclerView.SCROLL_STATE_DRAGGING) ovals.cancel();
            }
        });
    }

    private static final class Ovals extends RecyclerView.ItemDecoration implements RecyclerView.OnItemTouchListener {
        private final RecyclerView list;
        private final int slop;
        private final Paint card = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint press = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private View target;   // the chat under the finger, or the one fading out
        private float shown;   // 0..1
        private long shownAt;
        private float downX, downY;
        private boolean down;
        private ValueAnimator anim;

        private final Runnable show = () -> {
            if (target == null || !down) return;
            shownAt = System.currentTimeMillis();
            fade(1f, 90);
            sink(target);
        };

        Ovals(RecyclerView list) {
            this.list = list;
            this.slop = ViewConfiguration.get(list.getContext()).getScaledTouchSlop();
        }

        private void fade(float to, long ms) {
            if (anim != null) anim.cancel();
            final View was = target;
            anim = ValueAnimator.ofFloat(shown, to);
            anim.setDuration(ms);
            anim.setInterpolator(CubicBezierInterpolator.EASE_OUT);
            anim.addUpdateListener(a -> {
                shown = (float) a.getAnimatedValue();
                list.invalidate();
            });
            if (to == 0f) {
                anim.addListener(new AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(Animator animation) {
                        if (target == was && !down && shown == 0f) target = null;
                    }
                });
            }
            anim.start();
        }

        private static void sink(View v) {
            v.animate().cancel();
            v.setPivotX(v.getWidth() / 2f);
            v.setPivotY(v.getHeight() / 2f);
            v.animate().scaleX(PRESSED_SCALE).scaleY(PRESSED_SCALE)
                    .setDuration(150).setInterpolator(CubicBezierInterpolator.EASE_OUT).start();
        }

        private static void springBack(View v) {
            if (v == null) return;
            v.animate().cancel();
            v.animate().scaleX(1f).scaleY(1f).setDuration(320)
                    .setInterpolator(new OvershootInterpolator(1.8f)).start();
        }

        /** The finger lifted: the press stays a moment, then fades. */
        private void release() {
            list.removeCallbacks(show);
            if (!down) return;
            down = false;
            final View v = target;
            if (v == null) return;
            if (shown == 0f) { // a very quick tap: show it now, briefly
                shownAt = System.currentTimeMillis();
                fade(1f, 70);
                sink(v);
            }
            long wait = Math.max(0, MIN_SHOWN - (System.currentTimeMillis() - shownAt));
            list.postDelayed(() -> {
                if (target == v && !down) fade(0f, 260);
                springBack(v);
            }, wait);
        }

        /** A scroll or a second finger: no press at all. */
        void cancel() {
            list.removeCallbacks(show);
            down = false;
            View v = target;
            if (v != null) {
                if (shown > 0f) fade(0f, 150); else target = null;
                springBack(v);
            }
        }

        private void handle(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: {
                    list.removeCallbacks(show);
                    View child = list.findChildViewUnder(e.getX(), e.getY());
                    if (child instanceof DialogCell && child.isEnabled()) {
                        if (target != null && target != child) springBack(target);
                        if (anim != null) anim.cancel();
                        target = child;
                        shown = 0f;
                        down = true;
                        downX = e.getX();
                        downY = e.getY();
                        list.postDelayed(show, SHOW_DELAY);
                    } else {
                        down = false;
                    }
                    break;
                }
                case MotionEvent.ACTION_MOVE:
                    if (down && (Math.abs(e.getX() - downX) > slop || Math.abs(e.getY() - downY) > slop)) cancel();
                    break;
                case MotionEvent.ACTION_UP:
                    release();
                    break;
                case MotionEvent.ACTION_CANCEL:
                case MotionEvent.ACTION_POINTER_DOWN:
                    cancel();
                    break;
            }
        }

        private void oval(View v) {
            float ix = AndroidUtilities.dp(INSET_X_DP), iy = AndroidUtilities.dp(INSET_Y_DP);
            float cx = v.getLeft() + v.getWidth() / 2f, cy = v.getTop() + v.getTranslationY() + v.getHeight() / 2f;
            float hw = (v.getWidth() / 2f - ix) * v.getScaleX(), hh = (v.getHeight() / 2f - iy) * v.getScaleY();
            r.set(cx - hw, cy - hh, cx + hw, cy + hh);
        }

        @Override
        public void onDraw(Canvas c, RecyclerView parent, RecyclerView.State state) {
            int bg = Theme.getColor(Theme.key_windowBackgroundWhite);
            int fg = Theme.getColor(Theme.key_windowBackgroundWhiteBlackText);
            boolean dark = AndroidUtilities.computePerceivedBrightness(bg) < 0.5f;
            int cardColor = androidx.core.graphics.ColorUtils.blendARGB(bg, fg, dark ? 0.07f : 0.045f);
            int pressColor = androidx.core.graphics.ColorUtils.blendARGB(bg, fg, dark ? 0.16f : 0.11f);
            if (uz.addon.fon.Fon.active()) cardColor = androidx.core.graphics.ColorUtils.setAlphaComponent(cardColor, 0xD4); // addon:fon: the pattern shows around the cards
            float maxRad = AndroidUtilities.dp(MAX_RADIUS_DP);
            for (int i = 0, n = parent.getChildCount(); i < n; i++) {
                View v = parent.getChildAt(i);
                if (!(v instanceof DialogCell) || v.getVisibility() != View.VISIBLE || v.getHeight() <= 0) continue;
                float a = Math.max(0f, Math.min(1f, v.getAlpha()));
                if (a <= 0f) continue;
                oval(v);
                float rad = Math.min(r.height() / 2f, maxRad);
                card.setColor(cardColor);
                card.setAlpha((int) (android.graphics.Color.alpha(cardColor) * a));
                c.drawRoundRect(r, rad, rad, card);
                if (v == target && shown > 0f) {
                    press.setColor(pressColor);
                    press.setAlpha((int) (255 * a * shown));
                    c.drawRoundRect(r, rad, rad, press);
                }
            }
        }

        @Override
        public boolean onInterceptTouchEvent(RecyclerView rv, MotionEvent e) {
            handle(e);
            return false;
        }

        @Override
        public void onTouchEvent(RecyclerView rv, MotionEvent e) {
            handle(e);
        }

        @Override
        public void onRequestDisallowInterceptTouchEvent(boolean disallowIntercept) {
            if (disallowIntercept) cancel();
        }
    }
}
