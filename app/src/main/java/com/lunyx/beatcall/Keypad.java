package com.lunyx.beatcall;

import android.content.Context;
import android.view.Gravity;
import android.view.MotionEvent;
import android.widget.LinearLayout;
import android.widget.TextView;

/** 12-key pad. down/up fire on touch so it also works for held DTMF tones. */
final class Keypad extends LinearLayout {
    interface Callback {
        void down(char key);
        void up(char key);
    }

    Keypad(Context c, Callback cb) {
        super(c);
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER_HORIZONTAL);
        String[][] rows = {{"1", "2", "3"}, {"4", "5", "6"}, {"7", "8", "9"}, {"*", "0", "#"}};
        int size = Ui.dp(c, 70), gap = Ui.dp(c, 8);
        for (String[] r : rows) {
            LinearLayout row = new LinearLayout(c);
            row.setGravity(Gravity.CENTER);
            for (String k : r) {
                final char ch = k.charAt(0);
                TextView b = Ui.text(c, k, 26, Ui.TEXT, false);
                b.setGravity(Gravity.CENTER);
                b.setBackground(Ui.oval(Ui.SURFACE));
                b.setOnTouchListener((v, e) -> {
                    switch (e.getActionMasked()) {
                        case MotionEvent.ACTION_DOWN:
                            v.setAlpha(0.55f);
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
                row.addView(b, lp);
            }
            addView(row);
        }
    }
}
