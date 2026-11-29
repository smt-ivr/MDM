package uk.smti.guard;

import android.content.Context;
import android.net.wifi.WifiConfiguration;
import android.net.wifi.WifiManager;

import java.util.List;

/** Adds and removes saved Wi-Fi networks (allowed for the Device Owner). */
@SuppressWarnings("deprecation")
public final class Wifi {

    private Wifi() {
    }

    public static String add(Context c, String ssid, String password) throws Exception {
        if (ssid == null || ssid.trim().isEmpty()) throw new Exception("חסר שם רשת");
        WifiManager wm = c.getApplicationContext().getSystemService(WifiManager.class);
        if (!wm.isWifiEnabled()) wm.setWifiEnabled(true);
        remove(c, ssid);
        WifiConfiguration conf = new WifiConfiguration();
        conf.SSID = "\"" + ssid + "\"";
        if (password == null || password.isEmpty()) {
            conf.allowedKeyManagement.set(WifiConfiguration.KeyMgmt.NONE);
        } else {
            conf.preSharedKey = "\"" + password + "\"";
        }
        int id = wm.addNetwork(conf);
        if (id < 0) throw new Exception("המכשיר סירב להוסיף את הרשת");
        wm.enableNetwork(id, true);
        return "הרשת נוספה";
    }

    public static String remove(Context c, String ssid) {
        WifiManager wm = c.getApplicationContext().getSystemService(WifiManager.class);
        int n = 0;
        try {
            List<WifiConfiguration> list = wm.getConfiguredNetworks();
            if (list != null) {
                for (WifiConfiguration w : list) {
                    if (w.SSID != null && w.SSID.replace("\"", "").equals(ssid)) {
                        if (wm.removeNetwork(w.networkId)) n++;
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return n > 0 ? "הרשת נמחקה" : "הרשת לא נמצאה";
    }
}
