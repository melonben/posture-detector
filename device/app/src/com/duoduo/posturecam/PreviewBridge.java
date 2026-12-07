package com.duoduo.posturecam;

import android.graphics.Bitmap;

public class PreviewBridge {
    public static volatile Bitmap bitmap;
    public static volatile long seq = 0;
    public static volatile Pose pose;
    public static volatile long poseMs = 0;
    public static volatile boolean active = false;
    // 桌面基准线：x1,y1,x2,y2，归一化到 0..1
    public static volatile float[] deskLine;
    public static volatile float[] tempPoint;
}
