package uk.smti.guard;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;

/** Silent install and removal (allowed for the Device Owner). */
public final class Installer {

    public static final String EXTRA_CMD = "cmd_id";
    public static final String EXTRA_SELF = "self";

    private Installer() {
    }

    /** Installs an APK file. cmdId is the server command (0 for a self update). */
    public static void install(Context c, File apk, long cmdId, boolean self) throws Exception {
        PackageInstaller pi = c.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setSize(apk.length());
        int id = pi.createSession(params);
        try (PackageInstaller.Session s = pi.openSession(id)) {
            try (InputStream in = new FileInputStream(apk); OutputStream out = s.openWrite("app.apk", 0, apk.length())) {
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                s.fsync(out);
            }
            Intent i = new Intent(c, InstallReceiver.class).putExtra(EXTRA_CMD, cmdId).putExtra(EXTRA_SELF, self).putExtra("file", apk.getAbsolutePath());
            PendingIntent p = PendingIntent.getBroadcast(c, id, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE);
            s.commit(p.getIntentSender());
        }
    }

    public static void uninstall(Context c, String pkg, long cmdId) {
        PackageInstaller pi = c.getPackageManager().getPackageInstaller();
        Intent i = new Intent(c, InstallReceiver.class).putExtra(EXTRA_CMD, cmdId).putExtra("uninstall", pkg);
        PendingIntent p = PendingIntent.getBroadcast(c, (int) (cmdId & 0x7fffffff), i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE);
        pi.uninstall(pkg, p.getIntentSender());
    }

    public static boolean installed(Context c, String pkg) {
        try {
            c.getPackageManager().getApplicationInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES);
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
