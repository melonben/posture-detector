package com.duoduo.posturecam;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.os.SystemClock;
import android.view.View;

public class PoseOverlayView extends View {
    private static final int[][] LINKS = {
            {3, 5}, {4, 6}, {5, 11}, {6, 12}, {11, 13}, {12, 14},
            {5, 7}, {7, 9}, {6, 8}, {8, 10}, {0, 1}, {0, 2}, {1, 3}, {2, 4}
    };
    private final Paint line = new Paint();
    private final Paint dot = new Paint();
    private final Paint text = new Paint();
    private final Paint frame = new Paint();
    private final Paint desk = new Paint();
    private final Paint measure = new Paint();
    private final Paint armLine = new Paint();

    public PoseOverlayView(Context c) {
        super(c);
        line.setColor(Color.parseColor("#00E5FF"));
        line.setStrokeWidth(3f);
        line.setStyle(Paint.Style.STROKE);
        line.setAntiAlias(true);
        dot.setColor(Color.parseColor("#FFEB3B"));
        dot.setStyle(Paint.Style.FILL);
        dot.setAntiAlias(true);
        text.setColor(Color.WHITE);
        text.setTextSize(22f);
        text.setAntiAlias(true);
        text.setShadowLayer(4f, 0f, 0f, Color.BLACK);
        frame.setColor(Color.parseColor("#80FFFFFF"));
        frame.setStrokeWidth(2f);
        frame.setStyle(Paint.Style.STROKE);
        desk.setColor(Color.parseColor("#69F0AE"));
        desk.setStrokeWidth(3f);
        desk.setStyle(Paint.Style.STROKE);
        desk.setPathEffect(new DashPathEffect(new float[]{12f, 8f}, 0f));
        desk.setAntiAlias(true);
        measure.setColor(Color.parseColor("#FF8A65"));
        measure.setStrokeWidth(3f);
        measure.setStyle(Paint.Style.STROKE);
        measure.setPathEffect(new DashPathEffect(new float[]{8f, 6f}, 0f));
        measure.setAntiAlias(true);
        armLine.setColor(Color.parseColor("#40C4FF"));
        armLine.setStrokeWidth(3f);
        armLine.setStyle(Paint.Style.STROKE);
        armLine.setPathEffect(new DashPathEffect(new float[]{6f, 6f}, 0f));
        armLine.setAntiAlias(true);
    }

    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        int w = getWidth(), h = getHeight();
        c.drawRect(6, 6, w - 6, h - 6, frame);

        float[] tp = PreviewBridge.tempPoint;
        if (tp != null) {
            c.drawCircle(tp[0] * w, tp[1] * h, 10f, desk);
        }

        float[] dl = PreviewBridge.deskLine;
        if (dl != null) {
            float ax = dl[0] * w, ay = dl[1] * h;
            float bx = dl[2] * w, by = dl[3] * h;
            c.drawLine(ax, ay, bx, by, desk);
            c.drawCircle(ax, ay, 5f, desk);
            c.drawCircle(bx, by, 5f, desk);
        }

        Pose p = PreviewBridge.pose;
        if (p == null || SystemClock.elapsedRealtime() - PreviewBridge.poseMs > 3000) return;

        int[] xs = new int[17], ys = new int[17];
        for (int i = 0; i < 17; i++) {
            xs[i] = (int) (p.x[i] * w);
            ys[i] = (int) (p.y[i] * h);
        }
        for (int[] l : LINKS) {
            if (p.s[l[0]] < 0.2f || p.s[l[1]] < 0.2f) continue;
            c.drawLine(xs[l[0]], ys[l[0]], xs[l[1]], ys[l[1]], line);
        }
        for (int i = 0; i < 17; i++) {
            if (p.s[i] < 0.2f) continue;
            c.drawCircle(xs[i], ys[i], 6f, dot);
        }

        int wr = p.s[9] >= p.s[10] ? 9 : 10;
        if (p.s[wr] >= 0.2f && p.s[0] >= 0.2f) {
            c.drawLine(xs[0], ys[0], xs[wr], ys[wr], armLine);
            c.drawCircle(xs[wr], ys[wr], 7f, dot);
        }
        label(c, p, 3, 4, "耳", xs, ys, w, h);
        label(c, p, 5, 6, "肩", xs, ys, w, h);
        if (p.s[0] >= 0.3f) {
            c.drawText("鼻", Math.min(w - 40, Math.max(8, xs[0] + 10)),
                    Math.min(h - 8, Math.max(24, ys[0] - 10)), text);
        }

        if (dl != null) {
            float ax = dl[0] * w, ay = dl[1] * h;
            float bx = dl[2] * w, by = dl[3] * h;
            int hi = p.s[0] >= 0.3f ? 0 : (p.s[3] >= p.s[4] ? 3 : 4);
            if (p.s[hi] >= 0.2f) {
                float px = xs[hi], py = ys[hi];
                float dx = bx - ax, dy = by - ay;
                float len2 = dx * dx + dy * dy;
                if (len2 > 1f) {
                    float t = ((px - ax) * dx + (py - ay) * dy) / len2;
                    float fx = ax + t * dx, fy = ay + t * dy;
                    c.drawLine(px, py, fx, fy, measure);
                }
            }
        }
    }

    private void label(Canvas c, Pose p, int a, int b, String name, int[] xs, int[] ys, int w, int h) {
        int i = p.s[a] >= p.s[b] ? a : b;
        if (p.s[i] < 0.2f) return;
        c.drawText(name, Math.min(w - 40, Math.max(8, xs[i] + 10)),
                Math.min(h - 8, Math.max(24, ys[i] - 10)), text);
    }
}
