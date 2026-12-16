package uz.addon.niqob;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.ImageFormat;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.media.Image;
import android.media.ImageReader;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.util.Collections;

import uz.addon.common.Opt;
import uz.addon.vault.Vault;

/** Takes one quiet front-camera photo after wrong codes; it goes into the app's own gallery only. */
final class Intruder {
    private Intruder() {
    }

    private static boolean busy;

    static boolean canShoot(Context c) {
        return Opt.on(Opt.INTRUDER) && Build.VERSION.SDK_INT >= 23
                && c.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
    }

    @SuppressLint("MissingPermission")
    static synchronized void shoot(Context ctx) {
        if (busy || !canShoot(ctx)) return;
        busy = true;
        final Context c = ctx.getApplicationContext();
        HandlerThread t = new HandlerThread("intruder");
        t.start();
        Handler h = new Handler(t.getLooper());
        h.post(() -> {
            try {
                CameraManager cm = (CameraManager) c.getSystemService(Context.CAMERA_SERVICE);
                String front = null;
                for (String id : cm.getCameraIdList()) {
                    Integer face = cm.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING);
                    if (face != null && face == CameraCharacteristics.LENS_FACING_FRONT) {
                        front = id;
                        break;
                    }
                }
                if (front == null) {
                    done(t);
                    return;
                }
                ImageReader reader = ImageReader.newInstance(1280, 960, ImageFormat.JPEG, 2);
                cm.openCamera(front, new CameraDevice.StateCallback() {
                    @Override
                    public void onOpened(CameraDevice cam) {
                        try {
                            cam.createCaptureSession(Collections.singletonList(reader.getSurface()), new CameraCaptureSession.StateCallback() {
                                @Override
                                public void onConfigured(CameraCaptureSession s) {
                                    try {
                                        // a few frames first, so the exposure settles and the photo isn't black
                                        CaptureRequest.Builder warm = cam.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                                        warm.addTarget(reader.getSurface());
                                        warm.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO);
                                        final int[] frames = {0};
                                        reader.setOnImageAvailableListener(r -> {
                                            Image img = r.acquireLatestImage();
                                            if (img == null) return;
                                            frames[0]++;
                                            if (frames[0] < 8) {
                                                img.close();
                                                return;
                                            }
                                            try {
                                                ByteBuffer b = img.getPlanes()[0].getBuffer();
                                                byte[] bytes = new byte[b.remaining()];
                                                b.get(bytes);
                                                File f = new File(Vault.dir(c, Vault.INTRUDERS), "kod_" + System.currentTimeMillis() + ".jpg");
                                                try (FileOutputStream o = new FileOutputStream(f)) {
                                                    o.write(bytes);
                                                }
                                            } catch (Throwable ignored) {
                                            } finally {
                                                img.close();
                                                try {
                                                    s.close();
                                                    cam.close();
                                                    reader.close();
                                                } catch (Throwable ignored) {
                                                }
                                                done(t);
                                            }
                                        }, h);
                                        s.setRepeatingRequest(warm.build(), null, h);
                                    } catch (Throwable e) {
                                        cam.close();
                                        done(t);
                                    }
                                }

                                @Override
                                public void onConfigureFailed(CameraCaptureSession s) {
                                    cam.close();
                                    done(t);
                                }
                            }, h);
                        } catch (CameraAccessException e) {
                            cam.close();
                            done(t);
                        }
                    }

                    @Override
                    public void onDisconnected(CameraDevice cam) {
                        cam.close();
                        done(t);
                    }

                    @Override
                    public void onError(CameraDevice cam, int error) {
                        cam.close();
                        done(t);
                    }
                }, h);
                h.postDelayed(() -> done(t), 8000);
            } catch (Throwable e) {
                done(t);
            }
        });
    }

    private static synchronized void done(HandlerThread t) {
        if (!busy) return;
        busy = false;
        t.quitSafely();
    }
}
