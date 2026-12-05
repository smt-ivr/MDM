package uk.smti.guard;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * One shared visual language for every screen: palette, type scale, cards,
 * buttons, fields and badges. Keeps the whole app looking like one product.
 */
final class Ui {
    private Ui() {
    }

    // ---- palette ----
    static final int BG = 0xFFEEF1F6;
    static final int SURFACE = 0xFFFFFFFF;
    static final int PRIMARY = 0xFF1F4E79;
    static final int PRIMARY_2 = 0xFF2F77BD; // gradient partner / lighter
    static final int INK = 0xFF141A21;
    static final int MUTED = 0xFF6B7682;
    static final int LINE = 0xFFE3E8F0;
    static final int TONAL = 0xFFE9F0F8;   // soft blue, secondary button
    static final int FIELD = 0xFFF4F7FB;   // input fill
    static final int GREEN = 0xFF1E7B34;
    static final int GREEN_BG = 0xFFE4F3E8;
    static final int AMBER = 0xFFB26A00;
    static final int AMBER_BG = 0xFFFBF0DD;
    static final int RED = 0xFFC02626;
    static final int RED_BG = 0xFFFBE6E6;

    static int px(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    static Typeface medium() {
        return Typeface.create("sans-serif-medium", Typeface.NORMAL);
    }

    // ---- drawables ----
    static GradientDrawable solid(Context c, int color, float radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(px(c, radius));
        return g;
    }

    static GradientDrawable stroked(Context c, int fill, int stroke, float radius) {
        GradientDrawable g = solid(c, fill, radius);
        g.setStroke(Math.max(1, px(c, 1)), stroke);
        return g;
    }

    static GradientDrawable gradient(Context c, int from, int to, float radius) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{from, to});
        g.setCornerRadius(px(c, radius));
        return g;
    }

    static Drawable ripple(Context c, Drawable content, float radius, int rippleColor) {
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), content, solid(c, Color.WHITE, radius));
    }

    // ---- building blocks ----

    /** An elevated white card with a hairline border. */
    static LinearLayout card(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackground(stroked(c, SURFACE, LINE, 20));
        l.setElevation(px(c, 1.5f));
        int p = px(c, 18);
        l.setPadding(p, p, p, p);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, px(c, 12), 0, 0);
        l.setLayoutParams(lp);
        return l;
    }

    static TextView text(Context c, String s, float size, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, size);
        t.setTextColor(INK);
        t.setGravity(Gravity.START);
        t.setTextDirection(View.TEXT_DIRECTION_RTL);
        if (bold) t.setTypeface(medium());
        t.setLineSpacing(px(c, 3), 1f);
        return t;
    }

    /** Small all-caps section label, e.g. above a group of cards. */
    static TextView label(Context c, String s) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        t.setTypeface(medium());
        t.setTextColor(MUTED);
        t.setLetterSpacing(0.04f);
        t.setTextDirection(View.TEXT_DIRECTION_RTL);
        t.setPadding(px(c, 4), px(c, 20), px(c, 4), px(c, 8));
        return t;
    }

    static EditText field(Context c) {
        EditText e = new EditText(c);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        e.setTextColor(INK);
        e.setHintTextColor(0xFF9AA4B0);
        e.setBackground(stroked(c, FIELD, LINE, 14));
        int h = px(c, 14), v = px(c, 13);
        e.setPadding(h, v, h, v);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, px(c, 8), 0, 0);
        e.setLayoutParams(lp);
        return e;
    }

    /** primary = filled gradient; otherwise a soft tonal button. */
    static TextView button(Context c, String s, boolean primary) {
        TextView b = new TextView(c);
        b.setText(s);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16.5f);
        b.setTypeface(medium());
        b.setGravity(Gravity.CENTER);
        b.setTextDirection(View.TEXT_DIRECTION_RTL);
        b.setClickable(true);
        b.setFocusable(true);
        Drawable face = primary ? gradient(c, PRIMARY_2, PRIMARY, 16) : solid(c, TONAL, 16);
        b.setBackground(ripple(c, face, 16, primary ? 0x33FFFFFF : 0x332F77BD));
        b.setTextColor(primary ? Color.WHITE : PRIMARY);
        if (primary) b.setElevation(px(c, 2));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, px(c, 54));
        lp.setMargins(0, px(c, 12), 0, 0);
        b.setLayoutParams(lp);
        return b;
    }

    /** A pill status badge with a leading dot: colored by state. */
    static LinearLayout badge(Context c, String s, int fg, int bg) {
        LinearLayout row = new LinearLayout(c);
        row.setGravity(Gravity.CENTER);
        row.setBackground(solid(c, bg, 99));
        row.setPadding(px(c, 14), px(c, 7), px(c, 14), px(c, 7));
        View dot = new View(c);
        dot.setBackground(solid(c, fg, 99));
        LinearLayout.LayoutParams dp = new LinearLayout.LayoutParams(px(c, 8), px(c, 8));
        dp.setMarginEnd(px(c, 7));
        row.addView(dot, dp);
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        t.setTypeface(medium());
        t.setTextColor(fg);
        row.addView(t);
        return row;
    }
}
