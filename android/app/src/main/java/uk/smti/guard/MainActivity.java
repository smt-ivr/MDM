package uk.smti.guard;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.text.DateFormat;
import java.util.Date;

public class MainActivity extends Activity {

    public static final String ACTION_REFRESH = "uk.smti.guard.REFRESH";

    private LinearLayout root;

    private final BroadcastReceiver refresh = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            render();
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (Build.VERSION.SDK_INT >= 21) {
            getWindow().setStatusBarColor(Ui.PRIMARY);
        }
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Ui.BG);
        sv.setFillViewport(true);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        int p = px(18);
        root.setPadding(p, px(14), p, px(26));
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

        // Header: logo tile + wordmark
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(px(2), px(6), px(2), px(6));

        head.addView(Ui.logoChip(this, 50));

        LinearLayout ht = new LinearLayout(this);
        ht.setOrientation(LinearLayout.VERTICAL);
        ht.setPadding(px(12), 0, 0, 0);
        TextView title = new TextView(this);
        title.setText("SMT MDM");
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 23);
        title.setTypeface(Ui.medium());
        title.setTextColor(Ui.PRIMARY);
        title.setLetterSpacing(0.02f);
        TextView dev = new TextView(this);
        dev.setText("פותח על ידי שימי טרייטל");
        dev.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        dev.setTextColor(Ui.MUTED);
        ht.addView(title);
        ht.addView(dev);
        head.addView(ht);
        root.addView(head);

        if (Owner.isOwner(this)) renderManaged();
        else renderSetup();
    }

    // ---------------- before activation ----------------

    private void renderSetup() {
        root.addView(Ui.label(this, "הפעלת ניהול המכשיר"));

        if (Build.VERSION.SDK_INT < 30) {
            LinearLayout c = Ui.card(this);
            c.addView(Ui.text(this, "בגרסת האנדרואיד הזו אין ניפוי באגים אלחוטי, ולכן צריך מחשב. חבר את המכשיר למחשב בכבל והרץ:\n\n"
                    + "adb shell dpm set-device-owner " + getPackageName() + "/.AdminReceiver", 15, false));
            root.addView(c);
            return;
        }

        LinearLayout c1 = Ui.card(this);
        c1.addView(Ui.text(this, "שם המכשיר", 15, true));
        EditText name = Ui.field(this);
        String saved = Prefs.get(this, "name");
        name.setText(saved == null ? Build.MODEL : saved);
        name.setSingleLine();
        c1.addView(name);
        TextView codeLbl = Ui.text(this, "קוד סוכן (אם קיבלת)", 15, true);
        codeLbl.setPadding(0, px(14), 0, 0);
        c1.addView(codeLbl);
        EditText enroll = Ui.field(this);
        enroll.setHint("לא חובה");
        String savedEnroll = Prefs.get(this, "enroll");
        if (savedEnroll != null) enroll.setText(savedEnroll);
        enroll.setSingleLine();
        enroll.setAllCaps(true);
        c1.addView(enroll);
        root.addView(c1);

        LinearLayout steps = Ui.card(this);
        steps.addView(Ui.text(this,
                "1. חבר את המכשיר ל-Wi-Fi (גם נקודה חמה מהטלפון בלי אינטרנט מספיקה).\n\n"
                        + "2. הפעל אפשרויות מפתחים. ב-ZETA: הגדרות ← הגדרות מפעל ← הגדרות מפתח, והקלד 7890 ואחריו השעה הנוכחית (למשל בשעה 21: ‎789021‎). במכשיר רגיל: הגדרות ← מידע על המכשיר ← 7 הקשות על \"מספר Build\".\n\n"
                        + "3. מחק משתמשים נוספים ופרופיל אורח אם יש. את החשבונות לא צריך למחוק: האפליקציה מסתירה אותם לרגע ומחזירה.\n\n"
                        + "4. לחץ \"התחל\". במסך שייפתח הפעל \"ניפוי באגים אלחוטי\", היכנס אליו ולחץ \"התאמת מכשיר באמצעות קוד\".\n\n"
                        + "5. הקלד את הקוד בן 6 הספרות בהתראה של SMT MDM (משוך את שורת ההתראות למטה), או בשדה למטה אם המסך מפוצל.",
                15, false));
        root.addView(steps);

        TextView start = Ui.button(this, "התחל", true);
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

        LinearLayout c2 = Ui.card(this);
        c2.addView(Ui.text(this, "קוד התאמה", 15, true));
        EditText code = Ui.field(this);
        code.setInputType(InputType.TYPE_CLASS_NUMBER);
        code.setHint("6 ספרות");
        c2.addView(code);
        TextView send = Ui.button(this, "שלח קוד", false);
        send.setOnClickListener(v -> {
            Prefs.put(this, "name", name.getText().toString().trim());
            saveEnroll(enroll);
            ActivationService.sendCode(this, code.getText().toString());
        });
        c2.addView(send);
        root.addView(c2);

        // Root path: one tap, no ADB.
        LinearLayout c3 = Ui.card(this);
        c3.addView(Ui.text(this, "יש רוט? הפעלה בלחיצה אחת", 15, true));
        c3.addView(Ui.text(this, "אם המכשיר עם root (Magisk), אין צורך במצב מפתחים או ניפוי באגים.", 13.5f, false));
        TextView rootBtn = Ui.button(this, "הפעלה עם root", false);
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
            boolean bad = st.startsWith("שגיאה");
            LinearLayout c = Ui.card(this);
            c.setBackground(Ui.stroked(this, bad ? Ui.RED_BG : Ui.TONAL, bad ? 0xFFE9BCBC : Ui.LINE, 20));
            TextView s = Ui.text(this, st, 16, true);
            s.setTextColor(bad ? Ui.RED : Ui.PRIMARY);
            c.addView(s);
            root.addView(c);
        }
    }

    // ---------------- managed ----------------

    private void renderManaged() {
        String status = Prefs.get(this, "status");
        String label;
        int fg, bg;
        if ("active".equals(status)) {
            label = "המכשיר מוגן ומנוהל";
            fg = Ui.GREEN;
            bg = Ui.GREEN_BG;
        } else if ("pending".equals(status)) {
            label = "ממתין לאישור בממשק הניהול";
            fg = Ui.AMBER;
            bg = Ui.AMBER_BG;
        } else {
            label = "מתחבר לשרת…";
            fg = Ui.MUTED;
            bg = 0xFFECEFF3;
        }

        // Compact status card — clean, like the website device header (no giant circle).
        LinearLayout statusCard = Ui.card(this);
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout tile = new LinearLayout(this);
        tile.setGravity(Gravity.CENTER);
        tile.setBackground(Ui.solid(this, Ui.PRIMARY, 13));
        int tp = px(10);
        tile.setPadding(tp, tp, tp, tp);
        ImageView shield = new ImageView(this);
        shield.setImageResource(R.drawable.ic_shield);
        shield.setColorFilter(Color.WHITE);
        tile.addView(shield, new LinearLayout.LayoutParams(px(24), px(24)));
        top.addView(tile, new LinearLayout.LayoutParams(px(48), px(48)));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(px(12), 0, px(12), 0);
        String name = Prefs.get(this, "name");
        TextView nm = new TextView(this);
        nm.setText(name == null ? Build.MODEL : name);
        nm.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        nm.setTypeface(Ui.medium());
        nm.setTextColor(Ui.INK);
        nm.setSingleLine();
        TextView sub = new TextView(this);
        sub.setText(Build.MANUFACTURER + " " + Build.MODEL + " · אנדרואיד " + Build.VERSION.RELEASE);
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        sub.setTextColor(Ui.MUTED);
        sub.setSingleLine();
        col.addView(nm);
        col.addView(sub);
        top.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        statusCard.addView(top);

        LinearLayout badgeRow = new LinearLayout(this);
        LinearLayout.LayoutParams brlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        brlp.topMargin = px(14);
        badgeRow.setLayoutParams(brlp);
        badgeRow.addView(Ui.badge(this, label, fg, bg));
        statusCard.addView(badgeRow);
        root.addView(statusCard);

        // Details
        LinearLayout info = Ui.card(this);
        long last = Prefs.getLong(this, "last_sync");
        info.addView(kv("סנכרון אחרון", last == 0 ? "עדיין לא" : DateFormat.getTimeInstance(DateFormat.SHORT).format(new Date(last))
                + " · " + DateFormat.getDateInstance(DateFormat.SHORT).format(new Date(last))));
        info.addView(divider());
        info.addView(kv("גרסה", BuildConfigCompat.versionName(this)));
        info.addView(divider());
        info.addView(kv("מזהה מכשיר", Prefs.deviceId(this).substring(0, 8)));
        String err = Prefs.get(this, "last_error");
        if (err != null) {
            TextView e = Ui.text(this, "שגיאה אחרונה: " + err, 13, false);
            e.setTextColor(Ui.RED);
            e.setPadding(0, px(8), 0, 0);
            info.addView(e);
        }
        root.addView(info);

        JSONObject pol = Prefs.policy(this);
        if ("active".equals(status) && pol != null && pol.optBoolean("remote_screen", false) && !RemoteAccess.enabled(this)) {
            LinearLayout ra = permCard("צפייה ושליטה מרחוק",
                    "כדי שמנהל המכשיר יוכל לראות ולשלוט במסך מרחוק, צריך להפעיל פעם אחת את SMT MDM בהגדרות הנגישות.");
            if (Build.VERSION.SDK_INT >= 33) {
                TextView hint = Ui.text(this, "אם המתג אפור: הגדרות ← אפליקציות ← SMT MDM ← תפריט ⋮ ← \"אישור הגדרות מוגבלות\", ואז שוב.", 12.5f, false);
                hint.setTextColor(Ui.MUTED);
                ra.addView(hint);
            }
            TextView go = Ui.button(this, "פתיחת הגדרות נגישות", false);
            go.setOnClickListener(v -> {
                try {
                    startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
                } catch (Exception ignored) {
                }
            });
            ra.addView(go);
            root.addView(ra);
        }

        if ("active".equals(status) && !Usage.hasUsageAccess(this)) {
            LinearLayout ua = permCard("גישה לנתוני שימוש",
                    "כדי שמנהל המכשיר יראה אילו אפליקציות היו בשימוש, צריך לאשר פעם אחת גישה לנתוני שימוש.");
            TextView go = Ui.button(this, "פתיחת הגדרת גישה לשימוש", false);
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

        if (needsCallRole()) {
            LinearLayout cr = permCard("קודי חיוג כמספר רגיל",
                    "כדי שקודי החיוג יעבדו גם כמספר רגיל (מקלידים את הקוד ולוחצים חיוג), צריך לאשר פעם אחת הרשאה.");
            TextView allow = Ui.button(this, "אישור קודים בחיוג רגיל", false);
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
            TextView manage = Ui.button(this, "ניהול המכשיר", true);
            manage.setOnClickListener(v -> askPin());
            root.addView(manage);
        }

        // The manager can turn off the user's ability to open the support chat.
        boolean canContact = pol == null || pol.optBoolean("allow_contact", true);

        // Secondary actions side by side, to keep the screen short.
        LinearLayout actionRow = new LinearLayout(this);
        TextView sync = Ui.button(this, "סנכרון", !Local.allowed(this));
        sync.setOnClickListener(v -> {
            AgentService.syncSoon(this);
            Toast.makeText(this, "מסנכרן…", Toast.LENGTH_SHORT).show();
        });
        LinearLayout.LayoutParams s1 = new LinearLayout.LayoutParams(0, px(52), 1);
        s1.topMargin = px(12);
        s1.setMarginEnd(canContact ? px(5) : 0);
        sync.setLayoutParams(s1);
        actionRow.addView(sync);

        if (canContact) {
            TextView contact = Ui.button(this, "צ'אט עם המנהל", false);
            contact.setOnClickListener(v -> startActivity(new Intent(this, ContactActivity.class)));
            LinearLayout.LayoutParams s2 = new LinearLayout.LayoutParams(0, px(52), 1);
            s2.topMargin = px(12);
            s2.setMarginStart(px(5));
            contact.setLayoutParams(s2);
            actionRow.addView(contact);
        }
        root.addView(actionRow);

        // Release with a release code, folded away.
        TextView more = new TextView(this);
        more.setText("שחרור המכשיר עם קוד שחרור ›");
        more.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        more.setTextColor(Ui.MUTED);
        more.setGravity(Gravity.CENTER);
        more.setPadding(0, px(22), 0, px(8));
        root.addView(more);
        LinearLayout c = Ui.card(this);
        c.setVisibility(View.GONE);
        more.setOnClickListener(v -> c.setVisibility(c.getVisibility() == View.GONE ? View.VISIBLE : View.GONE));
        EditText code = Ui.field(this);
        code.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        code.setHint("קוד השחרור מממשק הניהול");
        c.addView(code);
        TextView rel = Ui.button(this, "שחרר", false);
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

    private LinearLayout permCard(String title, String body) {
        LinearLayout card = Ui.card(this);
        TextView t = Ui.text(this, title, 16, true);
        t.setTextColor(Ui.PRIMARY);
        card.addView(t);
        card.addView(Ui.text(this, body, 14, false));
        return card;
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
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, px(9), 0, px(9));
        TextView a = new TextView(this);
        a.setText(k);
        a.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        a.setTextColor(Ui.MUTED);
        row.addView(a, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        TextView b = new TextView(this);
        b.setText(v);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        b.setTypeface(Ui.medium());
        b.setTextColor(Ui.INK);
        row.addView(b);
        return row;
    }

    private View divider() {
        View v = new View(this);
        v.setBackgroundColor(Ui.LINE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, px(1)));
        v.setLayoutParams(lp);
        return v;
    }

    private int px(int v) {
        return Ui.px(this, v);
    }
}
