package com.lunyx.beatcall;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.util.Log;

import com.lunyx.beatcall.dsp.SpectrumAnalyzer;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Plays the ring song and exposes the analysis frame that matches what is being heard right now.
 * The whole song is decoded and analysed once, then playback position picks the frame, so the
 * beat flashes line up with the audio hardware clock rather than with a decode thread.
 */
public final class AudioEngine {
    private static final String TAG = "BeatCall";
    private static final int MAX_SECONDS = 60;
    private static final AudioEngine INSTANCE = new AudioEngine();

    public static AudioEngine get() { return INSTANCE; }

    private static final class Pcm {
        short[] data; int sr; int ch; int nFrames;
    }

    private static final class Track {
        String key; short[] pcm; int sr; int ch; int nFrames;
        long[] showAt; SpectrumAnalyzer.Frame[] frames;
    }

    private volatile boolean running;
    private volatile Track track;
    private volatile AudioTrack out;
    private volatile long silentStartNs;
    private volatile int offsetMs;
    private volatile Track cache;
    private int generation;
    private AudioManager am;
    private AudioFocusRequest focus;
    private Vibrator vibrator;

    private AudioEngine() { }

    public boolean isRunning() { return running; }

    /** Decode and analyse the configured song ahead of time so the first ring starts instantly. */
    public void warmUp(Context ctx) {
        final Context app = ctx.getApplicationContext();
        new Thread(() -> {
            try {
                Prefs p = new Prefs(app);
                File s = p.songFile();
                if (s != null) obtain(app, s.getAbsolutePath(), null, p.sensitivity(), s.lastModified());
            } catch (Throwable e) {
                Log.w(TAG, "warm-up failed", e);
            }
        }, "beatcall-warm").start();
    }

    public synchronized void start(Context ctx, boolean forceAudible) {
        if (running) return;
        final Context app = ctx.getApplicationContext();
        running = true;
        track = null;
        out = null;
        final int gen = ++generation;
        final Prefs prefs = new Prefs(app);
        offsetMs = prefs.syncOffsetMs();
        am = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
        int mode = am.getRingerMode();
        boolean audible = forceAudible || mode == AudioManager.RINGER_MODE_NORMAL;
        if (!forceAudible && mode != AudioManager.RINGER_MODE_SILENT) startVibration(app);
        new Thread(() -> run(app, prefs, audible, gen), "beatcall-ring").start();
    }

    public synchronized void stop() {
        if (!running) return;
        running = false;
        generation++;
        AudioTrack a = out;
        out = null;
        track = null;
        if (a != null) {
            try { a.setVolume(0f); } catch (Exception ignored) { }
        }
        stopVibration();
        if (am != null && focus != null) {
            try { am.abandonAudioFocusRequest(focus); } catch (Exception ignored) { }
            focus = null;
        }
    }

    /** Volume-key behaviour: silence the sound and vibration, keep the visuals going. */
    public void silence() {
        AudioTrack a = out;
        if (a != null) {
            try { a.setVolume(0f); } catch (Exception ignored) { }
        }
        stopVibration();
    }

    /** Frame to draw right now. Never null. */
    public SpectrumAnalyzer.Frame currentFrame() {
        Track t = track;
        if (!running || t == null || t.frames.length == 0) {
            return SpectrumAnalyzer.synth(SystemClock.uptimeMillis());
        }
        long pos;
        AudioTrack a = out;
        if (a != null) {
            try {
                pos = a.getPlaybackHeadPosition() & 0xFFFFFFFFL;
            } catch (Exception e) {
                pos = 0;
            }
        } else {
            pos = (System.nanoTime() - silentStartNs) * t.sr / 1_000_000_000L;
        }
        pos += (long) offsetMs * t.sr / 1000L;
        pos = Math.floorMod(pos, (long) t.nFrames);
        int lo = 0, hi = t.showAt.length - 1;
        while (lo < hi) {
            int mid = (lo + hi + 1) >>> 1;
            if (t.showAt[mid] <= pos) lo = mid; else hi = mid - 1;
        }
        return t.frames[lo];
    }

    // ------------------------------------------------------------------ internals

    private boolean alive(int gen) { return running && gen == generation; }

