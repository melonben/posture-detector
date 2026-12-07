package com.duoduo.posturecam;

public class PostureState {
    public static volatile boolean running = false;
    public static volatile String state = "INIT";
    public static volatile String message = "启动中";
    public static volatile float head = 0f;    // 耳-肩与铅垂线夹角
    public static volatile float pitch = 0f;   // 低头：耳-鼻连线与水平线夹角
    public static volatile float dist = 0f;    // 头到桌面基准线的距离（归一化）
    public static volatile float conf = 0f;
    public static volatile float db = -120f;   // 麦克风能量
    public static volatile float lean = 0f;
    public static volatile float noseDy = 0f;
    public static volatile float wristDy = 0f;
    public static volatile float noseS = 0f;
    public static volatile float wristS = 0f;   // 头-手腕距离 / 耳-肩距离
    public static volatile float fps = 0f;
    public static volatile long badMs = 0L;
    public static volatile boolean badAlerted = false;
    public static volatile int alerts = 0;
    public static volatile boolean calibrated = false;
    public static volatile boolean deskReady = false;
    public static volatile long lastFrameMs = 0L;
    public static volatile boolean idle = false;
    public static volatile boolean previewSeen = false;
    public static volatile boolean activityVisible = false;
    public static volatile long lastVisibleMs = 0L;
    public static volatile long previewAt = 0L;
}
