package uz.addon.common;

import android.annotation.SuppressLint;
import android.view.MotionEvent;
import android.view.View;

import org.telegram.ui.Components.CubicBezierInterpolator;

/** A soft press: the view sinks a little under the finger and springs back. */
public final class Press {
    private Press() {
    }

    @SuppressLint("ClickableViewAccessibility")
    public static void apply(View v, float depth) {
        v.setOnTouchListener((view, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    view.animate().scaleX(depth).scaleY(depth).setDuration(120).setInterpolator(CubicBezierInterpolator.EASE_OUT).start();
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    view.animate().scaleX(1f).scaleY(1f).setDuration(320).setInterpolator(new android.view.animation.OvershootInterpolator(2.2f)).start();
                    break;
            }
            return false;
        });
    }
}
