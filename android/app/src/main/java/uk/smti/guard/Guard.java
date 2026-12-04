package uk.smti.guard;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.content.Intent;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Enforcement without Device Owner ("guard mode"): an accessibility service closes blocked apps,
 * blocked Settings screens, and the app's own uninstall/disable pages, and keeps a kiosk.
 * This is what runs on devices where Device Owner cannot be set (e.g. Qin J36).
 */
public final class Guard {

    private Guard() {
    }

    // Settings screens that can be blocked, each with words that identify them (Hebrew + English).
    static final String[][] SETTINGS_KEYS = {
            {"developer", "אפשרויות למפתחים", "מפתחים", "developer options", "debugging", "ניפוי"},
            {"accessibility", "נגישות", "accessibility"},
            {"device_admin", "מנהלי התקן", "אפליקציות מנהל", "device admin", "device administrators"},
            {"apps", "אפליקציות", "ניהול אפליקציות", "apps", "manage apps", "application"},
            {"security", "אבטחה", "security", "ביומטרי", "נעילת מסך"},
            {"unknown", "מקורות לא ידועים", "התקנת אפליקציות לא מוכרות", "unknown sources", "install unknown"},
            {"reset", "איפוס", "גיבוי ואיפוס", "reset", "factory"},
            {"accounts", "חשבונות", "accounts", "סנכרון"},
            {"google", "google", "גוגל", "google account", "חשבון google", "google services", "שירותי google"},
            {"network", "רשת ואינטרנט", "wifi", "wi-fi", "רשתות", "network"},
            {"vpn", "vpn"},
            {"date", "תאריך ושעה", "date & time", "date and time"},
            {"all_settings", "הגדרות", "settings"}, // block the whole Settings app
    };

    private static long lastAct;

    /** Called from the accessibility service on window changes. */
    public static void onEvent(AccessibilityService svc, AccessibilityEvent event) {
        if (!JobEnabled(svc)) return;
        if (event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                && event.getEventType() != AccessibilityEvent.TYPE_WINDOWS_CHANGED) return;
        CharSequence pkgCs = event.getPackageName();
        String pkg = pkgCs == null ? "" : pkgCs.toString();
        if (pkg.isEmpty() || pkg.equals(svc.getPackageName())) return;

        JSONObject p = Prefs.policy(svc);
        if (p == null) return;

        // A) Notification shade / quick settings: pull it shut (API 31+), when blocking the shade or in kiosk.
        if (pkg.contains("systemui")) {
            if (shadeBlocked(p)) dismissShade(svc);
            return;
        }

        // B) Settings & Google-settings screens: self-protect, always block factory reset, block the chosen screens.
        if (isConfigPkg(pkg)) {
            String screen = screenText(svc);
            String low = screen == null ? "" : screen.toLowerCase();
            // The page title (from the event) — the reliable signal of WHICH screen we're on.
            String title = eventText(event).toLowerCase();
            // Our app's details / uninstall / disable page
            if ((low.contains("smt") || (screen != null && screen.contains("ניהול המכשיר")) || low.contains("uk.smti"))
                    && (low.contains("הסר") || low.contains("uninstall") || low.contains("כפה") || low.contains("force stop") || low.contains("השבת") || low.contains("disable"))) {
                back(svc);
                return;
            }
            // Never block OUR OWN "install from this source" screen, so updates can be approved.
            if ((low.contains("smt") || low.contains("uk.smti"))
                    && (low.contains("מקור") || low.contains("source") || low.contains("לא מוכר") || low.contains("unknown"))) {
                return;
            }
            // "Block all settings": close the whole Settings app.
            if (pkg.contains("settings") && toSet(p.optJSONArray("blocked_settings")).contains("all_settings")) {
                back(svc);
                return;
            }
            // During kiosk, block the home-launcher / default-apps chooser so no one can switch away.
            if (kioskOn(p) && matchesHomeChooser(title, low)) {
                back(svc);
                return;
            }
            // The Settings home page lists EVERY category — never match it by its list, only by title.
            boolean home = isSettingsHome(low);
            // Factory reset is ALWAYS blocked in guard mode, whether or not it was chosen.
            if (matchesReset(title) || (!home && matchesReset(low))) {
                back(svc);
                return;
            }
            // Blocked screens the admin chose: match the page TITLE; use full text only off the home page.
            if (matchesBlockedSettings(p, title) || (!home && matchesBlockedSettings(p, low))) {
                back(svc);
                return;
            }
        }

        // C) kiosk: only the chosen apps (+ system) are allowed
        JSONArray kiosk = p.optJSONArray("kiosk_apps");
        if (kiosk != null && kiosk.length() > 0) {
            Set<String> ok = toSet(kiosk);
            ok.add(svc.getPackageName());
            ok.addAll(Apps.essential(svc));
            if (!ok.contains(pkg)) {
                home(svc);
                return;
            }
            return;
        }

        // D) blocked apps: close them
        if (blockedSet(svc, p).contains(pkg) && !allowedSet(p).contains(pkg)) {
            home(svc);
        }
    }

    /** The notification shade is pulled shut when the admin blocks it, or during kiosk. */
    static boolean shadeBlocked(JSONObject p) {
        return p.optBoolean("block_shade", false) || kioskOn(p);
    }

    static boolean kioskOn(JSONObject p) {
        JSONArray k = p.optJSONArray("kiosk_apps");
        return k != null && k.length() > 0;
    }

    /** The "home app" / "default apps" chooser — blocked during kiosk so the launcher can't be switched. */
    static boolean matchesHomeChooser(String title, String low) {
        String s = title == null || title.isEmpty() ? low : title;
        if (s == null) return false;
        return s.contains("home app") || s.contains("default home") || s.contains("launcher")
                || s.contains("אפליקציית בית") || s.contains("אפליקציה למסך הבית") || s.contains("מסך הבית")
                || s.contains("ברירת מחדל") || s.contains("default apps") || s.contains("יישומי ברירת מחדל");
    }

