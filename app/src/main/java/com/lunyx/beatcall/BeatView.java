package com.lunyx.beatcall;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;

import com.lunyx.beatcall.dsp.SpectrumAnalyzer;

/** NCS-style circular spectrum around a pulsing avatar, with ripples on every detected beat. */
public final class BeatView extends View {
    private static final int B = SpectrumAnalyzer.BANDS;

    private final Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint avatarPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint letter = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float[] sm = new float[B];
    private final float[] hsv = {0f, 0.55f, 1f};
    private final long[] ripples = new long[6];
    private final Matrix shaderMatrix = new Matrix();

    private SpectrumAnalyzer.Frame lastFrame;
    private float beat;
    private float hue = 200f;
    private long lastMs;
    private int ripplePos;
    private float cyFrac = 0.36f;

    private Bitmap avatar;
    private BitmapShader shader;
    private String initial = "?";

    public BeatView(Context c) {
        super(c);
        bar.setStrokeCap(Paint.Cap.ROUND);
        glow.setStrokeCap(Paint.Cap.ROUND);
        ring.setStyle(Paint.Style.STROKE);
        ring.setColor(Color.WHITE);
        fill.setColor(0xFF1A1C25);
        letter.setColor(Color.WHITE);
        letter.setTextAlign(Paint.Align.CENTER);
        letter.setFakeBoldText(true);
    }

    public void setCenterFraction(float f) { cyFrac = f; invalidate(); }

    public void setAvatar(Bitmap b, String name) {
        avatar = b;
        shader = b == null ? null : new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        initial = Ui.initial(name);
        invalidate();
    }

    /** Feed the frame for this display refresh. Call once per vsync. */
    public void update(SpectrumAnalyzer.Frame f, long nowMs) {
        float dt = lastMs == 0 ? 16f : Math.min(64f, nowMs - lastMs);
        lastMs = nowMs;
        for (int i = 0; i < B; i++) {
            float t = f.bands[i];
            if (t > sm[i]) sm[i] += (t - sm[i]) * 0.75f;
            else sm[i] = Math.max(t, sm[i] - dt * 0.0035f);
        }
        beat = f.beat;
        if (f != lastFrame && f.onset) {
            ripples[ripplePos] = nowMs;
            ripplePos = (ripplePos + 1) % ripples.length;
            hue += 14f;
        }
        lastFrame = f;
        hue = (hue + dt * 0.012f) % 360f;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight();
        float cx = w * 0.5f, cy = h * cyFrac;
        float r0 = Math.min(w, h * 0.8f) * 0.19f;
        float pulse = 1f + 0.07f * beat;
        float dp = getResources().getDisplayMetrics().density;
        long now = SystemClock.uptimeMillis();

        ring.setStrokeWidth(2f * dp);
        for (long s : ripples) {
            if (s == 0) continue;
            float p = (now - s) / 900f;
            if (p >= 1f) continue;
            ring.setAlpha((int) (130 * (1f - p)));
            canvas.drawCircle(cx, cy, r0 * (1.1f + 1.5f * p), ring);
        }

        float inner = r0 * 1.14f * pulse;
        float width = (float) (2.0 * Math.PI * inner / (2 * B)) * 0.55f;
        bar.setStrokeWidth(width);
        glow.setStrokeWidth(width * 2.6f);
        for (int i = 0; i < B; i++) {
            float v = sm[i];
            float len = r0 * 0.06f + v * r0 * 0.95f;
            hsv[0] = (hue + i * 1.3f) % 360f;
            int col = Color.HSVToColor(255, hsv);
            bar.setColor(col);
            glow.setColor(Color.argb((int) (60 * v), Color.red(col), Color.green(col), Color.blue(col)));
            for (int side = -1; side <= 1; side += 2) {
                // bass at the bottom, highs meeting at the top, mirrored left and right
                double a = Math.PI / 2 + side * (i + 0.5) / B * Math.PI;
                float cos = (float) Math.cos(a), sin = (float) Math.sin(a);
                float x0 = cx + cos * inner, y0 = cy + sin * inner;
                float x1 = cx + cos * (inner + len), y1 = cy + sin * (inner + len);
                canvas.drawLine(x0, y0, x1, y1, glow);
                canvas.drawLine(x0, y0, x1, y1, bar);
            }
        }

        float rc = r0 * pulse;
        canvas.drawCircle(cx, cy, rc, fill);
        if (shader != null && avatar != null) {
            float s = (2f * rc) / Math.min(avatar.getWidth(), avatar.getHeight());
            shaderMatrix.setScale(s, s);
            shaderMatrix.postTranslate(cx - avatar.getWidth() * s / 2f, cy - avatar.getHeight() * s / 2f);
            shader.setLocalMatrix(shaderMatrix);
            avatarPaint.setShader(shader);
            canvas.drawCircle(cx, cy, rc, avatarPaint);
        } else {
            letter.setTextSize(rc * 0.9f);
            canvas.drawText(initial, cx, cy + rc * 0.32f, letter);
        }
        ring.setAlpha(235);
        ring.setStrokeWidth(3f * dp);
        canvas.drawCircle(cx, cy, rc, ring);
    }
}
