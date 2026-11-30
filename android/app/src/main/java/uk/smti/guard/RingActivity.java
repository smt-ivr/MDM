package uk.smti.guard;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.lang.ref.WeakReference;

/** Full screen while the "find device" ring plays: one big button stops it. */
public class RingActivity extends Activity {

    private static WeakReference<RingActivity> current;

    static void closeAll() {
        RingActivity a = current == null ? null : current.get();
        if (a != null) a.runOnUiThread(a::finish);
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        current = new WeakReference<>(this);
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        }
        float dp = getResources().getDisplayMetrics().density;
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setGravity(Gravity.CENTER);
        l.setBackgroundColor(0xFF10202F);
        TextView t = new TextView(this);
        t.setText("המכשיר מצלצל מממשק הניהול");
        t.setTextColor(Color.WHITE);
        t.setTextSize(20);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, 0, 0, (int) (24 * dp));
        l.addView(t);
        Button stop = new Button(this);
        stop.setText("עצור צלצול");
        stop.setTextSize(24);
        stop.setTextColor(Color.WHITE);
        stop.setAllCaps(false);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFFB3261E);
        bg.setCornerRadius(40 * dp);
        stop.setBackground(bg);
        stop.setOnClickListener(v -> {
            Controls.stopRing();
            finish();
        });
        l.addView(stop, new LinearLayout.LayoutParams((int) (260 * dp), (int) (90 * dp)));
        setContentView(l);
    }

    @Override
    public void onBackPressed() {
        Controls.stopRing();
        finish();
    }
}
