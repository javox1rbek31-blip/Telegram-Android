package uz.addon.niqob;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.ImageFormat;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Size;
import android.view.Surface;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.util.Arrays;

import uz.addon.common.Opt;
import uz.addon.vault.Vault;

/**
 * Takes one quiet front-camera photo after a wrong code; it goes into the app's own gallery only.
 * A hidden preview runs for a moment so the exposure settles, then one still photo is taken
 * at a size the camera really offers, turned the right way up.
 */
final class Intruder {
    private Intruder() {
    }

    private static boolean busy;

    static boolean canShoot(Context c) {
        return Opt.on(Opt.INTRUDER) && Build.VERSION.SDK_INT >= 23
                && c.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
    }

    /** Everything one shot holds open, so it can all be closed in one place. */
    private static final class Shot {
        final HandlerThread thread;
        CameraDevice cam;
        CameraCaptureSession session;
        ImageReader reader;
        SurfaceTexture texture;
        Surface preview;
        boolean closed;

        Shot(HandlerThread t) {
            thread = t;
        }

        void close() {
            if (closed) return;
            closed = true;
            try { if (session != null) session.close(); } catch (Throwable ignored) {}
            try { if (cam != null) cam.close(); } catch (Throwable ignored) {}
            try { if (reader != null) reader.close(); } catch (Throwable ignored) {}
            try { if (preview != null) preview.release(); } catch (Throwable ignored) {}
            try { if (texture != null) texture.release(); } catch (Throwable ignored) {}
            synchronized (Intruder.class) {
                busy = false;
            }
            thread.quitSafely();
        }
    }

    private static Size pick(Size[] sizes) {
        if (sizes == null || sizes.length == 0) return new Size(640, 480);
        Size best = null;
        for (Size s : sizes) { // the largest one not bigger than about 2 megapixels
            long px = (long) s.getWidth() * s.getHeight();
            if (px <= 2_100_000 && (best == null || px > (long) best.getWidth() * best.getHeight())) best = s;
        }
        if (best != null) return best;
        Size min = sizes[0];
        for (Size s : sizes) if ((long) s.getWidth() * s.getHeight() < (long) min.getWidth() * min.getHeight()) min = s;
        return min;
    }

    @SuppressLint("MissingPermission")
    static void shoot(Context ctx) {
        synchronized (Intruder.class) {
            if (busy || !canShoot(ctx)) return;
            busy = true;
        }
        final Context c = ctx.getApplicationContext();
        HandlerThread t = new HandlerThread("intruder");
        t.start();
        final Handler h = new Handler(t.getLooper());
        final Shot shot = new Shot(t);
        h.postDelayed(shot::close, 10_000); // never keep the camera longer than this
        h.post(() -> {
            try {
                CameraManager cm = (CameraManager) c.getSystemService(Context.CAMERA_SERVICE);
                String front = null;
                CameraCharacteristics chars = null;
                for (String id : cm.getCameraIdList()) {
                    CameraCharacteristics cc = cm.getCameraCharacteristics(id);
                    Integer face = cc.get(CameraCharacteristics.LENS_FACING);
                    if (face != null && face == CameraCharacteristics.LENS_FACING_FRONT) {
                        front = id;
                        chars = cc;
                        break;
                    }
                }
                if (front == null) {
                    shot.close();
                    return;
                }
                StreamConfigurationMap map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
                Size size = pick(map == null ? null : map.getOutputSizes(ImageFormat.JPEG));
                Size pv = pick(map == null ? null : map.getOutputSizes(SurfaceTexture.class));
                Integer sensor = chars.get(CameraCharacteristics.SENSOR_ORIENTATION);
                final int orientation = sensor == null ? 270 : sensor;

                shot.reader = ImageReader.newInstance(size.getWidth(), size.getHeight(), ImageFormat.JPEG, 1);
                shot.reader.setOnImageAvailableListener(r -> {
                    Image img = null;
                    try {
                        img = r.acquireLatestImage();
                        if (img == null) return;
                        ByteBuffer b = img.getPlanes()[0].getBuffer();
                        byte[] bytes = new byte[b.remaining()];
                        b.get(bytes);
                        File f = new File(Vault.dir(c, Vault.INTRUDERS), "kod_" + System.currentTimeMillis() + ".jpg");
                        try (FileOutputStream o = new FileOutputStream(f)) {
                            o.write(bytes);
                        }
                    } catch (Throwable ignored) {
                    } finally {
                        if (img != null) img.close();
                        shot.close();
                    }
                }, h);
                shot.texture = new SurfaceTexture(0);
                shot.texture.setDefaultBufferSize(pv.getWidth(), pv.getHeight());
                shot.preview = new Surface(shot.texture);

                cm.openCamera(front, new CameraDevice.StateCallback() {
                    @Override
                    public void onOpened(CameraDevice cam) {
                        shot.cam = cam;
                        if (shot.closed) {
                            cam.close();
                            return;
                        }
                        try {
                            cam.createCaptureSession(Arrays.asList(shot.preview, shot.reader.getSurface()), new CameraCaptureSession.StateCallback() {
                                @Override
                                public void onConfigured(CameraCaptureSession s) {
                                    shot.session = s;
                                    if (shot.closed) return;
                                    try {
                                        CaptureRequest.Builder warm = cam.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                                        warm.addTarget(shot.preview);
                                        warm.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO);
                                        warm.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON);
                                        s.setRepeatingRequest(warm.build(), null, h);
                                        h.postDelayed(() -> {
                                            if (shot.closed) return;
                                            try {
                                                CaptureRequest.Builder still = cam.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
                                                still.addTarget(shot.reader.getSurface());
                                                still.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO);
                                                still.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON);
                                                still.set(CaptureRequest.JPEG_ORIENTATION, orientation);
                                                still.set(CaptureRequest.JPEG_QUALITY, (byte) 88);
                                                s.stopRepeating();
                                                s.capture(still.build(), null, h);
                                            } catch (Throwable e) {
                                                shot.close();
                                            }
                                        }, 700);
                                    } catch (Throwable e) {
                                        shot.close();
                                    }
                                }

                                @Override
                                public void onConfigureFailed(CameraCaptureSession s) {
                                    shot.close();
                                }
                            }, h);
                        } catch (Throwable e) {
                            shot.close();
                        }
                    }

                    @Override
                    public void onDisconnected(CameraDevice cam) {
                        shot.cam = cam;
                        shot.close();
                    }

                    @Override
                    public void onError(CameraDevice cam, int error) {
                        shot.cam = cam;
                        shot.close();
                    }
                }, h);
            } catch (Throwable e) {
                shot.close();
            }
        });
    }
}
