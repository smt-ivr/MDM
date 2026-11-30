package uk.smti.guard;

import android.Manifest;
import android.app.Notification;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.graphics.ImageFormat;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CameraMetadata;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.util.Range;
import android.util.Size;
import android.view.Surface;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Collections;

/** Streams the camera (front or back) to the panel, like the screen. Needs the camera permission (a Device Owner grants it). */
public class CameraService extends Service {

    private static final int NOTE_ID = 4;
    private static volatile CameraService running;

    private CameraManager cm;
    private CameraDevice camera;
    private CameraCaptureSession session;
    private ImageReader reader;
    private HandlerThread thread;
    private Handler bg;
    private Live live;
    private String facing = "back";
    private float zoom = 1f;
    private volatile long lastSent;

    public static void start(Context c, Live live, String facing, float zoom) {
        Intent i = new Intent(c, CameraService.class).putExtra("facing", facing).putExtra("zoom", zoom);
        CameraService r = running;
        if (r != null) {
            r.live = live;
            r.reopen(facing, zoom);
            return;
        }
        pending = live;
        try {
            c.startForegroundService(i);
        } catch (Exception ignored) {
        }
    }

    private static Live pending;

    public static void stop(Context c) {
        c.stopService(new Intent(c, CameraService.class));
    }

    public static boolean isRunning() {
        return running != null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            Prefs.put(this, "apply_error", "מצלמה: אין הרשאת מצלמה");
            stopSelf();
            return START_NOT_STICKY;
        }
        Notification n = new Notification.Builder(this, App.CH_AGENT)
                .setSmallIcon(R.drawable.ic_notify).setContentTitle("מצלמה פעילה מממשק הניהול").setOngoing(true).setOnlyAlertOnce(true).build();
        try {
            if (Build.VERSION.SDK_INT >= 30) startForeground(NOTE_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA);
            else startForeground(NOTE_ID, n);
        } catch (Exception e) {
            stopSelf();
            return START_NOT_STICKY;
        }
        running = this;
        if (live == null) live = pending;
        if (intent != null) {
            facing = intent.getStringExtra("facing") != null ? intent.getStringExtra("facing") : "back";
            zoom = intent.getFloatExtra("zoom", 1f);
        }
        thread = new HandlerThread("cam");
        thread.start();
        bg = new Handler(thread.getLooper());
        cm = getSystemService(CameraManager.class);
        bg.post(this::open);
        return START_STICKY;
    }

    private void reopen(String facing, float zoom) {
        this.facing = facing;
        this.zoom = zoom;
        if (bg != null) bg.post(this::open);
    }

    private String pickCamera() throws CameraAccessException {
        String first = null;
        for (String id : cm.getCameraIdList()) {
            Integer f = cm.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING);
            if (first == null) first = id;
            boolean front = f != null && f == CameraMetadata.LENS_FACING_FRONT;
            if (("front".equals(facing)) == front) return id;
        }
        return first;
    }

    private void open() {
        close();
        try {
            String id = pickCamera();
            if (id == null) {
                stopSelf();
                return;
            }
            CameraCharacteristics ch = cm.getCameraCharacteristics(id);
            StreamConfigurationMap map = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            Size size = chooseSize(map);
            reader = ImageReader.newInstance(size.getWidth(), size.getHeight(), ImageFormat.JPEG, 2);
            reader.setOnImageAvailableListener(this::onImage, bg);
            //noinspection MissingPermission
            cm.openCamera(id, new CameraDevice.StateCallback() {
                @Override
                public void onOpened(CameraDevice c) {
                    camera = c;
                    startSession(ch);
                }

                @Override
                public void onDisconnected(CameraDevice c) {
                    c.close();
                }

                @Override
                public void onError(CameraDevice c, int e) {
                    c.close();
                    Prefs.put(CameraService.this, "apply_error", "מצלמה: שגיאה " + e);
                }
            }, bg);
        } catch (Throwable t) {
            Prefs.put(this, "apply_error", "מצלמה: " + t.getMessage());
        }
    }

    private void startSession(CameraCharacteristics ch) {
        try {
            CaptureRequest.Builder b = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            b.addTarget(reader.getSurface());
            b.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
            Range<Integer>[] fps = ch.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES);
            if (fps != null && fps.length > 0) b.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, fps[0]);
            applyZoom(b, ch);
            camera.createCaptureSession(Collections.singletonList(reader.getSurface()), new CameraCaptureSession.StateCallback() {
                @Override
                public void onConfigured(CameraCaptureSession s) {
                    session = s;
                    try {
                        s.setRepeatingRequest(b.build(), null, bg);
                    } catch (Exception ignored) {
                    }
                }

                @Override
                public void onConfigureFailed(CameraCaptureSession s) {
                }
            }, bg);
        } catch (Throwable ignored) {
        }
    }

    private void applyZoom(CaptureRequest.Builder b, CameraCharacteristics ch) {
        float z = Math.max(1f, Math.min(8f, zoom));
        if (Build.VERSION.SDK_INT >= 30) {
            Range<Float> zr = ch.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE);
            if (zr != null) {
                b.set(CaptureRequest.CONTROL_ZOOM_RATIO, Math.min(zr.getUpper(), z));
                return;
            }
        }
        android.graphics.Rect m = ch.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
        if (m != null) {
            int w = (int) (m.width() / z), h = (int) (m.height() / z);
            int x = (m.width() - w) / 2, y = (m.height() - h) / 2;
            b.set(CaptureRequest.SCALER_CROP_REGION, new android.graphics.Rect(x, y, x + w, y + h));
        }
    }

    private void onImage(ImageReader r) {
        Image img = null;
        try {
            img = r.acquireLatestImage();
            if (img == null) return;
            long now = System.currentTimeMillis();
            if (now - lastSent < 300) return; // ~3 frames a second
            ByteBuffer buf = img.getPlanes()[0].getBuffer();
            byte[] data = new byte[buf.remaining()];
            buf.get(data);
            byte[] out = new byte[data.length + 1];
            out[0] = 'C'; // camera frame (screen frames start with 'S')
            System.arraycopy(data, 0, out, 1, data.length);
            if (live != null && live.sendBytes(out)) lastSent = now;
        } catch (Throwable ignored) {
        } finally {
            if (img != null) img.close();
        }
    }

    private Size chooseSize(StreamConfigurationMap map) {
        Size[] sizes = map.getOutputSizes(ImageFormat.JPEG);
        Size best = sizes[0];
        for (Size s : sizes) {
            long a = (long) s.getWidth() * s.getHeight();
            // around 0.4–0.9 MP: clear enough, small enough to stream
            if (a >= 400_000 && a <= 900_000 && a > (long) best.getWidth() * best.getHeight()) best = s;
        }
        if ((long) best.getWidth() * best.getHeight() > 1_500_000) {
            for (Size s : sizes) if ((long) s.getWidth() * s.getHeight() < (long) best.getWidth() * best.getHeight()) best = s;
        }
        return best;
    }

    private void close() {
        try {
            if (session != null) session.close();
        } catch (Exception ignored) {
        }
        session = null;
        try {
            if (camera != null) camera.close();
        } catch (Exception ignored) {
        }
        camera = null;
        if (reader != null) reader.close();
        reader = null;
    }

    @Override
    public void onDestroy() {
        running = null;
        if (bg != null) bg.post(this::close);
        if (thread != null) thread.quitSafely();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
