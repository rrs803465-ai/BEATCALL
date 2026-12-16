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

/** The custom ring screen: looping video wallpaper, circular spectrum, answer/decline that pulse on the beat. */
public class IncomingCallActivity extends Activity {
    static final String EXTRA_PREVIEW = "preview";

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
            subText.setText("Incoming call · +1 555 010 0199");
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
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xFF2B1055, 0xFF0A0A12, 0xFF000000});
        root.setBackground(bg);

        video = new VideoBackground(this);
        root.addView(video, new FrameLayout.LayoutParams(-1, -1));

        View dim = new View(this);
        dim.setBackgroundColor(0x66000000);
        root.addView(dim, new FrameLayout.LayoutParams(-1, -1));

        beatView = new BeatView(this);
        root.addView(beatView, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.setGravity(Gravity.CENTER_HORIZONTAL);
        int pad = Ui.dp(this, 20);
        bottom.setPadding(pad, 0, pad, Ui.dp(this, 36));

        nameText = Ui.text(this, "", 30, Color.WHITE, true);
        nameText.setGravity(Gravity.CENTER);
        nameText.setSingleLine(true);
        nameText.setShadowLayer(8f, 0f, 2f, 0xAA000000);
        subText = Ui.text(this, "Incoming call", 15, 0xFFD6D9E8, false);
        subText.setGravity(Gravity.CENTER);
        subText.setShadowLayer(6f, 0f, 1f, 0xAA000000);
        bottom.addView(nameText);
        bottom.addView(subText);

        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER);
        int cell = Ui.dp(this, 160);

        declineBtn = new PulseButton(this, Ui.RED, 0f);
        declineBtn.setContentDescription("Decline");
        declineBtn.setOnClickListener(v -> decline());
        answerBtn = new PulseButton(this, Ui.GREEN, -135f);
        answerBtn.setContentDescription("Answer");
        answerBtn.setOnClickListener(v -> answer());

        row.addView(labelled(declineBtn, "Decline", cell));
        row.addView(labelled(answerBtn, "Answer", cell));
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(-1, -2);
        rowLp.topMargin = Ui.dp(this, 28);
        bottom.addView(row, rowLp);

        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        root.addView(bottom, bl);
        root.setClipChildren(false);
        setContentView(root);
    }

    private LinearLayout labelled(PulseButton btn, String label, int cell) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.addView(btn, new LinearLayout.LayoutParams(cell, cell));
        TextView t = Ui.text(this, label, 14, 0xFFD6D9E8, false);
        t.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = -Ui.dp(this, 34);
        col.addView(t, lp);
        return col;
    }

    private void showCaller(Call c) {
        final String number = ContactLookup.number(c);
        String shown = ContactLookup.pretty(number);
        if (c.getDetails() != null && c.getDetails().getCallerDisplayName() != null
                && !c.getDetails().getCallerDisplayName().isEmpty()) {
            nameText.setText(c.getDetails().getCallerDisplayName());
        } else {
            nameText.setText(shown);
        }
        subText.setText("Incoming call");
        beatView.setAvatar(null, nameText.getText().toString());
        if (number.equals(lookedUp)) return;
        lookedUp = number;
        new Thread(() -> {
            final ContactLookup.Info info = ContactLookup.lookup(getApplicationContext(), number);
            runOnUiThread(() -> {
                if (isDestroyed() || info.name == null) return;
                nameText.setText(info.name);
                subText.setText("Incoming call · " + shown);
                beatView.setAvatar(info.photo, info.name);
            });
        }, "beatcall-lookup").start();
    }

    private void onCallsChanged() {
        if (preview) return;
        Call c = CallHolder.ringing();
        if (c == null) finish();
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
        beatView.update(f, SystemClock.uptimeMillis());
        answerBtn.setBeat(f.beat);
        declineBtn.setBeat(f.beat);
    }

    @Override
    protected void onStart() {
        super.onStart();
        CallHolder.addListener(listener);
        File v = new Prefs(this).videoFile();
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
