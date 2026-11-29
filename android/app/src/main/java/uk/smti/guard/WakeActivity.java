package uk.smti.guard;

import android.app.Activity;
import android.app.KeyguardManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.view.WindowManager;

/** Turns the screen on (after "lock" turned it off) and closes itself. */
public class WakeActivity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
            KeyguardManager km = getSystemService(KeyguardManager.class);
            if (km != null) km.requestDismissKeyguard(this, null);
        } else {
            //noinspection deprecation
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
                    | WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD);
        }
        new Handler(Looper.getMainLooper()).postDelayed(this::finish, 1500);
    }

    /** Also takes a short wake lock that switches the screen on, for units where the activity flags are not enough. */
    @SuppressWarnings("deprecation")
    public static void wake(android.content.Context c) {
        try {
            PowerManager pm = c.getSystemService(PowerManager.class);
            PowerManager.WakeLock wl = pm.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP, "smt:wake");
            wl.acquire(3000);
        } catch (Exception ignored) {
        }
        c.startActivity(new android.content.Intent(c, WakeActivity.class).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
    }
}
