package uk.smti.guard;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Starts the agent after boot and after the app updated itself. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent intent) {
        // Restart the agent after boot/update in both full-admin and guard mode.
        if (Owner.isOwner(c) || "1".equals(Prefs.get(c, "guard"))) AgentService.start(c);
    }
}
