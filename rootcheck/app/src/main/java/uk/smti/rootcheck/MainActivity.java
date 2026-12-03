package uk.smti.rootcheck;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** One screen: runs a thorough root check and shows the verdict + details. */
public class MainActivity extends Activity {

    private LinearLayout root;
    private float dp;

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
        check();
    }

    private void check() {
        root.removeAllViews();
        TextView title = text("בדיקת רוט", 26, true);
        title.setTextColor(0xFF1F4E79);
        root.addView(title);
        root.addView(muted("SMT · בודק אם במכשיר יש הרשאת root"));
        TextView loading = text("בודק…", 18, false);
        root.addView(loading);

        new Thread(() -> {
            RootCheck.Result r = RootCheck.run(this);
            new Handler(Looper.getMainLooper()).post(() -> show(r));
        }).start();
    }

    private void show(RootCheck.Result r) {
        root.removeAllViews();
        TextView title = text("בדיקת רוט", 24, true);
        title.setTextColor(0xFF1F4E79);
        root.addView(title);

        // Verdict card
        LinearLayout v = card();
        v.setGravity(Gravity.CENTER);
        boolean rooted = r.rooted;
        TextView big = text(rooted ? "✓ יש רוט במכשיר" : "✗ אין רוט במכשיר", 22, true);
        big.setTextColor(rooted ? 0xFF1E7B34 : 0xFFB3261E);
        big.setGravity(Gravity.CENTER);
        v.addView(big);
        String sub = r.suExecuted ? "su הורץ בהצלחה (uid=0) — רוט פעיל ומלא."
                : rooted ? "נמצאו סימני רוט, אך su לא הורץ (ייתכן רוט מוסתר/חלקי)."
                : "לא נמצא su, לא נמצאו קבצי רוט, ואין אפליקציית מנהל רוט.";
        TextView subt = muted(sub);
        subt.setGravity(Gravity.CENTER);
        v.addView(subt);
        root.addView(v);

        // Root apps (what he asked to check)
        section("אפליקציות ניהול רוט שנמצאו");
        if (r.rootApps.isEmpty()) root.addView(muted("לא נמצאה אף אפליקציית רוט (Magisk / SuperSU / KingRoot וכו')."));
        else for (String a : r.rootApps) root.addView(item("• " + a, 0xFF1E7B34));

        // su binaries
        section("קבצי su שנמצאו");
        if (r.suPaths.isEmpty()) root.addView(muted("לא נמצא קובץ su באף מיקום."));
        else for (String a : r.suPaths) root.addView(item("• " + a, 0xFF1E7B34));

        // su execution
        section("הרצת su");
        root.addView(item(r.suExecuted ? "su הורץ: " + r.idOutput : "su לא הורץ", r.suExecuted ? 0xFF1E7B34 : 0xFF5D6876));

        // other signals
        if (!r.signals.isEmpty()) {
            section("סימנים נוספים");
            for (String a : r.signals) root.addView(item("• " + a, 0xFF5D6876));
        }

        Button again = button("בדוק שוב");
        again.setOnClickListener(x -> check());
        root.addView(again);
    }

    private void section(String s) {
        TextView t = text(s, 15, true);
        t.setTextColor(0xFF1F4E79);
        t.setPadding(0, px(16), 0, px(4));
        root.addView(t);
    }

    private TextView item(String s, int color) {
        TextView t = text(s, 14, false);
        t.setTextColor(color);
        t.setTextIsSelectable(true);
        return t;
    }

    private int px(int x) { return (int) (x * dp); }

    private TextView text(String s, int size, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(0xFF1B1F24);
        t.setPadding(0, px(4), 0, px(4));
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private TextView muted(String s) {
        TextView t = text(s, 13, false);
        t.setTextColor(0xFF5D6876);
        return t;
    }

    private LinearLayout card() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.WHITE);
        bg.setCornerRadius(px(14));
        l.setBackground(bg);
        int p = px(18);
        l.setPadding(p, p, p, p);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, px(10), 0, px(6));
        l.setLayoutParams(lp);
        return l;
    }

    private Button button(String s) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(17);
        b.setTextColor(Color.WHITE);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF1F4E79);
        bg.setCornerRadius(px(10));
        b.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, px(52));
        lp.setMargins(0, px(18), 0, 0);
        b.setLayoutParams(lp);
        return b;
    }
}
