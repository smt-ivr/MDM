package uk.smti.guard;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.VpnService;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.system.OsConstants;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Internet firewall without a server: a local VPN that only carries DNS. Every app's DNS question comes here,
 * we find which app asked (Android 10+), and answer "no such site" when that app or that domain is blocked.
 * Allowed questions go to the real DNS server. Answers are given with TTL 0, so one app's answer is never reused
 * by another app from the system cache.
 */
public class FirewallVpn extends VpnService {

    private static final String VPN_ADDR = "10.111.222.2";
    private static final String DNS_ADDR = "10.111.222.1";

    private static volatile FirewallVpn running;
    private static volatile Rules rules = new Rules(null);
    /** "pkg|domain" -> [count, blocked] since the last sync. */
    private static final Map<String, int[]> stats = new ConcurrentHashMap<>();

    private ParcelFileDescriptor tun;
    private Thread reader;
    private ExecutorService pool;
    private FileOutputStream out;
    private final Map<Integer, String[]> uidPkgs = new ConcurrentHashMap<>();

    // ---------------- control ----------------

    public static boolean wanted(JSONObject p) {
        return p != null && p.optBoolean("firewall", false);
    }

    /** New policy: reload the rules, start or stop the tunnel. */
    public static void update(Context c, JSONObject p) {
        rules = new Rules(p);
        if (wanted(p)) {
            if (running == null) {
                try {
                    if (VpnService.prepare(c) == null) c.startService(new Intent(c, FirewallVpn.class));
                } catch (Exception ignored) {
                }
            }
        } else if (running != null) {
            running.shutdown();
        }
    }

    public static boolean isRunning() {
        return running != null;
    }

