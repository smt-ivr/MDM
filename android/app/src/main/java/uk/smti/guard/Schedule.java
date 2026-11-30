package uk.smti.guard;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Calendar;
import java.util.HashSet;
import java.util.Set;

/** Time rules: apps (or all apps) that work only at some hours, or are blocked at some hours. */
public final class Schedule {

    private Schedule() {
    }

    /** Packages that should be paused right now. "*" stands for every app with an icon. */
    public static Set<String> pausedNow(Context c, JSONObject p) {
        Set<String> out = new HashSet<>();
        JSONArray rules = p == null ? null : p.optJSONArray("schedules");
        if (rules == null || rules.length() == 0) return out;
        Calendar now = Calendar.getInstance();
        int day = now.get(Calendar.DAY_OF_WEEK) - 1; // 0 = Sunday
        int min = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE);
        Set<String> launcher = null;
        for (int i = 0; i < rules.length(); i++) {
            JSONObject r = rules.optJSONObject(i);
            if (r == null) continue;
            boolean inWindow = inWindow(r, day, min);
            boolean pause = "only".equals(r.optString("mode")) ? !inWindow : inWindow;
            if (!pause) continue;
            JSONArray pkgs = r.optJSONArray("pkgs");
            if (pkgs == null) continue;
            for (int j = 0; j < pkgs.length(); j++) {
                String pkg = pkgs.optString(j);
                if ("*".equals(pkg)) {
                    if (launcher == null) launcher = Apps.launcherPackages(c);
                    out.addAll(launcher);
                } else {
                    out.add(pkg);
                }
            }
        }
        out.removeAll(Apps.essential(c));
        out.remove(c.getPackageName());
        out.remove("com.android.settings");
        return out;
    }

    private static boolean inWindow(JSONObject r, int day, int min) {
        int from = parse(r.optString("from", "00:00"));
        int to = parse(r.optString("to", "00:00"));
        Set<Integer> days = new HashSet<>();
        JSONArray d = r.optJSONArray("days");
        if (d == null || d.length() == 0) for (int i = 0; i < 7; i++) days.add(i);
        else for (int i = 0; i < d.length(); i++) days.add(d.optInt(i));
        if (from == to) return days.contains(day); // the whole day
        if (from < to) return days.contains(day) && min >= from && min < to;
        // crosses midnight: the evening part belongs to today, the morning part to yesterday
        return (days.contains(day) && min >= from) || (days.contains((day + 6) % 7) && min < to);
    }

    private static int parse(String t) {
        try {
            String[] a = t.split(":");
            return Integer.parseInt(a[0]) * 60 + Integer.parseInt(a[1]);
        } catch (Exception e) {
            return 0;
        }
    }
}
