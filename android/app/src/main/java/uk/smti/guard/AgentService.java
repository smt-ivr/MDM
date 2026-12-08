package uk.smti.guard;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.PendingIntent;
import android.app.Service;
import android.app.admin.DevicePolicyManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.SystemClock;
import android.location.Location;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;

/** Runs all the time: talks to the server, applies the policy, runs commands, updates the app. */
public class AgentService extends Service {

    private static final String ACTION_SYNC = "uk.smti.guard.SYNC";
    private static final int NOTE_ID = 1;

    private HandlerThread thread;
    private Handler handler;
    private Live live;
    private volatile Location lastLoc;
    private volatile Location sentLoc;
    private boolean locTypeOn;
    private long interval = 60_000;
    private volatile boolean quickNext;
    private volatile boolean iconsBusy;
    private final Runnable loop = new Runnable() {
        @Override
        public void run() {
            syncNow();
            handler.removeCallbacks(this);
            if (!always() && !quickNext) {
                // Light mode: one sync and done; the sync_minutes alarm wakes us again.
                if (live != null) live.stop();
                handler.postDelayed(() -> stopSelf(), 3000);
                return;
            }
            long d = quickNext ? 2000 : interval;
            quickNext = false;
            handler.postDelayed(this, d);
        }
    };

    /** Time rules are checked every minute. */
    private final Runnable minute = new Runnable() {
        @Override
        public void run() {
            Owner.scheduleTick(AgentService.this);
            handler.removeCallbacks(this);
            handler.postDelayed(this, 60_000 - System.currentTimeMillis() % 60_000 + 500);
        }
    };

