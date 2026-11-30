package uk.smti.guard;

import android.app.AppOpsManager;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioManager;
import android.os.Process;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.Map;

/** What the device is doing now: audio, the app in front, and which apps were used today. */
public final class Usage {

    private Usage() {
    }

    public static boolean hasUsageAccess(Context c) {
        try {
            AppOpsManager ops = c.getSystemService(AppOpsManager.class);
            int mode = ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.getPackageName());
            return mode == AppOpsManager.MODE_ALLOWED;
        } catch (Exception e) {
            return false;
        }
    }

    /** Added to the device info sent to the server. */
    public static void fill(Context c, JSONObject o) {
        try {
            AudioManager am = c.getSystemService(AudioManager.class);
            o.put("audio", am.isMusicActive()); // true when any app is playing sound; no permission needed
            int mode = am.getMode();
            o.put("inCall", mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION);
            o.put("usageAccess", hasUsageAccess(c));
        } catch (Exception ignored) {
        }
        if (!hasUsageAccess(c)) return;
        try {
            // From RemoteAccess if it is on, otherwise from usage events.
            String fg = foreground(c);
            if (fg != null) o.put("foreground", fg);
            o.put("usage", today(c));
        } catch (Exception ignored) {
        }
    }

    private static String foreground(Context c) {
        long now = System.currentTimeMillis();
        UsageStatsManager usm = c.getSystemService(UsageStatsManager.class);
        UsageEvents ev = usm.queryEvents(now - 60_000, now);
        UsageEvents.Event e = new UsageEvents.Event();
        String last = null;
        while (ev.hasNextEvent()) {
            ev.getNextEvent(e);
            if (e.getEventType() == UsageEvents.Event.ACTIVITY_RESUMED || e.getEventType() == UsageEvents.Event.MOVE_TO_FOREGROUND) {
                last = e.getPackageName();
            }
        }
        return last;
    }

    /** Minutes of use per app since midnight (top 20). */
    private static JSONArray today(Context c) {
        java.util.Calendar cal = java.util.Calendar.getInstance();
        cal.set(java.util.Calendar.HOUR_OF_DAY, 0);
        cal.set(java.util.Calendar.MINUTE, 0);
        cal.set(java.util.Calendar.SECOND, 0);
        long start = cal.getTimeInMillis(), now = System.currentTimeMillis();
        UsageStatsManager usm = c.getSystemService(UsageStatsManager.class);
        Map<String, Long> ms = new HashMap<>();
        for (android.app.usage.UsageStats u : usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, start, now)) {
            long t = u.getTotalTimeInForeground();
            if (t > 30_000) ms.merge(u.getPackageName(), t, Long::max);
        }
        java.util.List<Map.Entry<String, Long>> list = new java.util.ArrayList<>(ms.entrySet());
        list.sort((a, b) -> Long.compare(b.getValue(), a.getValue()));
        PackageManager pm = c.getPackageManager();
        JSONArray a = new JSONArray();
        for (int i = 0; i < Math.min(20, list.size()); i++) {
            try {
                JSONObject o = new JSONObject();
                o.put("pkg", list.get(i).getKey());
                o.put("min", Math.round(list.get(i).getValue() / 60000f));
                a.put(o);
            } catch (Exception ignored) {
            }
        }
        return a;
    }
}
