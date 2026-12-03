package uk.smti.guard;

import android.app.Application;
import android.app.NotificationChannel;
import android.app.NotificationManager;

public class App extends Application {

    public static final String CH_AGENT = "agent";
    public static final String CH_SETUP = "setup";
    public static final String CH_SILENT = "silent";

    @Override
    public void onCreate() {
        super.onCreate();
        NotificationManager nm = getSystemService(NotificationManager.class);
        NotificationChannel agent = new NotificationChannel(CH_AGENT, "ניהול המכשיר", NotificationManager.IMPORTANCE_MIN);
        agent.setShowBadge(false);
        nm.createNotificationChannel(agent);
        NotificationChannel silent = new NotificationChannel(CH_SILENT, "רקע", NotificationManager.IMPORTANCE_MIN);
        silent.setShowBadge(false);
        silent.setSound(null, null);
        silent.enableVibration(false);
        nm.createNotificationChannel(silent);
        NotificationChannel setup = new NotificationChannel(CH_SETUP, "הפעלה", NotificationManager.IMPORTANCE_HIGH);
        nm.createNotificationChannel(setup);
        if (Owner.isOwner(this) || "1".equals(Prefs.get(this, "guard"))) AgentService.start(this);
    }
}
