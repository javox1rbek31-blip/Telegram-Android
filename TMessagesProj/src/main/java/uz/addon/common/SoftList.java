package uz.addon.common;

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
 * Chat list feel: the press highlight is a rounded card inset from the edges,
 * and a pressed chat sinks a little and springs back when released.
 */
public final class SoftList {

    private static final float PRESSED_SCALE = 0.972f;
    private static final long PRESS_DELAY = 70;

    private SoftList() {}

    public static void apply(RecyclerListView list) {
        if (list == null) return;
        list.setSelectorRadius(AndroidUtilities.dp(18));
        list.addonSelectorInsetX = AndroidUtilities.dp(8);
        list.addonSelectorInsetY = AndroidUtilities.dp(2);
        int color = list.getSelectorDrawableColor();
        if (color == 0) color = Theme.getColor(Theme.key_listSelector);
        list.setSelectorDrawableColor(color);

        final Press press = new Press(list);
        list.addOnItemTouchListener(press);
        list.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(RecyclerView rv, int state) {
                if (state == RecyclerView.SCROLL_STATE_DRAGGING) press.release();
            }
        });
    }

    private static final class Press implements RecyclerView.OnItemTouchListener {
        private final RecyclerView list;
        private final int slop;
        private View pressed;
        private float downX, downY;
        private final Runnable sink = () -> {
            if (pressed != null) {
                pressed.animate().cancel();
                pressed.animate().scaleX(PRESSED_SCALE).scaleY(PRESSED_SCALE)
                        .setDuration(150).setInterpolator(CubicBezierInterpolator.EASE_OUT).start();
            }
        };

        Press(RecyclerView list) {
            this.list = list;
            this.slop = ViewConfiguration.get(list.getContext()).getScaledTouchSlop();
        }

        void release() {
            list.removeCallbacks(sink);
            View v = pressed;
            pressed = null;
            if (v != null && (v.getScaleX() != 1f || v.getScaleY() != 1f)) {
                v.animate().cancel();
                v.animate().scaleX(1f).scaleY(1f).setDuration(340)
                        .setInterpolator(new OvershootInterpolator(2.2f)).start();
            }
        }

        private void handle(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: {
                    release();
                    View child = list.findChildViewUnder(e.getX(), e.getY());
                    if (child instanceof DialogCell && child.isEnabled()) {
                        pressed = child;
                        downX = e.getX();
                        downY = e.getY();
                        child.setPivotX(child.getWidth() / 2f);
                        child.setPivotY(child.getHeight() / 2f);
                        list.postDelayed(sink, PRESS_DELAY);
                    }
                    break;
                }
                case MotionEvent.ACTION_MOVE:
                    if (pressed != null && (Math.abs(e.getX() - downX) > slop || Math.abs(e.getY() - downY) > slop)) {
                        release();
                    }
                    break;
                case MotionEvent.ACTION_UP:
                    if (pressed != null && pressed.getScaleX() == 1f) {
                        // a quick tap: still give a small visible dip before springing back
                        View v = pressed;
                        list.removeCallbacks(sink);
                        pressed = null;
                        v.animate().cancel();
                        v.animate().scaleX(PRESSED_SCALE).scaleY(PRESSED_SCALE).setDuration(90)
                                .setInterpolator(CubicBezierInterpolator.EASE_OUT)
                                .withEndAction(() -> v.animate().scaleX(1f).scaleY(1f).setDuration(320)
                                        .setInterpolator(new OvershootInterpolator(2.2f)).start())
                                .start();
                    } else {
                        release();
                    }
                    break;
                case MotionEvent.ACTION_CANCEL:
                case MotionEvent.ACTION_POINTER_DOWN:
                    release();
                    break;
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
            if (disallowIntercept) release();
        }
    }
}
