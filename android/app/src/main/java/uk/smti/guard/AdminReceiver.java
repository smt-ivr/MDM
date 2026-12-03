package uk.smti.guard;

import android.app.admin.DeviceAdminReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;

public class AdminReceiver extends DeviceAdminReceiver {

    public static ComponentName component(Context c) {
        return new ComponentName(c.getApplicationContext(), AdminReceiver.class);
    }

    public static boolean isAdminActive(Context c) {
        android.app.admin.DevicePolicyManager dpm = c.getSystemService(android.app.admin.DevicePolicyManager.class);
        return dpm != null && dpm.isAdminActive(component(c));
    }

    @Override
    public void onEnabled(Context c, Intent intent) {
        AgentService.start(c);
    }
}
