package uk.smti.guard;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashSet;
import java.util.Set;

/**
 * Codes typed in the phone app as *#*#code#*#*: one code turns a group of apps off, another turns it back on.
 * Works without internet; the codes arrive from the panel only as hashes.
 */
public class DialCodeReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context c, Intent intent) {
        if (intent.getData() == null) return;
        String code = intent.getData().getHost();
        if (code == null) return;
        PendingResult pr = goAsync();
        if (!handle(c, code, pr::finish)) pr.finish();
    }

    /**
     * Runs a dial code. Returns true when the code belongs to a group (the caller then cancels the call),
     * false for any other number, which must go through untouched.
     */
    public static boolean handle(Context c, String code, Runnable done) {
        if (code == null || !Owner.isOwner(c)) return false;
        code = code.replaceAll("[^0-9]", "");
        if (code.length() < 3) return false;
        JSONObject p = Prefs.policy(c);
        JSONArray groups = p == null ? null : p.optJSONArray("dialCodes");
        if (groups == null) return false;
        // Secret code to open the (possibly hidden) app.
        String openCode = p.optString("open_code", "").replaceAll("[^0-9]", "");
        if (!openCode.isEmpty() && openCode.equals(code)) {
            try {
                c.startActivity(new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (Exception ignored) {
            }
            return true;
        }
        String hash = Net.sha256(Prefs.deviceId(c) + ":dial:" + code);
        for (int i = 0; i < groups.length(); i++) {
            JSONObject g = groups.optJSONObject(i);
            if (g == null) continue;
            boolean isOff = hash.equals(g.optString("off"));
            boolean isOn = hash.equals(g.optString("on"));
            if (!isOff && !isOn) continue;
            Set<String> blocked = blocked(c);
            JSONArray gp = g.optJSONArray("pkgs");
            if (isOff && isOn) {
                // One code for both: switch to the other state.
                boolean nowOff = false;
                if (gp != null) for (int j = 0; j < gp.length(); j++) if (blocked.contains(gp.optString(j))) nowOff = true;
                isOff = !nowOff;
            }
            final boolean off = isOff;
            Set<String> allowed = allowedOverride(c);
            JSONArray pkgs = g.optJSONArray("pkgs");
            if (pkgs != null) {
                for (int j = 0; j < pkgs.length(); j++) {
                    String pk = pkgs.optString(j);
                    if (off) {
                        blocked.add(pk);
                        allowed.remove(pk);
                    } else {
                        blocked.remove(pk);
                        allowed.add(pk); // "on" wins over a block from the panel, and turns disabled apps on
                    }
                }
            }
            Prefs.put(c, "dial_blocked", String.join(",", blocked));
            Prefs.put(c, "dial_allowed", String.join(",", allowed));
            String name = g.optString("name", "");
            new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
                Toast.makeText(c, (off ? "הושבתו: " : "הופעלו: ") + (name.isEmpty() ? "אפליקציות" : name), Toast.LENGTH_LONG).show();
                // Close the phone app: go back to the home screen.
                try {
                    c.startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (Exception ignored) {
                }
            });
            final JSONObject pol = p;
            new Thread(() -> {
                try {
                    Owner.apply(c, pol);
                    JSONObject ch = new JSONObject();
                    ch.put("type", "dial");
                    ch.put("action", off ? "off" : "on");
                    ch.put("name", name);
                    Prefs.addLocal(c, ch);
                    AgentService.syncSoon(c);
                } catch (Exception ignored) {
                } finally {
                    if (done != null) done.run();
                }
            }).start();
            return true;
        }
        return false;
    }

    public static Set<String> allowedOverride(Context c) {
        Set<String> s = new HashSet<>();
        String v = Prefs.get(c, "dial_allowed");
        if (v != null) for (String x : v.split(",")) if (!x.isEmpty()) s.add(x);
        return s;
    }

    public static Set<String> blocked(Context c) {
        Set<String> s = new HashSet<>();
        String v = Prefs.get(c, "dial_blocked");
        if (v != null) for (String x : v.split(",")) if (!x.isEmpty()) s.add(x);
        return s;
    }
}
