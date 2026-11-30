package uk.smti.guard;

import android.app.admin.DevicePolicyManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.provider.Settings;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** The apps on the device, including the ones this app hid. */
public final class Apps {

    private Apps() {
    }

    public static List<ApplicationInfo> all(Context c) {
        PackageManager pm = c.getPackageManager();
        DevicePolicyManager dpm = c.getSystemService(DevicePolicyManager.class);
        boolean owner = Owner.isOwner(c);
        List<ApplicationInfo> out = new ArrayList<>();
        for (ApplicationInfo ai : pm.getInstalledApplications(PackageManager.MATCH_UNINSTALLED_PACKAGES | PackageManager.MATCH_DISABLED_COMPONENTS)) {
            boolean installed = (ai.flags & ApplicationInfo.FLAG_INSTALLED) != 0;
            boolean hidden = owner && dpm.isApplicationHidden(AdminReceiver.component(c), ai.packageName);
            if (installed || hidden) out.add(ai);
        }
        return out;
    }

    public static Set<String> launcherPackages(Context c) {
        Set<String> s = new HashSet<>();
        Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        // Also apps that are hidden or disabled, so they still count as "apps with an icon".
        int flags = PackageManager.MATCH_DISABLED_COMPONENTS | PackageManager.MATCH_DISABLED_UNTIL_USED_COMPONENTS | PackageManager.MATCH_UNINSTALLED_PACKAGES;
        for (ResolveInfo ri : c.getPackageManager().queryIntentActivities(i, flags)) {
            s.add(ri.activityInfo.packageName);
        }
        return s;
    }

    /** Packages that must never be hidden, or the device stops working. */
    public static Set<String> essential(Context c) {
        Set<String> s = new HashSet<>();
        s.add(c.getPackageName());
        s.add("android");
        s.add("com.android.systemui");
        s.add("com.android.phone");
        s.add("com.android.providers.settings");
        s.add("com.android.shell");
        s.add("com.android.packageinstaller");
        s.add("com.google.android.packageinstaller");
        s.add("com.android.permissioncontroller");
        s.add("com.google.android.permissioncontroller");
        Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        for (ResolveInfo ri : c.getPackageManager().queryIntentActivities(home, 0)) s.add(ri.activityInfo.packageName);
        String ime = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
        if (ime != null && ime.contains("/")) s.add(ime.substring(0, ime.indexOf('/')));
        return s;
    }

    /** The list sent to the server. */
    public static JSONArray report(Context c) {
        PackageManager pm = c.getPackageManager();
        Set<String> launcher = launcherPackages(c);
        JSONArray a = new JSONArray();
        for (ApplicationInfo ai : all(c)) {
            try {
                JSONObject o = new JSONObject();
                o.put("pkg", ai.packageName);
                CharSequence l = ai.loadLabel(pm);
                o.put("label", l == null ? ai.packageName : l.toString());
                o.put("system", (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0);
                if (launcher.contains(ai.packageName)) o.put("launcher", true);
                if (!ai.enabled) o.put("disabled", true);
                a.put(o);
            } catch (Exception ignored) {
            }
        }
        return a;
    }

    /** Changes when an app is installed or removed. */
    public static String hash(Context c) {
        List<String> names = new ArrayList<>();
        for (ApplicationInfo ai : all(c)) names.add(ai.packageName);
        Collections.sort(names);
        return Net.sha256(String.join(",", names));
    }
}
