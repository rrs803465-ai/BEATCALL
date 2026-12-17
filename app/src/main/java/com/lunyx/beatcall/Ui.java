package com.lunyx.beatcall;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.TextView;

/** One look for every screen: palette, type, rounded surfaces, avatar colours. */
final class Ui {
    static final int BG = 0xFF07080C;
    static final int SURFACE = 0xFF12141C;
    static final int SURFACE2 = 0xFF1B1E29;
    static final int ACCENT = 0xFF8B7CFF;
    static final int ACCENT2 = 0xFF38E1FF;
    static final int TEXT = 0xFFF4F5FA;
    static final int MUTED = 0xFF8A90A6;
    static final int GREEN = 0xFF2ED47A;
    static final int RED = 0xFFFF4D5E;
    static final int AMBER = 0xFFFFB347;
    static final int GLASS = 0x26FFFFFF;

    private static final int[][] PAL = {
            {0xFF7C5CFF, 0xFF38E1FF}, {0xFFFF5C8A, 0xFFFF9A5C}, {0xFF2ED47A, 0xFF38BDF8},
            {0xFFFFB347, 0xFFFF5C5C}, {0xFF5C8AFF, 0xFFB45CFF}, {0xFF00C9A7, 0xFF845EC2}};

    private Ui() { }

    static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics()));
    }

    static GradientDrawable rounded(int color, float radiusPx) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radiusPx);
        return g;
    }

    static GradientDrawable gradient(int a, int b, float radiusPx) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{a, b});
        g.setCornerRadius(radiusPx);
        return g;
    }

    static GradientDrawable oval(int color) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        return g;
    }

    static int[] pal(String name) {
        int h = name == null ? 0 : (name.hashCode() & 0x7fffffff);
        return PAL[h % PAL.length];
    }

    static GradientDrawable avatarBg(String name) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, pal(name));
        g.setShape(GradientDrawable.OVAL);
        return g;
    }

    /** Medium weight when bold is true, regular otherwise. */
    static TextView text(Context c, String s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(Typeface.create(bold ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        return t;
    }

    static TextView light(Context c, String s, float sp, int color) {
        TextView t = text(c, s, sp, color, false);
        t.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        return t;
    }

    /** Small spaced-out caption, e.g. INCOMING CALL. */
    static TextView caption(Context c, String s, int color) {
        TextView t = text(c, s.toUpperCase(), 11, color, true);
        t.setLetterSpacing(0.16f);
        return t;
    }

    static TextView button(Context c, String s, int bg) {
        TextView t = text(c, s, 14, TEXT, true);
        t.setGravity(Gravity.CENTER);
        int h = dp(c, 18), v = dp(c, 13);
        t.setPadding(h, v, h, v);
        t.setBackground(rounded(bg, dp(c, 14)));
        t.setClickable(true);
        return t;
    }

    static TextView primaryButton(Context c, String s) {
        TextView t = button(c, s, 0);
        t.setBackground(gradient(0xFF7C5CFF, 0xFF3D8BFF, dp(c, 14)));
        return t;
    }

    static String initial(String name) {
        if (name == null) return "?";
        for (int i = 0; i < name.length(); i++) {
            char ch = name.charAt(i);
            if (Character.isLetterOrDigit(ch)) return String.valueOf(Character.toUpperCase(ch));
        }
        return "?";
    }
}
