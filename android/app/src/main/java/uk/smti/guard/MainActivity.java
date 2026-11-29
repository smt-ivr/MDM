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
        TextView title = text("SMT MDM", 26, true);
        title.setTextColor(BLUE);
        root.addView(title);
        if (Owner.isOwner(this)) renderManaged();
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
            ActivationService.sendCode(this, code.getText().toString());
        });
        c2.addView(send);
        root.addView(c2);

        String st = Prefs.get(this, "act_status");
        if (st != null) {
            TextView s = text(st, 16, true);
            s.setTextColor(st.startsWith("שגיאה") ? 0xFFB3261E : BLUE);
            root.addView(card(s));
        }
    }

    // ---------------- managed ----------------

    private void renderManaged() {
        String status = Prefs.get(this, "status");
        String label;
        int color;
        if ("active".equals(status)) {
            label = "פעיל ומנוהל";
            color = 0xFF1E7B34;
        } else if ("pending".equals(status)) {
            label = "ממתין לאישור בממשק הניהול";
            color = 0xFFB26A00;
        } else {
            label = "מתחבר לשרת…";
            color = Color.GRAY;
        }
        TextView st = text(label, 20, true);
        st.setTextColor(color);
        root.addView(card(st));

        StringBuilder sb = new StringBuilder();
        String name = Prefs.get(this, "name");
        sb.append("שם: ").append(name == null ? Build.MODEL : name).append('\n');
        sb.append("מזהה: ").append(Prefs.deviceId(this).substring(0, 8)).append('\n');
        sb.append("גרסה: ").append(BuildConfigCompat.versionName(this)).append(" (").append(BuildConfigCompat.versionCode(this)).append(")\n");
        long last = Prefs.getLong(this, "last_sync");
        sb.append("סנכרון אחרון: ").append(last == 0 ? "עדיין לא" : DateFormat.getDateTimeInstance().format(new Date(last)));
        String err = Prefs.get(this, "last_error");
        if (err != null) sb.append("\nשגיאה אחרונה: ").append(err);
        root.addView(card(text(sb.toString(), 15, false)));

        Button sync = button("סנכרן עכשיו", true);
        sync.setOnClickListener(v -> {
            AgentService.syncSoon(this);
            Toast.makeText(this, "מסנכרן…", Toast.LENGTH_SHORT).show();
        });
        root.addView(sync);

        // Release with the code shown in the admin panel (works without internet).
        LinearLayout c = cardBox();
        c.addView(text("שחרור המכשיר עם קוד שחרור", 15, true));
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
