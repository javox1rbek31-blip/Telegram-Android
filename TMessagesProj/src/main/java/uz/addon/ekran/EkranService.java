package uz.addon.ekran;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.MediaRecorder;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.WindowManager;

import org.telegram.messenger.FileLog;
import org.telegram.messenger.R;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

import uz.addon.vault.Vault;

/** 27: records the screen into the app's own gallery. A notification shows while it runs and stops it. */
public class EkranService extends Service {

    static final String EXTRA_CODE = "code";
    static final String EXTRA_DATA = "data";
    static final String EXTRA_MIC = "mic";
    static final String ACTION_STOP = "uz.addon.ekran.STOP";
    private static final String CHANNEL = "addon_screen";
    private static final int NOTIFICATION = 77310;

    private static volatile boolean running;
    private static volatile long startedAt;
    private MediaProjection projection;
    private VirtualDisplay display;
    private MediaRecorder recorder;
    private File output;

    public static boolean running() {
        return running;
    }

    public static long startedAt() {
        return startedAt;
    }

    public static void stop(Context c) {
        Intent i = new Intent(c, EkranService.class);
        i.setAction(ACTION_STOP);
        try {
            c.startService(i);
        } catch (Throwable t) {
            FileLog.e(t);
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || ACTION_STOP.equals(intent.getAction())) {
            finish();
            return START_NOT_STICKY;
        }
        if (running) return START_NOT_STICKY;
        boolean mic = intent.getBooleanExtra(EXTRA_MIC, false);
        startForegroundNow(mic);
        try {
            int code = intent.getIntExtra(EXTRA_CODE, Activity.RESULT_CANCELED);
            Intent data = Build.VERSION.SDK_INT >= 33 ? intent.getParcelableExtra(EXTRA_DATA, Intent.class) : intent.getParcelableExtra(EXTRA_DATA);
            MediaProjectionManager mpm = (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
            projection = mpm.getMediaProjection(code, data);
            if (projection == null) {
                finish();
                return START_NOT_STICKY;
            }
            projection.registerCallback(new MediaProjection.Callback() {
                @Override
                public void onStop() {
                    finish();
                }
            }, new Handler(Looper.getMainLooper()));

            DisplayMetrics dm = new DisplayMetrics();
            ((WindowManager) getSystemService(Context.WINDOW_SERVICE)).getDefaultDisplay().getRealMetrics(dm);
            int w = dm.widthPixels, h = dm.heightPixels;
            float scale = Math.min(1f, 1280f / Math.max(w, h));
            w = ((int) (w * scale)) / 16 * 16;
            h = ((int) (h * scale)) / 16 * 16;

            String name = "Ekran_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(new Date()) + ".mp4";
            output = new File(Vault.dir(this, Vault.SAVED), name);
            recorder = Build.VERSION.SDK_INT >= 31 ? new MediaRecorder(this) : new MediaRecorder();
            if (mic) recorder.setAudioSource(MediaRecorder.AudioSource.MIC);
            recorder.setVideoSource(MediaRecorder.VideoSource.SURFACE);
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            recorder.setOutputFile(output.getAbsolutePath());
            recorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264);
            if (mic) {
                recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
                recorder.setAudioEncodingBitRate(128_000);
                recorder.setAudioSamplingRate(44_100);
            }
            recorder.setVideoSize(w, h);
            recorder.setVideoFrameRate(30);
            recorder.setVideoEncodingBitRate(6_000_000);
            recorder.prepare();
            display = projection.createVirtualDisplay("addon_screen", w, h, dm.densityDpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, recorder.getSurface(), null, null);
            recorder.start();
            running = true;
            startedAt = System.currentTimeMillis();
        } catch (Throwable t) {
            FileLog.e(t);
            finish();
        }
        return START_NOT_STICKY;
    }

    private void startForegroundNow(boolean mic) {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Ekranni yozish", NotificationManager.IMPORTANCE_LOW);
            nm.createNotificationChannel(ch);
        }
        Intent stop = new Intent(this, EkranService.class).setAction(ACTION_STOP);
        PendingIntent pi = PendingIntent.getService(this, 1, stop, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
        b.setSmallIcon(R.drawable.notification)
                .setContentTitle("Ekran yozilmoqda")
                .setContentText("To‘xtatish uchun bosing")
                .setOngoing(true)
                .setUsesChronometer(true)
                .setContentIntent(pi)
                .addAction(0, "To‘xtatish", pi);
        Notification n = b.build();
        if (Build.VERSION.SDK_INT >= 29) {
            int type = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION;
            if (mic && Build.VERSION.SDK_INT >= 30) type |= ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
            startForeground(NOTIFICATION, n, type);
        } else {
            startForeground(NOTIFICATION, n);
        }
    }

    private void finish() {
        boolean wasRunning = running;
        running = false;
        try {
            if (recorder != null && wasRunning) recorder.stop();
        } catch (Throwable t) {
            if (output != null) output.delete();
        }
        try {
            if (recorder != null) recorder.release();
        } catch (Throwable ignore) {
        }
        recorder = null;
        try {
            if (display != null) display.release();
        } catch (Throwable ignore) {
        }
        display = null;
        try {
            if (projection != null) projection.stop();
        } catch (Throwable ignore) {
        }
        projection = null;
        if (output != null && output.exists() && output.length() == 0) output.delete();
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE);
        else stopForeground(true);
        stopSelf();
    }

    @Override
    public void onDestroy() {
        if (running) finish();
        super.onDestroy();
    }
}
