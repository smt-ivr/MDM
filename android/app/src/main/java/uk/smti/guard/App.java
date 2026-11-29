package uk.smti.guard;

import android.app.Application;
import android.app.NotificationChannel;
import android.app.NotificationManager;

public class App extends Application {

    public static final String CH_AGENT = "agent";
    public static final String CH_SETUP = "setup";

    @Override
    public void onCreate() {
        super.onCreate();
        NotificationManager nm = getSystemService(NotificationManager.class);
        NotificationChannel agent = new NotificationChannel(CH_AGENT, "ניהול המכשיר", NotificationManager.IMPORTANCE_MIN);
        agent.setShowBadge(false);
        nm.createNotificationChannel(agent);
        NotificationChannel setup = new NotificationChannel(CH_SETUP, "הפעלה", NotificationManager.IMPORTANCE_HIGH);
        nm.createNotificationChannel(setup);
        if (Owner.isOwner(this)) AgentService.start(this);
    }
}
