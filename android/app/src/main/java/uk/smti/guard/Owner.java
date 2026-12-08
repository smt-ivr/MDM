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
        // Hide / show the launcher icon (the alias), keeping the app itself openable.
        try {
            android.content.pm.PackageManager pm = c.getPackageManager();
            ComponentName alias = new ComponentName(c, "uk.smti.guard.Launcher");
            int want = p.optBoolean("hide_icon", false)
                    ? android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                    : android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED;
            if (pm.getComponentEnabledSetting(alias) != want) pm.setComponentEnabledSetting(alias, want, android.content.pm.PackageManager.DONT_KILL_APP);
        } catch (Exception e) {
            err.append("icon ");
        }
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

        // Organization name + the support messages the system shows when the user hits a blocked
        // setting (the "controlled by your admin" text and the (i) on a greyed option).
        if (sdk >= 24) {
            try {
                String org = p.optString("org_name", "").trim();
                dpm.setOrganizationName(admin, org.isEmpty() ? null : org);
            } catch (Exception ignored) {
            }
            try {
                String msg = p.optString("support_short", "").trim();
                dpm.setShortSupportMessage(admin, msg.isEmpty() ? null : msg);
            } catch (Exception ignored) {
            }
            try {
                String msg = p.optString("support_long", "").trim();
                dpm.setLongSupportMessage(admin, msg.isEmpty() ? null : msg);
            } catch (Exception ignored) {
            }
            try {
                String info = p.optString("lock_info", "").trim();
                dpm.setDeviceOwnerLockScreenInfo(admin, info.isEmpty() ? null : info);
            } catch (Exception ignored) {
            }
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

        // Always-on VPN: our own firewall, or another VPN app
        try {
            String vpn = FirewallVpn.wanted(p) ? c.getPackageName() : p.optString("vpn_pkg", "").trim();
            String cur = dpm.getAlwaysOnVpnPackage(admin);
            boolean lock = p.optBoolean("vpn_lockdown", false);
            if (vpn.isEmpty()) {
                if (cur != null) dpm.setAlwaysOnVpnPackage(admin, null, false);
            } else if (vpn.equals(c.getPackageName())) {
                if (!vpn.equals(cur)) dpm.setAlwaysOnVpnPackage(admin, vpn, false);
                dpm.addUserRestriction(admin, UserManager.DISALLOW_CONFIG_VPN);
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

        // Kiosk: only the chosen apps, pinned to the screen
        try {
            applyKiosk(c, dpm, admin, p);
        } catch (Exception e) {
            err.append("kiosk:").append(e.getMessage()).append(' ');
        }

        // Protected apps: no uninstall, force stop or clearing data
        try {
            applyProtected(c, dpm, admin, p);
        } catch (Exception e) {
            err.append("protect:").append(e.getMessage()).append(' ');
        }

        // Time rules
        try {
            applySchedule(c, dpm, admin, p);
        } catch (Exception e) {
            err.append("schedule:").append(e.getMessage()).append(' ');
        }

        // Firewall tunnel
        try {
            FirewallVpn.update(c, p);
        } catch (Exception e) {
            err.append("firewall:").append(e.getMessage()).append(' ');
        }
    }

    static java.util.List<String> list(JSONObject p, String key) {
        java.util.List<String> out = new java.util.ArrayList<>();
        JSONArray a = p.optJSONArray(key);
        if (a != null) for (int i = 0; i < a.length(); i++) if (!a.optString(i).isEmpty()) out.add(a.optString(i));
        return out;
    }

    static java.util.List<String> kioskApps(JSONObject p) {
        java.util.List<String> apps = list(p, "kiosk_apps");
        if (apps.isEmpty() && !p.optString("kiosk_pkg", "").isEmpty()) apps.add(p.optString("kiosk_pkg"));
        return apps;
    }

    static void applyKiosk(Context c, DevicePolicyManager dpm, ComponentName admin, JSONObject p) {
        java.util.List<String> apps = kioskApps(p);
        ComponentName home = new ComponentName(c, KioskActivity.class);
        android.content.pm.PackageManager pm = c.getPackageManager();
        String prev = Prefs.get(c, "kiosk");
        if (apps.isEmpty()) {
            if (prev != null) {
                dpm.setLockTaskPackages(admin, new String[0]);
                dpm.clearPackagePersistentPreferredActivities(admin, c.getPackageName());
                pm.setComponentEnabledSetting(home, android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED, android.content.pm.PackageManager.DONT_KILL_APP);
                Prefs.put(c, "kiosk", null);
            }
            return;
        }
        // Kiosk apps must be usable: show them if hidden, turn them on if disabled.
        for (String k : apps) enableApp(c, dpm, admin, k);
        java.util.List<String> pkgs = new java.util.ArrayList<>(apps);
        pkgs.add(c.getPackageName());
        dpm.setLockTaskPackages(admin, pkgs.toArray(new String[0]));
        if (Build.VERSION.SDK_INT >= 28) {
            int f = DevicePolicyManager.LOCK_TASK_FEATURE_NONE;
            boolean homeBtn = p.optBoolean("kiosk_home", false);
            if (homeBtn) f |= DevicePolicyManager.LOCK_TASK_FEATURE_HOME;
            if (homeBtn && p.optBoolean("kiosk_recents", false)) f |= DevicePolicyManager.LOCK_TASK_FEATURE_OVERVIEW;
            if (homeBtn && p.optBoolean("kiosk_notifications", false)) f |= DevicePolicyManager.LOCK_TASK_FEATURE_NOTIFICATIONS;
            if (p.optBoolean("kiosk_status", true)) f |= DevicePolicyManager.LOCK_TASK_FEATURE_SYSTEM_INFO;
            if (p.optBoolean("kiosk_power", true)) f |= DevicePolicyManager.LOCK_TASK_FEATURE_GLOBAL_ACTIONS;
            dpm.setLockTaskFeatures(admin, f);
        }
        pm.setComponentEnabledSetting(home, android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED, android.content.pm.PackageManager.DONT_KILL_APP);
        android.content.IntentFilter hf = new android.content.IntentFilter(android.content.Intent.ACTION_MAIN);
        hf.addCategory(android.content.Intent.CATEGORY_HOME);
        hf.addCategory(android.content.Intent.CATEGORY_DEFAULT);
        dpm.addPersistentPreferredActivity(admin, hf, home);
        String sig = String.join(",", apps);
        if (!sig.equals(prev)) {
            Prefs.put(c, "kiosk", sig);
            startKiosk(c, null);
        }
    }

    /** Makes an app usable again: not hidden, not disabled, not suspended. Returns a short result. */
    public static String enableApp(Context c, DevicePolicyManager dpm, ComponentName admin, String pkg) {
        StringBuilder r = new StringBuilder();
        try {
            if (dpm.isApplicationHidden(admin, pkg)) {
                dpm.setApplicationHidden(admin, pkg, false);
                r.append("הוצגה ");
            }
        } catch (Exception ignored) {
        }
        try {
            android.content.pm.ApplicationInfo ai = c.getPackageManager().getApplicationInfo(pkg, android.content.pm.PackageManager.MATCH_UNINSTALLED_PACKAGES | android.content.pm.PackageManager.MATCH_DISABLED_COMPONENTS);
            if (!ai.enabled) {
                dpm.enableSystemApp(admin, pkg);
                r.append("הופעלה ");
            }
        } catch (Exception e) {
            r.append("לא ניתן להפעיל: ").append(e.getMessage()).append(' ');
        }
        return r.length() == 0 ? "כבר פעילה" : r.toString().trim();
    }

    static java.util.List<String> union(JSONObject p, String a, String b) {
        java.util.List<String> out = list(p, a);
        for (String x : list(p, b)) if (!out.contains(x)) out.add(x);
        return out;
    }

    static void applyProtected(Context c, DevicePolicyManager dpm, ComponentName admin, JSONObject p) {
        // No uninstall
        java.util.List<String> noUninstall = union(p, "no_uninstall_apps", "protect_apps");
        String prevS = Prefs.get(c, "protected");
        Set<String> prev = new HashSet<>(java.util.Arrays.asList((prevS == null ? "" : prevS).split(",")));
        for (String pkg : noUninstall) {
            try {
                dpm.setUninstallBlocked(admin, pkg, true);
            } catch (Exception ignored) {
            }
        }
        for (String pkg : prev) {
            if (pkg.isEmpty() || noUninstall.contains(pkg) || pkg.equals(c.getPackageName())) continue;
            try {
                dpm.setUninstallBlocked(admin, pkg, false);
            } catch (Exception ignored) {
            }
        }
        Prefs.put(c, "protected", String.join(",", noUninstall));

        // No force stop / clear data
        if (Build.VERSION.SDK_INT >= 30) {
            java.util.List<String> noControl = union(p, "no_control_apps", "protect_apps");
            if (!noControl.contains(c.getPackageName())) noControl.add(c.getPackageName()); // the agent itself, always
            dpm.setUserControlDisabledPackages(admin, noControl);
        }

        // No disabling: turn them back on
        for (String pkg : union(p, "no_disable_apps", "protect_apps")) keepEnabled(c, dpm, admin, pkg);
    }

    static void keepEnabled(Context c, DevicePolicyManager dpm, ComponentName admin, String pkg) {
        try {
            android.content.pm.ApplicationInfo ai = c.getPackageManager().getApplicationInfo(pkg, android.content.pm.PackageManager.MATCH_DISABLED_COMPONENTS | android.content.pm.PackageManager.MATCH_UNINSTALLED_PACKAGES);
            if (!ai.enabled) dpm.enableSystemApp(admin, pkg);
        } catch (Exception ignored) {
        }
    }

    /** An app changed state (for example someone disabled it). */
    public static void onPackageChanged(Context c, String pkg) {
        JSONObject p = Prefs.policy(c);
        if (p == null || !isOwner(c)) return;
        if (union(p, "no_disable_apps", "protect_apps").contains(pkg)) {
            keepEnabled(c, c.getSystemService(DevicePolicyManager.class), AdminReceiver.component(c), pkg);
        }
    }

    /** Called every minute: time rules change with the clock. */
    public static synchronized void scheduleTick(Context c) {
        if (!isOwner(c)) return;
        JSONObject p = Prefs.policy(c);
        if (p == null) return;
        try {
            applySchedule(c, c.getSystemService(DevicePolicyManager.class), AdminReceiver.component(c), p);
        } catch (Exception ignored) {
        }
    }

    static void applySchedule(Context c, DevicePolicyManager dpm, ComponentName admin, JSONObject p) {
        Set<String> now = Schedule.pausedNow(c, p);
        String prevS = Prefs.get(c, "paused");
        Set<String> prev = new HashSet<>();
        if (prevS != null && !prevS.isEmpty()) prev.addAll(java.util.Arrays.asList(prevS.split(",")));
        Set<String> off = new HashSet<>(prev);
        off.removeAll(now);
        if (!off.isEmpty()) dpm.setPackagesSuspended(admin, off.toArray(new String[0]), false);
        Set<String> on = new HashSet<>(now);
        on.removeAll(prev);
        if (!on.isEmpty()) dpm.setPackagesSuspended(admin, on.toArray(new String[0]), true);
        Prefs.put(c, "paused", String.join(",", now));
    }

    /** Opens the kiosk screen (pinned); it opens the app itself when there is only one. */
    public static void startKiosk(Context c, String ignored) {
        try {
            c.startActivity(new android.content.Intent(c, KioskActivity.class)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK | android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK));
        } catch (Exception e) {
            // ignore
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

        // Remote screen (accessibility) — off unless the admin turned it on; turning off disables it on the device.
        if (policy.optBoolean("remote_screen", false)) {
            RemoteAccess.ensureEnabled(c);
        } else {
            RemoteAccess.disable(c);
            ScreenShare.set(c, null, false);
        }

        // Remote camera — a Device Owner grants or denies this permission (works on any device).
        try {
            boolean want = policy.optBoolean("remote_camera", false);
            dpm.setPermissionGrantState(admin, c.getPackageName(), android.Manifest.permission.CAMERA,
                    want ? DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED : DevicePolicyManager.PERMISSION_GRANT_STATE_DENIED);
            if (!want) CameraService.stop(c);
        } catch (Exception ignored) {
        }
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
        Set<String> dialBlocked = DialCodeReceiver.blocked(c);
        Set<String> dialAllowed = DialCodeReceiver.allowedOverride(c);
        for (ApplicationInfo ai : Apps.all(c)) {
            String pkg = ai.packageName;
            boolean hide;
            boolean enable = false;
            if (pkg.equals(c.getPackageName()) || pkg.equals("android") || pkg.equals("com.android.systemui")
                    || kioskApps(policy).contains(pkg) || pkg.equals(policy.optString("vpn_pkg"))) {
                hide = false;
            } else if (dialBlocked.contains(pkg)) {
                hide = true;
            } else if (dialAllowed.contains(pkg)) {
                hide = false;
                enable = true;
            } else if (blocked.contains(pkg)) {
                hide = true;
            } else if (allowed.contains(pkg) || Prefs.isTempAllowed(c, pkg)) {
                hide = false;
                enable = true; // allowed means usable: a disabled app is turned on
            } else {
                hide = approveNew && !essential.contains(pkg);
            }
            try {
                if (dpm.isApplicationHidden(admin, pkg) != hide) dpm.setApplicationHidden(admin, pkg, hide);
            } catch (Exception ex) {
                err.append("hide:").append(pkg).append(' ');
            }
            if (enable && !ai.enabled) {
                try {
                    dpm.enableSystemApp(admin, pkg);
                } catch (Exception ex) {
                    err.append("enable:").append(pkg).append(' ');
                }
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
            off.put("firewall", false);
            applyExtras(c, dpm, admin, off, new StringBuilder());
            if (Build.VERSION.SDK_INT >= 30) dpm.setUserControlDisabledPackages(admin, new java.util.ArrayList<>());
            if (Build.VERSION.SDK_INT >= 33) dpm.setWifiSsidPolicy(null);
            c.getPackageManager().setComponentEnabledSetting(new ComponentName(c, "uk.smti.guard.Launcher"), android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED, android.content.pm.PackageManager.DONT_KILL_APP);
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
