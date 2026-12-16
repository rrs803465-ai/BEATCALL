package com.lunyx.beatcall;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/** Round call button that swells and throws a halo on every beat. */
public final class PulseButton extends View {
    private final Paint disc = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint halo = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint icon = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arc = new RectF();
    private final float rotation;
    private float beat;

    /** rotation 0 draws the flat hang-up handset, -135 the upright answer handset. */
    public PulseButton(Context c, int color, float rotation) {
        super(c);
        this.rotation = rotation;
        disc.setColor(color);
        halo.setColor(color);
        icon.setColor(0xFFFFFFFF);
        icon.setStyle(Paint.Style.STROKE);
        icon.setStrokeCap(Paint.Cap.ROUND);
    }

    public void setBeat(float b) {
        if (Math.abs(b - beat) > 0.004f) {
            beat = b;
            invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float cx = getWidth() / 2f, cy = getHeight() / 2f;
        float r = Math.min(getWidth(), getHeight()) * 0.25f;

        halo.setAlpha((int) (120 * beat));
        canvas.drawCircle(cx, cy, r * (1f + 0.6f * beat), halo);
        float rr = r * (1f + 0.14f * beat);
        canvas.drawCircle(cx, cy, rr, disc);

        canvas.save();
        canvas.translate(cx, cy);
        canvas.rotate(rotation);
        float R = rr * 0.46f;
        icon.setStrokeWidth(rr * 0.26f);
        arc.set(-R, -R * 0.6f, R, R * 1.4f);
        canvas.drawArc(arc, 205f, 130f, false, icon);
        float ex = (float) Math.cos(Math.toRadians(205)) * R;
        float ey = (float) Math.sin(Math.toRadians(205)) * R * 1.0f + R * 0.4f;
        canvas.drawLine(ex, ey, ex, ey + rr * 0.26f, icon);
        canvas.drawLine(-ex, ey, -ex, ey + rr * 0.26f, icon);
        canvas.restore();
    }
}
