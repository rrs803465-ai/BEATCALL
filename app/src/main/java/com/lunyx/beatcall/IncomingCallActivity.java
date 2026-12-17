package com.lunyx.beatcall;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.SystemClock;
import android.telecom.Call;
import android.telecom.VideoProfile;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lunyx.beatcall.dsp.SpectrumAnalyzer;

import java.io.File;

/** The ring screen: video (or built-in aurora), circular spectrum, answer/decline that pulse on the beat. */
public class IncomingCallActivity extends Activity {
    static final String EXTRA_PREVIEW = "preview";

    private AuroraView aurora;
    private VideoBackground video;
    private BeatView beatView;
    private PulseButton answerBtn, declineBtn;
    private TextView nameText, subText;
    private boolean preview;
    private boolean startedEngine;
    private boolean ticking;
    private String lookedUp;

    private final CallHolder.Listener listener = this::onCallsChanged;

    private final Choreographer.FrameCallback frameCallback = new Choreographer.FrameCallback() {
        @Override
        public void doFrame(long frameTimeNanos) {
            tick();
            if (ticking) Choreographer.getInstance().postFrameCallback(this);
        }
    };

    @Override
    @SuppressWarnings("deprecation")
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setShowWhenLocked(true);
        setTurnScreenOn(true);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);

        preview = getIntent().getBooleanExtra(EXTRA_PREVIEW, false);
        buildUi();

        if (preview) {
            nameText.setText("Preview Caller");
            subText.setText("+1 555 010 0199");
            beatView.setAvatar(null, "Preview Caller");
            if (!AudioEngine.get().isRunning()) {
                AudioEngine.get().start(this, true);
                startedEngine = true;
            }
        } else {
            Call c = CallHolder.ringing();
            if (c == null) { finish(); return; }
            showCaller(c);
        }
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
                new int[]{0x99000000, 0x00000000, 0x00000000, 0xD9000000}));
        root.addView(scrim, new FrameLayout.LayoutParams(-1, -1));

        beatView = new BeatView(this);
        root.addView(beatView, new FrameLayout.LayoutParams(-1, -1));

        TextView top = Ui.caption(this, "Incoming call", 0xCCFFFFFF);
        top.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams tl = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP);
        tl.topMargin = Ui.dp(this, 64);
        root.addView(top, tl);

        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.setGravity(Gravity.CENTER_HORIZONTAL);
        int pad = Ui.dp(this, 24);
        bottom.setPadding(pad, 0, pad, Ui.dp(this, 40));

        nameText = Ui.light(this, "", 36, Color.WHITE);
        nameText.setGravity(Gravity.CENTER);
        nameText.setSingleLine(true);
        nameText.setShadowLayer(10f, 0f, 2f, 0x99000000);
        subText = Ui.text(this, "", 15, 0xFFC9CDE0, false);
        subText.setGravity(Gravity.CENTER);
        subText.setShadowLayer(8f, 0f, 1f, 0x99000000);
        bottom.addView(nameText);
        bottom.addView(subText);

        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER);
        int cell = Ui.dp(this, 150);
        declineBtn = new PulseButton(this, Ui.RED, 0f);
        declineBtn.setContentDescription("Decline");
        declineBtn.setOnClickListener(v -> decline());
        answerBtn = new PulseButton(this, Ui.GREEN, -135f);
        answerBtn.setContentDescription("Answer");
        answerBtn.setOnClickListener(v -> answer());
        row.addView(labelled(declineBtn, "Decline", cell));
        row.addView(labelled(answerBtn, "Answer", cell));
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(-1, -2);
        rowLp.topMargin = Ui.dp(this, 22);
        bottom.addView(row, rowLp);

        root.addView(bottom, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        setContentView(root);
    }

    private LinearLayout labelled(PulseButton btn, String label, int cell) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.addView(btn, new LinearLayout.LayoutParams(cell, cell));
        TextView t = Ui.text(this, label, 13, 0xFFC9CDE0, false);
        t.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = -Ui.dp(this, 30);
        col.addView(t, lp);
        return col;
    }

    private void showCaller(Call c) {
        final String number = ContactLookup.number(c);
        final String shown = ContactLookup.pretty(number);
        String net = c.getDetails() == null ? null : c.getDetails().getCallerDisplayName();
        nameText.setText(net != null && !net.isEmpty() ? net : shown);
        subText.setText(net != null && !net.isEmpty() ? shown : "Mobile");
        beatView.setAvatar(null, nameText.getText().toString());
        if (number.equals(lookedUp)) return;
        lookedUp = number;
        new Thread(() -> {
            final ContactLookup.Info info = ContactLookup.lookup(getApplicationContext(), number);
            runOnUiThread(() -> {
                if (isDestroyed() || info.name == null) return;
                nameText.setText(info.name);
                subText.setText(shown);
                beatView.setAvatar(info.photo, info.name);
            });
        }, "beatcall-lookup").start();
    }

    private void onCallsChanged() {
        if (preview) return;
        if (CallHolder.ringing() == null) finish();
    }

    private void answer() {
        if (preview) { finish(); return; }
        Call c = CallHolder.ringing();
        if (c != null) c.answer(VideoProfile.STATE_AUDIO_ONLY);
        AudioEngine.get().stop();
        startActivity(new Intent(this, InCallActivity.class));
        finish();
    }

    private void decline() {
        if (!preview) {
            Call c = CallHolder.ringing();
            if (c != null) c.reject(false, null);
        }
        finish();
    }

    private void tick() {
        SpectrumAnalyzer.Frame f = AudioEngine.get().currentFrame();
        long now = SystemClock.uptimeMillis();
        beatView.update(f, now);
        aurora.setBeat(f.beat);
        answerBtn.setBeat(f.beat);
        declineBtn.setBeat(f.beat);
    }

    @Override
    protected void onStart() {
        super.onStart();
        CallHolder.addListener(listener);
        File v = new Prefs(this).videoFile();
        aurora.setVisibility(v == null ? View.VISIBLE : View.GONE);
        video.setSource(v == null ? null : v.getAbsolutePath());
        ticking = true;
        Choreographer.getInstance().postFrameCallback(frameCallback);
    }

    @Override
    protected void onStop() {
        ticking = false;
        Choreographer.getInstance().removeFrameCallback(frameCallback);
        CallHolder.removeListener(listener);
        video.setSource(null);
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        if (startedEngine) AudioEngine.get().stop();
        super.onDestroy();
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            AudioEngine.get().silence();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    public void onBackPressed() {
        if (preview) super.onBackPressed();   // while a real call rings, back does nothing
    }
}
