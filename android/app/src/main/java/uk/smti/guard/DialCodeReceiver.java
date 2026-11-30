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
        if (intent.getData() == null || !Owner.isOwner(c)) return;
        String code = intent.getData().getHost();
        if (code == null) return;
        JSONObject p = Prefs.policy(c);
        JSONArray groups = p == null ? null : p.optJSONArray("dialCodes");
        if (groups == null) return;
        String hash = Net.sha256(Prefs.deviceId(c) + ":dial:" + code);
        for (int i = 0; i < groups.length(); i++) {
            JSONObject g = groups.optJSONObject(i);
            if (g == null) continue;
            boolean off = hash.equals(g.optString("off"));
            boolean on = hash.equals(g.optString("on"));
            if (!off && !on) continue;
            Set<String> blocked = blocked(c);
            JSONArray pkgs = g.optJSONArray("pkgs");
            if (pkgs != null) {
                for (int j = 0; j < pkgs.length(); j++) {
                    if (off) blocked.add(pkgs.optString(j));
                    else blocked.remove(pkgs.optString(j));
                }
            }
            Prefs.put(c, "dial_blocked", String.join(",", blocked));
            String name = g.optString("name", "");
            Toast.makeText(c, (off ? "הושבתו: " : "הופעלו: ") + (name.isEmpty() ? "אפליקציות" : name), Toast.LENGTH_LONG).show();
            PendingResult pr = goAsync();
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
                    pr.finish();
                }
            }).start();
            return;
        }
    }

    public static Set<String> blocked(Context c) {
        Set<String> s = new HashSet<>();
        String v = Prefs.get(c, "dial_blocked");
        if (v != null) for (String x : v.split(",")) if (!x.isEmpty()) s.add(x);
        return s;
    }
}
