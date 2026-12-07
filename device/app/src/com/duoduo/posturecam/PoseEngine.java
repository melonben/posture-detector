package com.duoduo.posturecam;

import android.content.Context;
import android.util.Log;

import org.tensorflow.lite.Interpreter;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

public class PoseEngine {
    private static final String TAG = "PostureCam";
    private static final int IN = 192;
    private static final int KP = 17;

    private final Interpreter interpreter;
    private final ByteBuffer input = ByteBuffer.allocateDirect(IN * IN * 3).order(ByteOrder.nativeOrder());
    private final ByteBuffer output = ByteBuffer.allocateDirect(KP * 3 * 4).order(ByteOrder.nativeOrder());
    private final float[] out = new float[KP * 3];
    private long lastMs = 0;

    public PoseEngine(Context ctx) throws IOException {
        byte[] model = readAll(ctx.getAssets().open("models/movenet_lightning.tflite"));
        ByteBuffer m = ByteBuffer.allocateDirect(model.length).order(ByteOrder.nativeOrder());
        m.put(model).rewind();
        interpreter = new Interpreter(m, new Interpreter.Options()
                .setNumThreads(2)
                .setUseXNNPACK(false));
        for (int i = 0; i < 2; i++) {
            input.rewind();
            output.rewind();
            interpreter.run(input, output);
        }
    }

    public Pose detect(byte[] nv21, int w, int h, int rot) {
        long t0 = System.nanoTime();
        int uw = (rot % 180 == 0) ? w : h;
        int uh = (rot % 180 == 0) ? h : w;
        float scale = Math.min(IN / (float) uw, IN / (float) uh);
        int dw = Math.max(1, Math.round(uw * scale));
        int dh = Math.max(1, Math.round(uh * scale));
        int padx = (IN - dw) / 2;
        int pady = (IN - dh) / 2;

        input.rewind();
        for (int i = 0; i < IN * IN * 3; i++) input.put((byte) 0);

        final int uvOff = w * h;
        final int hw = w >> 1;
        for (int dy = 0; dy < dh; dy++) {
            float uy = (dy + 0.5f) / scale;
            int row = ((pady + dy) * IN + padx) * 3;
            for (int dx = 0; dx < dw; dx++) {
                float ux = (dx + 0.5f) / scale;
                int sx, sy;
                switch (rot) {
                    case 90:  sx = (int) uy; sy = (int) (h - 1 - ux); break;
                    case 180: sx = (int) (w - 1 - ux); sy = (int) (h - 1 - uy); break;
                    case 270: sx = (int) (w - 1 - uy); sy = (int) ux; break;
                    default:  sx = (int) ux; sy = (int) uy; break;
                }
                if (sx < 0) sx = 0; else if (sx >= w) sx = w - 1;
                if (sy < 0) sy = 0; else if (sy >= h) sy = h - 1;
                int yv = nv21[sy * w + sx] & 0xff;
                int uvp = uvOff + (sy >> 1) * hw + (sx >> 1);
                int v = nv21[uvp] & 0xff;
                int u = nv21[uvp + 1] & 0xff;
                int r = yv + (int) (1.402f * (v - 128));
                int g = yv - (int) (0.344136f * (u - 128) + 0.714136f * (v - 128));
                int b = yv + (int) (1.772f * (u - 128));
                if (r < 0) r = 0; else if (r > 255) r = 255;
                if (g < 0) g = 0; else if (g > 255) g = 255;
                if (b < 0) b = 0; else if (b > 255) b = 255;
                int idx = row + dx * 3;
                input.put(idx, (byte) r);
                input.put(idx + 1, (byte) g);
                input.put(idx + 2, (byte) b);
            }
        }

        input.rewind();
        output.rewind();
        interpreter.run(input, output);
        output.rewind();
        for (int i = 0; i < KP * 3; i++) out[i] = output.getFloat();

        Pose p = new Pose();
        float sum = 0f;
        for (int i = 0; i < KP; i++) {
            float yn = out[i * 3];
            float xn = out[i * 3 + 1];
            float sc = out[i * 3 + 2];
            float dx = xn * IN;
            float dy = yn * IN;
            float ux = (dx - padx) / scale;
            float uy = (dy - pady) / scale;
            p.x[i] = ux / uw;
            p.y[i] = uy / uh;
            p.s[i] = sc;
            sum += sc;
        }
        p.conf = sum / KP;
        p.valid = true;
        lastMs = (System.nanoTime() - t0) / 1000000L;
        return p;
    }

    public long lastMs() {
        return lastMs;
    }

    private static byte[] readAll(InputStream is) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] b = new byte[8192];
        int n;
        while ((n = is.read(b)) > 0) bos.write(b, 0, n);
        is.close();
        return bos.toByteArray();
    }
}
