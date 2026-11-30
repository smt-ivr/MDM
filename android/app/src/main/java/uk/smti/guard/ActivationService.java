package uk.smti.guard;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.RemoteInput;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.github.muntashirakon.adb.android.AdbMdns;

/**
 * Turns the app into Device Owner without a computer:
 * 1. pairs with the device's own wireless-debugging service using the 6-digit code,
 * 2. connects to it, so the app has shell (ADB) rights,
 * 3. hides the accounts for a moment by disabling the apps that hold them (Google services etc.),
 * 4. runs "dpm set-device-owner", 5. enables those apps again.
 */
public class ActivationService extends Service {

    public static final String ACTION_START = "start";
    public static final String ACTION_CODE = "code";
    public static final String EXTRA_CODE = "code";
    private static final String KEY_REPLY = "reply";
    private static final int NOTE_ID = 2;

    private volatile boolean busy;

    public static void begin(Context c) {
        c.startForegroundService(new Intent(c, ActivationService.class).setAction(ACTION_START));
    }

    public static void sendCode(Context c, String code) {
        c.startForegroundService(new Intent(c, ActivationService.class).setAction(ACTION_CODE).putExtra(EXTRA_CODE, code));
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        String code = null;
        if (intent != null) {
            code = intent.getStringExtra(EXTRA_CODE);
            Bundle reply = RemoteInput.getResultsFromIntent(intent);
            if (reply != null && reply.getCharSequence(KEY_REPLY) != null) code = reply.getCharSequence(KEY_REPLY).toString();
        }
        if (code != null) code = code.replaceAll("[^0-9]", "");

        if (ACTION_CODE.equals(action) && code != null && code.length() == 6 && !busy) {
            busy = true;
            foreground("מתחבר…", false);
            final String c = code;
            new Thread(() -> run(c), "activation").start();
        } else if (!busy) {
            foreground("פתח בהגדרות: ניפוי באגים אלחוטי ← התאמת מכשיר באמצעות קוד, והקלד כאן את הקוד בן 6 הספרות", true);
            status("ממתין לקוד התאמה");
        }
        return START_NOT_STICKY;
    }

