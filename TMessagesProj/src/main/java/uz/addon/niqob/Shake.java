package uz.addon.niqob;

import android.app.Activity;
import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.SystemClock;

import java.lang.ref.WeakReference;

/**
 * 36. Shake to hide: two strong shakes within a second while Telegram is open put the
 * converter back over it. Listens only while Telegram is on screen and unlocked, at the
 * sensor's slow "UI" rate, so it costs next to nothing.
 */
final class Shake implements SensorEventListener {

    private static final float STRONG = 1.9f;   // in g: a firm shake of the hand, still above walking
    private static final long WINDOW_MS = 1200;
    private static Shake current;

    private final WeakReference<Activity> activity;
    private long firstAt;
    private int count;
    private long lastHitAt;

    private Shake(Activity a) {
        activity = new WeakReference<>(a);
    }

    static void start(Activity a) {
        stop(a);
        try {
            SensorManager sm = (SensorManager) a.getSystemService(Context.SENSOR_SERVICE);
            Sensor s = sm == null ? null : sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
            if (s == null) return;
            current = new Shake(a);
            sm.registerListener(current, s, SensorManager.SENSOR_DELAY_UI);
        } catch (Throwable ignored) {
        }
    }

    static void stop(Activity a) {
        if (current == null) return;
        try {
            SensorManager sm = (SensorManager) a.getSystemService(Context.SENSOR_SERVICE);
            if (sm != null) sm.unregisterListener(current);
        } catch (Throwable ignored) {
        }
        current = null;
    }

    @Override
    public void onSensorChanged(SensorEvent e) {
        float gx = e.values[0] / SensorManager.GRAVITY_EARTH;
        float gy = e.values[1] / SensorManager.GRAVITY_EARTH;
        float gz = e.values[2] / SensorManager.GRAVITY_EARTH;
        double g = Math.sqrt(gx * gx + gy * gy + gz * gz);
        if (g < STRONG) return;
        long now = SystemClock.elapsedRealtime();
        if (now - lastHitAt < 180) return; // one shake gives several readings
        lastHitAt = now;
        if (now - firstAt > WINDOW_MS) {
            firstAt = now;
            count = 0;
        }
        if (++count >= 2) {
            count = 0;
            Activity a = activity.get();
            if (a != null && !a.isFinishing() && !Niqob.isLocked()) {
                stop(a);
                Niqob.lockNow(a);
            }
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
    }
}
