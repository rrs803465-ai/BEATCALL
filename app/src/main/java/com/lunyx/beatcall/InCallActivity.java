package com.lunyx.beatcall;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.telecom.Call;
import android.telecom.CallAudioState;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lunyx.beatcall.dsp.SpectrumAnalyzer;

import java.io.File;
import java.util.Locale;

/** Ongoing / outgoing call screen: wallpaper, breathing avatar, mute / speaker / keypad / hold / end. */
public class InCallActivity extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private AuroraView aurora;
    private VideoBackground video;
    private BeatView avatar;
    private TextView nameText, stateText, muteBtn, speakerBtn, holdBtn;
    private String lookedUp;

    /** Closes the screen shortly after the call ends. Cancelled if a call shows up again. */
    private final Runnable finisher = this::finish;

    private final CallHolder.Listener listener = this::refresh;
    private final Runnable timer = new Runnable() {
        @Override public void run() { refresh(); handler.postDelayed(this, 500); }
    };

    @Override
    @SuppressWarnings("deprecation")
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setShowWhenLocked(true);
        setTurnScreenOn(true);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        buildUi();
    }

    private void buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Ui.BG);

        aurora = new AuroraView(this);
        root.addView(aurora, new FrameLayout.LayoutParams(-1, -1));
        video = new VideoBackground(this);
        video.setOnFailed(() -> aurora.setVisibility(View.VISIBLE));
        root.addView(video, new FrameLayout.LayoutParams(-1, -1));

        View scrim = new View(this);
        scrim.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x99000000, 0x33000000, 0x66000000, 0xE6000000}));
        root.addView(scrim, new FrameLayout.LayoutParams(-1, -1));

        avatar = new BeatView(this);
        avatar.setCalm(true);
        avatar.setCenterFraction(0.30f);
        root.addView(avatar, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        int pad = Ui.dp(this, 22);
        col.setPadding(pad, 0, pad, Ui.dp(this, 36));

        nameText = Ui.light(this, "", 34, Color.WHITE);
        nameText.setGravity(Gravity.CENTER);
        nameText.setSingleLine(true);
        nameText.setShadowLayer(10f, 0f, 2f, 0x99000000);
        stateText = Ui.text(this, "", 16, 0xFFC9CDE0, false);
        stateText.setGravity(Gravity.CENTER);
        col.addView(nameText);
        col.addView(stateText);

        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER);
        muteBtn = chip("Mute");
        speakerBtn = chip("Speaker");
        TextView keypadBtn = chip("Keypad");
        holdBtn = chip("Hold");
        muteBtn.setOnClickListener(v -> {
            CallService s = CallService.get();
            if (s != null && s.getCallAudioState() != null) s.setMuted(!s.getCallAudioState().isMuted());
        });
        speakerBtn.setOnClickListener(v -> toggleSpeaker());
        keypadBtn.setOnClickListener(v -> showKeypad());
        holdBtn.setOnClickListener(v -> {
            Call c = CallHolder.current();
            if (c == null) return;
            if (c.getState() == Call.STATE_HOLDING) c.unhold(); else c.hold();
        });
        for (TextView t : new TextView[]{muteBtn, speakerBtn, keypadBtn, holdBtn}) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
            lp.setMargins(Ui.dp(this, 4), 0, Ui.dp(this, 4), 0);
            row.addView(t, lp);
        }
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(-1, -2);
        rowLp.topMargin = Ui.dp(this, 32);
        col.addView(row, rowLp);

        TextView end = Ui.button(this, "End call", Ui.RED);
        end.setTextSize(16);
        end.setBackground(Ui.rounded(Ui.RED, Ui.dp(this, 30)));
        end.setPadding(0, Ui.dp(this, 18), 0, Ui.dp(this, 18));
        end.setOnClickListener(v -> {
            Call c = CallHolder.current();
            if (c != null) c.disconnect();
        });
        LinearLayout.LayoutParams endLp = new LinearLayout.LayoutParams(-1, -2);
        endLp.topMargin = Ui.dp(this, 18);
        col.addView(end, endLp);

        root.addView(col, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        setContentView(root);
    }

    private TextView chip(String label) {
        TextView t = Ui.button(this, label, Ui.GLASS);
        t.setTextSize(13);
        t.setPadding(0, Ui.dp(this, 16), 0, Ui.dp(this, 16));
        return t;
    }

    private void toggleSpeaker() {
        CallService s = CallService.get();
        if (s == null || s.getCallAudioState() == null) return;
        boolean on = s.getCallAudioState().getRoute() == CallAudioState.ROUTE_SPEAKER;
        s.setAudioRoute(on ? CallAudioState.ROUTE_WIRED_OR_EARPIECE : CallAudioState.ROUTE_SPEAKER);
    }

    private void showKeypad() {
        Keypad pad = new Keypad(this, new Keypad.Callback() {
            @Override public void down(char k) {
                Call c = CallHolder.current();
                if (c != null) c.playDtmfTone(k);
            }
            @Override public void up(char k) {
                Call c = CallHolder.current();
                if (c != null) c.stopDtmfTone();
            }
        });
        pad.setBackgroundColor(Ui.BG);
        pad.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 12));
        new AlertDialog.Builder(this).setView(pad).setPositiveButton("Close", null).show();
    }

    private void refresh() {
        Call c = CallHolder.current();
        if (c == null) {
            stateText.setText("Call ended");
            handler.removeCallbacks(finisher);
            handler.postDelayed(finisher, 900);
            return;
        }
        handler.removeCallbacks(finisher);       // a call is (again) present: never close under it

        String number = ContactLookup.number(c);
        if (!number.equals(lookedUp)) {
            lookedUp = number;
            final String shown = ContactLookup.pretty(number);
            nameText.setText(shown);
            avatar.setAvatar(null, shown);
            new Thread(() -> {
                final ContactLookup.Info info = ContactLookup.lookup(getApplicationContext(), number);
                runOnUiThread(() -> {
                    if (isDestroyed() || info.name == null) return;
                    nameText.setText(info.name);
                    avatar.setAvatar(info.photo, info.name);
                });
            }, "beatcall-lookup").start();
        }

        switch (c.getState()) {
            case Call.STATE_DIALING:
            case Call.STATE_CONNECTING:
                stateText.setText("Calling…");
                break;
            case Call.STATE_RINGING:
                stateText.setText("Connecting…");
                break;
            case Call.STATE_HOLDING:
                stateText.setText("On hold");
                break;
            case Call.STATE_DISCONNECTING:
            case Call.STATE_DISCONNECTED:
                stateText.setText("Call ended");
                break;
            default: {
                long start = c.getDetails().getConnectTimeMillis();
                if (start > 0) {
                    long sec = Math.max(0, (System.currentTimeMillis() - start) / 1000);
                    stateText.setText(sec >= 3600
                            ? String.format(Locale.US, "%d:%02d:%02d", sec / 3600, (sec / 60) % 60, sec % 60)
                            : String.format(Locale.US, "%02d:%02d", sec / 60, sec % 60));
                } else {
                    stateText.setText("Connected");
                }
            }
        }

        CallService s = CallService.get();
        CallAudioState as = s == null ? null : s.getCallAudioState();
        setOn(muteBtn, as != null && as.isMuted());
        setOn(speakerBtn, as != null && as.getRoute() == CallAudioState.ROUTE_SPEAKER);
        setOn(holdBtn, c.getState() == Call.STATE_HOLDING);
    }

    private void setOn(TextView t, boolean on) {
        t.setBackground(Ui.rounded(on ? Ui.ACCENT : Ui.GLASS, Ui.dp(this, 14)));
    }

    @Override
    protected void onStart() {
        super.onStart();
        CallHolder.addListener(listener);
        File v = new Prefs(this).videoFile();
        aurora.setVisibility(v == null ? View.VISIBLE : View.GONE);
        video.setSource(v == null ? null : v.getAbsolutePath());
        handler.post(timer);
    }

    @Override
    protected void onStop() {
        handler.removeCallbacksAndMessages(null);
        CallHolder.removeListener(listener);
        video.setSource(null);
        super.onStop();
    }
}
