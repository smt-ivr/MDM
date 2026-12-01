package uk.smti.guard;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

/** Lets the device's user send a message / inquiry to whoever manages the device. */
public class ContactActivity extends Activity {

    private static final int BLUE = 0xFF1F4E79;
    private float dp;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        dp = getResources().getDisplayMetrics().density;
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(0xFFF4F6F9);
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        int p = px(20);
        l.setPadding(p, p, p, p);
        sv.addView(l);

        android.widget.ImageView logo = new android.widget.ImageView(this);
        logo.setImageResource(R.drawable.smt_logo);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(px(60), px(60));
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        l.addView(logo, lp);

        TextView title = text("יצירת קשר", 22, true);
        title.setGravity(Gravity.CENTER);
        title.setTextColor(BLUE);
        l.addView(title);
        l.addView(text("ההודעה תגיע למי שמנהל את המכשיר.", 14, false));

        EditText msg = new EditText(this);
        msg.setHint("כתוב כאן את הפנייה…");
        msg.setMinLines(4);
        msg.setGravity(Gravity.TOP);
        msg.setBackground(round(Color.WHITE));
        msg.setPadding(px(14), px(12), px(14), px(12));
        l.addView(msg);

        EditText contact = new EditText(this);
        contact.setHint("טלפון לחזרה (לא חובה)");
        contact.setBackground(round(Color.WHITE));
        contact.setPadding(px(14), px(12), px(14), px(12));
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cp.topMargin = px(10);
        l.addView(contact, cp);

        Button send = new Button(this);
        send.setText("שליחה");
        send.setAllCaps(false);
        send.setTextSize(18);
        send.setTextColor(Color.WHITE);
        send.setBackground(round(BLUE));
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, px(52));
        sp.topMargin = px(16);
        l.addView(send, sp);
        send.setOnClickListener(v -> {
            String t = msg.getText().toString().trim();
            if (t.length() < 2) {
                Toast.makeText(this, "כתוב הודעה", Toast.LENGTH_SHORT).show();
                return;
            }
            send.setEnabled(false);
            String contactStr = contact.getText().toString().trim();
            new Thread(() -> {
                boolean ok = false;
                try {
                    JSONObject body = new JSONObject();
                    body.put("text", t);
                    body.put("contact", contactStr);
                    Net.post(this, "/api/device/message", body);
                    ok = true;
                } catch (Exception ignored) {
                }
                boolean done = ok;
                runOnUiThread(() -> {
                    Toast.makeText(this, done ? "נשלח. תודה!" : "השליחה נכשלה, נסה שוב", Toast.LENGTH_LONG).show();
                    send.setEnabled(true);
                    if (done) finish();
                });
            }).start();
        });

        setContentView(sv);
    }

    private int px(int v) {
        return (int) (v * dp);
    }

    private TextView text(String s, int size, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(0xFF1B1F24);
        t.setPadding(0, px(6), 0, px(10));
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private GradientDrawable round(int color) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(px(10));
        return g;
    }
}
