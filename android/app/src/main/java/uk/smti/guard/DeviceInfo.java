package uk.smti.guard;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Environment;
import android.os.Looper;
import android.os.StatFs;

import org.json.JSONObject;

import java.net.Inet4Address;

/** Battery, network, storage and location of the device, for the panel. */
public final class DeviceInfo {

    private DeviceInfo() {
    }

    public static JSONObject info(Context c) {
        JSONObject o = new JSONObject();
        try {
            Intent bat = c.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (bat != null) {
                int level = bat.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                int scale = bat.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                if (level >= 0 && scale > 0) o.put("battery", Math.round(level * 100f / scale));
                o.put("charging", bat.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0);
            }
        } catch (Exception ignored) {
        }
        try {
            ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
            Network n = cm.getActiveNetwork();
            NetworkCapabilities nc = n == null ? null : cm.getNetworkCapabilities(n);
            if (nc != null) {
                String type = nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ? "wifi"
                        : nc.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ? "cellular"
                        : nc.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ? "ethernet" : "other";
                o.put("net", type);
                o.put("vpn", nc.hasTransport(NetworkCapabilities.TRANSPORT_VPN));
            }
            LinkProperties lp = n == null ? null : cm.getLinkProperties(n);
            if (lp != null) {
                for (LinkAddress la : lp.getLinkAddresses()) {
                    if (la.getAddress() instanceof Inet4Address) o.put("ip", la.getAddress().getHostAddress());
                }
                if (Build.VERSION.SDK_INT >= 28 && lp.getPrivateDnsServerName() != null) o.put("dns", lp.getPrivateDnsServerName());
            }
            WifiManager wm = c.getApplicationContext().getSystemService(WifiManager.class);
            o.put("wifiOn", wm.isWifiEnabled());
            @SuppressWarnings("deprecation") WifiInfo wi = wm.getConnectionInfo();
            if (wi != null && wi.getSSID() != null && !"<unknown ssid>".equals(wi.getSSID())) o.put("ssid", wi.getSSID().replace("\"", ""));
        } catch (Exception ignored) {
        }
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                android.app.role.RoleManager rm = c.getSystemService(android.app.role.RoleManager.class);
                if (rm != null && rm.isRoleAvailable(android.app.role.RoleManager.ROLE_CALL_REDIRECTION)) {
                    o.put("callCodes", rm.isRoleHeld(android.app.role.RoleManager.ROLE_CALL_REDIRECTION));
                }
            }
            String filter = Filters.detect();
            if (filter != null) o.put("filter", filter);
            o.put("remote", RemoteAccess.enabled(c));
            o.put("cam", c.checkSelfPermission(android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED);
            Usage.fill(c, o);
            org.json.JSONObject apn = Apn.status(c);
            if (apn != null) o.put("apn", apn);
            try {
                android.telephony.TelephonyManager tm = c.getSystemService(android.telephony.TelephonyManager.class);
                if (tm != null && tm.getSimState() == android.telephony.TelephonyManager.SIM_STATE_READY) {
                    String net = tm.getNetworkOperatorName();
                    String sim = tm.getSimOperatorName();
                    String carrier = (net != null && !net.trim().isEmpty()) ? net.trim() : (sim == null ? "" : sim.trim());
                    if (!carrier.isEmpty()) o.put("carrier", carrier);
                    if (sim != null && !sim.trim().isEmpty() && !sim.trim().equals(carrier)) o.put("simCarrier", sim.trim());
                    try {
                        o.put("roaming", tm.isNetworkRoaming());
                    } catch (Exception ignored) {
                    }
                } else if (tm != null) {
                    o.put("noSim", true);
                }
            } catch (Exception ignored) {
            }
            java.util.Set<String> d = DialCodeReceiver.blocked(c);
            if (!d.isEmpty()) o.put("dialBlocked", new org.json.JSONArray(d));
        } catch (Exception ignored) {
        }
        try {
            StatFs fs = new StatFs(Environment.getDataDirectory().getPath());
            o.put("storageFree", fs.getAvailableBytes());
            o.put("storageTotal", fs.getTotalBytes());
        } catch (Exception ignored) {
        }
        // Browser engine (Android System WebView) — the provider package and its version.
        // Needed to diagnose sites that fingerprint the engine; an old WebView fails modern challenges.
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                android.content.pm.PackageInfo wv = android.webkit.WebView.getCurrentWebViewPackage();
                if (wv != null) {
                    o.put("webview", wv.versionName);
                    o.put("webviewPkg", wv.packageName);
                }
            }
        } catch (Throwable ignored) {
        }
        // CPU architecture (which ABI an installed APK must match) and the security-patch level.
        try {
            if (Build.SUPPORTED_ABIS != null && Build.SUPPORTED_ABIS.length > 0) {
                o.put("abis", android.text.TextUtils.join(", ", Build.SUPPORTED_ABIS));
            }
            if (Build.VERSION.SDK_INT >= 23 && Build.VERSION.SECURITY_PATCH != null) {
                o.put("securityPatch", Build.VERSION.SECURITY_PATCH);
            }
        } catch (Throwable ignored) {
        }
        return o;
    }

    // ---------------- location ----------------

    public interface OnLocation {
        void onLocation(Location l);
    }

    private static LocationListener listener;

    public static boolean canLocate(Context c) {
        return c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    /** Follows the location (every minute or 50 m). */
    @SuppressLint("MissingPermission")
    public static synchronized void startTracking(Context c, Looper looper, OnLocation cb) {
        if (listener != null || !canLocate(c)) return;
        LocationManager lm = c.getSystemService(LocationManager.class);
        listener = cb::onLocation;
        for (String p : new String[]{LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER}) {
            try {
                if (lm.getAllProviders().contains(p)) lm.requestLocationUpdates(p, 60_000, 50, listener, looper);
            } catch (Exception ignored) {
            }
        }
    }

    public static synchronized void stopTracking(Context c) {
        if (listener == null) return;
        try {
            c.getSystemService(LocationManager.class).removeUpdates(listener);
        } catch (Exception ignored) {
        }
        listener = null;
    }

    /** The newest location the system knows. */
    @SuppressLint("MissingPermission")
    public static Location last(Context c) {
        if (!canLocate(c)) return null;
        LocationManager lm = c.getSystemService(LocationManager.class);
        Location best = null;
        for (String p : lm.getAllProviders()) {
            try {
                Location l = lm.getLastKnownLocation(p);
                if (l != null && (best == null || l.getTime() > best.getTime())) best = l;
            } catch (Exception ignored) {
            }
        }
        return best;
    }

    /** Asks for a fresh fix now (Android 11+); the answer comes to cb. */
    @SuppressLint("MissingPermission")
    public static void fresh(Context c, OnLocation cb) {
        if (!canLocate(c) || Build.VERSION.SDK_INT < 30) return;
        LocationManager lm = c.getSystemService(LocationManager.class);
        for (String p : new String[]{LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER}) {
            try {
                if (lm.getAllProviders().contains(p) && lm.isProviderEnabled(p)) {
                    lm.getCurrentLocation(p, null, c.getMainExecutor(), l -> {
                        if (l != null) cb.onLocation(l);
                    });
                }
            } catch (Exception ignored) {
            }
        }
    }

    public static JSONObject toJson(Location l) {
        JSONObject o = new JSONObject();
        try {
            o.put("lat", l.getLatitude());
            o.put("lng", l.getLongitude());
            if (l.hasAccuracy()) o.put("acc", Math.round(l.getAccuracy()));
            if (l.hasSpeed()) o.put("speed", Math.round(l.getSpeed() * 3.6));
            o.put("time", l.getTime());
        } catch (Exception ignored) {
        }
        return o;
    }
}
