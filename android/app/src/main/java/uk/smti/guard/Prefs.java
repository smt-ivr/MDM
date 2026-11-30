package uk.smti.guard;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.UUID;

/** Small persistent state of the app. */
public final class Prefs {

    public static final String SERVER = "https://smti.uk/mdm";

    private Prefs() {
    }

    private static SharedPreferences p(Context c) {
        return c.getApplicationContext().getSharedPreferences("mdm", Context.MODE_PRIVATE);
    }

    public static String deviceId(Context c) {
        String id = p(c).getString("device_id", null);
        if (id == null) {
            id = UUID.randomUUID().toString();
            p(c).edit().putString("device_id", id).apply();
        }
        return id;
    }

    public static String get(Context c, String k) {
        return p(c).getString(k, null);
    }

    public static void put(Context c, String k, String v) {
        p(c).edit().putString(k, v).apply();
    }

    public static long getLong(Context c, String k) {
        return p(c).getLong(k, 0);
    }

    public static void putLong(Context c, String k, long v) {
        p(c).edit().putLong(k, v).apply();
    }

    public static JSONObject policy(Context c) {
        try {
            String s = get(c, "policy");
            return s == null ? null : new JSONObject(s);
        } catch (Exception e) {
            return null;
        }
    }

    /** Results of commands waiting to be reported on the next sync. */
    public static synchronized void addResult(Context c, JSONObject r) {
        try {
            JSONArray a = new JSONArray(p(c).getString("results", "[]"));
            a.put(r);
            p(c).edit().putString("results", a.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    public static synchronized JSONArray takeResults(Context c) {
        try {
            JSONArray a = new JSONArray(p(c).getString("results", "[]"));
            p(c).edit().putString("results", "[]").apply();
            return a;
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    /** Put back results that could not be sent. */
    public static synchronized void restoreResults(Context c, JSONArray failed) {
        try {
            JSONArray a = new JSONArray(p(c).getString("results", "[]"));
            for (int i = 0; i < a.length(); i++) failed.put(a.get(i));
            p(c).edit().putString("results", failed.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    /** Changes made on the device's management screen, waiting to reach the server. */
    public static synchronized void addLocal(Context c, JSONObject ch) {
        try {
            JSONArray a = new JSONArray(p(c).getString("local_changes", "[]"));
            a.put(ch);
            p(c).edit().putString("local_changes", a.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    public static synchronized JSONArray takeLocal(Context c) {
        try {
            JSONArray a = new JSONArray(p(c).getString("local_changes", "[]"));
            p(c).edit().putString("local_changes", "[]").apply();
            return a;
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    public static synchronized boolean hasLocal(Context c) {
        return !"[]".equals(p(c).getString("local_changes", "[]"));
    }

    public static synchronized void restoreLocal(Context c, JSONArray failed) {
        try {
            JSONArray a = new JSONArray(p(c).getString("local_changes", "[]"));
            for (int i = 0; i < a.length(); i++) failed.put(a.get(i));
            p(c).edit().putString("local_changes", failed.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    /** Packages installed on purpose that stay visible until the next policy arrives. */
    public static synchronized void allowTemp(Context c, String pkg) {
        String s = p(c).getString("temp_allowed", "");
        if (!("," + s + ",").contains("," + pkg + ",")) p(c).edit().putString("temp_allowed", s.isEmpty() ? pkg : s + "," + pkg).apply();
    }

    public static boolean isTempAllowed(Context c, String pkg) {
        return ("," + p(c).getString("temp_allowed", "") + ",").contains("," + pkg + ",");
    }

    public static void clearTemp(Context c) {
        p(c).edit().remove("temp_allowed").apply();
    }
}
