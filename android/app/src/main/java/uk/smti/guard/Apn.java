package uk.smti.guard;

import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.os.Build;
import android.telephony.TelephonyManager;
import android.telephony.data.ApnSetting;

import java.util.List;

/**
 * Sets a mobile‑data access point (APN) remotely. As the device owner we can add an
 * "override APN" (Android 9+) that the device uses for data, so the manager can configure
 * cellular internet without touching the phone's settings by hand.
 */
public final class Apn {

    private Apn() {
    }

    /** Adds (or replaces) an override APN and turns override APNs on. Returns a short result. */
    public static String set(Context c, String entry, String apn, String type, String protocol, String roaming) {
        if (Build.VERSION.SDK_INT < 28) return "נדרש אנדרואיד 9 ומעלה להגדרת APN מרחוק";
        if (apn == null || apn.trim().isEmpty()) return "חסר שם APN";
        DevicePolicyManager dpm = c.getSystemService(DevicePolicyManager.class);
        ComponentName admin = AdminReceiver.component(c);
        try {
            String name = (entry == null || entry.trim().isEmpty()) ? "xphone" : entry.trim();
            ApnSetting.Builder b = new ApnSetting.Builder()
                    .setEntryName(name)
                    .setApnName(apn.trim())
                    .setApnTypeBitmask(typeMask(type))
                    .setProtocol(protocol(protocol))
                    .setRoamingProtocol(protocol(roaming))
                    .setCarrierEnabled(true);
            // Tie the override to the SIM's operator so the device actually selects it.
            try {
                TelephonyManager tm = (TelephonyManager) c.getSystemService(Context.TELEPHONY_SERVICE);
                String op = tm == null ? null : tm.getSimOperator();
                if (op != null && op.length() >= 4) b.setOperatorNumeric(op);
            } catch (Exception ignored) {
            }
            ApnSetting setting = b.build();
            // Drop a previous override we added with the same name, so it is not duplicated.
            try {
                List<ApnSetting> existing = dpm.getOverrideApns(admin);
                for (ApnSetting a : existing) {
                    if (name.equalsIgnoreCase(a.getEntryName())) dpm.removeOverrideApn(admin, a.getId());
                }
            } catch (Exception ignored) {
            }
            int apnId = dpm.addOverrideApn(admin, setting);
            dpm.setOverrideApnsEnabled(admin, true);
            if (apnId == -1) return "הוספת ה‑APN נכשלה (ייתכן שהמכשיר לא תומך)";
            return "APN הוגדר: " + apn.trim();
        } catch (SecurityException e) {
            return "אין הרשאה להגדיר APN (צריך שהאפליקציה תהיה מנהל מכשיר)";
        } catch (Exception e) {
            return "שגיאה בהגדרת APN: " + e.getMessage();
        }
    }

    /**
     * Reports the current override‑APN state so the panel can show whether an APN is configured
     * through the MDM and which one. Returns null when unsupported or nothing is set.
     */
    public static org.json.JSONObject status(Context c) {
        if (Build.VERSION.SDK_INT < 28) return null;
        try {
            DevicePolicyManager dpm = c.getSystemService(DevicePolicyManager.class);
            ComponentName admin = AdminReceiver.component(c);
            List<ApnSetting> list = dpm.getOverrideApns(admin);
            boolean enabled = false;
            try {
                enabled = dpm.isOverrideApnEnabled(admin);
            } catch (Exception ignored) {
            }
            org.json.JSONObject o = new org.json.JSONObject();
            o.put("enabled", enabled);
            org.json.JSONArray arr = new org.json.JSONArray();
            for (ApnSetting a : list) {
                org.json.JSONObject one = new org.json.JSONObject();
                one.put("name", a.getEntryName());
                one.put("apn", a.getApnName());
                arr.put(one);
            }
            o.put("list", arr);
            if ((list == null || list.isEmpty()) && !enabled) return null;
            return o;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Fully releases APN control: removes the override APNs we added, turns override mode off, and
     * also lifts the mobile‑networks restriction so the APN editor on the device is usable again.
     * This is what "release / cancel custom APN" should do, so the device never stays locked.
     */
    public static String clear(Context c) {
        if (Build.VERSION.SDK_INT < 28) return "נדרש אנדרואיד 9 ומעלה";
        DevicePolicyManager dpm = c.getSystemService(DevicePolicyManager.class);
        ComponentName admin = AdminReceiver.component(c);
        try {
            int n = 0;
            for (ApnSetting a : dpm.getOverrideApns(admin)) {
                try {
                    dpm.removeOverrideApn(admin, a.getId());
                    n++;
                } catch (Exception ignored) {
                }
            }
            try {
                dpm.setOverrideApnsEnabled(admin, false);
            } catch (Exception ignored) {
            }
            // Make sure the editor is not left greyed out by the mobile‑networks restriction.
            try {
                dpm.clearUserRestriction(admin, android.os.UserManager.DISALLOW_CONFIG_MOBILE_NETWORKS);
            } catch (Exception ignored) {
            }
            return n == 0 ? "מצב ה‑APN המותאם בוטל והעריכה במכשיר שוחררה" : "ה‑APN המותאם הוסר והעריכה במכשיר שוחררה";
        } catch (Exception e) {
            return "שגיאה בשחרור APN: " + e.getMessage();
        }
    }

    private static int protocol(String p) {
        String s = p == null ? "" : p.toUpperCase().replace(" ", "");
        if (s.contains("V6") && !s.contains("V4")) return ApnSetting.PROTOCOL_IPV6;
        if (s.equals("IPV4") || s.equals("IP")) return ApnSetting.PROTOCOL_IP;
        return ApnSetting.PROTOCOL_IPV4V6; // default: IPv4/IPv6
    }

    private static int typeMask(String t) {
        if (t == null || t.trim().isEmpty()) return ApnSetting.TYPE_DEFAULT;
        int mask = 0;
        for (String part : t.split(",")) {
            switch (part.trim().toLowerCase()) {
                case "default": mask |= ApnSetting.TYPE_DEFAULT; break;
                case "mms": mask |= ApnSetting.TYPE_MMS; break;
                case "supl": mask |= ApnSetting.TYPE_SUPL; break;
                case "dun": mask |= ApnSetting.TYPE_DUN; break;
                case "ia": mask |= ApnSetting.TYPE_IA; break;
                case "hipri": mask |= ApnSetting.TYPE_HIPRI; break;
                default: break;
            }
        }
        return mask == 0 ? ApnSetting.TYPE_DEFAULT : mask;
    }
}
