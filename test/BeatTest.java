import com.lunyx.beatcall.dsp.SpectrumAnalyzer;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** JVM tests for the DSP core. Run: see README. */
public class BeatTest {
    static int fails = 0;

    static void check(boolean ok, String msg) {
        System.out.println((ok ? "PASS  " : "FAIL  ") + msg);
        if (!ok) fails++;
    }

    static List<SpectrumAnalyzer.Frame> run(float[] pcm, int sr, float sens, SpectrumAnalyzer[] holder) {
        SpectrumAnalyzer an = new SpectrumAnalyzer(sr);
        an.setSensitivity(sens);
        if (holder != null) holder[0] = an;
        List<SpectrumAnalyzer.Frame> out = new ArrayList<>();
        float[] chunk = new float[1500]; // deliberately not a multiple of HOP
        for (int i = 0; i < pcm.length; i += chunk.length) {
            int n = Math.min(chunk.length, pcm.length - i);
            System.arraycopy(pcm, i, chunk, 0, n);
            an.push(chunk, n, out);
        }
        return out;
    }

    static float[] track(int sr, double seconds, double bpm, boolean kicks) {
        int n = (int) (seconds * sr);
        float[] x = new float[n];
        Random rnd = new Random(7);
        double beatLen = 60.0 / bpm;
        double n1 = 0, n2 = 0; // two-stage differentiator = high-pass, like a real hat
        for (int i = 0; i < n; i++) {
            double t = (double) i / sr;
            x[i] += 0.08f * (float) Math.sin(2 * Math.PI * 220 * t);       // pad
            x[i] += 0.02f * (float) Math.sin(2 * Math.PI * 3000 * t);
            // hats on off-beats
            double tb = (t + beatLen / 2) % beatLen;
            double g = rnd.nextGaussian();
            double hp1 = g - n1; n1 = g;
            double hp2 = hp1 - n2; n2 = hp1;
            if (tb < 0.04) x[i] += 0.12f * (float) (hp2 * Math.exp(-tb * 100));
            if (kicks) {
                double k = t % beatLen;
                if (k < 0.2) {
                    double f = 55 + 90 * Math.exp(-k * 35);
                    // integrate sweep phase analytically
                    double phase = 2 * Math.PI * (55 * k + 90 * (1 - Math.exp(-k * 35)) / 35);
                    x[i] += 0.8f * (float) (Math.sin(phase) * Math.exp(-k * 18));
                }
            }
        }
        return x;
    }

    public static void main(String[] args) {
        int sr = 44100;

        // 1) 120 BPM kick track: 12 s -> 24 kicks
        float[] pcm = track(sr, 12, 120, true);
        List<SpectrumAnalyzer.Frame> frames = run(pcm, sr, 1f, null);
        List<Double> beatTimes = new ArrayList<>();
        for (SpectrumAnalyzer.Frame f : frames) {
            if (f.onset) beatTimes.add((double) f.showAt / sr);
        }
        System.out.println("detected beats: " + beatTimes.size() + " -> " + beatTimes);
        check(beatTimes.size() >= 21 && beatTimes.size() <= 24, "beat count within 21..24 of 24 kicks (got " + beatTimes.size() + ")");
        int aligned = 0;
        for (double bt : beatTimes) {
            double nearest = Math.round(bt / 0.5) * 0.5;
            if (Math.abs(bt - nearest) < 0.07) aligned++;
        }
        check(beatTimes.size() > 0 && aligned == beatTimes.size(), "every beat lands within 70 ms of a kick (" + aligned + "/" + beatTimes.size() + ")");
        int goodIntervals = 0;
        for (int i = 1; i < beatTimes.size(); i++) {
            double d = beatTimes.get(i) - beatTimes.get(i - 1);
            if (Math.abs(d - 0.5) < 0.07) goodIntervals++;
        }
        check(beatTimes.size() > 1 && goodIntervals >= (beatTimes.size() - 1) * 0.9, "intervals ~0.5 s (" + goodIntervals + "/" + (beatTimes.size() - 1) + ")");
        float maxEnvBetween = 0;
        for (SpectrumAnalyzer.Frame f : frames) {
            double t = (double) f.showAt / sr;
            double ph = t % 0.5;
            if (ph > 0.3 && ph < 0.4 && f.beat > maxEnvBetween) maxEnvBetween = f.beat;
        }
        check(maxEnvBetween < 0.35f, "beat envelope has decayed between beats (max " + maxEnvBetween + ")");

        // 2) no kicks: should be (almost) no beats
        List<SpectrumAnalyzer.Frame> quiet = run(track(sr, 8, 120, false), sr, 1f, null);
        int falseBeats = 0;
        for (SpectrumAnalyzer.Frame f : quiet) if (f.onset) falseBeats++;
        check(falseBeats == 0, "no false beats without kicks (got " + falseBeats + ")");

        // 3) silence
        List<SpectrumAnalyzer.Frame> silence = run(new float[sr * 3], sr, 1f, null);
        int sb = 0;
        float maxBand = 0;
        for (SpectrumAnalyzer.Frame f : silence) {
            if (f.onset) sb++;
            for (float b : f.bands) maxBand = Math.max(maxBand, b);
        }
        check(sb == 0 && maxBand == 0f, "silence: no beats, flat spectrum");

        // 4) 1 kHz tone lands in the right band
        float[] tone = new float[sr * 2];
        for (int i = 0; i < tone.length; i++) tone[i] = 0.5f * (float) Math.sin(2 * Math.PI * 1000.0 * i / sr);
        SpectrumAnalyzer[] holder = new SpectrumAnalyzer[1];
        List<SpectrumAnalyzer.Frame> tf = run(tone, sr, 1f, holder);
        float[] bands = tf.get(tf.size() - 1).bands;
        int arg = 0;
        for (int i = 1; i < bands.length; i++) if (bands[i] > bands[arg]) arg = i;
        double fc = holder[0].bandCenterHz(arg);
        check(Math.abs(fc - 1000.0) / 1000.0 < 0.15, "1 kHz tone peaks in band " + arg + " centred at " + Math.round(fc) + " Hz");
        check(bands[arg] > 0.9f, "tone band is near full scale (" + bands[arg] + ")");

        // 5) sensitivity: low sensitivity should not detect more beats than high
        float[] soft = new float[pcm.length];
        for (int i = 0; i < soft.length; i++) {
            double k = ((double) i / sr) % 0.5;
            int beatIdx = (int) (((double) i / sr) / 0.5);
            float amp = (beatIdx % 2 == 0) ? 0.8f : 0.38f; // alternate loud / soft kicks
            if (k < 0.2) {
                double phase = 2 * Math.PI * (55 * k + 90 * (1 - Math.exp(-k * 35)) / 35);
                soft[i] += amp * (float) (Math.sin(phase) * Math.exp(-k * 18));
            }
            soft[i] += 0.08f * (float) Math.sin(2 * Math.PI * 220.0 * i / sr);
        }
        List<SpectrumAnalyzer.Frame> lowS = run(soft, sr, 0.4f, null);
        List<SpectrumAnalyzer.Frame> highS = run(soft, sr, 3f, null);
        int cl = 0, ch = 0;
        for (SpectrumAnalyzer.Frame f : lowS) if (f.onset) cl++;
        for (SpectrumAnalyzer.Frame f : highS) if (f.onset) ch++;
        check(cl <= ch && ch > cl, "sensitivity: soft kicks caught only at high setting (low=" + cl + ", high=" + ch + ")");

        System.out.println(fails == 0 ? "\nALL PASSED" : "\n" + fails + " FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }
}