    private void run(Context app, Prefs prefs, boolean audible, int gen) {
        Track t = null;
        try {
            File song = prefs.songFile();
            if (song != null) {
                t = obtain(app, song.getAbsolutePath(), null, prefs.sensitivity(), song.lastModified());
            }
        } catch (Throwable e) {
            Log.w(TAG, "song decode failed, falling back to system ringtone", e);
        }
        if (t == null && alive(gen)) {
            try {
                Uri u = RingtoneManager.getActualDefaultRingtoneUri(app, RingtoneManager.TYPE_RINGTONE);
                if (u != null) t = obtain(app, null, u, prefs.sensitivity(), 0);
            } catch (Throwable e) {
                Log.w(TAG, "system ringtone decode failed, using synthetic visuals", e);
            }
        }
        if (t == null || !alive(gen)) return;

        AudioTrack at = null;
        if (audible) {
            try { at = makeTrack(t); } catch (Throwable e) { Log.w(TAG, "AudioTrack failed", e); }
        }
        synchronized (this) {
            if (gen != generation) {
                if (at != null) at.release();
                return;
            }
            track = t;
            out = at;
            silentStartNs = System.nanoTime();
        }
        if (at == null) return;

        requestFocus();
        try {
            at.play();
            int chunk = Math.max(1024, t.sr * t.ch / 10);
            while (alive(gen)) {
                int off = 0;
                while (off < t.pcm.length && alive(gen)) {
                    int w = at.write(t.pcm, off, Math.min(chunk, t.pcm.length - off));
                    if (w <= 0) return;
                    off += w;
                }
            }
        } catch (Throwable e) {
            Log.w(TAG, "playback loop ended", e);
        } finally {
            synchronized (this) {
                if (out == at) {
                    out = null;
                    silentStartNs = System.nanoTime();
                }
            }
            try { at.pause(); at.flush(); } catch (Exception ignored) { }
            at.release();
        }
    }

