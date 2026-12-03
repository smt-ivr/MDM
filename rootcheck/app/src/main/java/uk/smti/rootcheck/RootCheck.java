package uk.smti.rootcheck;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Build;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Thorough on-device root detection: su binaries, running su, system props, and root-manager apps. */
public final class RootCheck {

    public static final class Result {
        public boolean rooted;
        public boolean suExecuted;          // `su` actually ran as uid 0
        public final List<String> suPaths = new ArrayList<>();
        public final List<String> rootApps = new ArrayList<>();   // "label (package)"
        public final List<String> signals = new ArrayList<>();    // other indicators
        public String idOutput = "";
    }

    static final String[] SU_PATHS = {
            "/system/bin/su", "/system/xbin/su", "/sbin/su", "/su/bin/su", "/system/sbin/su",
            "/vendor/bin/su", "/data/local/xbin/su", "/data/local/bin/su", "/data/local/su",
            "/system/bin/.ext/.su", "/system/usr/we-need-root/su", "/cache/su", "/data/su",
            "/data/adb/magisk", "/data/adb/ksu", "/data/adb/ap", "/debug_ramdisk/su",
            "/system/bin/magisk", "/system/xbin/busybox"
    };

    // Known root manager / hide packages.
    static final String[][] ROOT_PKGS = {
            {"com.topjohnwu.magisk", "Magisk"},
            {"io.github.vvb2060.magisk", "Magisk (Alpha)"},
            {"io.github.huskydg.magisk", "Magisk Delta"},
            {"me.weishu.kernelsu", "KernelSU"},
            {"me.bmax.apatch", "APatch"},
            {"eu.chainfire.supersu", "SuperSU"},
            {"com.koushikdutta.superuser", "Superuser"},
            {"com.noshufou.android.su", "Superuser"},
            {"com.thirdparty.superuser", "Superuser"},
            {"com.kingroot.kinguser", "KingRoot"},
            {"com.kingo.root", "KingoRoot"},
            {"com.kingouser.com", "KingoRoot"},
            {"com.zhiqupk.root.global", "Root Master"},
            {"com.alephzain.framaroot", "Framaroot"},
            {"com.yellowes.su", "Superuser"},
            {"me.phh.superuser", "phh Superuser"},
            {"com.topjohnwu.magisk.stub", "Magisk (stub)"},
    };

    public static Result run(Context c) {
        Result r = new Result();

        for (String p : SU_PATHS) {
            try { if (new File(p).exists()) r.suPaths.add(p); } catch (Exception ignored) {}
        }

        // Try to actually run su.
        try {
            Process proc = Runtime.getRuntime().exec(new String[]{"su", "-c", "id"});
            BufferedReader br = new BufferedReader(new InputStreamReader(proc.getInputStream()));
            StringBuilder sb = new StringBuilder();
            String line;
            long end = System.currentTimeMillis() + 4000;
            while ((line = br.readLine()) != null && System.currentTimeMillis() < end) sb.append(line);
            proc.waitFor();
            r.idOutput = sb.toString();
            if (r.idOutput.contains("uid=0")) { r.suExecuted = true; }
        } catch (Exception e) {
            r.signals.add("הרצת su נכשלה: " + shortMsg(e.getMessage()));
        }

        // which su / which busybox
        for (String bin : new String[]{"su", "busybox", "magisk"}) {
            String w = exec("which " + bin);
            if (w != null && w.contains("/")) r.signals.add("which " + bin + " → " + w.trim());
        }

        // Build tags
        if (Build.TAGS != null && Build.TAGS.contains("test-keys")) r.signals.add("Build.TAGS = test-keys");

        // ro.debuggable / ro.secure
        String dbg = exec("getprop ro.debuggable");
        if (dbg != null && dbg.trim().equals("1")) r.signals.add("ro.debuggable = 1");
        String sec = exec("getprop ro.secure");
        if (sec != null && sec.trim().equals("0")) r.signals.add("ro.secure = 0");

        // Writable system (a sign of root)
        for (String p : new String[]{"/system", "/system/bin", "/vendor"}) {
            try { if (new File(p).canWrite()) r.signals.add("ניתן לכתיבה: " + p); } catch (Exception ignored) {}
        }

        // Installed root-manager apps
        PackageManager pm = c.getPackageManager();
        Map<String, String> known = new LinkedHashMap<>();
        for (String[] k : ROOT_PKGS) known.put(k[0], k[1]);
        List<ApplicationInfo> apps = pm.getInstalledApplications(PackageManager.MATCH_UNINSTALLED_PACKAGES | PackageManager.MATCH_DISABLED_COMPONENTS);
        for (ApplicationInfo ai : apps) {
            String pkg = ai.packageName;
            String label = "";
            try { label = String.valueOf(ai.loadLabel(pm)); } catch (Exception ignored) {}
            String low = (pkg + " " + label).toLowerCase();
            if (known.containsKey(pkg)) {
                r.rootApps.add(known.get(pkg) + " (" + pkg + ")");
            } else if (low.contains("magisk") || low.contains("supersu") || low.contains("kernelsu")
                    || low.contains("kingroot") || low.contains("kingouser") || low.contains("apatch")
                    || pkg.endsWith(".su") || label.equalsIgnoreCase("superuser") || label.equalsIgnoreCase("super user")) {
                r.rootApps.add((label.isEmpty() ? pkg : label) + " (" + pkg + ")");
            }
        }

        r.rooted = r.suExecuted || !r.suPaths.isEmpty() || !r.rootApps.isEmpty();
        return r;
    }

    private static String exec(String cmd) {
        try {
            Process p = Runtime.getRuntime().exec(cmd);
            BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) sb.append(line).append('\n');
            p.waitFor();
            return sb.toString();
        } catch (Exception e) {
            return null;
        }
    }

    private static String shortMsg(String m) {
        if (m == null) return "";
        return m.length() > 80 ? m.substring(0, 80) : m;
    }
}
