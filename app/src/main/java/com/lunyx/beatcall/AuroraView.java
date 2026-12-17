package com.lunyx.beatcall;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;

/** Built-in animated wallpaper: slow drifting colour clouds on near-black. Used when no mp4 is chosen. */
public final class AuroraView extends View {
    private static final int[] COLORS = {0xFF6A3DFF, 0xFF1FD1F5, 0xFFFF3D9A, 0xFF2B4BFF};
    // phaseX, phaseY, speedX, speedY, ampX, ampY, radius (fraction of the longer side)
    private static final float[][] CFG = {
            {0.0f, 1.3f, 0.21f, 0.17f, 0.30f, 0.22f, 0.62f},
            {2.1f, 0.4f, 0.16f, 0.23f, 0.32f, 0.26f, 0.55f},
            {4.0f, 2.7f, 0.19f, 0.14f, 0.28f, 0.30f, 0.50f},
            {5.2f, 3.9f, 0.13f, 0.20f, 0.34f, 0.24f, 0.58f}};

    private final Paint[] paints = new Paint[COLORS.length];
    private final long start = SystemClock.uptimeMillis();
    private float beat;

    public AuroraView(Context c) {
        super(c);
        for (int i = 0; i < paints.length; i++) {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            int col = COLORS[i];
            int rgb = col & 0x00FFFFFF;
            p.setShader(new RadialGradient(0f, 0f, 1f,
                    new int[]{0xB0000000 | rgb, 0x40000000 | rgb, rgb},
                    new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
            paints[i] = p;
        }
    }

    /** Optional: make the clouds swell with the music. */
    public void setBeat(float b) { beat = b; }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight();
        canvas.drawColor(0xFF05060A);
        float t = (SystemClock.uptimeMillis() - start) / 1000f;
        float big = Math.max(w, h);
        for (int i = 0; i < paints.length; i++) {
            float[] c = CFG[i];
            float x = w * (0.5f + c[4] * (float) Math.sin(t * c[2] + c[0]));
            float y = h * (0.5f + c[5] * (float) Math.sin(t * c[3] + c[1]));
            float r = big * c[6] * (1f + 0.10f * beat + 0.04f * (float) Math.sin(t * 0.7f + i));
            canvas.save();
            canvas.translate(x, y);
            canvas.scale(r, r);
            canvas.drawCircle(0f, 0f, 1f, paints[i]);
            canvas.restore();
        }
        postInvalidateOnAnimation();
    }
}
