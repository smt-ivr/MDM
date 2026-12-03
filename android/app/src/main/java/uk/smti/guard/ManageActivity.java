package uk.smti.guard;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;

/** Managing the device from the device itself, after the PIN. Every change applies at once. */
public class ManageActivity extends Activity {

    public static final String ACTION_CLOSE = "uk.smti.guard.CLOSE_MANAGE";
    private static final int BLUE = 0xFF1F4E79;
    private static final long IDLE_MS = 5 * 60_000;

    /** Set by the PIN screen; the activity only opens right after a correct PIN. */
    static long unlockedAt;

    private float dp;
    private FrameLayout body;
    private TextView tabApps, tabPolicy;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable idle = this::finish;

    private final List<Row> rows = new ArrayList<>();
    private final List<Row> shown = new ArrayList<>();
    private String query = "";
    private int filter = 0; // 0 = with icon, 1 = blocked, 2 = all
    private Adapter adapter;
    private boolean loading = true;
    private View loadingView;

    private final BroadcastReceiver close = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            finish();
        }
    };

    static final class Row {
        String pkg, label;
        boolean system, launcher;
        Drawable icon;
        String state;
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (System.currentTimeMillis() - unlockedAt > 15_000 || !Local.allowed(this)) {
            finish();
            return;
        }
        unlockedAt = 0;
        dp = getResources().getDisplayMetrics().density;

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setBackgroundColor(0xFFF4F6F9);

        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(BLUE);
        bar.setPadding(px(16), px(12), px(16), px(12));
        TextView title = new TextView(this);
        title.setText("ניהול המכשיר");
        title.setTextColor(Color.WHITE);
        title.setTextSize(20);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        bar.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        Button done = new Button(this);
        done.setText("סיום");
        done.setAllCaps(false);
        done.setTextColor(BLUE);
        done.setBackground(round(Color.WHITE, 8));
        done.setOnClickListener(v -> finish());
        bar.addView(done, new LinearLayout.LayoutParams(px(90), px(42)));
        root.addView(bar);

        LinearLayout tabs = new LinearLayout(this);
        tabs.setBackgroundColor(Color.WHITE);
        tabApps = tab("אפליקציות");
        tabPolicy = tab("הגבלות");
        tabs.addView(tabApps, new LinearLayout.LayoutParams(0, px(50), 1));
        tabs.addView(tabPolicy, new LinearLayout.LayoutParams(0, px(50), 1));
        root.addView(tabs);
        tabApps.setOnClickListener(v -> showApps());
        tabPolicy.setOnClickListener(v -> showPolicy());

        body = new FrameLayout(this);
        root.addView(body, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        setContentView(root);

        IntentFilter f = new IntentFilter(ACTION_CLOSE);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(close, f, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(close, f);
        showApps();
        loadApps();
    }

    @Override
    protected void onResume() {
        super.onResume();
        touch();
    }

    @Override
    public void onUserInteraction() {
        touch();
    }

    @Override
    protected void onStop() {
        super.onStop();
        // Leaving the screen ends the session; the PIN is needed again.
        if (!isChangingConfigurations()) finish();
    }

    @Override
    protected void onDestroy() {
        main.removeCallbacks(idle);
        try {
            unregisterReceiver(close);
        } catch (Exception ignored) {
        }
        super.onDestroy();
    }

    private void touch() {
        main.removeCallbacks(idle);
        main.postDelayed(idle, IDLE_MS);
    }

    // ---------------- apps ----------------

    private void loadApps() {
        Executors.newSingleThreadExecutor().execute(() -> {
            PackageManager pm = getPackageManager();
            Set<String> launcher = Apps.launcherPackages(this);
            JSONObject p = Prefs.policy(this);
            List<Row> list = new ArrayList<>();
            for (ApplicationInfo ai : Apps.all(this)) {
                if (ai.packageName.equals(getPackageName())) continue;
                Row r = new Row();
                r.pkg = ai.packageName;
                CharSequence l = ai.loadLabel(pm);
                r.label = l == null ? ai.packageName : l.toString();
                r.system = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                r.launcher = launcher.contains(ai.packageName) || !r.system;
                r.state = Local.appState(p, r.pkg);
                list.add(r);
            }
            Collections.sort(list, (a, b) -> a.label.compareToIgnoreCase(b.label));
            main.post(() -> {
                rows.clear();
                rows.addAll(list);
                loading = false;
                showLoading(false);
                refilter();
            });
            // Icons after the list is already on screen (the slow part).
            int n = 0;
            for (Row r : list) {
                try {
                    r.icon = pm.getApplicationIcon(r.pkg);
                } catch (Exception ignored) {
                }
                if (++n % 15 == 0) main.post(() -> {
                    if (adapter != null) adapter.notifyDataSetChanged();
                });
            }
            main.post(() -> {
                if (adapter != null) adapter.notifyDataSetChanged();
            });
        });
    }

    private void showApps() {
        select(tabApps, tabPolicy);
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(px(12), px(10), px(12), 0);

        EditText search = new EditText(this);
        search.setHint("חיפוש אפליקציה");
        search.setSingleLine();
        search.setText(query);
        search.setBackground(round(Color.WHITE, 10));
        search.setPadding(px(14), px(10), px(14), px(10));
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            public void onTextChanged(CharSequence s, int a, int b, int c) {
                query = s.toString().trim().toLowerCase();
                refilter();
            }

            public void afterTextChanged(Editable s) {
            }
        });
        l.addView(search);

        LinearLayout chips = new LinearLayout(this);
        chips.setPadding(0, px(8), 0, px(8));
        String[] names = {"עם אייקון", "חסומות וממתינות", "הכול"};
        List<TextView> cs = new ArrayList<>();
        for (int i = 0; i < names.length; i++) {
            TextView c = new TextView(this);
            c.setText(names[i]);
            c.setTextSize(14);
            c.setPadding(px(14), px(6), px(14), px(6));
            final int idx = i;
            c.setOnClickListener(v -> {
                filter = idx;
                for (int j = 0; j < cs.size(); j++) chip(cs.get(j), j == filter);
                refilter();
            });
            cs.add(c);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMarginEnd(px(8));
            chips.addView(c, lp);
            chip(c, i == filter);
        }
        l.addView(chips);

        FrameLayout listBox = new FrameLayout(this);
        ListView lv = new ListView(this);
        lv.setDivider(null);
        adapter = new Adapter();
        lv.setAdapter(adapter);
        listBox.addView(lv);
        LinearLayout ld = new LinearLayout(this);
        ld.setOrientation(LinearLayout.VERTICAL);
        ld.setGravity(Gravity.CENTER);
        android.widget.ProgressBar pb = new android.widget.ProgressBar(this);
        ld.addView(pb);
        TextView lt = new TextView(this);
        lt.setText("טוען אפליקציות…");
        lt.setTextSize(16);
        lt.setPadding(0, px(12), 0, 0);
        ld.addView(lt);
        listBox.addView(ld, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        loadingView = ld;
        showLoading(loading);
        l.addView(listBox, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        body.removeAllViews();
        body.addView(l);
        refilter();
    }

    private void showLoading(boolean on) {
        if (loadingView != null) loadingView.setVisibility(on ? View.VISIBLE : View.GONE);
    }

    private void refilter() {
        shown.clear();
        for (Row r : rows) {
            if (filter == 0 && !r.launcher) continue;
            if (filter == 1 && "allowed".equals(r.state)) continue;
            if (!query.isEmpty() && !r.label.toLowerCase().contains(query) && !r.pkg.contains(query)) continue;
            shown.add(r);
        }
        if (adapter != null) adapter.notifyDataSetChanged();
    }

    private final class Adapter extends BaseAdapter {
        @Override
        public int getCount() {
            return shown.size();
        }

        @Override
        public Object getItem(int i) {
            return shown.get(i);
        }

        @Override
        public long getItemId(int i) {
            return i;
        }

        @Override
        public View getView(int i, View v, ViewGroup parent) {
            Holder h;
            if (v == null) {
                h = new Holder();
                LinearLayout row = new LinearLayout(ManageActivity.this);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setBackground(round(Color.WHITE, 10));
                row.setPadding(px(12), px(10), px(12), px(10));
                h.icon = new ImageView(ManageActivity.this);
                row.addView(h.icon, new LinearLayout.LayoutParams(px(40), px(40)));
                LinearLayout texts = new LinearLayout(ManageActivity.this);
                texts.setOrientation(LinearLayout.VERTICAL);
                texts.setPadding(px(12), 0, px(12), 0);
                h.label = new TextView(ManageActivity.this);
                h.label.setTextSize(16);
                h.label.setTextColor(0xFF1B1F24);
                h.label.setSingleLine();
                h.sub = new TextView(ManageActivity.this);
                h.sub.setTextSize(12);
                h.sub.setSingleLine();
                texts.addView(h.label);
                texts.addView(h.sub);
                row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
                h.sw = new Switch(ManageActivity.this);
                row.addView(h.sw);
                FrameLayout wrap = new FrameLayout(ManageActivity.this);
                wrap.setPadding(0, px(3), 0, px(3));
                wrap.addView(row);
                v = wrap;
                v.setTag(h);
            } else {
                h = (Holder) v.getTag();
            }
            Row r = shown.get(i);
            h.icon.setImageDrawable(r.icon);
            h.label.setText(r.label);
            boolean allowed = "allowed".equals(r.state);
            h.sub.setText(allowed ? "מותרת" : "pending".equals(r.state) ? "ממתינה לאישור (מוסתרת)" : "חסומה");
            h.sub.setTextColor(allowed ? 0xFF1E7B34 : "pending".equals(r.state) ? 0xFFB26A00 : 0xFFB3261E);
            h.sw.setOnCheckedChangeListener(null);
            h.sw.setChecked(allowed);
            h.sw.setOnCheckedChangeListener((btn, on) -> {
                r.state = on ? "allowed" : "blocked";
                Local.setApp(ManageActivity.this, r.pkg, r.label, on);
                Toast.makeText(ManageActivity.this, (on ? "הותרה: " : "נחסמה: ") + r.label, Toast.LENGTH_SHORT).show();
                notifyDataSetChanged();
            });
            return v;
        }
    }

    static final class Holder {
        ImageView icon;
        TextView label, sub;
        Switch sw;
    }

    // ---------------- restrictions ----------------

    /** key, title (boolean switches); "#" starts a section; "=" marks a text field. */
    private static final String[][] POLICY = {
            {"#", "אפליקציות"},
            {"approve_new", "אפליקציה חדשה חסומה עד אישור"},
            {"block_unknown_sources", "חסימת התקנת קובצי APK"},
            {"block_uninstall", "חסימת הסרת אפליקציות"},
            {"block_apps_control", "חסימת עצירה/ניקוי נתונים של אפליקציות"},
            {"#", "מערכת"},
            {"no_lock_screen", "בלי מסך נעילה"},
            {"block_dev", "חסימת אפשרויות מפתחים"},
            {"block_reset", "חסימת איפוס יצרן"},
            {"block_safe_boot", "חסימת מצב בטוח"},
            {"block_add_user", "חסימת הוספת משתמשים"},
            {"block_network_reset", "חסימת איפוס הגדרות רשת"},
            {"block_date_time", "חסימת שינוי תאריך ושעה"},
            {"block_locale", "חסימת שינוי שפה"},
            {"block_status_bar", "חסימת שורת ההתראות"},
            {"#", "Wi‑Fi ורשת"},
            {"=wifi_allowed", "רק רשתות Wi‑Fi אלו (מופרדות בפסיק)"},
            {"block_add_wifi", "חסימת הוספת רשתות"},
            {"block_wifi_config", "חסימת שינוי הגדרות Wi‑Fi"},
            {"block_wifi_toggle", "חסימת הדלקה/כיבוי Wi‑Fi"},
            {"block_tethering", "חסימת נקודה חמה"},
            {"block_mobile_config", "חסימת הגדרות סלולר"},
            {"block_airplane", "חסימת מצב טיסה"},
            {"#", "סינון"},
            {"=private_dns", "DNS מסנן (ריק = ללא)"},
            {"vpn_lockdown", "בלי אינטרנט בלי ה‑VPN"},
            {"block_vpn_config", "חסימת שינוי VPN"},
            {"#", "חומרה"},
            {"block_bluetooth", "חסימת בלוטות'"},
            {"block_bt_sharing", "חסימת שיתוף בבלוטות'"},
            {"block_usb_media", "חסימת דיסק‑און‑קי וכרטיסי זיכרון"},
            {"block_usb_file", "חסימת העברת קבצים ב‑USB"},
            {"block_camera", "חסימת מצלמה"},
            {"block_screenshot", "חסימת צילומי מסך"},
            {"block_volume", "חסימת שינוי עוצמה"},
            {"block_brightness", "חסימת שינוי בהירות"},
            {"block_sms", "חסימת SMS"},
            {"block_calls", "חסימת שיחות יוצאות"},
            {"#", "מיקום"},
            {"track_location", "מעקב מיקום"},
            {"block_location_config", "חסימת כיבוי מיקום"},
    };

    private void showPolicy() {
        select(tabPolicy, tabApps);
        JSONObject p = Prefs.policy(this);
        if (p == null) p = new JSONObject();
        ScrollView sv = new ScrollView(this);
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(px(12), px(6), px(12), px(20));
        sv.addView(l);
        LinearLayout card = null;
        Map<String, EditText> fields = new HashMap<>();
        for (String[] item : POLICY) {
            if (item[0].equals("#")) {
                TextView sec = new TextView(this);
                sec.setText(item[1]);
                sec.setTextColor(BLUE);
                sec.setTypeface(Typeface.DEFAULT_BOLD);
                sec.setPadding(px(4), px(16), px(4), px(6));
                l.addView(sec);
                card = new LinearLayout(this);
                card.setOrientation(LinearLayout.VERTICAL);
                card.setBackground(round(Color.WHITE, 12));
                card.setPadding(px(14), px(4), px(14), px(4));
                l.addView(card);
                continue;
            }
            if (item[0].startsWith("=")) {
                String key = item[0].substring(1);
                TextView t = new TextView(this);
                t.setText(item[1]);
                t.setTextSize(15);
                t.setTextColor(0xFF1B1F24);
                t.setPadding(0, px(10), 0, px(4));
                card.addView(t);
                LinearLayout row = new LinearLayout(this);
                EditText e = new EditText(this);
                e.setSingleLine();
                e.setTextDirection(View.TEXT_DIRECTION_LTR);
                e.setText(p.optString(key, ""));
                fields.put(key, e);
                row.addView(e, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
                Button save = new Button(this);
                save.setText("שמירה");
                save.setAllCaps(false);
                save.setOnClickListener(v -> {
                    Local.setPolicy(this, key, e.getText().toString().trim());
                    Toast.makeText(this, "נשמר", Toast.LENGTH_SHORT).show();
                });
                row.addView(save);
                card.addView(row);
                continue;
            }
            String key = item[0];
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, px(8), 0, px(8));
            TextView t = new TextView(this);
            t.setText(item[1]);
            t.setTextSize(15);
            t.setTextColor(0xFF1B1F24);
            row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            Switch sw = new Switch(this);
            sw.setChecked(p.optBoolean(key, false));
            sw.setOnCheckedChangeListener((btn, on) -> {
                Local.setPolicy(this, key, on);
                Toast.makeText(this, on ? "הופעל" : "בוטל", Toast.LENGTH_SHORT).show();
            });
            row.addView(sw);
            card.addView(row);
        }

        // Block Settings screens (guard mode) — full offline control, same as the panel.
        TextView sec = new TextView(this);
        sec.setText("חסימת מסכי הגדרות");
        sec.setTextColor(BLUE);
        sec.setTypeface(Typeface.DEFAULT_BOLD);
        sec.setPadding(px(4), px(16), px(4), px(6));
        l.addView(sec);
        LinearLayout scard = new LinearLayout(this);
        scard.setOrientation(LinearLayout.VERTICAL);
        scard.setBackground(round(Color.WHITE, 12));
        scard.setPadding(px(14), px(4), px(14), px(4));
        l.addView(scard);
        String[][] SB = {
                {"developer", "אפשרויות למפתחים"}, {"accessibility", "נגישות"}, {"device_admin", "מנהלי התקן"},
                {"apps", "ניהול אפליקציות"}, {"security", "אבטחה"}, {"unknown", "התקנת APK לא מוכר"},
                {"reset", "איפוס יצרן"}, {"accounts", "חשבונות"}, {"network", "רשת ו‑Wi‑Fi"}, {"all_settings", "כל ההגדרות"}
        };
        java.util.Set<String> blockedSet = new java.util.HashSet<>();
        org.json.JSONArray bs = p.optJSONArray("blocked_settings");
        if (bs != null) for (int i = 0; i < bs.length(); i++) blockedSet.add(bs.optString(i));
        for (String[] sb : SB) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, px(8), 0, px(8));
            TextView t = new TextView(this);
            t.setText(sb[1]);
            t.setTextSize(15);
            t.setTextColor(0xFF1B1F24);
            row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            Switch sw = new Switch(this);
            sw.setChecked(blockedSet.contains(sb[0]));
            sw.setOnCheckedChangeListener((btn, on) -> {
                java.util.Set<String> cur = new java.util.HashSet<>();
                org.json.JSONArray a = Prefs.policy(this) == null ? null : Prefs.policy(this).optJSONArray("blocked_settings");
                if (a != null) for (int i = 0; i < a.length(); i++) cur.add(a.optString(i));
                if (on) cur.add(sb[0]); else cur.remove(sb[0]);
                Local.setPolicy(this, "blocked_settings", new org.json.JSONArray(cur));
                Toast.makeText(this, on ? "נחסם" : "בוטל", Toast.LENGTH_SHORT).show();
            });
            row.addView(sw);
            scard.addView(row);
        }

        body.removeAllViews();
        body.addView(sv);
    }

    // ---------------- views ----------------

    private TextView tab(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(16);
        t.setGravity(Gravity.CENTER);
        return t;
    }

    private void select(TextView on, TextView off) {
        on.setTextColor(BLUE);
        on.setTypeface(Typeface.DEFAULT_BOLD);
        on.setBackground(underline(BLUE));
        off.setTextColor(0xFF5D6876);
        off.setTypeface(Typeface.DEFAULT);
        off.setBackground(underline(Color.WHITE));
    }

    private android.graphics.drawable.Drawable underline(int color) {
        GradientDrawable line = new GradientDrawable();
        line.setColor(color);
        android.graphics.drawable.LayerDrawable ld = new android.graphics.drawable.LayerDrawable(new Drawable[]{new android.graphics.drawable.ColorDrawable(Color.WHITE), line});
        ld.setLayerInset(1, 0, px(47), 0, 0);
        return ld;
    }

    private void chip(TextView c, boolean on) {
        c.setBackground(round(on ? BLUE : Color.WHITE, 99));
        c.setTextColor(on ? Color.WHITE : 0xFF5D6876);
    }

    private GradientDrawable round(int color, int r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(px(r));
        return g;
    }

    private int px(int v) {
        return (int) (v * dp);
    }
}
