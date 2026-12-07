package uk.smti.guard;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Home screen of kiosk mode: pinned to the screen (lock task) and shows only the allowed apps,
 * in the app's own light design. The management app is always reachable from here (lock‑task
 * allow‑listed) through a discreet button, and opening it is still protected by the manager PIN.
 * With a single allowed app, it opens that app and brings it back whenever it is closed.
 */
public class KioskActivity extends Activity {

    private final Handler main = new Handler(Looper.getMainLooper());

    @Override
    protected void onResume() {
        super.onResume();
        if (Build.VERSION.SDK_INT >= 21) getWindow().setStatusBarColor(Ui.PRIMARY);
        JSONArray apps = apps();
        if (apps.length() == 0) {
            finish();
            return;
        }
        try {
            ActivityManager am = getSystemService(ActivityManager.class);
            if (am.getLockTaskModeState() == ActivityManager.LOCK_TASK_MODE_NONE) startLockTask();
        } catch (Exception ignored) {
        }
        // Always show the kiosk home (even for a single app) so the "ניהול" button is reachable
        // and the device never gets stuck inside one app with no way back to management.
        showGrid(apps);
    }

    private JSONArray apps() {
        JSONObject p = Prefs.policy(this);
        JSONArray a = p == null ? null : p.optJSONArray("kiosk_apps");
        return a == null ? new JSONArray() : a;
    }

    private void open(String pkg) {
        Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
        if (i != null) {
            try {
                startActivity(i);
            } catch (Exception ignored) {
            }
        }
    }

    /** The management app is lock‑task allow‑listed, so it opens without leaving kiosk; the PIN still guards it. */
    private void openManage() {
        try {
            startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP));
        } catch (Exception ignored) {
        }
    }

    private int px(float v) {
        return Ui.px(this, v);
    }

    /** A small top bar: brand on one side, a discreet "ניהול" button on the other. */
    private LinearLayout topBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackground(Ui.gradient(this, Ui.PRIMARY_2, Ui.PRIMARY, 0));
        bar.setElevation(px(3));
        bar.setPadding(px(16), px(14), px(16), px(14));
        bar.addView(Ui.logoChip(this, 34));
        TextView title = new TextView(this);
        title.setText("SMT MDM");
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        title.setTypeface(Ui.medium());
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        tl.setMarginStart(px(10));
        bar.addView(title, tl);
        TextView manage = new TextView(this);
        manage.setText("ניהול");
        manage.setTypeface(Ui.medium());
        manage.setGravity(Gravity.CENTER);
        manage.setTextColor(Color.WHITE);
        manage.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        manage.setBackground(Ui.ripple(this, Ui.solid(this, 0x33FFFFFF, 99), 99, 0x55FFFFFF));
        manage.setOnClickListener(v -> openManage());
        bar.addView(manage, new LinearLayout.LayoutParams(px(72), px(38)));
        return bar;
    }

    private void showMessage(String s) {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setBackgroundColor(Ui.BG);
        root.addView(topBar());
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        t.setGravity(Gravity.CENTER);
        t.setTextColor(Ui.MUTED);
        root.addView(t, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        setContentView(root);
    }

    private void showGrid(JSONArray apps) {
        float dp = getResources().getDisplayMetrics().density;
        PackageManager pm = getPackageManager();

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setBackgroundColor(Ui.BG);
        root.addView(topBar());

        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        GridLayout g = new GridLayout(this);
        g.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        int cols = Math.max(3, (int) (getResources().getDisplayMetrics().widthPixels / (120 * dp)));
        g.setColumnCount(cols);
        g.setPadding((int) (12 * dp), (int) (16 * dp), (int) (12 * dp), (int) (24 * dp));
        for (int i = 0; i < apps.length(); i++) {
            String pkg = apps.optString(i);
            try {
                LinearLayout cell = new LinearLayout(this);
                cell.setOrientation(LinearLayout.VERTICAL);
                cell.setGravity(Gravity.CENTER);
                cell.setBackground(Ui.ripple(this, Ui.stroked(this, Ui.SURFACE, Ui.LINE, 16), 16, 0x332F5BD3));
                cell.setElevation((int) (1.5f * dp));
                cell.setPadding((int) (8 * dp), (int) (14 * dp), (int) (8 * dp), (int) (12 * dp));
                ImageView ic = new ImageView(this);
                ic.setImageDrawable(pm.getApplicationIcon(pkg));
                cell.addView(ic, new LinearLayout.LayoutParams((int) (60 * dp), (int) (60 * dp)));
                TextView t = new TextView(this);
                t.setText(pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)));
                t.setTextColor(Ui.INK);
                t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
                t.setGravity(Gravity.CENTER);
                t.setMaxLines(2);
                LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                tl.topMargin = (int) (8 * dp);
                cell.addView(t, tl);
                cell.setOnClickListener(v -> open(pkg));
                GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
                lp.width = (int) (108 * dp);
                lp.setMargins((int) (6 * dp), (int) (6 * dp), (int) (6 * dp), (int) (6 * dp));
                g.addView(cell, lp);
            } catch (Exception ignored) {
                // app not installed
            }
        }
        sv.addView(g);
        root.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        setContentView(root);
    }

    @Override
    public void onBackPressed() {
        // stays on the kiosk screen
    }
}