    /** The domains seen since the last call, for the panel. */
    public static JSONArray takeStats() {
        JSONArray a = new JSONArray();
        for (Map.Entry<String, int[]> e : stats.entrySet()) {
            try {
                String k = e.getKey();
                int i = k.indexOf('|');
                JSONObject o = new JSONObject();
                o.put("pkg", k.substring(0, i));
                o.put("domain", k.substring(i + 1));
                o.put("n", e.getValue()[0]);
                o.put("blocked", e.getValue()[1] == 1);
                a.put(o);
            } catch (Exception ignored) {
            }
            if (a.length() >= 600) break;
        }
        stats.clear();
        return a;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!wanted(Prefs.policy(this))) {
            shutdown();
            return START_NOT_STICKY;
        }
        rules = new Rules(Prefs.policy(this));
        if (tun == null) start();
        return START_STICKY;
    }

    private synchronized void start() {
        try {
            Builder b = new Builder()
                    .setSession("SMT MDM")
                    .addAddress(VPN_ADDR, 32)
                    .addDnsServer(DNS_ADDR)
                    .addRoute(DNS_ADDR, 32)
                    .setBlocking(true);
            b.addDisallowedApplication(getPackageName());
            if (Build.VERSION.SDK_INT >= 29) b.setMetered(false);
            tun = b.establish();
            if (tun == null) return;
            out = new FileOutputStream(tun.getFileDescriptor());
            pool = Executors.newFixedThreadPool(8);
            running = this;
            reader = new Thread(this::readLoop, "fw-read");
            reader.start();
        } catch (Exception e) {
            Prefs.put(this, "apply_error", "firewall: " + e.getMessage());
            shutdown();
        }
    }

    private synchronized void shutdown() {
        running = null;
        try {
            if (tun != null) tun.close();
        } catch (Exception ignored) {
        }
        tun = null;
        if (pool != null) pool.shutdownNow();
        pool = null;
        stopSelf();
    }

    @Override
    public void onRevoke() {
        shutdown();
    }

    @Override
    public void onDestroy() {
        shutdown();
        super.onDestroy();
    }

    // ---------------- packets ----------------

    private void readLoop() {
        ParcelFileDescriptor t = tun;
        if (t == null) return;
        byte[] buf = new byte[32767];
        try (FileInputStream in = new FileInputStream(t.getFileDescriptor())) {
            while (running == this) {
                int n = in.read(buf);
                if (n <= 0) continue;
                if ((buf[0] >> 4) != 4 || buf[9] != 17) continue; // IPv4 UDP only
                int ihl = (buf[0] & 0x0f) * 4;
                if (n < ihl + 8 + 12) continue;
                int dstPort = ((buf[ihl + 2] & 0xff) << 8) | (buf[ihl + 3] & 0xff);
                if (dstPort != 53) continue;
                final byte[] pkt = new byte[n];
                System.arraycopy(buf, 0, pkt, 0, n);
                ExecutorService p = pool;
                if (p != null) p.execute(() -> handle(pkt, ihl));
            }
        } catch (Exception ignored) {
            // tunnel closed
        }
    }

    private void handle(byte[] pkt, int ihl) {
        try {
            byte[] src = {pkt[12], pkt[13], pkt[14], pkt[15]};
            byte[] dst = {pkt[16], pkt[17], pkt[18], pkt[19]};
            int srcPort = ((pkt[ihl] & 0xff) << 8) | (pkt[ihl + 1] & 0xff);
            int len = pkt.length - ihl - 8;
            byte[] query = new byte[len];
            System.arraycopy(pkt, ihl + 8, query, 0, len);
            String domain = Dns.questionName(query);
            if (domain == null) return;

            int uid = ownerUid(src, srcPort, dst);
            String[] pkgs = pkgsFor(uid);
            boolean block = rules.blocks(domain, uid, pkgs);
            if (rules.log) count(pkgs, uid, domain, block);

            byte[] answer;
            if (block) {
                answer = Dns.nxdomain(query);
            } else {
                answer = forward(query);
                if (answer == null) return;
                Dns.zeroTtl(answer);
            }
            write(Dns.udpPacket(dst, src, 53, srcPort, answer));
        } catch (Exception ignored) {
        }
    }

    private byte[] forward(byte[] query) {
        try (DatagramSocket s = new DatagramSocket()) {
            protect(s);
            s.setSoTimeout(4000);
            InetAddress up = InetAddress.getByName(rules.upstream);
            s.send(new DatagramPacket(query, query.length, up, 53));
            byte[] buf = new byte[4096];
            DatagramPacket r = new DatagramPacket(buf, buf.length);
            s.receive(r);
            byte[] res = new byte[r.getLength()];
            System.arraycopy(buf, 0, res, 0, res.length);
            return res;
        } catch (Exception e) {
            return null;
        }
    }

    private void write(byte[] p) {
        FileOutputStream o = out;
        if (o == null) return;
        synchronized (this) {
            try {
                o.write(p);
            } catch (Exception ignored) {
            }
        }
    }

    private int ownerUid(byte[] src, int srcPort, byte[] dst) {
        if (Build.VERSION.SDK_INT < 29) return -1;
        try {
            ConnectivityManager cm = getSystemService(ConnectivityManager.class);
            return cm.getConnectionOwnerUid(OsConstants.IPPROTO_UDP,
                    new InetSocketAddress(InetAddress.getByAddress(src), srcPort),
                    new InetSocketAddress(InetAddress.getByAddress(dst), 53));
        } catch (Exception e) {
            return -1;
        }
    }

    private String[] pkgsFor(int uid) {
        if (uid < 0) return new String[0];
        String[] p = uidPkgs.get(uid);
        if (p == null) {
            p = getPackageManager().getPackagesForUid(uid);
            if (p == null) p = new String[0];
            uidPkgs.put(uid, p);
        }
        return p;
    }

    private static void count(String[] pkgs, int uid, String domain, boolean blocked) {
        String who = pkgs.length > 0 ? pkgs[0] : (uid >= 0 && uid < 10000 ? "android" : "?");
        if (stats.size() > 2000) return;
        int[] v = stats.computeIfAbsent(who + "|" + domain, k -> new int[2]);
        v[0]++;
        v[1] = blocked ? 1 : 0;
    }

    // ---------------- rules ----------------

    static final class Rules {
        final boolean log;
        final String upstream;
        final String mode;
        final Set<String> netApps = new HashSet<>();
        final List<String> blockAll = new ArrayList<>();
        final Map<String, List<String>> appBlock = new HashMap<>();
        final Map<String, List<String>> appOnly = new HashMap<>();

        Rules(JSONObject p) {
            if (p == null) p = new JSONObject();
            log = p.optBoolean("dns_log", true);
            String up = p.optString("dns_upstream", "1.1.1.1").trim();
            upstream = up.matches("[0-9.]{7,15}") ? up : "1.1.1.1";
            mode = p.optString("net_mode", "all");
            JSONArray a = p.optJSONArray("net_apps");
            if (a != null) for (int i = 0; i < a.length(); i++) netApps.add(a.optString(i));
            blockAll.addAll(split(p.optString("dns_block", "")));
            JSONArray rs = p.optJSONArray("app_rules");
            if (rs != null) {
                for (int i = 0; i < rs.length(); i++) {
                    JSONObject r = rs.optJSONObject(i);
                    if (r == null) continue;
                    List<String> d = split(r.optString("domains", ""));
                    String pkg = r.optString("pkg");
                    if ("only".equals(r.optString("mode"))) appOnly.computeIfAbsent(pkg, k -> new ArrayList<>()).addAll(d);
                    else appBlock.computeIfAbsent(pkg, k -> new ArrayList<>()).addAll(d);
                }
            }
        }

        boolean blocks(String domain, int uid, String[] pkgs) {
            if (matches(domain, blockAll)) return true;
            if (uid < 0) return false; // unknown sender: allow (keeps the system working)
            for (String pkg : pkgs) {
                List<String> only = appOnly.get(pkg);
                if (only != null && !matches(domain, only)) return true;
                List<String> bl = appBlock.get(pkg);
                if (bl != null && matches(domain, bl)) return true;
            }
            boolean system = uid < 10000;
            boolean listed = false;
            for (String pkg : pkgs) if (netApps.contains(pkg)) listed = true;
            if ("allow".equals(mode)) return !system && !listed;
            if ("block".equals(mode)) return listed;
            return false;
        }

        static boolean matches(String domain, List<String> list) {
            for (String d : list) if (domain.equals(d) || domain.endsWith("." + d)) return true;
            return false;
        }

        static List<String> split(String s) {
            List<String> out = new ArrayList<>();
            for (String x : s.split("[,\\s]+")) {
                x = x.trim().toLowerCase();
                if (x.startsWith("*.")) x = x.substring(2);
                if (x.startsWith(".")) x = x.substring(1);
                if (!x.isEmpty()) out.add(x);
            }
            return out;
        }
    }

    /** Needed by PackageManager lookups on some builds. */
    @SuppressWarnings("unused")
    private static boolean installed(PackageManager pm, String pkg) {
        try {
            pm.getApplicationInfo(pkg, 0);
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
