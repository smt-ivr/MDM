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
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;

/** Managing the device from the device itself, after the PIN. Every change applies at once. */
public class ManageActivity extends Activity {

    public static final String ACTION_CLOSE = "uk.smti.guard.CLOSE_MANAGE";
    private static final long IDLE_MS = 5 * 60_000;

    /** Set by the PIN screen; the activity only opens right after a correct PIN. */
    static long unlockedAt;

    private float dp;
    private FrameLayout body;
    private TextView tabApps, tabPolicy, tabKiosk;
    private View indApps, indPolicy, indKiosk;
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
        if (Build.VERSION.SDK_INT >= 21) getWindow().setStatusBarColor(Ui.PRIMARY);

        LinearLayout rootL = new LinearLayout(this);
        rootL.setOrientation(LinearLayout.VERTICAL);
        rootL.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        rootL.setBackgroundColor(Ui.BG);

        // Gradient top bar
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackground(Ui.gradient(this, Ui.PRIMARY_2, Ui.PRIMARY, 0));
        bar.setElevation(px(3));
        bar.setPadding(px(18), px(16), px(18), px(16));
        TextView title = new TextView(this);
        title.setText("ניהול המכשיר");
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 21);
        title.setTypeface(Ui.medium());
        bar.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView done = new TextView(this);
        done.setText("סיום");
        done.setTypeface(Ui.medium());
        done.setGravity(Gravity.CENTER);
        done.setTextColor(Color.WHITE);
        done.setBackground(Ui.ripple(this, Ui.solid(this, 0x33FFFFFF, 99), 99, 0x55FFFFFF));
        done.setOnClickListener(v -> finish());
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(px(84), px(40));
        done.setLayoutParams(dl);
        bar.addView(done);
        rootL.addView(bar);

        // Segmented tabs
        LinearLayout tabs = new LinearLayout(this);
        tabs.setBackgroundColor(Ui.SURFACE);
        tabs.setElevation(px(2));
        LinearLayout tc1 = new LinearLayout(this), tc2 = new LinearLayout(this), tc3 = new LinearLayout(this);
        tc1.setOrientation(LinearLayout.VERTICAL);
        tc2.setOrientation(LinearLayout.VERTICAL);
        tc3.setOrientation(LinearLayout.VERTICAL);
        tabApps = tab("אפליקציות");
        tabPolicy = tab("הגבלות");
        tabKiosk = tab("קיוסק");
        indApps = tabIndicator();
        indPolicy = tabIndicator();
        indKiosk = tabIndicator();
        tc1.addView(tabApps);
        tc1.addView(indApps);
        tc2.addView(tabPolicy);
        tc2.addView(indPolicy);
        tc3.addView(tabKiosk);
        tc3.addView(indKiosk);
        tabs.addView(tc1, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        tabs.addView(tc2, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        tabs.addView(tc3, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        rootL.addView(tabs);
        tabApps.setOnClickListener(v -> showApps());
        tabPolicy.setOnClickListener(v -> showPolicy());
        tabKiosk.setOnClickListener(v -> showKiosk());

        body = new FrameLayout(this);
        rootL.addView(body, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        setContentView(rootL);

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
        select(0);
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(px(14), px(14), px(14), 0);

        EditText search = new EditText(this);
        search.setHint("חיפוש אפליקציה");
        search.setSingleLine();
        search.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        search.setText(query);
        search.setHintTextColor(0xFF9AA4B0);
        search.setBackground(Ui.stroked(this, Ui.SURFACE, Ui.LINE, 14));
        search.setPadding(px(16), px(12), px(16), px(12));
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
        chips.setPadding(0, px(10), 0, px(10));
        String[] names = {"עם אייקון", "חסומות וממתינות", "הכול"};
        List<TextView> cs = new ArrayList<>();
        for (int i = 0; i < names.length; i++) {
            TextView c = new TextView(this);
            c.setText(names[i]);
            c.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            c.setTypeface(Ui.medium());
            c.setPadding(px(16), px(8), px(16), px(8));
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
        lv.setClipToPadding(false);
        lv.setPadding(0, 0, 0, px(20));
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
        lt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        lt.setTextColor(Ui.MUTED);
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
                row.setBackground(Ui.stroked(ManageActivity.this, Ui.SURFACE, Ui.LINE, 16));
                row.setPadding(px(14), px(12), px(14), px(12));
                h.icon = new ImageView(ManageActivity.this);
                row.addView(h.icon, new LinearLayout.LayoutParams(px(42), px(42)));
                LinearLayout texts = new LinearLayout(ManageActivity.this);
                texts.setOrientation(LinearLayout.VERTICAL);
                texts.setPadding(px(14), 0, px(14), 0);
                h.label = new TextView(ManageActivity.this);
                h.label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
                h.label.setTextColor(Ui.INK);
                h.label.setTypeface(Ui.medium());
                h.label.setSingleLine();
                h.sub = new TextView(ManageActivity.this);
                h.sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
                h.sub.setSingleLine();
                texts.addView(h.label);
                texts.addView(h.sub);
                row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
                h.sw = new Switch(ManageActivity.this);
                row.addView(h.sw);
                FrameLayout wrap = new FrameLayout(ManageActivity.this);
                wrap.setPadding(0, px(4), 0, px(4));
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
            h.sub.setTextColor(allowed ? Ui.GREEN : "pending".equals(r.state) ? Ui.AMBER : Ui.RED);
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
        select(1);
        JSONObject p = Prefs.policy(this);
        if (p == null) p = new JSONObject();
        ScrollView sv = new ScrollView(this);
        sv.setClipToPadding(false);
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(px(14), px(4), px(14), px(24));
        sv.addView(l);
        LinearLayout card = null;
        Map<String, EditText> fields = new HashMap<>();
        for (String[] item : POLICY) {
            if (item[0].equals("#")) {
                l.addView(Ui.label(this, item[1]));
                card = new LinearLayout(this);
                card.setOrientation(LinearLayout.VERTICAL);
                card.setBackground(Ui.stroked(this, Ui.SURFACE, Ui.LINE, 18));
                card.setElevation(px(1.5f));
                card.setPadding(px(16), px(4), px(16), px(4));
                l.addView(card);
                continue;
            }
            if (item[0].startsWith("=")) {
                String key = item[0].substring(1);
                TextView t = new TextView(this);
                t.setText(item[1]);
                t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
                t.setTextColor(Ui.INK);
                t.setPadding(0, px(12), 0, px(6));
                card.addView(t);
                LinearLayout row = new LinearLayout(this);
                row.setGravity(Gravity.CENTER_VERTICAL);
                EditText e = new EditText(this);
                e.setSingleLine();
                e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
                e.setTextColor(Ui.INK);
                e.setTextDirection(View.TEXT_DIRECTION_LTR);
                e.setBackground(Ui.stroked(this, Ui.FIELD, Ui.LINE, 12));
                e.setPadding(px(12), px(10), px(12), px(10));
                e.setText(p.optString(key, ""));
                fields.put(key, e);
                row.addView(e, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
                TextView save = new TextView(this);
                save.setText("שמירה");
                save.setTypeface(Ui.medium());
                save.setGravity(Gravity.CENTER);
                save.setTextColor(Ui.PRIMARY);
                save.setBackground(Ui.ripple(this, Ui.solid(this, Ui.TONAL, 12), 12, 0x332F77BD));
                LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(px(74), px(42));
                sl.setMarginStart(px(8));
                save.setLayoutParams(sl);
                save.setOnClickListener(v -> {
                    Local.setPolicy(this, key, e.getText().toString().trim());
                    Toast.makeText(this, "נשמר", Toast.LENGTH_SHORT).show();
                });
                row.addView(save);
                LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rl.bottomMargin = px(8);
                card.addView(row, rl);
                continue;
            }
            String key = item[0];
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, px(10), 0, px(10));
            TextView t = new TextView(this);
            t.setText(item[1]);
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            t.setTextColor(Ui.INK);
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
        body.removeAllViews();
        body.addView(sv);
    }

    // ---------------- kiosk ----------------

    /** Kiosk feature keys shown as switches, with their defaults. */
    private static final String[][] KIOSK_FEATURES = {
            {"kiosk_status", "שורת סטטוס (שעה, סוללה)", "1"},
            {"kiosk_power", "תפריט כיבוי/הפעלה מחדש", "1"},
            {"kiosk_home", "כפתור בית", "0"},
            {"kiosk_recents", "כפתור אפליקציות אחרונות (דורש כפתור בית)", "0"},
            {"kiosk_notifications", "התראות (דורש כפתור בית)", "0"},
    };

    private void showKiosk() {
        select(2);
        JSONObject pp = Prefs.policy(this);
        final JSONObject p = pp == null ? new JSONObject() : pp;
        final Set<String> chosen = new HashSet<>(Owner.kioskApps(p));

        ScrollView sv = new ScrollView(this);
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(px(14), px(4), px(14), px(24));
        sv.addView(l);

        // Intro + current state
        l.addView(Ui.label(this, "מצב קיוסק"));
        LinearLayout intro = Ui.card(this);
        boolean on = !chosen.isEmpty();
        LinearLayout stateRow = new LinearLayout(this);
        stateRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView st = new TextView(this);
        st.setText(on ? "קיוסק פעיל · המכשיר מוגבל לאפליקציות שנבחרו" : "קיוסק כבוי");
        st.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        st.setTextColor(Ui.INK);
        stateRow.addView(st, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        stateRow.addView(Ui.badge(this, on ? "פעיל" : "כבוי", on ? Ui.GREEN : Ui.MUTED, on ? Ui.GREEN_BG : 0xFFEDEFF3));
        intro.addView(stateRow);
        TextView hint = Ui.text(this, "בחרו אילו אפליקציות יופיעו במסך הקיוסק. אפשר תמיד להיכנס לניהול המכשיר מתוך הקיוסק (עם קוד הניהול).", 13, false);
        hint.setTextColor(Ui.MUTED);
        hint.setPadding(0, px(8), 0, 0);
        intro.addView(hint);
        l.addView(intro);

        // Feature switches
        l.addView(Ui.label(this, "אפשרויות"));
        LinearLayout feat = Ui.card(this);
        feat.setPadding(px(16), px(4), px(16), px(4));
        final Map<String, Switch> switches = new HashMap<>();
        for (String[] f : KIOSK_FEATURES) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, px(10), 0, px(10));
            TextView t = new TextView(this);
            t.setText(f[1]);
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            t.setTextColor(Ui.INK);
            row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            Switch sw = new Switch(this);
            sw.setChecked(p.optBoolean(f[0], "1".equals(f[2])));
            switches.put(f[0], sw);
            row.addView(sw);
            feat.addView(row);
        }
        l.addView(feat);

        // App picker
        l.addView(Ui.label(this, "אפליקציות בקיוסק"));
        LinearLayout list = Ui.card(this);
        list.setPadding(px(10), px(4), px(10), px(4));
        List<Row> launchers = new ArrayList<>();
        for (Row r : rows) if (r.launcher) launchers.add(r);
        if (launchers.isEmpty()) {
            list.addView(Ui.text(this, "עדיין טוען אפליקציות… פתחו שוב בעוד רגע.", 14, false));
        }
        for (Row r : launchers) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(px(6), px(8), px(6), px(8));
            ImageView ic = new ImageView(this);
            if (r.icon != null) ic.setImageDrawable(r.icon);
            row.addView(ic, new LinearLayout.LayoutParams(px(36), px(36)));
            TextView t = new TextView(this);
            t.setText(r.label);
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            t.setTextColor(Ui.INK);
            t.setSingleLine();
            t.setPadding(px(12), 0, px(12), 0);
            row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            Switch sw = new Switch(this);
            sw.setChecked(chosen.contains(r.pkg));
            sw.setOnCheckedChangeListener((b, c) -> { if (c) chosen.add(r.pkg); else chosen.remove(r.pkg); });
            row.addView(sw);
            list.addView(row);
        }
        l.addView(list);

        // Save / disable
        TextView save = Ui.button(this, "שמירת הקיוסק", true);
        save.setOnClickListener(v -> {
            for (Map.Entry<String, Switch> e : switches.entrySet())
                Local.setPolicy(this, e.getKey(), e.getValue().isChecked());
            Local.setPolicy(this, "kiosk_apps", new JSONArray(chosen));
            Toast.makeText(this, chosen.isEmpty() ? "הקיוסק כובה" : "הקיוסק עודכן", Toast.LENGTH_SHORT).show();
            showKiosk();
        });
        l.addView(save);

        TextView off = Ui.button(this, "כיבוי הקיוסק", false);
        off.setOnClickListener(v -> {
            chosen.clear();
            Local.setPolicy(this, "kiosk_apps", new JSONArray());
            Toast.makeText(this, "הקיוסק כובה", Toast.LENGTH_SHORT).show();
            showKiosk();
        });
        l.addView(off);

        body.removeAllViews();
        body.addView(sv);
    }

    // ---------------- views ----------------

    private TextView tab(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, px(14), 0, px(12));
        t.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return t;
    }

    private View tabIndicator() {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(3)));
        return v;
    }

    /** which: 0 = apps, 1 = restrictions, 2 = kiosk. */
    private void select(int which) {
        TextView[] tabsArr = {tabApps, tabPolicy, tabKiosk};
        View[] indsArr = {indApps, indPolicy, indKiosk};
        for (int i = 0; i < tabsArr.length; i++) {
            boolean on = i == which;
            tabsArr[i].setTextColor(on ? Ui.PRIMARY : Ui.MUTED);
            tabsArr[i].setTypeface(on ? Ui.medium() : Typeface.DEFAULT);
            indsArr[i].setBackgroundColor(on ? Ui.PRIMARY : Color.TRANSPARENT);
        }
    }

    private void chip(TextView c, boolean on) {
        c.setBackground(on ? Ui.gradient(this, Ui.PRIMARY_2, Ui.PRIMARY, 99) : Ui.stroked(this, Ui.SURFACE, Ui.LINE, 99));
        c.setTextColor(on ? Color.WHITE : Ui.MUTED);
    }

    private int px(float v) {
        return Ui.px(this, v);
    }
}
