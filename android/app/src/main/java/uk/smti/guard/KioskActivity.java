package uk.smti.guard;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.Toast;
import android.view.View;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Home screen of kiosk mode: pinned to the screen (lock task) and shows only the allowed apps.
 * With a single app, it opens that app and brings it back whenever it is closed.
 */
public class KioskActivity extends Activity {

    private final Handler main = new Handler(Looper.getMainLooper());

    @Override
    protected void onResume() {
        super.onResume();
        JSONArray apps = apps();
        // Lock-task pinning only works as Device Owner. In guard mode we are just the home launcher.
        if (Owner.isOwner(this)) {
            try {
                ActivityManager am = getSystemService(ActivityManager.class);
                if (am.getLockTaskModeState() == ActivityManager.LOCK_TASK_MODE_NONE) startLockTask();
            } catch (Exception ignored) {
            }
            if (apps.length() == 0) {
                finish();
                return;
            }
        }
        if (apps.length() == 1 && Owner.isOwner(this)) {
            main.postDelayed(() -> open(apps.optString(0)), 600);
            showMessage("פותח…");
        } else {
            showGrid(apps);
        }
    }

    private JSONArray apps() {
        JSONObject p = Prefs.policy(this);
        JSONArray a = p == null ? null : p.optJSONArray("kiosk_apps");
        if (a != null && a.length() > 0) return a;
        // Guard home mode with no explicit kiosk list: show the allowed apps (everything not blocked).
        JSONArray out = new JSONArray();
        try {
            java.util.Set<String> blocked = Guard.blockedSet(this, p == null ? new JSONObject() : p);
            for (String pkg : Apps.launcherPackages(this)) {
                if (pkg.equals(getPackageName())) continue;
                if (!blocked.contains(pkg)) out.put(pkg);
            }
        } catch (Exception ignored) {
        }
        return out;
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

    private void showMessage(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(20);
        t.setGravity(Gravity.CENTER);
        t.setBackgroundColor(0xFF10202F);
        t.setTextColor(Color.WHITE);
        setContentView(t);
    }

    private void showGrid(JSONArray apps) {
        float dp = getResources().getDisplayMetrics().density;
        PackageManager pm = getPackageManager();
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(0xFF10202F);
        GridLayout g = new GridLayout(this);
        int cols = Math.max(3, (int) (getResources().getDisplayMetrics().widthPixels / (130 * dp)));
        g.setColumnCount(cols);
        g.setPadding((int) (16 * dp), (int) (24 * dp), (int) (16 * dp), (int) (24 * dp));
        // Always a tile to open management — behind a code, so it can't be used to break out of the kiosk.
        g.addView(tile(dp, pm.getApplicationIcon(getApplicationInfo()), "SMT MDM", this::askCode));
        for (int i = 0; i < apps.length(); i++) {
            String pkg = apps.optString(i);
            try {
                g.addView(tile(dp, pm.getApplicationIcon(pkg),
                        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString(),
                        () -> open(pkg)));
            } catch (Exception ignored) {
                // app not installed
            }
        }
        sv.addView(g);
        setContentView(sv);
        sv.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }

    /** One app tile in the kiosk grid. */
    private View tile(float dp, android.graphics.drawable.Drawable icon, String label, Runnable onClick) {
        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        cell.setPadding((int) (8 * dp), (int) (12 * dp), (int) (8 * dp), (int) (12 * dp));
        ImageView ic = new ImageView(this);
        ic.setImageDrawable(icon);
        cell.addView(ic, new LinearLayout.LayoutParams((int) (64 * dp), (int) (64 * dp)));
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextColor(Color.WHITE);
        t.setGravity(Gravity.CENTER);
        t.setMaxLines(2);
        cell.addView(t);
        cell.setOnClickListener(v -> onClick.run());
        GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
        lp.width = (int) (120 * dp);
        cell.setLayoutParams(lp);
        return cell;
    }

    /** Opening management from the kiosk needs the management PIN, or the release code. */
    private void askCode() {
        float dp = getResources().getDisplayMetrics().density;
        EditText in = new EditText(this);
        in.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        in.setGravity(Gravity.CENTER);
        LinearLayout wrap = new LinearLayout(this);
        wrap.setPadding((int) (24 * dp), (int) (8 * dp), (int) (24 * dp), 0);
        wrap.addView(in, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        new AlertDialog.Builder(this)
                .setTitle("קוד ניהול")
                .setView(wrap)
                .setPositiveButton("כניסה", (d, w) -> {
                    String code = in.getText().toString().trim();
                    if (Local.checkPin(this, code)) {
                        ManageActivity.unlockedAt = System.currentTimeMillis();
                        try {
                            startActivity(new Intent(this, ManageActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                        } catch (Exception ignored) {
                        }
                        return;
                    }
                    JSONObject p = Prefs.policy(this);
                    String want = p == null ? null : p.optString("releaseHash", null);
                    String got = Net.sha256(Prefs.deviceId(this) + ":" + code);
                    if (want != null && want.equals(got)) {
                        try {
                            startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                        } catch (Exception ignored) {
                        }
                    } else {
                        Toast.makeText(this, "קוד שגוי", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("ביטול", null)
                .show();
        in.requestFocus();
    }

    @Override
    public void onBackPressed() {
        // stays on the kiosk screen
    }
}
