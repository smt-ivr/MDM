package uk.smti.guard;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;

import org.json.JSONObject;

import java.io.File;

/** Result of an install or removal. */
public class InstallReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent intent) {
        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            // Should not happen for the Device Owner; show the system prompt as a fallback.
            Intent confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirm != null) {
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try {
                    c.startActivity(confirm);
                } catch (Exception ignored) {
                }
            }
            return;
        }
        String file = intent.getStringExtra("file");
        if (file != null) //noinspection ResultOfMethodCallIgnored
            new File(file).delete();
        long cmd = intent.getLongExtra(Installer.EXTRA_CMD, 0);
        boolean ok = status == PackageInstaller.STATUS_SUCCESS;
        if (!ok && intent.getBooleanExtra(Installer.EXTRA_SELF, false)) {
            // A failed self update is reported to the panel and retried soon.
            String msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
            Prefs.put(c, "apply_error", "עדכון האפליקציה נכשל: " + (msg == null ? ("קוד " + status) : msg));
            Prefs.putLong(c, "upd_at", System.currentTimeMillis() - 540_000);
        }
        String pkg = intent.getStringExtra(PackageInstaller.EXTRA_PACKAGE_NAME);
        if (ok && pkg != null && intent.getStringExtra("uninstall") == null) Prefs.allowTemp(c, pkg);
        if (cmd > 0) {
            try {
                JSONObject r = new JSONObject();
                r.put("id", cmd);
                r.put("ok", ok);
                String msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
                r.put("out", ok ? "הצליח" : ("נכשל: " + (msg == null ? status : msg)));
                if (ok && pkg != null) r.put("pkg", pkg);
                Prefs.addResult(c, r);
            } catch (Exception ignored) {
            }
        }
        if (Owner.isOwner(c)) {
            Owner.apply(c, Prefs.policy(c));
            AgentService.syncSoon(c);
        }
    }
}
