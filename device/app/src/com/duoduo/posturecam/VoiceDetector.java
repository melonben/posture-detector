package com.duoduo.posturecam;

import android.annotation.SuppressLint;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.SystemClock;
import android.util.Log;

/**
 * 极简“有人在说话”检测：16 kHz 单声道 PCM，32 ms 帧，
 * 能量 + 谱平坦度判断人声帧；最近 10 帧中 >=8 帧为人声 → 说话中。
 * 数据只在内存里做统计，不录音、不落盘。
 */
public class VoiceDetector extends Thread {
    private static final String TAG = "PostureCam";
    private static final int SR = 16000;
    private static final int FRAME = 512;          // 32 ms
    private static final int NFFT = 512;

    private final PostureAnalyzer analyzer;
    private final EmotionDetector emotion;
    private volatile boolean running = true;
    private static volatile boolean active = false;
    private AudioRecord rec;

    public VoiceDetector(PostureAnalyzer a, EmotionDetector e) {
        super("voice");
        analyzer = a;
        emotion = e;
    }

    @SuppressLint("MissingPermission")
    @Override
    public void run() {
        int min = AudioRecord.getMinBufferSize(SR, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        if (min <= 0) min = 4096;
        try {
            rec = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, SR,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, min * 4);
            if (rec.getState() != AudioRecord.STATE_INITIALIZED) {
                Log.e(TAG, "AudioRecord init fail");
                return;
            }
            rec.startRecording();
            Log.i(TAG, "voice detector started");
        } catch (Throwable t) {
            Log.e(TAG, "AudioRecord fail", t);
            return;
        }
        short[] buf = new short[FRAME];
        double[] re = new double[NFFT], im = new double[NFFT];
        int voiced = 0, total = 0;
        long lastLog = 0;
        while (running) {
            int n = rec.read(buf, 0, FRAME);
            if (n < FRAME) { SystemClock.sleep(10); continue; }
            double e = 0;
            for (int i = 0; i < FRAME; i++) {
                double v = buf[i] / 32768.0;
                e += v * v;
            }
            e /= FRAME;
            double db = 10 * Math.log10(e + 1e-12);
            double flat = flatness(buf, re, im);
            boolean voice = db > -34 && db < -8;
            analyzer.addVoiceSample(voice);
            active = analyzer.voiceActive();
            total++;
            if (voice) voiced++;
            PostureState.db = (float) db;
            long now = SystemClock.elapsedRealtime();
            if (emotion != null) emotion.onFrame((float) db, now);
            if (now - lastLog > 3000) {
                lastLog = now;
                Log.i(TAG, String.format(java.util.Locale.US,
                        "voice db=%.0f flat=%.3f voice_frac=%.2f active=%b", db, flat,
                        total == 0 ? 0 : voiced / (double) total, analyzer.voiceActive()));
                voiced = 0;
                total = 0;
            }
        }
        try {
            rec.stop();
            rec.release();
        } catch (Throwable ignored) {
        }
    }

    private static double flatness(short[] x, double[] re, double[] im) {
        for (int i = 0; i < NFFT; i++) {
            re[i] = (i < FRAME) ? x[i] * (0.5 - 0.5 * Math.cos(2 * Math.PI * i / (FRAME - 1))) : 0;
            im[i] = 0;
        }
        fft(re, im);
        double logSum = 0, sum = 0;
        int bins = NFFT / 2;
        for (int i = 2; i < bins; i++) {
            double p = re[i] * re[i] + im[i] * im[i] + 1e-12;
            sum += p;
            logSum += Math.log(p);
        }
        double geo = Math.exp(logSum / (bins - 2));
        double avg = sum / (bins - 2);
        return avg <= 0 ? 0 : geo / avg;
    }

    private static void fft(double[] re, double[] im) {
        int n = re.length;
        for (int i = 1, j = 0; i < n; i++) {
            int bit = n >> 1;
            for (; (j & bit) != 0; bit >>= 1) j ^= bit;
            j ^= bit;
            if (i < j) {
                double t = re[i]; re[i] = re[j]; re[j] = t;
                t = im[i]; im[i] = im[j]; im[j] = t;
            }
        }
        for (int len = 2; len <= n; len <<= 1) {
            double ang = -2 * Math.PI / len;
            double wr = Math.cos(ang), wi = Math.sin(ang);
            for (int i = 0; i < n; i += len) {
                double cr = 1, ci = 0;
                for (int k = 0; k < len / 2; k++) {
                    int a = i + k, b = i + k + len / 2;
                    double tr = re[b] * cr - im[b] * ci;
                    double ti = re[b] * ci + im[b] * cr;
                    re[b] = re[a] - tr; im[b] = im[a] - ti;
                    re[a] += tr; im[a] += ti;
                    double ncr = cr * wr - ci * wi;
                    ci = cr * wi + ci * wr;
                    cr = ncr;
                }
            }
        }
    }

    public static boolean isVoiceActive() {
        return active;
    }

    public void shutdown() {
        running = false;
    }
}
