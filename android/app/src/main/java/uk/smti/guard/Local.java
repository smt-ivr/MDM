package uk.smti.guard;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Changes made on the device itself (when the admin allowed it): applied at once on the device,
 * then sent to the server, which keeps the panel in step.
 */
public final class Local {

    private static final ExecutorService worker = Executors.newSingleThreadExecutor();

    private Local() {
    }

    public static boolean allowed(Context c) {
        JSONObject p = Prefs.policy(c);
        return p != null && p.optBoolean("local_admin", false) && !p.isNull("localPinHash") && p.optString("localPinHash", "").length() > 0;
    }

    public static boolean checkPin(Context c, String pin) {
        JSONObject p = Prefs.policy(c);
        if (p == null) return false;
        return p.optString("localPinHash", "-").equals(Net.sha256(Prefs.deviceId(c) + ":pin:" + pin.trim()));
    }

    /** "allowed", "blocked" or "pending" (= hidden until approved). */
    public static String appState(JSONObject p, String pkg) {
        if (p == null) return "allowed";
        if (contains(p.optJSONArray("blocked"), pkg)) return "blocked";
        if (contains(p.optJSONArray("allowed"), pkg)) return "allowed";
        return "pending";
    }

    public static synchronized void setApp(Context c, String pkg, String label, boolean allow) {
        JSONObject p = Prefs.policy(c);
        if (p == null) return;
        try {
            JSONArray allowed = without(p.optJSONArray("allowed"), pkg);
            JSONArray blocked = without(p.optJSONArray("blocked"), pkg);
            (allow ? allowed : blocked).put(pkg);
            p.put("allowed", allowed);
            p.put("blocked", blocked);
            save(c, p);
            JSONObject ch = new JSONObject();
            ch.put("type", "apps");
            ch.put("pkgs", new JSONArray().put(pkg));
            ch.put("state", allow ? "allowed" : "blocked");
            ch.put("label", label);
            Prefs.addLocal(c, ch);
        } catch (Exception ignored) {
        }
        AgentService.syncSoon(c);
    }

    public static synchronized void setPolicy(Context c, String key, Object value) {
        JSONObject p = Prefs.policy(c);
        if (p == null || key.equals("local_admin") || key.equals("local_pin")) return;
        try {
            p.put(key, value);
            save(c, p);
            JSONObject ch = new JSONObject();
            ch.put("type", "policy");
            ch.put("patch", new JSONObject().put(key, value));
            Prefs.addLocal(c, ch);
        } catch (Exception ignored) {
        }
        AgentService.syncSoon(c);
    }

    private static void save(Context c, JSONObject p) {
        Prefs.put(c, "policy", p.toString());
        final JSONObject copy;
        try {
            copy = new JSONObject(p.toString());
        } catch (Exception e) {
            return;
        }
        worker.execute(() -> Prefs.put(c, "apply_error", Owner.apply(c, copy)));
    }

    static boolean contains(JSONArray a, String v) {
        if (a == null) return false;
        for (int i = 0; i < a.length(); i++) if (v.equals(a.optString(i))) return true;
        return false;
    }

    static JSONArray without(JSONArray a, String v) {
        JSONArray out = new JSONArray();
        if (a != null) for (int i = 0; i < a.length(); i++) if (!v.equals(a.optString(i))) out.put(a.optString(i));
        return out;
    }
}
