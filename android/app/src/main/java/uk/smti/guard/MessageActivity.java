package uk.smti.guard;

import android.app.Activity;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** A message from the admin. */
public class MessageActivity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (24 * getResources().getDisplayMetrics().density);
        l.setPadding(pad, pad, pad, pad);
        TextView title = new TextView(this);
        title.setText("הודעה ממנהל המכשיר");
        title.setTextSize(18);
        title.setGravity(Gravity.START);
        TextView text = new TextView(this);
        text.setText(getIntent().getStringExtra("text"));
        text.setTextSize(22);
        text.setPadding(0, pad / 2, 0, pad / 2);
        Button ok = new Button(this);
        ok.setText("אישור");
        ok.setOnClickListener(v -> finish());
        l.addView(title);
        l.addView(text);
        l.addView(ok);
        setContentView(l);
    }
}
