package com.lunyx.beatcall.dsp;

import java.util.List;

/**
 * Turns a mono PCM stream into display frames: 64 log-spaced spectrum bands plus a beat envelope.
 * Pure Java. Feed it samples in order; it emits one Frame per HOP samples.
 */
public final class SpectrumAnalyzer {
    public static final int FFT_SIZE = 2048;
    public static final int HOP = 1024;
    public static final int BANDS = 64;

    /** One analysis result. showAt is the playback position (in sample frames) when it should be displayed. */
    public static final class Frame {
        public final long showAt;
        public final float[] bands;   // 0..1 each
        public final float beat;      // 1.0 on a detected beat, decaying toward 0
        public final boolean onset;   // true only on the frame where a beat was detected
        public final float level;     // overall loudness 0..1

        public Frame(long showAt, float[] bands, float beat, boolean onset, float level) {
            this.showAt = showAt;
            this.bands = bands;
            this.beat = beat;
            this.onset = onset;
            this.level = level;
        }
    }

    private final int sampleRate;
    private final Fft fft = new Fft(FFT_SIZE);
    private final float[] window = new float[FFT_SIZE];
    private final float sumWindow;
    private final float[] ring = new float[FFT_SIZE];
    private final float[] re = new float[FFT_SIZE];
    private final float[] im = new float[FFT_SIZE];
    private final float[] mag = new float[FFT_SIZE / 2];
    private final int[] lo = new int[BANDS];
    private final int[] hi = new int[BANDS];
    private final float[] tilt = new float[BANDS];
    private final double fMin = 40.0;
    private final double fMax;

    private int ringPos = 0;
    private long total = 0;
    private int sinceHop = 0;

    private final int kickLoBin;
    private final int kickHiBin;
    private final float[] hist = new float[43];
    private int histCount = 0;
    private int histPos = 0;
    private float prevEnergy = 0f;
    private float env = 0f;
    private long lastBeatAt = Long.MIN_VALUE / 2;
    private volatile float sensitivity = 1f;

    public SpectrumAnalyzer(int sampleRate) {
        this.sampleRate = sampleRate;
        double sum = 0;
        for (int i = 0; i < FFT_SIZE; i++) {
            window[i] = (float) (0.5 * (1.0 - Math.cos(2.0 * Math.PI * i / (FFT_SIZE - 1))));
            sum += window[i];
        }
        sumWindow = (float) sum;
        fMax = Math.min(16000.0, sampleRate * 0.45);
        double ratio = fMax / fMin;
        double bw = (double) sampleRate / FFT_SIZE;
        for (int b = 0; b < BANDS; b++) {
            double f0 = fMin * Math.pow(ratio, (double) b / BANDS);
            double f1 = fMin * Math.pow(ratio, (double) (b + 1) / BANDS);
            int l = Math.max(1, (int) Math.round(f0 / bw));
            int h = Math.max(l + 1, (int) Math.round(f1 / bw));
            lo[b] = Math.min(l, FFT_SIZE / 2 - 1);
            hi[b] = Math.min(h, FFT_SIZE / 2);
            double fc = Math.sqrt(f0 * f1);
            tilt[b] = fc > 500.0 ? (float) (3.0 * Math.log(fc / 500.0) / Math.log(2.0)) : 0f;
        }
        kickLoBin = Math.max(1, (int) Math.ceil(40.0 / bw));
        kickHiBin = Math.max(kickLoBin, (int) Math.floor(160.0 / bw));
    }

    public void setSensitivity(float s) {
        sensitivity = Math.max(0.3f, Math.min(3f, s));
    }

    public double bandCenterHz(int b) {
        double ratio = fMax / fMin;
        double f0 = fMin * Math.pow(ratio, (double) b / BANDS);
        double f1 = fMin * Math.pow(ratio, (double) (b + 1) / BANDS);
        return Math.sqrt(f0 * f1);
    }

    /** Push len mono samples (-1..1). Completed frames are appended to out. */
    public void push(float[] mono, int len, List<Frame> out) {
        for (int i = 0; i < len; i++) {
            ring[ringPos] = mono[i];
            ringPos = (ringPos + 1) % FFT_SIZE;
            total++;
            if (++sinceHop >= HOP) {
                sinceHop = 0;
                if (total >= FFT_SIZE) {
                    out.add(analyze());
                }
            }
        }
    }

    private Frame analyze() {
        for (int i = 0; i < FFT_SIZE; i++) {
            re[i] = ring[(ringPos + i) % FFT_SIZE] * window[i];
            im[i] = 0f;
        }
        fft.transform(re, im);
        float scale = 2f / sumWindow;
        for (int k = 0; k < FFT_SIZE / 2; k++) {
            mag[k] = (float) Math.sqrt(re[k] * re[k] + im[k] * im[k]) * scale;
        }

        float[] bands = new float[BANDS];
        float levelSum = 0f;
        for (int b = 0; b < BANDS; b++) {
            float m = 0f;
            for (int k = lo[b]; k < hi[b]; k++) {
                if (mag[k] > m) m = mag[k];
            }
            float db = 20f * (float) Math.log10(m + 1e-9f);
            float v = (db + 70f + tilt[b]) / 62f;
            if (v < 0f) v = 0f;
            if (v > 1f) v = 1f;
            bands[b] = v;
            levelSum += v;
        }

        // Kick-range energy for beat detection
        float energy = 0f;
        for (int k = kickLoBin; k <= kickHiBin; k++) {
            energy += mag[k] * mag[k];
        }

        boolean onset = false;
        float sens = sensitivity;
        if (histCount >= 10 && energy > 1e-5f) {
            float mean = 0f;
            for (int i = 0; i < histCount; i++) mean += hist[i];
            mean /= histCount;
            float var = 0f;
            for (int i = 0; i < histCount; i++) {
                float d = hist[i] - mean;
                var += d * d;
            }
            float std = (float) Math.sqrt(var / histCount);
            float thr = mean + (1.2f / sens) * std;
            boolean rising = energy > prevEnergy * 1.05f;
            boolean strong = energy > mean * (1f + 0.4f / sens);
            long refractory = (long) (0.27 * sampleRate);
            if (energy > thr && rising && strong && total - lastBeatAt > refractory) {
                onset = true;
                lastBeatAt = total;
            }
        }
        hist[histPos] = energy;
        histPos = (histPos + 1) % hist.length;
        if (histCount < hist.length) histCount++;
        prevEnergy = energy;

        if (onset) env = 1f; else env *= 0.86f;

        return new Frame(total - FFT_SIZE / 2, bands, env, onset, levelSum / BANDS);
    }

    /** Idle animation used when there is no analysable audio (silent mode, system ringtone). */
    public static Frame synth(long nowMs) {
        float phase = (nowMs % 500L) / 500f;
        float beat = (float) Math.exp(-phase * 4.0);
        float[] bands = new float[BANDS];
        for (int i = 0; i < BANDS; i++) {
            float v = 0.22f + 0.45f * beat * (1f - 0.7f * i / BANDS)
                    + 0.12f * (float) Math.sin(nowMs / 300.0 + i * 0.45);
            bands[i] = Math.max(0f, Math.min(1f, v));
        }
        return new Frame(0, bands, beat, phase < 0.05f, 0.4f);
    }
}
