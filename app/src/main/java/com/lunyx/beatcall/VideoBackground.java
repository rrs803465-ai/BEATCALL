package com.lunyx.beatcall;

import android.content.Context;
import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.media.MediaPlayer;
import android.view.Surface;
import android.view.TextureView;

/** Looping, muted, centre-cropped mp4 that fills its parent. Transparent when no file is set. */
public final class VideoBackground extends TextureView implements TextureView.SurfaceTextureListener {
    private MediaPlayer player;
    private Surface surface;
    private String path;
    private Runnable onFailed;
    private int vw, vh;

    public VideoBackground(Context c) {
        super(c);
        setSurfaceTextureListener(this);
    }

    /** Called on the UI thread when the file cannot be played, so a fallback can show. */
    public void setOnFailed(Runnable r) { onFailed = r; }

    private void failed() {
        stop();
        if (onFailed != null) post(onFailed);
    }

    public void setSource(String p) {
        path = p;
        if (isAvailable()) start(getSurfaceTexture()); else if (p == null) stop();
    }

    private void start(SurfaceTexture st) {
        stop();
        if (path == null || st == null) return;
        try {
            surface = new Surface(st);
            player = new MediaPlayer();
            player.setSurface(surface);
            player.setDataSource(path);
            player.setLooping(true);
            player.setVolume(0f, 0f);
            player.setOnVideoSizeChangedListener((m, w, h) -> { vw = w; vh = h; fit(); });
            player.setOnPreparedListener(MediaPlayer::start);
            player.setOnErrorListener((m, what, extra) -> { failed(); return true; });
            player.prepareAsync();
        } catch (Exception e) {
            failed();
        }
    }

    private void stop() {
        if (player != null) {
            try { player.release(); } catch (Exception ignored) { }
            player = null;
        }
        if (surface != null) {
            surface.release();
            surface = null;
        }
    }

    /** TextureView stretches by default; undo that and crop to fill. */
    private void fit() {
        int w = getWidth(), h = getHeight();
        if (vw == 0 || vh == 0 || w == 0 || h == 0) return;
        float viewRatio = (float) w / h, videoRatio = (float) vw / vh;
        float sx = 1f, sy = 1f;
        if (videoRatio > viewRatio) sx = videoRatio / viewRatio; else sy = viewRatio / videoRatio;
        Matrix m = new Matrix();
        m.setScale(sx, sy, w / 2f, h / 2f);
        setTransform(m);
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) { super.onSizeChanged(w, h, ow, oh); fit(); }
    @Override public void onSurfaceTextureAvailable(SurfaceTexture st, int w, int h) { if (path != null) start(st); }
    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture st, int w, int h) { fit(); }
    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture st) { stop(); return true; }
    @Override public void onSurfaceTextureUpdated(SurfaceTexture st) { }
}
