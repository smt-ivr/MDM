package uk.smti.guard;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.ComponentName;
import android.content.Context;
import android.graphics.Path;
import android.os.Bundle;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

/**
 * Accessibility service used only for remote view and control from the panel:
 * screenshots (Android 11+), taps and swipes, system keys and typing.
 */
public class RemoteAccess extends AccessibilityService {

    static volatile RemoteAccess instance;

    @Override
    protected void onServiceConnected() {
        instance = this;
    }

    @Override
    public boolean onUnbind(android.content.Intent intent) {
        instance = null;
        return super.onUnbind(intent);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        try {
            Guard.onEvent(this, event);
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void onInterrupt() {
    }

    public static boolean enabled(Context c) {
        String list = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        return list != null && list.contains(c.getPackageName() + "/");
    }

    /** Removes the service from the enabled list (needs WRITE_SECURE_SETTINGS). */
    public static void disable(Context c) {
        if (!enabled(c)) return;
        if (c.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") != android.content.pm.PackageManager.PERMISSION_GRANTED) return;
        try {
            String me = new ComponentName(c, RemoteAccess.class).flattenToString();
            String list = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (list == null) return;
            StringBuilder out = new StringBuilder();
            for (String part : list.split(":")) {
                if (part.isEmpty() || part.equals(me)) continue;
                if (out.length() > 0) out.append(':');
                out.append(part);
            }
            Settings.Secure.putString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, out.toString());
        } catch (Exception ignored) {
        }
        RemoteAccess r = instance;
        if (r != null) try {
            r.disableSelf();
        } catch (Exception ignored) {
        }
    }

    /** Turns the service on by itself when the app was given WRITE_SECURE_SETTINGS at activation. */
    public static void ensureEnabled(Context c) {
        if (enabled(c)) return;
        if (c.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") != android.content.pm.PackageManager.PERMISSION_GRANTED) return;
        try {
            String me = new ComponentName(c, RemoteAccess.class).flattenToString();
            String list = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            list = list == null || list.isEmpty() ? me : list + ":" + me;
            Settings.Secure.putString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, list);
            Settings.Secure.putString(c.getContentResolver(), Settings.Secure.ACCESSIBILITY_ENABLED, "1");
        } catch (Exception ignored) {
        }
    }

    // ---------------- control ----------------

    private float[] size() {
        DisplayMetrics m = new DisplayMetrics();
        //noinspection deprecation
        getSystemService(WindowManager.class).getDefaultDisplay().getRealMetrics(m);
        return new float[]{m.widthPixels, m.heightPixels};
    }

    /** x, y from 0 to 1 (part of the screen width / height). */
    public void gesture(float x1, float y1, float x2, float y2, long ms) {
        float[] s = size();
        Path p = new Path();
        p.moveTo(clamp(x1) * s[0], clamp(y1) * s[1]);
        if (x2 != x1 || y2 != y1) p.lineTo(clamp(x2) * s[0], clamp(y2) * s[1]);
        GestureDescription g = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(p, 0, Math.max(1, Math.min(5000, ms))))
                .build();
        dispatchGesture(g, null, null);
    }

    public void key(String k) {
        switch (k) {
            case "back":
                performGlobalAction(GLOBAL_ACTION_BACK);
                break;
            case "home":
                performGlobalAction(GLOBAL_ACTION_HOME);
                break;
            case "recents":
                performGlobalAction(GLOBAL_ACTION_RECENTS);
                break;
            case "notifications":
                performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS);
                break;
            case "power":
                performGlobalAction(GLOBAL_ACTION_POWER_DIALOG);
                break;
            default:
        }
    }

    /** Adds text to the field that has focus. */
    public void type(String text) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return;
        AccessibilityNodeInfo f = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (f == null) return;
        CharSequence cur = f.getText();
        String now = (cur == null || f.isShowingHintText() ? "" : cur.toString()) + text;
        Bundle b = new Bundle();
        b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, now);
        f.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b);
    }

    public void enter() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        AccessibilityNodeInfo f = root == null ? null : root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (f != null && android.os.Build.VERSION.SDK_INT >= 30) {
            f.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.getId());
        }
    }

    private static float clamp(float v) {
        return Math.max(0f, Math.min(0.999f, v));
    }
}