    private final BroadcastReceiver packages = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent intent) {
            String pkg = intent.getData() == null ? null : intent.getData().getSchemeSpecificPart();
            if (Intent.ACTION_PACKAGE_ADDED.equals(intent.getAction()) && pkg != null) {
                handler.post(() -> Owner.onPackageAdded(AgentService.this, pkg));
            }
            if (Intent.ACTION_PACKAGE_CHANGED.equals(intent.getAction()) && pkg != null) {
                handler.post(() -> Owner.onPackageChanged(AgentService.this, pkg));
            }
            handler.removeCallbacks(loop);
            handler.postDelayed(loop, 1500);
        }
    };

    public static void start(Context c) {
        Intent i = new Intent(c, AgentService.class);
        try {
            c.startForegroundService(i);
        } catch (Exception ignored) {
        }
        watchdog(c);
    }

    public static void stop(Context c) {
        c.stopService(new Intent(c, AgentService.class));
        AlarmManager am = c.getSystemService(AlarmManager.class);
        am.cancel(watchdogIntent(c));
    }

    public static void syncSoon(Context c) {
        try {
            c.startForegroundService(new Intent(c, AgentService.class).setAction(ACTION_SYNC));
        } catch (Exception ignored) {
        }
    }

    /**
     * Wakes the agent every sync_minutes (default 15) so it checks in, and restarts the service if
     * the system killed it. When sync_minutes is 0 the alarm is cancelled: the device only syncs
     * manually (opening the app, a boot, or a push) — handy for a manager's own phone to save battery.
     */
    static void watchdog(Context c) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        long min = syncMinutes(c);
        if (min <= 0) {
            am.cancel(watchdogIntent(c));
            return;
        }
        long ms = min * 60_000;
        am.setInexactRepeating(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + ms, ms, watchdogIntent(c));
    }

    /** The configured check-in interval in minutes (default 15, 0 = never). */
    private static long syncMinutes(Context c) {
        JSONObject p = Prefs.policy(c);
        if (p == null) return 15;
        return p.optLong("sync_minutes", 15);
    }

    private static PendingIntent watchdogIntent(Context c) {
        Intent i = new Intent(c, BootReceiver.class);
        return PendingIntent.getBroadcast(c, 7, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        Notification n = note();
        foreground(n);

        thread = new HandlerThread("agent");
        thread.start();
        handler = new Handler(thread.getLooper());

        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_PACKAGE_ADDED);
        f.addAction(Intent.ACTION_PACKAGE_REMOVED);
        f.addAction(Intent.ACTION_PACKAGE_REPLACED);
        f.addAction(Intent.ACTION_PACKAGE_CHANGED);
        f.addDataScheme("package");
        registerReceiver(packages, f);

        live = new Live(this, handler, new Live.Listener() {
            @Override
            public void onSync() {
                handler.removeCallbacks(loop);
                handler.post(loop);
            }

            @Override
            public void onMessage(JSONObject m) {
                String t = m.optString("t");
                JSONObject p = Prefs.policy(AgentService.this);
                if ("screen".equals(t)) {
                    boolean allowed = p != null && p.optBoolean("remote_screen", true);
                    if (m.optBoolean("on") && allowed) CameraService.stop(AgentService.this);
                    ScreenShare.set(AgentService.this, live, m.optBoolean("on") && allowed);
                } else if ("camera".equals(t)) {
                    boolean allowed = p != null && p.optBoolean("remote_camera", true);
                    if (m.optBoolean("on") && allowed) {
                        ScreenShare.set(AgentService.this, live, false);
                        CameraService.start(AgentService.this, live, m.optString("facing", "back"), (float) m.optDouble("zoom", 1));
                    } else {
                        CameraService.stop(AgentService.this);
                    }
                } else {
                    ScreenShare.control(m);
                }
            }
        });

        // Enforce the last known policy right away, even before the server answers.
        handler.post(() -> {
            Owner.apply(this, Prefs.policy(this));
            String kiosk = Prefs.get(this, "kiosk");
            if (kiosk != null) Owner.startKiosk(this, kiosk);
            afterPolicy();
        });
        handler.post(loop);
        handler.postDelayed(minute, 5000);
    }

    /** The admin chose whether the agent stays running (default) or only wakes up now and then. */
    private boolean always() {
        JSONObject p = Prefs.policy(this);
        return p == null || p.optBoolean("agent_always", true) || !"active".equals(Prefs.get(this, "status"));
    }

    private Notification note() {
        JSONObject p = Prefs.policy(this);
        boolean hide = p != null && p.optBoolean("hide_notice", false);
        Notification.Builder b = new Notification.Builder(this, hide ? App.CH_SILENT : App.CH_AGENT)
                .setSmallIcon(R.drawable.ic_notify)
                .setOngoing(true)
                .setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE));
        if (!hide) b.setContentTitle("המכשיר מנוהל");
        else b.setContentTitle("").setGroup("smt_silent").setGroupSummary(false);
        return b.build();
    }

    /** Foreground with the location type only once the location permission is there (otherwise Android refuses). */
    private void foreground(Notification n) {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                int type = ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC;
                if (DeviceInfo.canLocate(this)) {
                    type |= ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION;
                    locTypeOn = true;
                }
                startForeground(NOTE_ID, n, type);
            } else {
                startForeground(NOTE_ID, n);
            }
        } catch (Exception e) {
            locTypeOn = false;
            if (Build.VERSION.SDK_INT >= 29) startForeground(NOTE_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            else startForeground(NOTE_ID, n);
        }
    }

    /** Starts or stops following the location according to the policy. */
    private void afterPolicy() {
        try {
            watchdog(this); // re-arm (or cancel) the check-in alarm with the current sync_minutes
        } catch (Throwable ignored) {
        }
        try {
            JSONObject p = Prefs.policy(this);
            boolean track = p != null && p.optBoolean("track_location", true) && DeviceInfo.canLocate(this);
            if (track) {
                if (!locTypeOn) foreground(note());
                if (lastLoc == null) lastLoc = DeviceInfo.last(this);
                DeviceInfo.startTracking(this, thread.getLooper(), this::onLocation);
            } else {
                DeviceInfo.stopTracking(this);
            }
        } catch (Throwable ignored) {
        }
    }

    private void onLocation(Location l) {
        if (l == null) return;
        lastLoc = l;
        Location s = sentLoc;
        // Report soon when the car moved 100 m or 3 minutes passed.
        if (s == null || s.distanceTo(l) > 100 || l.getTime() - s.getTime() > 180_000) {
            handler.removeCallbacks(loop);
            handler.postDelayed(loop, 1000);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_SYNC.equals(intent.getAction()) && handler != null) {
            handler.removeCallbacks(loop);
            handler.post(loop);
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        try {
            unregisterReceiver(packages);
        } catch (Exception ignored) {
        }
        ScreenShare.set(this, live, false);
        CameraService.stop(this);
        if (live != null) live.stop();
        DeviceInfo.stopTracking(this);
        if (thread != null) thread.quitSafely();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    // ---------------------------------------------------------------

    private void syncNow() {
        if (!Owner.isOwner(this)) return;
        try {
            if (Prefs.get(this, "token") == null) register();
            sync();
            Prefs.putLong(this, "last_sync", System.currentTimeMillis());
            Prefs.put(this, "last_error", null);
            if (live != null && always()) live.ensure();
        } catch (Net.HttpError e) {
            if (e.code == 401) Prefs.put(this, "token", null); // removed from the panel: register again
            Prefs.put(this, "last_error", e.getMessage());
        } catch (Exception e) {
            Prefs.put(this, "last_error", String.valueOf(e.getMessage()));
        }
        sendBroadcast(new Intent(MainActivity.ACTION_REFRESH).setPackage(getPackageName()));
    }

    private void register() throws Exception {
        JSONObject b = new JSONObject();
        b.put("deviceId", Prefs.deviceId(this));
        String name = Prefs.get(this, "name");
        b.put("name", name == null ? Build.MODEL : name);
        b.put("model", Build.MODEL);
        b.put("manufacturer", Build.MANUFACTURER);
        b.put("android", Build.VERSION.RELEASE);
        b.put("sdk", Build.VERSION.SDK_INT);
        b.put("versionCode", BuildConfigCompat.versionCode(this));
        b.put("versionName", BuildConfigCompat.versionName(this));
        String enroll = Prefs.get(this, "enroll");
        if (enroll != null) b.put("enroll", enroll);
        JSONObject r = Net.post(this, "/api/device/register", b);
        if (r.has("error")) throw new Exception(r.optString("error"));
        Prefs.put(this, "token", r.getString("token"));
        Prefs.put(this, "status", r.optString("status"));
        Prefs.put(this, "sent_apps_hash", null);
    }

    private void sync() throws Exception {
        JSONObject b = new JSONObject();
        b.put("versionCode", BuildConfigCompat.versionCode(this));
        b.put("versionName", BuildConfigCompat.versionName(this));
        b.put("isOwner", true);
        String hash = Apps.hash(this);
        b.put("appsHash", hash);
        boolean sendApps = !hash.equals(Prefs.get(this, "sent_apps_hash")) || "1".equals(Prefs.get(this, "force_apps"));
        if (sendApps) b.put("apps", Apps.report(this));
        String applyErr = Prefs.get(this, "apply_error");
        if (applyErr != null) b.put("error", applyErr);
        JSONArray results = Prefs.takeResults(this);
        b.put("results", results);
        JSONArray local = Prefs.takeLocal(this);
        if (local.length() > 0) b.put("localChanges", local);
        b.put("info", DeviceInfo.info(this));
        if (FirewallVpn.isRunning()) b.put("dns", FirewallVpn.takeStats());
        Location loc = lastLoc;
        if (loc != null && loc != sentLoc) b.put("location", DeviceInfo.toJson(loc));

        JSONObject r;
        try {
            r = Net.post(this, "/api/device/sync", b);
        } catch (Exception e) {
            Prefs.restoreResults(this, results);
            Prefs.restoreLocal(this, local);
            throw e;
        }
        if (loc != null) sentLoc = loc;
        if (sendApps) {
            Prefs.put(this, "sent_apps_hash", hash);
            Prefs.put(this, "force_apps", null);
        }
        if (r.optBoolean("needApps")) {
            Prefs.put(this, "sent_apps_hash", null);
            quickNext = true;
        }
        interval = Math.max(20, r.optInt("interval", 60)) * 1000L;

        String status = r.optString("status");
        Prefs.put(this, "status", status);
        if (r.has("name")) Prefs.put(this, "name", r.optString("name"));

        if ("rejected".equals(status)) {
            Owner.release(this);
            return;
        }

        JSONArray needIcons = r.optJSONArray("needIcons");
        if (needIcons != null && needIcons.length() > 0) {
            // In the background, once per batch; the next sync asks for the rest.
            final JSONArray list = needIcons;
            if (!iconsBusy) {
                iconsBusy = true;
                new Thread(() -> {
                    try {
                        Icons.upload(this, list);
                        if (list.length() >= 40) AgentService.syncSoon(this); // more are waiting
                    } finally {
                        iconsBusy = false;
                    }
                }, "icons").start();
            }
        }

        // The update comes first and on its own, so a problem elsewhere never blocks fixing the app.
        JSONObject upd = r.optJSONObject("update");
        if (upd != null) {
            Prefs.put(this, "last_update", upd.toString());
            selfUpdate(upd);
        }

        JSONObject policy = r.optJSONObject("policy");
        if (policy != null && Prefs.hasLocal(this)) {
            // Something was changed on the device while this request was out: send it first.
            policy = null;
            quickNext = true;
        }
        if (policy != null) {
            Prefs.put(this, "policy", policy.toString());
            Prefs.clearTemp(this);
            try {
                Prefs.put(this, "apply_error", Owner.apply(this, policy));
            } catch (Throwable t) {
                Prefs.put(this, "apply_error", "apply: " + t);
            }
            afterPolicy();
        }

        JSONArray cmds = r.optJSONArray("commands");
        if (cmds != null && cmds.length() > 0) {
            quickNext = true; // report the results right away
            for (int i = 0; i < cmds.length(); i++) {
                try {
                    runCommand(cmds.getJSONObject(i));
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private void runCommand(JSONObject cmd) {
        long id = cmd.optLong("id");
        String type = cmd.optString("type");
        JSONObject args = cmd.optJSONObject("args");
        if (args == null) args = new JSONObject();
        DevicePolicyManager dpm = getSystemService(DevicePolicyManager.class);
        boolean ok = true;
        String out = "בוצע";
        boolean async = false;
        try {
            switch (type) {
                case "lock":
                    dpm.lockNow();
                    out = "המסך כובה. להדלקה: \"הדלקת מסך\"";
                    break;
                case "volume":
                    out = Controls.volume(this, args.optInt("level", 50), args.optBoolean("mute", false));
                    break;
                case "ring":
                    out = Controls.ring(this, args.optInt("seconds", 15));
                    break;
                case "stop_ring":
                    out = Controls.stopRing();
                    break;
                case "say":
                    out = Controls.say(this, args.optString("text"));
                    break;
                case "open_url":
                    out = Controls.openUrl(this, args.optString("url"));
                    break;
                case "wifi_on":
                case "wifi_off":
                    out = Controls.wifi(this, type.equals("wifi_on"));
                    break;
                case "bt_on":
                case "bt_off":
                    out = Controls.bluetooth(this, type.equals("bt_on"));
                    break;
                case "brightness":
                    out = Controls.brightness(this, args.optInt("level", 70));
                    break;
                case "screen_timeout":
                    out = Controls.screenTimeout(this, args.optInt("seconds", 60));
                    break;
                case "timezone":
                    out = Controls.timezone(this, args.optString("tz", "Asia/Jerusalem"));
                    break;
                case "enable_app":
                    out = Owner.enableApp(this, dpm, AdminReceiver.component(this), args.getString("pkg"));
                    Prefs.put(this, "force_apps", "1");
                    quickNext = true;
                    break;
                case "enable_remote": {
                    RemoteAccess.ensureEnabled(this);
                    boolean ok2 = RemoteAccess.enabled(this);
                    report(id, ok2, ok2 ? "צפייה מרחוק הופעלה" : "המכשיר לא מאפשר הפעלה מרחוק (צריך אישור חד‑פעמי במכשיר)");
                    Prefs.put(this, "force_apps", "1");
                    quickNext = true;
                    return;
                }
                case "update_now": {
                    // Ignore the retry pause and install the newest version right away.
                    Prefs.putLong(this, "upd_at", 0);
                    String u = Prefs.get(this, "last_update");
                    if (u == null) {
                        out = "אין גרסה חדשה";
                        break;
                    }
                    report(id, true, "מוריד ומתקין…");
                    selfUpdate(new JSONObject(u));
                    return;
                }
                case "lock_local":
                    sendBroadcast(new Intent(ManageActivity.ACTION_CLOSE).setPackage(getPackageName()));
                    break;
                case "wake":
                    WakeActivity.wake(this);
                    break;
                case "locate": {
                    Location l = DeviceInfo.last(this);
                    if (l != null) onLocation(l);
                    DeviceInfo.fresh(this, fresh -> handler.post(() -> {
                        lastLoc = fresh;
                        sentLoc = null;
                        handler.removeCallbacks(loop);
                        handler.post(loop);
                    }));
                    out = DeviceInfo.canLocate(this) ? "מאתר…" : "אין הרשאת מיקום";
                    ok = DeviceInfo.canLocate(this);
                    break;
                }
                case "add_wifi":
                    out = Wifi.add(this, args.optString("ssid"), args.optString("password"));
                    break;
                case "remove_wifi":
                    out = Wifi.remove(this, args.optString("ssid"));
                    break;
                case "add_apn":
                    out = Apn.set(this, args.optString("name"), args.optString("apn"),
                            args.optString("type", "default"), args.optString("protocol", "IPV4V6"),
                            args.optString("roaming", "IPV4V6"));
                    break;
                case "remove_apn":
                    out = Apn.clear(this);
                    break;
                case "reboot":
                    report(id, true, "מפעיל מחדש");
                    dpm.reboot(AdminReceiver.component(this));
                    return;
                case "message":
                    startActivity(new Intent(this, MessageActivity.class)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            .putExtra("text", args.optString("text")));
                    break;
                case "refresh":
                    Prefs.put(this, "force_apps", "1");
                    quickNext = true;
                    break;
                case "release":
                    report(id, true, "שוחרר");
                    Owner.release(this);
                    return;
                case "install": {
                    File f = new File(getCacheDir(), "inst-" + id + ".apk");
                    Net.download(this, args.getString("path"), args.optString("sha256", null), f);
                    if (args.has("pkg") && !args.isNull("pkg")) Prefs.allowTemp(this, args.getString("pkg"));
                    Installer.install(this, f, id, false);
                    async = true;
                    break;
                }
                case "uninstall": {
                    String pkg = args.getString("pkg");
                    if (pkg.equals(getPackageName())) throw new Exception("אי אפשר להסיר את אפליקציית הניהול");
                    if (!Installer.installed(this, pkg)) {
                        out = "לא מותקנת";
                        break;
                    }
                    Installer.uninstall(this, pkg, id);
                    async = true;
                    break;
                }
                case "launch": {
                    Intent li = getPackageManager().getLaunchIntentForPackage(args.getString("pkg"));
                    if (li == null) throw new Exception("אין לאפליקציה מסך פתיחה");
                    startActivity(li.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    break;
                }
                case "clear_data": {
                    String pkg = args.getString("pkg");
                    if (Build.VERSION.SDK_INT < 28) throw new Exception("נדרש אנדרואיד 9 ומעלה");
                    if (!Installer.installed(this, pkg)) throw new Exception("האפליקציה לא מותקנת: " + pkg);
                    final long cid = id;
                    // Report the real result from the callback (not just that the request was sent).
                    dpm.clearApplicationUserData(AdminReceiver.component(this), pkg, getMainExecutor(), (p, success) -> {
                        report(cid, success, success ? "הנתונים נוקו" : "הניקוי נכשל (ייתכן שהאפליקציה מוגנת)");
                        quickNext = true;
                        AgentService.syncSoon(this);
                    });
                    async = true;
                    break;
                }
                default:
                    ok = false;
                    out = "פקודה לא מוכרת";
            }
        } catch (Exception e) {
            ok = false;
            out = String.valueOf(e.getMessage());
        }
        if (!async) report(id, ok, out);
    }

    private void report(long id, boolean ok, String out) {
        try {
            JSONObject r = new JSONObject();
            r.put("id", id);
            r.put("ok", ok);
            r.put("out", out);
            Prefs.addResult(this, r);
        } catch (Exception ignored) {
        }
    }

    private void selfUpdate(JSONObject upd) {
        int vc = upd.optInt("versionCode");
        if (vc <= BuildConfigCompat.versionCode(this)) return;
        // Retry the same version at most every 10 minutes.
        if (vc == (int) Prefs.getLong(this, "upd_vc") && System.currentTimeMillis() - Prefs.getLong(this, "upd_at") < 600_000) return;
        Prefs.putLong(this, "upd_vc", vc);
        Prefs.putLong(this, "upd_at", System.currentTimeMillis());
        try {
            File f = new File(getCacheDir(), "update-" + vc + ".apk");
            Net.download(this, upd.getString("path"), upd.optString("sha256", null), f);
            Installer.install(this, f, 0, true);
            // Stay up until Android installs the new version (it restarts us), even in light mode.
            quickNext = true;
        } catch (Exception e) {
            Prefs.put(this, "apply_error", "עדכון נכשל: " + e.getMessage());
        }
    }
}
