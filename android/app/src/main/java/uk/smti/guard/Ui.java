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
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * One shared visual language for every screen: palette, type scale, cards,
 * buttons, fields and badges. The tokens here mirror the web admin panel
 * (styles.css :root) so the app and the website read as one product:
 * a flat royal‑blue primary, soft hairline borders and gentle radii —
 * no heavy gradients.
 */
final class Ui {
    private Ui() {
    }

    // ---- palette (mirrors the website design tokens) ----
    static final int BG = 0xFFF4F6FA;          // --bg
    static final int SURFACE = 0xFFFFFFFF;      // --surface
    static final int SURFACE_2 = 0xFFF8F9FC;    // --surface-2
    static final int PRIMARY = 0xFF2F5BD3;      // --primary (royal blue)
    static final int PRIMARY_HOVER = 0xFF244BB5;// --primary-hover (pressed)
    static final int PRIMARY_2 = 0xFF4C73DD;    // lighter partner for subtle gradients
    static final int PRIMARY_SOFT = 0xFFE8EEFC; // --primary-soft
    static final int INK = 0xFF1B2333;          // --text
    static final int MUTED = 0xFF687389;        // --muted
    static final int LINE = 0xFFE3E7EF;         // --border
    static final int LINE_STRONG = 0xFFCFD5E1;  // --border-strong
    static final int TONAL = PRIMARY_SOFT;      // soft blue tint (kept name)
    static final int FIELD = 0xFFF8F9FC;        // input fill
    static final int GREEN = 0xFF1F8A55;        // --success
    static final int GREEN_BG = 0xFFE4F6EC;     // --success-soft
    static final int AMBER = 0xFF9A6400;        // --warn
    static final int AMBER_BG = 0xFFFFF4DC;     // --warn-soft
    static final int RED = 0xFFC93A3A;          // --danger
    static final int RED_BG = 0xFFFDECEC;       // --danger-soft

    // ---- radii (dp), mirroring --radius / --radius-sm, scaled a touch for touch ----
    static final float R_CARD = 14f;
    static final float R_BTN = 10f;
    static final float R_FIELD = 10f;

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

    /** An elevated white card with a hairline border, like the website panels. */
    static LinearLayout card(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackground(stroked(c, SURFACE, LINE, R_CARD));
        l.setElevation(px(c, 1.5f));
        int p = px(c, 18);
        l.setPadding(p, p, p, p);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, px(c, 12), 0, 0);
        l.setLayoutParams(lp);
        return l;
    }

    /**
     * A clean, integrated brand badge: the SMT logo on its own white rounded
     * chip with a hairline border — the way an app icon is normally shown.
     * Reads well on any background (its white fill matches the logo's), unlike
     * dropping the logo onto a colored tile or tinting it solid white.
     *
     * @param size edge length of the whole chip, in dp.
     */
    static View logoChip(Context c, int size) {
        LinearLayout chip = new LinearLayout(c);
        chip.setGravity(Gravity.CENTER);
        chip.setBackground(stroked(c, SURFACE, LINE, size * 0.26f));
        chip.setElevation(px(c, 1.5f));
        chip.setClipToOutline(true);
        int pad = px(c, Math.max(4, size * 0.12f));
        chip.setPadding(pad, pad, pad, pad);
        ImageView logo = new ImageView(c);
        logo.setImageResource(R.drawable.smt_logo);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        chip.addView(logo, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        chip.setLayoutParams(new LinearLayout.LayoutParams(px(c, size), px(c, size)));
        return chip;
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
        e.setBackground(stroked(c, FIELD, LINE, R_FIELD));
        int h = px(c, 14), v = px(c, 13);
        e.setPadding(h, v, h, v);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, px(c, 8), 0, 0);
        e.setLayoutParams(lp);
        return e;
    }

    /**
     * primary = filled solid primary (like the website .btn-primary);
     * otherwise a white button with a border (like .btn-secondary).
     */
    static TextView button(Context c, String s, boolean primary) {
        TextView b = new TextView(c);
        b.setText(s);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16.5f);
        b.setTypeface(medium());
        b.setGravity(Gravity.CENTER);
        b.setTextDirection(View.TEXT_DIRECTION_RTL);
        b.setClickable(true);
        b.setFocusable(true);
        Drawable face = primary ? solid(c, PRIMARY, R_BTN) : stroked(c, SURFACE, LINE_STRONG, R_BTN);
        b.setBackground(ripple(c, face, R_BTN, primary ? 0x33FFFFFF : 0x332F5BD3));
        b.setTextColor(primary ? Color.WHITE : PRIMARY);
        if (primary) b.setElevation(px(c, 1.5f));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, px(c, 52));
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