    private AudioTrack makeTrack(Track t) {
        int mask = t.ch == 1 ? AudioFormat.CHANNEL_OUT_MONO : AudioFormat.CHANNEL_OUT_STEREO;
        int min = AudioTrack.getMinBufferSize(t.sr, mask, AudioFormat.ENCODING_PCM_16BIT);
        int buf = Math.max(min, t.sr * t.ch * 2 / 4);
        return new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build())
                .setAudioFormat(new AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(t.sr)
                        .setChannelMask(mask)
                        .build())
                .setBufferSizeInBytes(buf)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build();
    }

    private void requestFocus() {
        if (am == null) return;
        try {
            focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                    .build();
            am.requestAudioFocus(focus);
        } catch (Exception ignored) { }
    }

    @SuppressWarnings("deprecation")
    private void startVibration(Context app) {
        vibrator = (Vibrator) app.getSystemService(Context.VIBRATOR_SERVICE);
        if (vibrator == null || !vibrator.hasVibrator()) return;
        vibrator.vibrate(VibrationEffect.createWaveform(new long[]{0, 600, 400}, 0),
                new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).build());
    }

    private void stopVibration() {
        if (vibrator != null) {
            try { vibrator.cancel(); } catch (Exception ignored) { }
            vibrator = null;
        }
    }

    private Track obtain(Context app, String path, Uri uri, float sens, long stamp) throws IOException {
        String key = (path != null ? path : String.valueOf(uri)) + "|" + stamp + "|" + sens;
        Track c = cache;
        if (c != null && c.key.equals(key)) return c;
        Pcm d = decode(app, path, uri);
        Track t = analyse(d, sens);
        t.key = key;
        cache = t;
        return t;
    }

    private static Track analyse(Pcm d, float sens) throws IOException {
        SpectrumAnalyzer an = new SpectrumAnalyzer(d.sr);
        an.setSensitivity(sens);
        List<SpectrumAnalyzer.Frame> frames = new ArrayList<>();
        float[] chunk = new float[4096];
        for (int i = 0; i < d.nFrames; i += chunk.length) {
            int m = Math.min(chunk.length, d.nFrames - i);
            for (int k = 0; k < m; k++) {
                float s = 0f;
                for (int c = 0; c < d.ch; c++) s += d.data[(i + k) * d.ch + c];
                chunk[k] = s / (d.ch * 32768f);
            }
            an.push(chunk, m, frames);
        }
        if (frames.isEmpty()) throw new IOException("track too short to analyse");
        Track t = new Track();
        t.pcm = d.data; t.sr = d.sr; t.ch = d.ch; t.nFrames = d.nFrames;
        t.frames = frames.toArray(new SpectrumAnalyzer.Frame[0]);
        t.showAt = new long[t.frames.length];
        for (int i = 0; i < t.frames.length; i++) t.showAt[i] = t.frames[i].showAt;
        return t;
    }

    private static Pcm decode(Context c, String path, Uri uri) throws IOException {
        MediaExtractor ex = new MediaExtractor();
        MediaCodec codec = null;
        try {
            if (path != null) ex.setDataSource(path); else ex.setDataSource(c, uri, null);
            int ti = -1;
            MediaFormat fmt = null;
            for (int i = 0; i < ex.getTrackCount(); i++) {
                MediaFormat f = ex.getTrackFormat(i);
                String m = f.getString(MediaFormat.KEY_MIME);
                if (m != null && m.startsWith("audio/")) { ti = i; fmt = f; break; }
            }
            if (ti < 0) throw new IOException("no audio track");
            ex.selectTrack(ti);
            codec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME));
            codec.configure(fmt, null, null, 0);
            codec.start();

            int sr = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE);
            int ch = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
            short[] buf = new short[sr * ch * 8];
            int n = 0;
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean inDone = false, outDone = false;
            long deadline = SystemClock.elapsedRealtime() + 25_000;

            while (!outDone && SystemClock.elapsedRealtime() < deadline) {
                if (!inDone) {
                    int ii = codec.dequeueInputBuffer(10_000);
                    if (ii >= 0) {
                        ByteBuffer ib = codec.getInputBuffer(ii);
                        int sz = ex.readSampleData(ib, 0);
                        if (sz < 0) {
                            codec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inDone = true;
                        } else {
                            codec.queueInputBuffer(ii, 0, sz, ex.getSampleTime(), 0);
                            ex.advance();
                        }
                    }
                }
                int oi = codec.dequeueOutputBuffer(info, 10_000);
                if (oi >= 0) {
                    ByteBuffer ob = codec.getOutputBuffer(oi);
                    if (info.size > 0 && ob != null) {
                        ob.position(info.offset);
                        ob.limit(info.offset + info.size);
                        ShortBuffer sb = ob.order(ByteOrder.nativeOrder()).asShortBuffer();
                        int cnt = sb.remaining();
                        if (n + cnt > buf.length) buf = Arrays.copyOf(buf, Math.max(buf.length * 2, n + cnt));
                        sb.get(buf, n, cnt);
                        n += cnt;
                    }
                    codec.releaseOutputBuffer(oi, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outDone = true;
                    if (n >= MAX_SECONDS * sr * ch) outDone = true;
                } else if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat of = codec.getOutputFormat();
                    sr = of.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                    ch = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                }
            }

            n -= n % ch;
            if (n < sr * ch) throw new IOException("decoded less than one second");

            short[] pcm;
            int outCh = ch;
            if (ch > 2) {                       // keep front L/R only
                int frames = n / ch;
                pcm = new short[frames * 2];
                for (int i = 0; i < frames; i++) {
                    pcm[2 * i] = buf[i * ch];
                    pcm[2 * i + 1] = buf[i * ch + 1];
                }
                outCh = 2;
            } else {
                pcm = Arrays.copyOf(buf, n);
            }
            int frames = pcm.length / outCh;
            int fade = Math.min(sr / 50, frames / 4);   // 20 ms edges so the loop point doesn't click
            for (int i = 0; i < fade; i++) {
                float g = (float) i / fade;
                for (int k = 0; k < outCh; k++) {
                    pcm[i * outCh + k] = (short) (pcm[i * outCh + k] * g);
                    int j = (frames - 1 - i) * outCh + k;
                    pcm[j] = (short) (pcm[j] * g);
                }
            }
            Pcm d = new Pcm();
            d.data = pcm; d.sr = sr; d.ch = outCh; d.nFrames = frames;
            return d;
        } catch (IllegalStateException | IllegalArgumentException e) {
            throw new IOException("decode failed: " + e.getMessage(), e);
        } finally {
            if (codec != null) {
                try { codec.stop(); } catch (Exception ignored) { }
                codec.release();
            }
            ex.release();
        }
    }
}
