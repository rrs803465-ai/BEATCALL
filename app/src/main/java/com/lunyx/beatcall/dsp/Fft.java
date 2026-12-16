package com.lunyx.beatcall.dsp;

/** In-place radix-2 FFT. No Android dependencies, so it runs on a plain JVM for tests. */
public final class Fft {
    private final int n;
    private final float[] cos;
    private final float[] sin;
    private final int[] rev;

    public Fft(int n) {
        if (n < 2 || Integer.bitCount(n) != 1) {
            throw new IllegalArgumentException("n must be a power of two");
        }
        this.n = n;
        cos = new float[n / 2];
        sin = new float[n / 2];
        rev = new int[n];
        for (int i = 0; i < n / 2; i++) {
            double a = -2.0 * Math.PI * i / n;
            cos[i] = (float) Math.cos(a);
            sin[i] = (float) Math.sin(a);
        }
        int bits = Integer.numberOfTrailingZeros(n);
        for (int i = 0; i < n; i++) {
            rev[i] = Integer.reverse(i) >>> (32 - bits);
        }
    }

    public void transform(float[] re, float[] im) {
        for (int i = 0; i < n; i++) {
            int j = rev[i];
            if (j > i) {
                float t = re[i]; re[i] = re[j]; re[j] = t;
                t = im[i]; im[i] = im[j]; im[j] = t;
            }
        }
        for (int size = 2; size <= n; size <<= 1) {
            int half = size >> 1;
            int step = n / size;
            for (int i = 0; i < n; i += size) {
                for (int j = 0, k = 0; j < half; j++, k += step) {
                    int a = i + j;
                    int b = a + half;
                    float tr = re[b] * cos[k] - im[b] * sin[k];
                    float ti = re[b] * sin[k] + im[b] * cos[k];
                    re[b] = re[a] - tr;
                    im[b] = im[a] - ti;
                    re[a] += tr;
                    im[a] += ti;
                }
            }
        }
    }
}
