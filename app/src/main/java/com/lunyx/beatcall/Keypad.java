package com.lunyx.beatcall;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.widget.LinearLayout;
import android.widget.TextView;

/** 12-key pad with letters. down/up fire on touch so it also works for held DTMF tones. */
final class Keypad extends LinearLayout {
    interface Callback {
        void down(char key);
        void up(char key);
    }

    private static final String[] LETTERS = {"", "ABC", "DEF", "GHI", "JKL", "MNO", "PQRS", "TUV", "WXYZ"};

    Keypad(Context c, Callback cb) {
        super(c);
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER_HORIZONTAL);
        String[][] rows = {{"1", "2", "3"}, {"4", "5", "6"}, {"7", "8", "9"}, {"*", "0", "#"}};
        int size = Ui.dp(c, 76), gap = Ui.dp(c, 7);
        for (String[] r : rows) {
            LinearLayout row = new LinearLayout(c);
            row.setGravity(Gravity.CENTER);
            for (String k : r) {
                final char ch = k.charAt(0);
                LinearLayout key = new LinearLayout(c);
                key.setOrientation(VERTICAL);
                key.setGravity(Gravity.CENTER);
                GradientDrawable bg = Ui.oval(Ui.SURFACE);
                bg.setStroke(Ui.dp(c, 1), 0x1AFFFFFF);
                key.setBackground(bg);

                TextView digit = Ui.light(c, k, ch == '*' ? 30 : 28, Ui.TEXT);
                digit.setGravity(Gravity.CENTER);
                key.addView(digit);
                String sub = ch >= '2' && ch <= '9' ? LETTERS[ch - '1'] : (ch == '0' ? "+" : "");
                if (!sub.isEmpty()) {
                    TextView t = Ui.text(c, sub, 9, Ui.MUTED, true);
                    t.setLetterSpacing(0.15f);
                    t.setGravity(Gravity.CENTER);
                    key.addView(t);
                }
                key.setOnTouchListener((v, e) -> {
                    switch (e.getActionMasked()) {
                        case MotionEvent.ACTION_DOWN:
                            v.setAlpha(0.5f);
                            cb.down(ch);
                            return true;
                        case MotionEvent.ACTION_UP:
                        case MotionEvent.ACTION_CANCEL:
                            v.setAlpha(1f);
                            cb.up(ch);
                            return true;
                        default:
                            return true;
                    }
                });
                LayoutParams lp = new LayoutParams(size, size);
                lp.setMargins(gap, gap, gap, gap);
                row.addView(key, lp);
            }
            addView(row);
        }
    }
}
