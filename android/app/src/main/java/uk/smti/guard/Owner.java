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
        int sdk = Build.VERSION.SDK_INT;
        m.put("block_dev", new String[]{UserManager.DISALLOW_DEBUGGING_FEATURES});
        m.put("block_reset", new String[]{UserManager.DISALLOW_FACTORY_RESET});
        m.put("block_safe_boot", new String[]{UserManager.DISALLOW_SAFE_BOOT});
        m.put("block_add_user", new String[]{UserManager.DISALLOW_ADD_USER});
        if (sdk >= 29) {
            m.put("block_unknown_sources", new String[]{UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES, UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES_GLOBALLY});
        } else {
            m.put("block_unknown_sources", new String[]{UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES});
        }
        m.put("block_apps_control", new String[]{UserManager.DISALLOW_APPS_CONTROL});
        m.put("block_uninstall", new String[]{UserManager.DISALLOW_UNINSTALL_APPS});
        m.put("block_wifi_config", new String[]{UserManager.DISALLOW_CONFIG_WIFI});
        m.put("block_bluetooth", new String[]{UserManager.DISALLOW_BLUETOOTH});
        m.put("block_bt_sharing", new String[]{UserManager.DISALLOW_BLUETOOTH_SHARING});
        m.put("block_usb_file", new String[]{UserManager.DISALLOW_USB_FILE_TRANSFER});
        m.put("block_usb_media", new String[]{UserManager.DISALLOW_MOUNT_PHYSICAL_MEDIA});
        m.put("block_date_time", new String[]{UserManager.DISALLOW_CONFIG_DATE_TIME});
        m.put("block_network_reset", new String[]{UserManager.DISALLOW_NETWORK_RESET});
        m.put("block_tethering", new String[]{UserManager.DISALLOW_CONFIG_TETHERING});
        m.put("block_mobile_config", new String[]{UserManager.DISALLOW_CONFIG_MOBILE_NETWORKS});
        m.put("block_vpn_config", new String[]{UserManager.DISALLOW_CONFIG_VPN});
        m.put("block_volume", new String[]{UserManager.DISALLOW_ADJUST_VOLUME});
        m.put("block_sms", new String[]{UserManager.DISALLOW_SMS});
        m.put("block_calls", new String[]{UserManager.DISALLOW_OUTGOING_CALLS});
        if (sdk >= 28) {
            m.put("block_location_config", new String[]{UserManager.DISALLOW_CONFIG_LOCATION});
            m.put("block_airplane", new String[]{UserManager.DISALLOW_AIRPLANE_MODE});
            m.put("block_brightness", new String[]{UserManager.DISALLOW_CONFIG_BRIGHTNESS});
            m.put("block_locale", new String[]{UserManager.DISALLOW_CONFIG_LOCALE});
        }
        if (sdk >= 33) {
            m.put("block_wifi_toggle", new String[]{UserManager.DISALLOW_CHANGE_WIFI_STATE});
            m.put("block_add_wifi", new String[]{UserManager.DISALLOW_ADD_WIFI_CONFIG});
        }
        return m;
    }

    /** Permissions the agent gives itself (allowed for the Device Owner). */
    static void grantSelf(Context c, DevicePolicyManager dpm, ComponentName admin) {
        java.util.List<String> perms = new java.util.ArrayList<>();
        perms.add(android.Manifest.permission.ACCESS_FINE_LOCATION);
        perms.add(android.Manifest.permission.ACCESS_COARSE_LOCATION);
        if (Build.VERSION.SDK_INT >= 29) perms.add(android.Manifest.permission.ACCESS_BACKGROUND_LOCATION);
        if (Build.VERSION.SDK_INT >= 31) perms.add(android.Manifest.permission.BLUETOOTH_CONNECT);
        if (Build.VERSION.SDK_INT >= 33) perms.add(android.Manifest.permission.POST_NOTIFICATIONS);
        for (String p : perms) {
            try {
                if (c.checkSelfPermission(p) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    dpm.setPermissionGrantState(admin, c.getPackageName(), p, DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED);
                }
            } catch (Exception ignored) {
            }
        }
    }

    /** Settings that are not plain restrictions: Wi-Fi, VPN, DNS, proxy, lock screen, status bar, kiosk, location. */
    @SuppressWarnings("deprecation")
    static void applyExtras(Context c, DevicePolicyManager dpm, ComponentName admin, JSONObject p, StringBuilder err) {
        int sdk = Build.VERSION.SDK_INT;
        try {
            dpm.setKeyguardDisabled(admin, p.optBoolean("no_lock_screen", true));
        } catch (Exception e) {
            err.append("keyguard ");
        }
        try {
            dpm.setStatusBarDisabled(admin, p.optBoolean("block_status_bar", false));
        } catch (Exception e) {
            err.append("statusbar ");
        }

        // Wi-Fi off / allowed networks
        try {
            android.net.wifi.WifiManager wm = c.getApplicationContext().getSystemService(android.net.wifi.WifiManager.class);
            if (p.optBoolean("wifi_off", false) && wm.isWifiEnabled()) wm.setWifiEnabled(false);
        } catch (Exception e) {
            err.append("wifi ");
        }
        if (sdk >= 33) {
            try {
                String list = p.optString("wifi_allowed", "").trim();
                if (list.isEmpty()) {
                    dpm.setWifiSsidPolicy(null);
                } else {
                    Set<android.net.wifi.WifiSsid> ssids = new HashSet<>();
                    for (String s : list.split(",")) {
                        s = s.trim();
                        if (!s.isEmpty()) ssids.add(android.net.wifi.WifiSsid.fromBytes(s.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
                    }
                    dpm.setWifiSsidPolicy(new android.app.admin.WifiSsidPolicy(android.app.admin.WifiSsidPolicy.WIFI_SSID_POLICY_TYPE_ALLOWLIST, ssids));
                }
            } catch (Exception e) {
                err.append("wifi_list ");
            }
        }

        // Always-on VPN
        try {
            String vpn = p.optString("vpn_pkg", "").trim();
            String cur = dpm.getAlwaysOnVpnPackage(admin);
            boolean lock = p.optBoolean("vpn_lockdown", false);
            if (vpn.isEmpty()) {
                if (cur != null) dpm.setAlwaysOnVpnPackage(admin, null, false);
            } else if (!vpn.equals(cur) || (sdk >= 29 && dpm.isAlwaysOnVpnLockdownEnabled(admin) != lock)) {
                dpm.setAlwaysOnVpnPackage(admin, vpn, lock);
            }
        } catch (Exception e) {
            err.append("vpn:").append(e.getMessage()).append(' ');
        }

        // Private DNS (DNS filtering)
        if (sdk >= 29) {
            try {
                String dns = p.optString("private_dns", "").trim();
                if (dns.isEmpty()) {
                    if (dpm.getGlobalPrivateDnsMode(admin) == DevicePolicyManager.PRIVATE_DNS_MODE_PROVIDER_HOSTNAME) {
                        dpm.setGlobalPrivateDnsModeOpportunistic(admin);
                    }
                } else if (!dns.equals(dpm.getGlobalPrivateDnsHost(admin))) {
                    dpm.setGlobalPrivateDnsModeSpecifiedHost(admin, dns);
                }
            } catch (Exception e) {
                err.append("dns:").append(e.getMessage()).append(' ');
            }
        }

        // Proxy
        try {
            String proxy = p.optString("proxy", "").trim();
            if (proxy.isEmpty()) {
                dpm.setRecommendedGlobalProxy(admin, null);
            } else {
                int i = proxy.lastIndexOf(':');
                String host = i > 0 ? proxy.substring(0, i) : proxy;
                int port = i > 0 ? Integer.parseInt(proxy.substring(i + 1).trim()) : 8080;
                dpm.setRecommendedGlobalProxy(admin, android.net.ProxyInfo.buildDirectProxy(host.trim(), port));
            }
        } catch (Exception e) {
            err.append("proxy ");
        }

        // Location on
        if (sdk >= 30 && p.optBoolean("track_location", true)) {
            try {
                if (!c.getSystemService(android.location.LocationManager.class).isLocationEnabled()) dpm.setLocationEnabled(admin, true);
            } catch (Exception e) {
                err.append("location ");
            }
        }

        // Kiosk: one app only
        try {
            String kiosk = p.optString("kiosk_pkg", "").trim();
            String prev = Prefs.get(c, "kiosk");
            if (kiosk.isEmpty()) {
                if (prev != null) {
                    dpm.setLockTaskPackages(admin, new String[0]);
                    Prefs.put(c, "kiosk", null);
                }
            } else {
                dpm.setLockTaskPackages(admin, new String[]{c.getPackageName(), kiosk});
                if (sdk >= 28) dpm.setLockTaskFeatures(admin, DevicePolicyManager.LOCK_TASK_FEATURE_NONE);
                if (!kiosk.equals(prev)) {
                    Prefs.put(c, "kiosk", kiosk);
                    startKiosk(c, kiosk);
                }
            }
        } catch (Exception e) {
            err.append("kiosk:").append(e.getMessage()).append(' ');
        }
    }

    /** Opens the kiosk app pinned to the screen. */
    public static void startKiosk(Context c, String pkg) {
        try {
            android.content.Intent i = c.getPackageManager().getLaunchIntentForPackage(pkg);
            if (i == null) return;
            i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK | android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK);
            if (Build.VERSION.SDK_INT >= 28) {
                android.app.ActivityOptions o = android.app.ActivityOptions.makeBasic().setLockTaskEnabled(true);
                c.startActivity(i, o.toBundle());
            } else {
                c.startActivity(i);
            }
        } catch (Exception ignored) {
        }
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
        grantSelf(c, dpm, admin);
        try {
            applyExtras(c, dpm, admin, policy, err);
        } catch (Throwable t) {
            err.append("extras:").append(t.getMessage()).append(' ');
        }

        // Apps
        Set<String> allowed = toSet(policy.optJSONArray("allowed"));
        Set<String> blocked = toSet(policy.optJSONArray("blocked"));
        boolean approveNew = policy.optBoolean("approve_new", true) && !allowed.isEmpty();
        Set<String> essential = Apps.essential(c);
        for (ApplicationInfo ai : Apps.all(c)) {
            String pkg = ai.packageName;
            boolean hide;
            if (pkg.equals(c.getPackageName()) || pkg.equals("android") || pkg.equals("com.android.systemui")
                    || pkg.equals(policy.optString("kiosk_pkg")) || pkg.equals(policy.optString("vpn_pkg"))) {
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
        try {
            JSONObject off = new JSONObject();
            off.put("no_lock_screen", false);
            off.put("track_location", false);
            applyExtras(c, dpm, admin, off, new StringBuilder());
            if (Build.VERSION.SDK_INT >= 33) dpm.setWifiSsidPolicy(null);
        } catch (Throwable ignored) {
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
