package uk.smti.guard;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.text.DateFormat;
import java.util.Date;

public class MainActivity extends Activity {

    public static final String ACTION_REFRESH = "uk.smti.guard.REFRESH";
    private static final int BLUE = 0xFF1F4E79;

    private LinearLayout root;
    private float dp;

    private final BroadcastReceiver refresh = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            render();
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        dp = getResources().getDisplayMetrics().density;
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(0xFFF4F6F9);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        int p = px(20);
        root.setPadding(p, p, p, p);
        sv.addView(root);
        setContentView(sv);
    }

    @Override
    protected void onResume() {
        super.onResume();
        IntentFilter f = new IntentFilter(ACTION_REFRESH);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(refresh, f, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(refresh, f);
        if (Owner.isOwner(this)) AgentService.start(this);
        render();
    }

    @Override
    protected void onPause() {
        super.onPause();
        try {
            unregisterReceiver(refresh);
        } catch (Exception ignored) {
        }
    }

    private void render() {
        root.removeAllViews();
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(0, px(4), 0, px(8));
        android.widget.ImageView logo = new android.widget.ImageView(this);
        logo.setImageResource(R.drawable.smt_logo);
        head.addView(logo, new LinearLayout.LayoutParams(px(44), px(44)));
        LinearLayout ht = new LinearLayout(this);
        ht.setOrientation(LinearLayout.VERTICAL);
        ht.setPadding(px(10), 0, 0, 0);
        TextView title = text("SMT MDM", 24, true);
        title.setTextColor(BLUE);
        title.setPadding(0, 0, 0, 0);
        TextView dev = text("פותח על ידי שימי טרייטל", 12, false);
        dev.setTextColor(0xFF5D6876);
        dev.setPadding(0, 0, 0, 0);
        ht.addView(title);
        ht.addView(dev);
        head.addView(ht);
        root.addView(head);
        if (Owner.isOwner(this)) renderManaged();
        else if ("1".equals(Prefs.get(this, "guard"))) renderGuard();
        else renderSetup();
    }

    // ---------------- before activation ----------------

    private void renderSetup() {
        root.addView(text("הפעלת ניהול המכשיר", 18, true));

        if (Build.VERSION.SDK_INT < 30) {
            root.addView(card(text("בגרסת האנדרואיד הזו אין ניפוי באגים אלחוטי, ולכן צריך מחשב. חבר את המכשיר למחשב בכבל והרץ:\n\n"
                    + "adb shell dpm set-device-owner " + getPackageName() + "/.AdminReceiver", 15, false)));
            return;
        }

        LinearLayout c1 = cardBox();
        c1.addView(text("שם המכשיר", 15, true));
        EditText name = new EditText(this);
        String saved = Prefs.get(this, "name");
        name.setText(saved == null ? Build.MODEL : saved);
        name.setSingleLine();
        c1.addView(name);
        c1.addView(text("קוד סוכן (אם קיבלת)", 15, true));
        EditText enroll = new EditText(this);
        enroll.setHint("לא חובה");
        String savedEnroll = Prefs.get(this, "enroll");
        if (savedEnroll != null) enroll.setText(savedEnroll);
        enroll.setSingleLine();
        enroll.setAllCaps(true);
        c1.addView(enroll);
        root.addView(c1);

        root.addView(card(text(
                "1. חבר את המכשיר ל-Wi-Fi (גם נקודה חמה מהטלפון בלי אינטרנט מספיקה).\n\n"
                        + "2. הפעל אפשרויות מפתחים. ב-ZETA: הגדרות ← הגדרות מפעל ← הגדרות מפתח, והקלד 7890 ואחריו השעה הנוכחית (למשל בשעה 21: ‎789021‎). במכשיר רגיל: הגדרות ← מידע על המכשיר ← 7 הקשות על \"מספר Build\".\n\n"
                        + "3. מחק משתמשים נוספים ופרופיל אורח אם יש. את החשבונות לא צריך למחוק: האפליקציה מסתירה אותם לרגע ומחזירה.\n\n"
                        + "4. לחץ \"התחל\". במסך שייפתח הפעל \"ניפוי באגים אלחוטי\", היכנס אליו ולחץ \"התאמת מכשיר באמצעות קוד\".\n\n"
                        + "5. הקלד את הקוד בן 6 הספרות בהתראה של SMT MDM (משוך את שורת ההתראות למטה), או בשדה למטה אם המסך מפוצל.",
                15, false)));

        Button start = button("התחל", true);
        start.setOnClickListener(v -> {
            Prefs.put(this, "name", name.getText().toString().trim());
            saveEnroll(enroll);
            ActivationService.begin(this);
            try {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (Exception e) {
                Toast.makeText(this, "פתח את אפשרויות המפתחים ידנית", Toast.LENGTH_LONG).show();
            }
        });
        root.addView(start);

        LinearLayout c2 = cardBox();
        c2.addView(text("קוד התאמה", 15, true));
        EditText code = new EditText(this);
        code.setInputType(InputType.TYPE_CLASS_NUMBER);
        code.setHint("6 ספרות");
        c2.addView(code);
        Button send = button("שלח קוד", false);
        send.setOnClickListener(v -> {
            Prefs.put(this, "name", name.getText().toString().trim());
            saveEnroll(enroll);
            ActivationService.sendCode(this, code.getText().toString());
        });
        c2.addView(send);
        root.addView(c2);

        // Guard mode: for devices where Device Owner cannot be set (e.g. Qin J36). No ADB, no root.
        LinearLayout gc = cardBox();
        gc.addView(text("מצב שומר — בלי הרשאת ניהול מלאה", 15, true));
        gc.addView(text("למכשירים שאי אפשר להפעיל בהם מצב מפתחים. החסימה עובדת דרך שירות נגישות + הרשאת ניהול רגילה. בלי מחשב ובלי רוט.", 13, false));
        Button guardBtn = button("הפעלת מצב שומר", true);
        guardBtn.setOnClickListener(v -> {
            Prefs.put(this, "name", name.getText().toString().trim());
            saveEnroll(enroll);
            Prefs.put(this, "guard", "1");
            AgentService.start(this);
            render();
        });
        gc.addView(guardBtn);
        root.addView(gc);

        // Root path: for devices where developer options won't enable (e.g. some Xiaomi). One tap, no ADB.
        LinearLayout c3 = cardBox();
        c3.addView(text("יש רוט? הפעלה בלחיצה אחת", 15, true));
        c3.addView(text("אם המכשיר עם root (Magisk), אין צורך במצב מפתחים או ניפוי באגים.", 13, false));
        Button rootBtn = button("הפעלה עם root", false);
        rootBtn.setOnClickListener(v -> {
            Prefs.put(this, "name", name.getText().toString().trim());
            saveEnroll(enroll);
            Prefs.put(this, "act_status", "מפעיל עם root…");
            render();
            new Thread(() -> {
                String err = RootActivation.activate(this, s -> Prefs.put(this, "act_status", s));
                Prefs.put(this, "act_status", err == null ? "ההפעלה הצליחה! המכשיר ממתין לאישור בממשק הניהול." : "שגיאה: " + err);
                runOnUiThread(this::render);
            }, "root-activate").start();
        });
        c3.addView(rootBtn);
        root.addView(c3);

        String st = Prefs.get(this, "act_status");
        if (st != null) {
            TextView s = text(st, 16, true);
            s.setTextColor(st.startsWith("שגיאה") ? 0xFFB3261E : BLUE);
            root.addView(card(s));
        }
    }

    // ---------------- guard mode (no device owner) ----------------

    private void renderGuard() {
        boolean acc = RemoteAccess.enabled(this);
        boolean admin = AdminReceiver.isAdminActive(this);
        boolean ready = acc && admin;
        String status = Prefs.get(this, "status");
        boolean enforcing = ready && "active".equals(status);

        LinearLayout hero = cardBox();
        hero.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView st = text(enforcing ? "השמירה פעילה" : !"active".equals(status) ? "ממתין לאישור בממשק הניהול" : "ממתין להפעלת כל ההרשאות", 20, true);
        st.setTextColor(enforcing ? 0xFF1E7B34 : 0xFFB26A00);
        st.setGravity(Gravity.CENTER);
        hero.addView(st);
        hero.addView(cText(enforcing ? "חוסם לפי ההגדרות בממשק." : "החסימה תתחיל רק כשכל ההרשאות למטה דלוקות.", 0xFF5D6876));
        root.addView(hero);

        // Permission checklist — guard will not block until both are on.
        LinearLayout perm = cardBox();
        perm.addView(text("הרשאות נדרשות", 15, true));
        perm.addView(permRow("שירות נגישות", acc, () -> {
            try { startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
            catch (Exception e) { Toast.makeText(this, "פתח ידנית: הגדרות ← נגישות", Toast.LENGTH_LONG).show(); }
        }));
        perm.addView(permRow("הרשאת ניהול (Device Admin)", admin, () -> {
            try {
                Intent i = new Intent(android.app.admin.DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                        .putExtra(android.app.admin.DevicePolicyManager.EXTRA_DEVICE_ADMIN, AdminReceiver.component(this))
                        .putExtra(android.app.admin.DevicePolicyManager.EXTRA_ADD_EXPLANATION, "נדרש כדי לנעול את המכשיר ולמנוע הסרה של החסימה.");
                startActivity(i);
            } catch (Exception e) { Toast.makeText(this, "פתח ידנית: הגדרות ← אבטחה ← מנהלי התקן", Toast.LENGTH_LONG).show(); }
        }));
        // Firewall (per-app internet) works without full admin, but needs a one-time VPN approval.
        JSONObject gp = Prefs.policy(this);
        if (gp != null && gp.optBoolean("firewall", false)) {
            boolean vpnReady;
            try { vpnReady = android.net.VpnService.prepare(this) == null; } catch (Exception e) { vpnReady = false; }
            perm.addView(permRow("חומת אש (אישור VPN חד־פעמי)", vpnReady, () -> {
                try {
                    Intent vi = android.net.VpnService.prepare(this);
                    if (vi != null) startActivityForResult(vi, 8);
                    else { FirewallVpn.update(this, Prefs.policy(this)); render(); }
                } catch (Exception e) { Toast.makeText(this, "המכשיר לא מאפשר להפעיל VPN", Toast.LENGTH_LONG).show(); }
            }));
        }
        // Allow us to install updates ourselves (same permission the Files app has).
        if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
            perm.addView(permRow("אישור התקנת עדכונים", false, () -> {
                try {
                    startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            android.net.Uri.parse("package:" + getPackageName())).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (Exception e) {
                    Toast.makeText(this, "הגדרות ← אפליקציות ← גישה מיוחדת ← התקנת אפליקציות לא מוכרות ← SMT MDM", Toast.LENGTH_LONG).show();
                }
            }));
        }
        root.addView(perm);

        // Full on-device management (works offline), behind the PIN set in the panel.
        if (Local.allowed(this)) {
            Button manage = button("ניהול המכשיר", true);
            manage.setOnClickListener(v -> askPin());
            root.addView(manage);
        }

        Button sync = button("סנכרן עכשיו", false);
        sync.setOnClickListener(v -> { AgentService.syncSoon(this); Toast.makeText(this, "מסנכרן…", Toast.LENGTH_SHORT).show(); });
        root.addView(sync);

        Button contact = button("יצירת קשר עם המנהל", false);
        contact.setOnClickListener(v -> startActivity(new Intent(this, ContactActivity.class)));
        root.addView(contact);

        // Kiosk without device owner: make this app the home screen (shows only allowed apps).
        Button kiosk = button("הפוך למסך הבית (קיוסק)", false);
        kiosk.setOnClickListener(v -> {
            try {
                getPackageManager().setComponentEnabledSetting(new android.content.ComponentName(this, KioskActivity.class),
                        android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED, android.content.pm.PackageManager.DONT_KILL_APP);
            } catch (Exception ignored) {
            }
            try {
                startActivity(new Intent(Settings.ACTION_HOME_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                Toast.makeText(this, "בחר את SMT MDM כמסך הבית", Toast.LENGTH_LONG).show();
            } catch (Exception e) {
                Toast.makeText(this, "הגדר ידנית: הגדרות ← אפליקציות ← מסך בית", Toast.LENGTH_LONG).show();
            }
        });
        root.addView(kiosk);

        // Guard mode cannot update silently — offer to download+install the newest version (user confirms).
        String lu = Prefs.get(this, "last_update");
        if (lu != null) {
            try {
                JSONObject upd = new JSONObject(lu);
                if (upd.optInt("versionCode") > BuildConfigCompat.versionCode(this)) {
                    Button up = button("עדכון זמין — הורד והתקן", true);
                    up.setOnClickListener(v -> {
                        // Installing an APK needs the one-time "install unknown apps" permission for us.
                        if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
                            Toast.makeText(this, "כדי לעדכן, אשר ל-SMT MDM להתקין אפליקציות, ואז לחץ שוב", Toast.LENGTH_LONG).show();
                            try {
                                startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                        android.net.Uri.parse("package:" + getPackageName())).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                            } catch (Exception e) {
                                Toast.makeText(this, "הגדרות ← אפליקציות ← גישה מיוחדת ← התקנת אפליקציות לא מוכרות ← SMT MDM", Toast.LENGTH_LONG).show();
                            }
                            return;
                        }
                        Toast.makeText(this, "מוריד עדכון…", Toast.LENGTH_SHORT).show();
                        new Thread(() -> {
                            try {
                                java.io.File f = new java.io.File(getCacheDir(), "update.apk");
                                Net.download(this, upd.getString("path"), upd.optString("sha256", null), f);
                                Installer.install(this, f, 0, true);
                            } catch (Exception e) {
                                runOnUiThread(() -> Toast.makeText(this, "ההורדה נכשלה: " + e.getMessage(), Toast.LENGTH_LONG).show());
                            }
                        }, "guard-update").start();
                    });
                    root.addView(up);
                }
            } catch (Exception ignored) {
            }
        }

        // Always removable/manageable with the release code (works offline).
        TextView more = text("הסרה/שחרור עם קוד ›", 14, false);
        more.setTextColor(0xFF5D6876);
        more.setPadding(0, px(18), 0, px(6));
        root.addView(more);
        LinearLayout c = cardBox();
        c.setVisibility(View.GONE);
        more.setOnClickListener(v -> c.setVisibility(c.getVisibility() == View.GONE ? View.VISIBLE : View.GONE));
        c.addView(text("הקלד את קוד השחרור מממשק הניהול כדי לכבות את השמירה ולאפשר הסרה.", 13, false));
        EditText code = new EditText(this);
        code.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        code.setHint("קוד שחרור");
        c.addView(code);
        Button rel = button("כבה שמירה ואפשר הסרה", false);
        rel.setOnClickListener(v -> {
            JSONObject p = Prefs.policy(this);
            String want = p == null ? null : p.optString("releaseHash", null);
            String got = Net.sha256(Prefs.deviceId(this) + ":" + code.getText().toString().trim());
            if (want != null && want.equals(got)) {
                releaseGuard();
                Toast.makeText(this, "השמירה כבתה. אפשר להסיר את האפליקציה.", Toast.LENGTH_LONG).show();
                render();
            } else {
                Toast.makeText(this, "קוד שגוי", Toast.LENGTH_SHORT).show();
            }
        });
        c.addView(rel);
        root.addView(c);

        String err = Prefs.get(this, "last_error");
        if (err != null) {
            TextView e = text("שגיאה: " + err, 13, false);
            e.setTextColor(0xFFB3261E);
            root.addView(e);
        }
    }

    /** Turns guard off and removes device admin so the app can be uninstalled (offline, with the code). */
    private void releaseGuard() {
        Prefs.put(this, "guard", null);
        Prefs.put(this, "policy", null);
        Prefs.put(this, "token", null);
        try {
            android.app.admin.DevicePolicyManager dpm = getSystemService(android.app.admin.DevicePolicyManager.class);
            if (AdminReceiver.isAdminActive(this)) dpm.removeActiveAdmin(AdminReceiver.component(this));
        } catch (Exception ignored) {
        }
        AgentService.stop(this);
    }

    private TextView cText(String s, int color) {
        TextView t = text(s, 14, false);
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER);
        return t;
    }

    private View permRow(String label, boolean on, Runnable enable) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, px(8), 0, px(8));
        TextView dot = text(on ? "✓" : "✗", 18, true);
        dot.setTextColor(on ? 0xFF1E7B34 : 0xFFB3261E);
        dot.setPadding(0, 0, px(10), 0);
        row.addView(dot);
        TextView t = text(label, 15, false);
        row.addView(t, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        if (!on) {
            Button b = new Button(this);
            b.setText("הפעל");
            b.setAllCaps(false);
            b.setOnClickListener(v -> enable.run());
            row.addView(b);
        }
        return row;
    }

    // ---------------- managed ----------------

    private void renderManaged() {
        String status = Prefs.get(this, "status");
        String label;
        int color;
        if ("active".equals(status)) {
            label = "המכשיר מוגן ומנוהל";
            color = 0xFF1E7B34;
        } else if ("pending".equals(status)) {
            label = "ממתין לאישור בממשק הניהול";
            color = 0xFFB26A00;
        } else {
            label = "מתחבר לשרת…";
            color = Color.GRAY;
        }

        // Status card with the shield
        LinearLayout hero = cardBox();
        hero.setGravity(Gravity.CENTER_HORIZONTAL);
        android.widget.ImageView shield = new android.widget.ImageView(this);
        shield.setImageResource(R.drawable.ic_shield);
        hero.addView(shield, new LinearLayout.LayoutParams(px(84), px(84)));
        TextView st = text(label, 21, true);
        st.setTextColor(color);
        st.setGravity(Gravity.CENTER);
        hero.addView(st);
        String name = Prefs.get(this, "name");
        TextView nm = text(name == null ? Build.MODEL : name, 16, false);
        nm.setGravity(Gravity.CENTER);
        nm.setTextColor(0xFF5D6876);
        hero.addView(nm);
        root.addView(hero);

        // Details
        LinearLayout info = cardBox();
        long last = Prefs.getLong(this, "last_sync");
        info.addView(kv("סנכרון אחרון", last == 0 ? "עדיין לא" : DateFormat.getTimeInstance(DateFormat.SHORT).format(new Date(last))
                + " · " + DateFormat.getDateInstance(DateFormat.SHORT).format(new Date(last))));
        info.addView(kv("גרסה", BuildConfigCompat.versionName(this)));
        info.addView(kv("מזהה מכשיר", Prefs.deviceId(this).substring(0, 8)));
        String err = Prefs.get(this, "last_error");
        if (err != null) {
            TextView e = text("שגיאה אחרונה: " + err, 13, false);
            e.setTextColor(0xFFB3261E);
            info.addView(e);
        }
        root.addView(info);

        // Remote view needs the accessibility service, turned on once.
        JSONObject pol = Prefs.policy(this);
        if ("active".equals(status) && pol != null && pol.optBoolean("remote_screen", false) && !RemoteAccess.enabled(this)) {
            LinearLayout ra = cardBox();
            ra.addView(text("כדי שמנהל המכשיר יוכל לראות ולשלוט במסך מרחוק, צריך להפעיל פעם אחת את SMT MDM בהגדרות הנגישות.", 14, false));
            if (Build.VERSION.SDK_INT >= 33) {
                TextView hint = text("אם המתג אפור: הגדרות ← אפליקציות ← SMT MDM ← תפריט ⋮ ← \"אישור הגדרות מוגבלות\", ואז שוב.", 13, false);
                hint.setTextColor(0xFF5D6876);
                ra.addView(hint);
            }
            Button go = button("פתיחת הגדרות נגישות", false);
            go.setOnClickListener(v -> {
                try {
                    startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
                } catch (Exception ignored) {
                }
            });
            ra.addView(go);
            root.addView(ra);
        }

        // Usage access, given once, so the panel sees which apps were used.
        if ("active".equals(status) && !Usage.hasUsageAccess(this)) {
            LinearLayout ua = cardBox();
            ua.addView(text("כדי שמנהל המכשיר יראה אילו אפליקציות היו בשימוש, צריך לאשר פעם אחת גישה לנתוני שימוש.", 14, false));
            Button go = button("פתיחת הגדרת גישה לשימוש", false);
            go.setOnClickListener(v -> {
                try {
                    startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS));
                } catch (Exception e) {
                    Toast.makeText(this, "המכשיר לא מאפשר את זה", Toast.LENGTH_LONG).show();
                }
            });
            ua.addView(go);
            root.addView(ua);
        }

        // Dial codes as plain numbers need the call-redirection permission, given once.
        if (needsCallRole()) {
            LinearLayout cr = cardBox();
            cr.addView(text("כדי שקודי החיוג יעבדו גם כמספר רגיל (מקלידים את הקוד ולוחצים חיוג), צריך לאשר פעם אחת הרשאה.", 14, false));
            Button allow = button("אישור קודים בחיוג רגיל", false);
            allow.setOnClickListener(v -> {
                try {
                    android.app.role.RoleManager rm = getSystemService(android.app.role.RoleManager.class);
                    startActivityForResult(rm.createRequestRoleIntent(android.app.role.RoleManager.ROLE_CALL_REDIRECTION), 7);
                } catch (Exception e) {
                    Toast.makeText(this, "המכשיר לא מאפשר את זה", Toast.LENGTH_LONG).show();
                }
            });
            cr.addView(allow);
            root.addView(cr);
        }

        if (Local.allowed(this)) {
            Button manage = button("ניהול המכשיר", true);
            manage.setOnClickListener(v -> askPin());
            root.addView(manage);
        }

        Button sync = button("סנכרן עכשיו", !Local.allowed(this));
        sync.setOnClickListener(v -> {
            AgentService.syncSoon(this);
            Toast.makeText(this, "מסנכרן…", Toast.LENGTH_SHORT).show();
        });
        root.addView(sync);

        Button contact = button("יצירת קשר עם המנהל", false);
        contact.setOnClickListener(v -> startActivity(new Intent(this, ContactActivity.class)));
        root.addView(contact);

        // Release with the code shown in the admin panel (works without internet), folded away.
        TextView more = text("שחרור המכשיר עם קוד שחרור ›", 14, false);
        more.setTextColor(0xFF5D6876);
        more.setPadding(0, px(18), 0, px(6));
        root.addView(more);
        LinearLayout c = cardBox();
        c.setVisibility(View.GONE);
        more.setOnClickListener(v -> c.setVisibility(c.getVisibility() == View.GONE ? View.VISIBLE : View.GONE));
        EditText code = new EditText(this);
        code.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        code.setHint("קוד השחרור מממשק הניהול");
        c.addView(code);
        Button rel = button("שחרר", false);
        rel.setOnClickListener(v -> {
            JSONObject p = Prefs.policy(this);
            String want = p == null ? null : p.optString("releaseHash", null);
            String got = Net.sha256(Prefs.deviceId(this) + ":" + code.getText().toString().trim());
            if (want != null && want.equals(got)) {
                Owner.release(this);
                Toast.makeText(this, "המכשיר שוחרר. אפשר להסיר את האפליקציה.", Toast.LENGTH_LONG).show();
                render();
            } else {
                Toast.makeText(this, "קוד שגוי", Toast.LENGTH_SHORT).show();
            }
        });
        c.addView(rel);
        root.addView(c);
    }

    private boolean needsCallRole() {
        if (Build.VERSION.SDK_INT < 29) return false;
        JSONObject p = Prefs.policy(this);
        org.json.JSONArray g = p == null ? null : p.optJSONArray("dialCodes");
        if (g == null || g.length() == 0) return false;
        try {
            android.app.role.RoleManager rm = getSystemService(android.app.role.RoleManager.class);
            return rm.isRoleAvailable(android.app.role.RoleManager.ROLE_CALL_REDIRECTION)
                    && !rm.isRoleHeld(android.app.role.RoleManager.ROLE_CALL_REDIRECTION);
        } catch (Exception e) {
            return false;
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == 7) {
            Toast.makeText(this, res == RESULT_OK ? "קודים בחיוג רגיל הופעלו" : "ההרשאה לא אושרה", Toast.LENGTH_LONG).show();
            AgentService.syncSoon(this);
            render();
        } else if (req == 8) {
            if (res == RESULT_OK) FirewallVpn.update(this, Prefs.policy(this));
            Toast.makeText(this, res == RESULT_OK ? "חומת האש הופעלה" : "חומת האש לא אושרה", Toast.LENGTH_LONG).show();
            render();
        }
    }

    private void saveEnroll(EditText enroll) {
        String e = enroll.getText().toString().trim().toUpperCase().replaceAll("[^A-Z0-9]", "");
        Prefs.put(this, "enroll", e.isEmpty() ? null : e);
    }

    /** PIN for the on-device management screen. 5 wrong tries lock it for 5 minutes. */
    private void askPin() {
        long lockedUntil = Prefs.getLong(this, "pin_locked_until");
        if (System.currentTimeMillis() < lockedUntil) {
            Toast.makeText(this, "יותר מדי ניסיונות. נסה שוב בעוד כמה דקות.", Toast.LENGTH_LONG).show();
            return;
        }
        EditText pin = new EditText(this);
        pin.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        pin.setGravity(Gravity.CENTER);
        pin.setTextSize(24);
        LinearLayout wrap = new LinearLayout(this);
        wrap.setPadding(px(24), px(8), px(24), 0);
        wrap.addView(pin, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        android.app.AlertDialog d = new android.app.AlertDialog.Builder(this)
                .setTitle("קוד ניהול")
                .setView(wrap)
                .setPositiveButton("כניסה", (dlg, w) -> {
                    if (Local.checkPin(this, pin.getText().toString())) {
                        Prefs.putLong(this, "pin_fails", 0);
                        ManageActivity.unlockedAt = System.currentTimeMillis();
                        startActivity(new Intent(this, ManageActivity.class));
                    } else {
                        long fails = Prefs.getLong(this, "pin_fails") + 1;
                        Prefs.putLong(this, "pin_fails", fails);
                        if (fails >= 5) {
                            Prefs.putLong(this, "pin_fails", 0);
                            Prefs.putLong(this, "pin_locked_until", System.currentTimeMillis() + 5 * 60_000);
                        }
                        Toast.makeText(this, "קוד שגוי", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("ביטול", null)
                .create();
        d.show();
        pin.requestFocus();
    }

    private View kv(String k, String v) {
        LinearLayout row = new LinearLayout(this);
        row.setPadding(0, px(4), 0, px(4));
        TextView a = text(k, 15, false);
        a.setTextColor(0xFF5D6876);
        row.addView(a, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        TextView b = text(v, 15, true);
        row.addView(b);
        return row;
    }

    // ---------------- views ----------------

    private int px(int v) {
        return (int) (v * dp);
    }

    private TextView text(String s, int size, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(0xFF1B1F24);
        t.setGravity(Gravity.START);
        t.setTextDirection(View.TEXT_DIRECTION_RTL);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, px(6), 0, px(6));
        t.setLineSpacing(0, 1.15f);
        return t;
    }

    private LinearLayout cardBox() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.WHITE);
        bg.setCornerRadius(px(12));
        l.setBackground(bg);
        int p = px(16);
        l.setPadding(p, p, p, p);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, px(10), 0, 0);
        l.setLayoutParams(lp);
        return l;
    }

    private View card(View child) {
        LinearLayout l = cardBox();
        l.addView(child);
        return l;
    }

    private Button button(String s, boolean primary) {
        Button b = new Button(this);
        b.setText(s);
        b.setTextSize(17);
        b.setAllCaps(false);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(primary ? BLUE : 0xFFE3E8EF);
        bg.setCornerRadius(px(10));
        b.setBackground(bg);
        b.setTextColor(primary ? Color.WHITE : BLUE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, px(52));
        lp.setMargins(0, px(12), 0, 0);
        b.setLayoutParams(lp);
        return b;
    }
}
