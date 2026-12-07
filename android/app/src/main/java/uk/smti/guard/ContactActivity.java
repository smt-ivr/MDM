package uk.smti.guard;

import android.app.Activity;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.DateFormat;
import java.util.Date;

/** Support chat between the device's user and whoever manages it. */
public class ContactActivity extends Activity {

    private final Handler main = new Handler(Looper.getMainLooper());
    private ScrollView scroller;
    private LinearLayout thread;
    private TextView emptyHint;
    private long lastId = 0;
    private boolean polling;

    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            fetch();
            main.postDelayed(this, 4000);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        // The manager can disable inquiries from the device.
        JSONObject pol = Prefs.policy(this);
        if (pol != null && !pol.optBoolean("allow_contact", true)) {
            Toast.makeText(this, "האפשרות לפנות בצ'אט כבויה על ידי המנהל", Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        if (Build.VERSION.SDK_INT >= 21) getWindow().setStatusBarColor(Ui.PRIMARY);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setBackgroundColor(Ui.BG);

        // Header
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackground(Ui.gradient(this, Ui.PRIMARY_2, Ui.PRIMARY, 0));
        bar.setElevation(px(3));
        bar.setPadding(px(16), px(14), px(16), px(14));
        bar.addView(Ui.logoChip(this, 38));
        LinearLayout ht = new LinearLayout(this);
        ht.setOrientation(LinearLayout.VERTICAL);
        ht.setPadding(px(12), 0, 0, 0);
        TextView title = new TextView(this);
        title.setText("צ'אט תמיכה");
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        title.setTypeface(Ui.medium());
        TextView sub = new TextView(this);
        sub.setText("ההודעות מגיעות למי שמנהל את המכשיר");
        sub.setTextColor(0xCCFFFFFF);
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        ht.addView(title);
        ht.addView(sub);
        bar.addView(ht, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView back = new TextView(this);
        back.setText("סגירה");
        back.setTypeface(Ui.medium());
        back.setGravity(Gravity.CENTER);
        back.setTextColor(Color.WHITE);
        back.setBackground(Ui.ripple(this, Ui.solid(this, 0x33FFFFFF, 99), 99, 0x55FFFFFF));
        back.setOnClickListener(v -> finish());
        bar.addView(back, new LinearLayout.LayoutParams(px(78), px(38)));
        root.addView(bar);

        // Thread
        scroller = new ScrollView(this);
        scroller.setFillViewport(true);
        thread = new LinearLayout(this);
        thread.setOrientation(LinearLayout.VERTICAL);
        thread.setPadding(px(14), px(14), px(14), px(14));
        emptyHint = new TextView(this);
        emptyHint.setText("עדיין אין הודעות.\nכתוב כאן ונחזור אליך בהקדם.");
        emptyHint.setTextColor(Ui.MUTED);
        emptyHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        emptyHint.setGravity(Gravity.CENTER);
        emptyHint.setPadding(0, px(60), 0, 0);
        thread.addView(emptyHint);
        scroller.addView(thread);
        root.addView(scroller, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        // Input bar
        LinearLayout inputBar = new LinearLayout(this);
        inputBar.setGravity(Gravity.CENTER_VERTICAL);
        inputBar.setBackgroundColor(Ui.SURFACE);
        inputBar.setElevation(px(6));
        inputBar.setPadding(px(12), px(10), px(12), px(10));
        EditText input = new EditText(this);
        input.setHint("כתוב הודעה…");
        input.setHintTextColor(0xFF9AA4B0);
        input.setTextColor(Ui.INK);
        input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setMaxLines(4);
        input.setBackground(Ui.stroked(this, Ui.FIELD, Ui.LINE, 22));
        input.setPadding(px(16), px(11), px(16), px(11));
        inputBar.addView(input, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        TextView send = new TextView(this);
        send.setText("שליחה");
        send.setTypeface(Ui.medium());
        send.setGravity(Gravity.CENTER);
        send.setTextColor(Color.WHITE);
        send.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        send.setBackground(Ui.ripple(this, Ui.gradient(this, Ui.PRIMARY_2, Ui.PRIMARY, 22), 22, 0x33FFFFFF));
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(px(76), px(46));
        sp.setMarginStart(px(10));
        send.setLayoutParams(sp);
        send.setOnClickListener(v -> {
            String t = input.getText().toString().trim();
            if (t.length() < 1) return;
            input.setText("");
            sendMessage(t);
        });
        inputBar.addView(send);
        root.addView(inputBar);

        setContentView(root);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!polling) {
            polling = true;
            main.post(poll);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        polling = false;
        main.removeCallbacks(poll);
    }

    private void sendMessage(String text) {
        new Thread(() -> {
            boolean ok = false;
            try {
                JSONObject body = new JSONObject();
                body.put("text", text);
                body.put("contact", "");
                Net.post(this, "/api/device/message", body);
                ok = true;
            } catch (Exception ignored) {
            }
            boolean done = ok;
            runOnUiThread(() -> {
                if (!done) Toast.makeText(this, "השליחה נכשלה, נסה שוב", Toast.LENGTH_LONG).show();
                else fetch(); // the server echoes the message back into the thread
            });
        }).start();
    }

    private void fetch() {
        new Thread(() -> {
            try {
                JSONObject r = Net.get(this, "/api/device/thread?after=" + lastId);
                JSONArray arr = r.optJSONArray("messages");
                if (arr == null || arr.length() == 0) return;
                runOnUiThread(() -> {
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject m = arr.optJSONObject(i);
                        if (m == null) continue;
                        long id = m.optLong("id");
                        if (id <= lastId) continue;
                        lastId = id;
                        boolean self = "device".equals(m.optString("sender"));
                        addBubble(self, m.optString("text"), m.optLong("created_at"));
                    }
                });
            } catch (Exception ignored) {
            }
        }).start();
    }

    private void addBubble(boolean self, String text, long at) {
        if (emptyHint != null && emptyHint.getParent() != null) {
            thread.removeView(emptyHint);
            emptyHint = null;
        }
        LinearLayout rowWrap = new LinearLayout(this);
        rowWrap.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        rowWrap.setGravity(self ? Gravity.RIGHT : Gravity.LEFT);
        LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wl.topMargin = px(8);
        rowWrap.setLayoutParams(wl);

        LinearLayout bubble = new LinearLayout(this);
        bubble.setOrientation(LinearLayout.VERTICAL);
        bubble.setPadding(px(14), px(10), px(14), px(9));
        android.graphics.drawable.GradientDrawable bg = self
                ? Ui.gradient(this, Ui.PRIMARY_2, Ui.PRIMARY, 18)
                : Ui.stroked(this, Ui.SURFACE, Ui.LINE, 18);
        // Flatten the corner on the owner's side for a chat-tail look.
        float r = px(18), s = px(6);
        bg.setCornerRadii(self
                ? new float[]{r, r, s, s, r, r, r, r}
                : new float[]{r, r, r, r, r, r, s, s});
        bubble.setBackground(bg);
        bubble.setElevation(px(1));
        int maxW = (int) (getResources().getDisplayMetrics().widthPixels * 0.78f);

        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        t.setTextColor(self ? Color.WHITE : Ui.INK);
        t.setTextDirection(View.TEXT_DIRECTION_RTL);
        t.setLineSpacing(px(2), 1f);
        t.setMaxWidth(maxW);
        bubble.addView(t);

        TextView time = new TextView(this);
        time.setText(at > 0 ? DateFormat.getTimeInstance(DateFormat.SHORT).format(new Date(at)) : "");
        time.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        time.setTextColor(self ? 0xCCFFFFFF : Ui.MUTED);
        time.setGravity(self ? Gravity.LEFT : Gravity.RIGHT);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tl.topMargin = px(3);
        bubble.addView(time, tl);

        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowWrap.addView(bubble, bl);
        thread.addView(rowWrap);
        scroller.post(() -> scroller.fullScroll(View.FOCUS_DOWN));
    }

    private int px(float v) {
        return Ui.px(this, v);
    }
}
