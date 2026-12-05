package uk.smti.guard;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Starts the agent after boot and after the app updated itself. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent intent) {
        if (Owner.isOwner(c)) AgentService.start(c);
    }
}
