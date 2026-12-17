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
    private final float radiusFrac;
    private float beat;

    /** rotation 0 draws the flat hang-up handset, -135 the upright answer handset. */
    public PulseButton(Context c, int color, float rotation) {
        this(c, color, rotation, 0.25f);
    }

    /** radiusFrac is the disc radius as a fraction of the view's shorter side (0.5 fills the view). */
    public PulseButton(Context c, int color, float rotation, float radiusFrac) {
        super(c);
        this.rotation = rotation;
        this.radiusFrac = radiusFrac;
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
        float r = Math.min(getWidth(), getHeight()) * radiusFrac;

        if (beat > 0.01f) {
            halo.setAlpha((int) (120 * beat));
            canvas.drawCircle(cx, cy, r * (1f + 0.6f * beat), halo);
        }
        float rr = r * (1f + 0.14f * beat);
        canvas.drawCircle(cx, cy, rr, disc);

        canvas.save();
        canvas.translate(cx, cy);
        canvas.rotate(rotation);
        HANDSET.draw(canvas, icon, arc, rr);
        canvas.restore();
    }

    /** Handset glyph, shared so the render check in the test folder uses the same numbers. */
    static final class HANDSET {
        static final float ARC_START = 205f, ARC_SWEEP = 130f;
        static void draw(Canvas canvas, Paint icon, RectF arc, float rr) {
            float R = rr * 0.46f;
            icon.setStrokeWidth(rr * 0.26f);
            arc.set(-R, -R * 0.6f, R, R * 1.4f);
            canvas.drawArc(arc, ARC_START, ARC_SWEEP, false, icon);
            float ex = (float) Math.cos(Math.toRadians(ARC_START)) * R;
            float ey = (float) Math.sin(Math.toRadians(ARC_START)) * R + R * 0.4f;
            canvas.drawLine(ex, ey, ex, ey + rr * 0.26f, icon);
            canvas.drawLine(-ex, ey, -ex, ey + rr * 0.26f, icon);
        }
    }
}