    private void foreground(String text, boolean askCode) {
        Notification.Builder b = new Notification.Builder(this, App.CH_SETUP)
                .setSmallIcon(R.drawable.ic_notify)
                .setContentTitle("הפעלת ניהול המכשיר")
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setOnlyAlertOnce(true)
                .setOngoing(true);
        if (askCode) {
            RemoteInput ri = new RemoteInput.Builder(KEY_REPLY).setLabel("קוד התאמה (6 ספרות)").build();
            Intent i = new Intent(this, ActivationService.class).setAction(ACTION_CODE);
            PendingIntent pi = PendingIntent.getForegroundService(this, 1, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE);
            b.addAction(new Notification.Action.Builder(null, "הקלד קוד", pi).addRemoteInput(ri).build());
        }
        Notification n = b.build();
        if (Build.VERSION.SDK_INT >= 29) startForeground(NOTE_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        else startForeground(NOTE_ID, n);
    }

    private void status(String s) {
        Prefs.put(this, "act_status", s);
        sendBroadcast(new Intent(MainActivity.ACTION_REFRESH).setPackage(getPackageName()));
    }

    private void step(String s) {
        status(s);
        getSystemService(NotificationManager.class).notify(NOTE_ID, new Notification.Builder(this, App.CH_SETUP)
                .setSmallIcon(R.drawable.ic_notify).setContentTitle("הפעלת ניהול המכשיר").setContentText(s)
                .setOnlyAlertOnce(true).setOngoing(true).build());
    }

    private void run(String code) {
        List<String> disabled = new ArrayList<>();
        AdbManager adb = null;
        try {
            adb = AdbManager.get(this);

            step("מחפש את שירות ההתאמה…");
            int pairPort = discover(AdbMdns.SERVICE_TYPE_TLS_PAIRING, 15);
            if (pairPort <= 0) throw new Exception("לא נמצא שירות התאמה. ודא שחלון \"התאמת מכשיר באמצעות קוד\" פתוח ושהמכשיר מחובר ל-Wi-Fi.");

            step("מבצע התאמה…");
            if (!adb.pair("127.0.0.1", pairPort, code)) throw new Exception("ההתאמה נכשלה. בדוק את הקוד ונסה שוב.");

            step("מתחבר…");
            int port = discover(AdbMdns.SERVICE_TYPE_TLS_CONNECT, 15);
            boolean connected = port > 0 && adb.connect("127.0.0.1", port);
            if (!connected) connected = adb.autoConnect(this, 15000);
            if (!connected) throw new Exception("החיבור נכשל אחרי ההתאמה. השאר את ניפוי הבאגים האלחוטי פעיל ונסה שוב.");

            step("בודק אם יש כבר אפליקציית ניהול…");
            String owners = adb.shell("dpm list-owners");
            java.util.regex.Matcher om = java.util.regex.Pattern.compile("admin=([^/\\s]+)/[^,\\s]*,\\s*DeviceOwner").matcher(owners);
            if (om.find()) {
                String other = om.group(1);
                if (other.equals(getPackageName())) {
                    status("האפליקציה כבר מנהלת את המכשיר.");
                    AgentService.start(this);
                    return;
                }
                throw new Exception("במכשיר כבר מותקנת אפליקציית ניהול אחרת: " + appName(other) + " (" + other + ").\n"
                        + "אנדרואיד מאפשר רק אפליקציית ניהול אחת. צריך לשחרר או להסיר אותה קודם (לפי ההוראות שלה), ואם אין דרך, רק איפוס יצרן מסיר אותה.");
            }

            step("בודק משתמשים…");
            String users = adb.shell("pm list users");
            int count = 0;
            for (String line : users.split("\n")) if (line.contains("UserInfo{")) count++;
            if (count > 1) throw new Exception("יש במכשיר יותר ממשתמש אחד (או פרופיל אורח/עבודה). מחק אותם בהגדרות ← משתמשים ונסה שוב.\n" + users.trim());

            step("מסתיר זמנית את החשבונות…");
            for (String pkg : accountPackages(adb.shell("dumpsys account"))) {
                if (pkg.equals(getPackageName())) continue;
                String out = adb.shell("pm disable-user --user 0 " + pkg);
                if (out.contains("new state")) disabled.add(pkg);
            }

            step("מגדיר כמנהל המכשיר…");
            String out = adb.shell("dpm set-device-owner " + getPackageName() + "/.AdminReceiver");
            if (out.contains("already set") || out.contains("already has a device owner")) {
                throw new Exception("במכשיר כבר מוגדרת אפליקציית ניהול אחרת. צריך לשחרר או להסיר אותה קודם, ואם אין דרך, רק איפוס יצרן מסיר אותה.");
            }
            if (out.contains("already some accounts")) {
                throw new Exception("נשארו חשבונות שהאפליקציה לא הצליחה להסתיר. מחק אותם בהגדרות ← חשבונות ונסה שוב.\n" + out.trim().split("\n")[0]);
            }
            if (!out.contains("Success")) {
                throw new Exception("ההגדרה נכשלה:\n" + out.trim());
            }

            // Keep the agent alive on units that kill background apps.
            adb.shell("dumpsys deviceidle whitelist +" + getPackageName());
            adb.shell("cmd appops set " + getPackageName() + " RUN_ANY_IN_BACKGROUND allow");
            if (Build.VERSION.SDK_INT >= 33) adb.shell("pm grant " + getPackageName() + " android.permission.POST_NOTIFICATIONS");
            // Lets the app turn on its own remote-view service (and keep it on).
            adb.shell("pm grant " + getPackageName() + " android.permission.WRITE_SECURE_SETTINGS");
            // App usage (which apps were used, the app in front).
            adb.shell("appops set " + getPackageName() + " android:get_usage_stats allow");
            adb.shell("pm grant " + getPackageName() + " android.permission.PACKAGE_USAGE_STATS");
            // Accessibility and camera stay off until the admin turns them on in the panel.

            enableAll(adb, disabled);
            disabled.clear();
            status("ההפעלה הצליחה! המכשיר ממתין לאישור בממשק הניהול.");
            AgentService.start(this);
        } catch (Throwable e) {
            if (adb != null) enableAll(adb, disabled);
            status("שגיאה: " + e.getMessage());
        } finally {
            try {
                if (adb != null) adb.disconnect();
            } catch (Exception ignored) {
            }
            busy = false;
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
        }
    }

    private String appName(String pkg) {
        try {
            android.content.pm.PackageManager pm = getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, android.content.pm.PackageManager.MATCH_UNINSTALLED_PACKAGES)).toString();
        } catch (Exception e) {
            return pkg;
        }
    }

    private void enableAll(AdbManager adb, List<String> pkgs) {
        for (String p : pkgs) {
            try {
                adb.shell("pm enable " + p);
            } catch (Exception ignored) {
            }
        }
    }

    /** Waits for the device to announce a wireless-debugging port over mDNS. */
    private int discover(String type, int seconds) throws InterruptedException {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicInteger port = new AtomicInteger(-1);
        AdbMdns mdns = new AdbMdns(this, type, (host, p) -> {
            if (p > 0) {
                port.set(p);
                latch.countDown();
            }
        });
        mdns.start();
        latch.await(seconds, TimeUnit.SECONDS);
        mdns.stop();
        return port.get();
    }

    /**
     * From "dumpsys account": the account types that have accounts, and the app that owns each type
     * (for a Google account that is com.google.android.gms).
     */
    static Set<String> accountPackages(String dump) {
        Set<String> types = new LinkedHashSet<>();
        Matcher a = Pattern.compile("Account \\{name=[^}]*?, type=([^}\\s]+)\\}").matcher(dump);
        while (a.find()) types.add(a.group(1));
        Set<String> pkgs = new LinkedHashSet<>();
        if (types.isEmpty()) return pkgs;
        Matcher s = Pattern.compile("AuthenticatorDescription \\{type=([^}\\s]+)\\}, ComponentInfo\\{([^/}]+)/").matcher(dump);
        while (s.find()) if (types.contains(s.group(1))) pkgs.add(s.group(2));
        if (types.contains("com.google") && pkgs.isEmpty()) pkgs.add("com.google.android.gms");
        return pkgs;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
