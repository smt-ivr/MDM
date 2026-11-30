package uk.smti.guard;

import android.accessibilityservice.AccessibilityService;
import android.app.Notification;
import android.app.NotificationManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.hardware.HardwareBuffer;
import android.os.Build;
import android.view.Display;

import java.io.ByteArrayOutputStream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** Sends the screen to the panel while someone watches it there. */
public final class ScreenShare {

    private static final int NOTE_ID = 3;
    private static volatile boolean on;
    private static Thread thread;

    private ScreenShare() {
    }

    public static synchronized void set(Context c, Live live, boolean enable) {
        if (enable == on) return;
        on = enable;
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (enable) {
            org.json.JSONObject pol = Prefs.policy(c);
            if (pol != null && pol.optBoolean("remote_notice", false)) {
                nm.notify(NOTE_ID, new Notification.Builder(c, App.CH_AGENT)
                        .setSmallIcon(R.drawable.ic_notify)
                        .setContentTitle("המסך מוצג בממשק הניהול")
                        .setOngoing(true)
                        .setOnlyAlertOnce(true)
                        .build());
            }
            thread = new Thread(() -> loop(c, live), "screen");
            thread.start();
        } else {
            nm.cancel(NOTE_ID);
        }
    }

    private static void loop(Context c, Live live) {
        long gap = 400;
        int lost = 0;
        while (on) {
            long t0 = System.currentTimeMillis();
            RemoteAccess ra = RemoteAccess.instance;
            if (ra == null || Build.VERSION.SDK_INT < 30) {
                sleep(1000);
                continue;
            }
            byte[] frame = capture(ra);
            if (frame == null) {
                gap = Math.min(1500, gap + 200); // the system limits how often we may take a screenshot
            } else {
                gap = Math.max(300, gap - 50);
                byte[] tagged = new byte[frame.length + 1];
                tagged[0] = 'S';
                System.arraycopy(frame, 0, tagged, 1, frame.length);
                if (live.sendBytes(tagged)) lost = 0;
                else if (++lost > 60) {
                    // the connection is gone: stop sharing
                    on = false;
                    c.getSystemService(NotificationManager.class).cancel(NOTE_ID);
                }
            }
            sleep(Math.max(50, gap - (System.currentTimeMillis() - t0)));
        }
    }

    private static byte[] capture(RemoteAccess ra) {
        if (Build.VERSION.SDK_INT < 30) return null;
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<byte[]> out = new AtomicReference<>();
        try {
            ra.takeScreenshot(Display.DEFAULT_DISPLAY, ra.getMainExecutor(), new AccessibilityService.TakeScreenshotCallback() {
                @Override
                public void onSuccess(AccessibilityService.ScreenshotResult r) {
                    HardwareBuffer hb = r.getHardwareBuffer();
                    try {
                        Bitmap hw = Bitmap.wrapHardwareBuffer(hb, r.getColorSpace());
                        if (hw != null) {
                            Bitmap sw = hw.copy(Bitmap.Config.ARGB_8888, false);
                            hw.recycle();
                            int w = sw.getWidth(), h = sw.getHeight();
                            float k = 720f / Math.max(w, h);
                            Bitmap small = k < 1 ? Bitmap.createScaledBitmap(sw, Math.round(w * k), Math.round(h * k), true) : sw;
                            ByteArrayOutputStream bo = new ByteArrayOutputStream();
                            small.compress(Bitmap.CompressFormat.JPEG, 55, bo);
                            if (small != sw) small.recycle();
                            sw.recycle();
                            out.set(bo.toByteArray());
                        }
                    } catch (Throwable ignored) {
                    } finally {
                        hb.close();
                        done.countDown();
                    }
                }

                @Override
                public void onFailure(int code) {
                    done.countDown();
                }
            });
            done.await(3, TimeUnit.SECONDS);
        } catch (Throwable ignored) {
        }
        return out.get();
    }

    /** A control message from the panel. */
    public static void control(org.json.JSONObject m) {
        RemoteAccess ra = RemoteAccess.instance;
        if (ra == null) return;
        try {
            switch (m.optString("t")) {
                case "tap":
                    ra.gesture((float) m.getDouble("x"), (float) m.getDouble("y"), (float) m.getDouble("x"), (float) m.getDouble("y"), 60);
                    break;
                case "long":
                    ra.gesture((float) m.getDouble("x"), (float) m.getDouble("y"), (float) m.getDouble("x"), (float) m.getDouble("y"), 900);
                    break;
                case "swipe":
                    ra.gesture((float) m.getDouble("x1"), (float) m.getDouble("y1"), (float) m.getDouble("x2"), (float) m.getDouble("y2"), m.optLong("ms", 300));
                    break;
                case "key":
                    ra.key(m.optString("k"));
                    break;
                case "text":
                    ra.type(m.optString("s"));
                    break;
                case "enter":
                    ra.enter();
                    break;
                default:
            }
        } catch (Exception ignored) {
        }
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
        }
    }
}
