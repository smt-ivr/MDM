package uk.smti.guard;

import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.os.Build;
import android.os.UserManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** Applies the policy from the server with Device Owner rights. */
public final class Owner {

    private Owner() {
    }

    public static boolean isOwner(Context c) {
        DevicePolicyManager dpm = c.getSystemService(DevicePolicyManager.class);
        return dpm != null && dpm.isDeviceOwnerApp(c.getPackageName());
    }

    /** Policy key from the server -> Android user restriction. */
    static Map<String, String[]> restrictions() {
        Map<String, String[]> m = new LinkedHashMap<>();
        m.put("block_dev", new String[]{UserManager.DISALLOW_DEBUGGING_FEATURES});
        m.put("block_reset", new String[]{UserManager.DISALLOW_FACTORY_RESET});
        m.put("block_safe_boot", new String[]{UserManager.DISALLOW_SAFE_BOOT});
        m.put("block_add_user", new String[]{UserManager.DISALLOW_ADD_USER});
        if (Build.VERSION.SDK_INT >= 29) {
            m.put("block_unknown_sources", new String[]{UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES, UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES_GLOBALLY});
        } else {
            m.put("block_unknown_sources", new String[]{UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES});
        }
        m.put("block_apps_control", new String[]{UserManager.DISALLOW_APPS_CONTROL});
        m.put("block_uninstall", new String[]{UserManager.DISALLOW_UNINSTALL_APPS});
        m.put("block_wifi_config", new String[]{UserManager.DISALLOW_CONFIG_WIFI});
        m.put("block_bluetooth", new String[]{UserManager.DISALLOW_BLUETOOTH});
        m.put("block_usb_file", new String[]{UserManager.DISALLOW_USB_FILE_TRANSFER});
        m.put("block_date_time", new String[]{UserManager.DISALLOW_CONFIG_DATE_TIME});
        if (Build.VERSION.SDK_INT >= 28) m.put("block_location_config", new String[]{UserManager.DISALLOW_CONFIG_LOCATION});
        return m;
    }

    /** Applies restrictions and hides apps. Returns a short error text or null. */
    public static synchronized String apply(Context c, JSONObject policy) {
        if (!isOwner(c) || policy == null) return null;
        DevicePolicyManager dpm = c.getSystemService(DevicePolicyManager.class);
        ComponentName admin = AdminReceiver.component(c);
        StringBuilder err = new StringBuilder();

        try {
            dpm.setUninstallBlocked(admin, c.getPackageName(), true);
        } catch (Exception e) {
            err.append("uninstall:").append(e.getMessage()).append(' ');
        }

        for (Map.Entry<String, String[]> e : restrictions().entrySet()) {
            boolean on = policy.optBoolean(e.getKey(), false);
            for (String r : e.getValue()) {
                try {
                    if (on) dpm.addUserRestriction(admin, r);
                    else dpm.clearUserRestriction(admin, r);
                } catch (Exception ex) {
                    err.append(r).append(' ');
                }
            }
        }
        try {
            dpm.setCameraDisabled(admin, policy.optBoolean("block_camera", false));
            dpm.setScreenCaptureDisabled(admin, policy.optBoolean("block_screenshot", false));
        } catch (Exception ex) {
            err.append("camera ");
        }

        // Apps
        Set<String> allowed = toSet(policy.optJSONArray("allowed"));
        Set<String> blocked = toSet(policy.optJSONArray("blocked"));
        boolean approveNew = policy.optBoolean("approve_new", true) && !allowed.isEmpty();
        Set<String> essential = Apps.essential(c);
        for (ApplicationInfo ai : Apps.all(c)) {
            String pkg = ai.packageName;
            boolean hide;
            if (pkg.equals(c.getPackageName()) || pkg.equals("android") || pkg.equals("com.android.systemui")) {
                hide = false;
            } else if (blocked.contains(pkg)) {
                hide = true;
            } else if (allowed.contains(pkg) || Prefs.isTempAllowed(c, pkg)) {
                hide = false;
            } else {
                hide = approveNew && !essential.contains(pkg);
            }
            try {
                if (dpm.isApplicationHidden(admin, pkg) != hide) dpm.setApplicationHidden(admin, pkg, hide);
            } catch (Exception ex) {
                err.append("hide:").append(pkg).append(' ');
            }
        }
        String s = err.toString().trim();
        return s.isEmpty() ? null : (s.length() > 400 ? s.substring(0, 400) : s);
    }

    /** Hides a newly installed app right away when it was not approved. */
    public static void onPackageAdded(Context c, String pkg) {
        JSONObject p = Prefs.policy(c);
        if (p == null || !isOwner(c)) return;
        apply(c, p);
    }

    /** Removes every restriction and gives up Device Owner, so the app can be uninstalled. */
    public static void release(Context c) {
        if (!isOwner(c)) return;
        DevicePolicyManager dpm = c.getSystemService(DevicePolicyManager.class);
        ComponentName admin = AdminReceiver.component(c);
        for (ApplicationInfo ai : Apps.all(c)) {
            try {
                if (dpm.isApplicationHidden(admin, ai.packageName)) dpm.setApplicationHidden(admin, ai.packageName, false);
            } catch (Exception ignored) {
            }
        }
        for (String[] rs : restrictions().values()) {
            for (String r : rs) {
                try {
                    dpm.clearUserRestriction(admin, r);
                } catch (Exception ignored) {
                }
            }
        }
        try {
            dpm.setCameraDisabled(admin, false);
            dpm.setScreenCaptureDisabled(admin, false);
            dpm.setUninstallBlocked(admin, c.getPackageName(), false);
        } catch (Exception ignored) {
        }
        Prefs.put(c, "policy", null);
        Prefs.put(c, "token", null);
        AgentService.stop(c);
        //noinspection deprecation
        dpm.clearDeviceOwnerApp(c.getPackageName());
    }

    static Set<String> toSet(JSONArray a) {
        Set<String> s = new HashSet<>();
        if (a != null) for (int i = 0; i < a.length(); i++) s.add(a.optString(i));
        return s;
    }
}
