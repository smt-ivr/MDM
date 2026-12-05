package uk.smti.guard;

import android.app.admin.DeviceAdminReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;

public class AdminReceiver extends DeviceAdminReceiver {

    public static ComponentName component(Context c) {
        return new ComponentName(c.getApplicationContext(), AdminReceiver.class);
    }

    @Override
    public void onEnabled(Context c, Intent intent) {
        if (Owner.isOwner(c)) AgentService.start(c);
    }
}