    /** The window/page title carried by the accessibility event (the current screen's heading). */
    static String eventText(AccessibilityEvent e) {
        StringBuilder sb = new StringBuilder();
        try {
            for (CharSequence c : e.getText()) if (c != null) sb.append(c).append(' ');
        } catch (Exception ignored) {
        }
        return sb.toString();
    }

    /** True when the text looks like the Settings home/dashboard (lists many categories at once). */
    static boolean isSettingsHome(String low) {
        if (low.isEmpty()) return false;
        int n = 0;
        for (String[] row : SETTINGS_KEYS) {
            if (row[0].equals("all_settings")) continue;
            for (int i = 1; i < row.length; i++) {
                if (low.contains(row[i].toLowerCase())) { n++; break; }
            }
        }
        return n >= 4;
    }

    /** Packages whose screens we inspect for blocked settings (system settings + Google services). */
    static boolean isConfigPkg(String pkg) {
        return pkg.contains("settings") || pkg.contains("com.google.android.gms") || pkg.contains("com.google.android.gsf");
    }

    /** Factory-reset screens, matched across languages. */
    static boolean matchesReset(String low) {
        if (low.contains("factory") || low.contains("erase all data") || low.contains("erase all content")
                || low.contains("נתוני יצרן") || low.contains("מחיקת כל הנתונים") || low.contains("איפוס לנתוני")
                || low.contains("恢复出厂") || low.contains("还原")) return true;
        return low.contains("איפוס") && (low.contains("יצרן") || low.contains("מחיקת") || low.contains("כל הנתונים"));
    }

    /**
     * Guard enforces only when EVERYTHING is ready — never blocks mid-setup, so the user can't lock
     * himself out: guard mode chosen, device approved, accessibility on, and device admin active.
     */
    static boolean JobEnabled(Context c) {
        if (Owner.isOwner(c)) return false; // owner mode enforces by hiding apps instead
        if (!"1".equals(Prefs.get(c, "guard"))) return false;
        if (!"active".equals(Prefs.get(c, "status"))) return false;
        if (!RemoteAccess.enabled(c)) return false;        // accessibility on
        if (!AdminReceiver.isAdminActive(c)) return false; // device admin on
        return true;
    }

    /** All permissions guard needs are granted. */
    public static boolean ready(Context c) {
        return RemoteAccess.enabled(c) && AdminReceiver.isAdminActive(c);
    }

    /** The few policies a plain Device Admin can enforce in guard mode (no Device Owner). */
    public static void applyAdmin(Context c, JSONObject p) {
        if (!AdminReceiver.isAdminActive(c)) return;
        try {
            android.app.admin.DevicePolicyManager dpm = c.getSystemService(android.app.admin.DevicePolicyManager.class);
            // setCameraDisabled is allowed for any active admin, not only the owner.
            dpm.setCameraDisabled(AdminReceiver.component(c), p.optBoolean("block_camera", false));
        } catch (Exception ignored) {
        }
    }

    private static void dismissShade(AccessibilityService svc) {
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            act();
            try {
                svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE);
            } catch (Exception ignored) {
            }
        }
    }

    static Set<String> blockedSet(Context c, JSONObject p) {
        Set<String> s = toSet(p.optJSONArray("blocked"));
        s.addAll(DialCodeReceiver.blocked(c));
        return s;
    }

    static Set<String> allowedSet(JSONObject p) {
        return toSet(p.optJSONArray("allowed"));
    }

    static boolean matchesBlockedSettings(JSONObject p, String screenLow) {
        JSONArray bs = p.optJSONArray("blocked_settings");
        if (bs == null) return false;
        Set<String> tokens = toSet(bs);
        for (String[] row : SETTINGS_KEYS) {
            if (!tokens.contains(row[0])) continue;
            for (int i = 1; i < row.length; i++) {
                if (screenLow.contains(row[i].toLowerCase())) return true;
            }
        }
        return false;
    }

    static boolean isSettings(String pkg) {
        return pkg.contains("settings") || pkg.equals("com.android.settings");
    }

    /** Text shown on the current screen (title + visible text), for matching. */
    static String screenText(AccessibilityService svc) {
        try {
            AccessibilityNodeInfo root = svc.getRootInActiveWindow();
            if (root == null) return null;
            StringBuilder sb = new StringBuilder();
            collect(root, sb, 0);
            root.recycle();
            return sb.toString();
        } catch (Exception e) {
            return null;
        }
    }

    private static void collect(AccessibilityNodeInfo n, StringBuilder sb, int depth) {
        if (n == null || depth > 6 || sb.length() > 2000) return;
        CharSequence t = n.getText();
        if (t != null) sb.append(t).append(' ');
        CharSequence d = n.getContentDescription();
        if (d != null) sb.append(d).append(' ');
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo c = n.getChild(i);
            if (c != null) {
                collect(c, sb, depth + 1);
                c.recycle();
            }
        }
    }

    private static void home(AccessibilityService svc) {
        act();
        svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME);
    }

    private static void back(AccessibilityService svc) {
        act();
        svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);
    }

    private static void act() {
        lastAct = System.currentTimeMillis();
    }

    static Set<String> toSet(JSONArray a) {
        Set<String> s = new HashSet<>();
        if (a != null) for (int i = 0; i < a.length(); i++) if (!a.optString(i).isEmpty()) s.add(a.optString(i));
        return s;
    }

    static List<String> settingsTokens() {
        List<String> out = new ArrayList<>();
        for (String[] r : SETTINGS_KEYS) out.add(r[0]);
        return out;
    }
}
