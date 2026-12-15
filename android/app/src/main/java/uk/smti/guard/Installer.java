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
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Silent install and removal (allowed for the Device Owner). */
public final class Installer {

    public static final String EXTRA_CMD = "cmd_id";
    public static final String EXTRA_SELF = "self";

    private Installer() {
    }

    /**
     * Installs an app from a file. A plain .apk is installed as-is; a split bundle
     * (APKX/XAPK/APKS/APKM — a zip that holds several .apk files) has all of its split
     * APKs written into one install session and committed together, so they merge into one app.
     * cmdId is the server command (0 for a self update).
     */
    public static void install(Context c, File apk, long cmdId, boolean self) throws Exception {
        List<String> splits = splitApks(apk);
        if (splits != null) {
            installBundle(c, apk, splits, cmdId, self);
            return;
        }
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

    /** If the file is a zip bundle of split APKs, returns the inner .apk entry names; otherwise null. */
    private static List<String> splitApks(File f) {
        try (ZipFile zip = new ZipFile(f)) {
            // A real .apk contains AndroidManifest.xml at its root — then it is NOT a bundle.
            if (zip.getEntry("AndroidManifest.xml") != null) return null;
            List<String> apks = new ArrayList<>();
            Enumeration<? extends ZipEntry> e = zip.entries();
            while (e.hasMoreElements()) {
                ZipEntry ze = e.nextElement();
                String name = ze.getName();
                if (!ze.isDirectory() && name.toLowerCase().endsWith(".apk")) apks.add(name);
            }
            return apks.isEmpty() ? null : apks;
        } catch (Exception ex) {
            return null;
        }
    }

    /** Writes every split APK from the bundle into one session and commits them together. */
    private static void installBundle(Context c, File bundle, List<String> splits, long cmdId, boolean self) throws Exception {
        PackageInstaller pi = c.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        int id = pi.createSession(params);
        try (PackageInstaller.Session s = pi.openSession(id); ZipFile zip = new ZipFile(bundle)) {
            int idx = 0;
            for (String entry : splits) {
                ZipEntry ze = zip.getEntry(entry);
                if (ze == null) continue;
                long size = ze.getSize();
                String part = "split" + (idx++) + ".apk";
                try (InputStream in = zip.getInputStream(ze);
                     OutputStream out = (size > 0) ? s.openWrite(part, 0, size) : s.openWrite(part, 0, -1)) {
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    s.fsync(out);
                }
            }
            Intent i = new Intent(c, InstallReceiver.class).putExtra(EXTRA_CMD, cmdId).putExtra(EXTRA_SELF, self).putExtra("file", bundle.getAbsolutePath());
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
