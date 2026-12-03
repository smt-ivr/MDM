package uk.smti.guard;

import android.content.Context;

import java.io.BufferedReader;
import java.io.DataOutputStream;
import java.io.File;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Activation with root (su): sets the app as Device Owner without developer options or ADB.
 * Used on rooted devices (e.g. a Xiaomi where developer options won't enable).
 */
public final class RootActivation {

    private RootActivation() {
    }

    /** su binary exists on the device (does not ask for permission yet). */
    public static boolean present() {
        for (String p : new String[]{"/system/bin/su", "/system/xbin/su", "/sbin/su", "/su/bin/su", "/data/adb/magisk", "/debug_ramdisk/su", "/system/app/Superuser.apk"}) {
            if (new File(p).exists()) return true;
        }
        return true; // also allow trying even if not found at a known path
    }

    public interface Progress {
        void step(String s);
    }

    /** Runs the whole activation as root. Returns null on success, or an error message. */
    public static String activate(Context c, Progress p) {
        try {
            p.step("בודק הרשאת root…");
            Shell sh = new Shell();
            if (!sh.ok()) return "אין הרשאת root. אם מותקן Magisk, אשר את הבקשה שתקפוץ.";
            String id = sh.run("id");
            if (id == null || !id.contains("uid=0")) return "ה-root לא אישר (" + (id == null ? "אין תגובה" : id.trim()) + ")";

            String pkg = c.getPackageName();
            if (Owner.isOwner(c)) {
                sh.close();
                AgentService.start(c);
                return null;
            }

            p.step("בודק מנהל מכשיר קיים…");
            String owners = sh.run("dpm list-owners");
            if (owners != null && owners.contains("DeviceOwner") && !owners.contains(pkg)) {
                sh.close();
                return "כבר מוגדרת אפליקציית ניהול אחרת במכשיר. צריך להסיר אותה קודם.";
            }

            p.step("בודק משתמשים…");
            String users = sh.run("pm list users");
            int count = 0;
            if (users != null) for (String line : users.split("\n")) if (line.contains("UserInfo{")) count++;
            if (count > 1) {
                sh.close();
                return "יש במכשיר יותר ממשתמש אחד או פרופיל נוסף. מחק אותם ונסה שוב.";
            }

            p.step("מסתיר זמנית חשבונות…");
            List<String> disabled = new ArrayList<>();
            String dump = sh.run("dumpsys account");
            if (dump != null) {
                for (String acc : ActivationService.accountPackages(dump)) {
                    if (acc.equals(pkg)) continue;
                    String out = sh.run("pm disable-user --user 0 " + acc);
                    if (out != null && out.contains("new state")) disabled.add(acc);
                }
            }

            p.step("מגדיר כמנהל המכשיר…");
            String res = sh.run("dpm set-device-owner " + pkg + "/.AdminReceiver");
            boolean ok = res != null && res.contains("Success");

            // Give the app the permissions it needs (same as the ADB path).
            if (ok) {
                sh.run("appops set " + pkg + " RUN_ANY_IN_BACKGROUND allow");
                sh.run("dumpsys deviceidle whitelist +" + pkg);
                sh.run("appops set " + pkg + " android:get_usage_stats allow");
                sh.run("pm grant " + pkg + " android.permission.PACKAGE_USAGE_STATS");
                sh.run("pm grant " + pkg + " android.permission.WRITE_SECURE_SETTINGS");
                if (android.os.Build.VERSION.SDK_INT >= 33) sh.run("pm grant " + pkg + " android.permission.POST_NOTIFICATIONS");
            }

            for (String d : disabled) sh.run("pm enable " + d);
            sh.close();

            if (!ok) return "ההגדרה נכשלה: " + (res == null ? "אין תגובה" : res.trim());
            AgentService.start(c);
            return null;
        } catch (Exception e) {
            return "שגיאה: " + e.getMessage();
        }
    }

    /** A persistent su shell. */
    static final class Shell {
        private Process proc;
        private DataOutputStream out;
        private BufferedReader in;

        Shell() {
            try {
                proc = Runtime.getRuntime().exec("su");
                out = new DataOutputStream(proc.getOutputStream());
                in = new BufferedReader(new InputStreamReader(proc.getInputStream()));
            } catch (Exception ignored) {
            }
        }

        boolean ok() {
            return proc != null && out != null;
        }

        /** Runs a command and returns its output until a marker. */
        synchronized String run(String cmd) {
            if (!ok()) return null;
            try {
                String marker = "__END_" + System.nanoTime() + "__";
                out.writeBytes(cmd + " 2>&1\n");
                out.writeBytes("echo " + marker + "\n");
                out.flush();
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = in.readLine()) != null) {
                    if (line.contains(marker)) break;
                    sb.append(line).append("\n");
                }
                return sb.toString();
            } catch (Exception e) {
                return null;
            }
        }

        void close() {
            try {
                if (out != null) {
                    out.writeBytes("exit\n");
                    out.flush();
                }
                if (proc != null) proc.destroy();
            } catch (Exception ignored) {
            }
        }
    }
}
