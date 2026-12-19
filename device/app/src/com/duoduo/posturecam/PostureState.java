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
    public static volatile boolean loud = false;      // 当前是否持续大声
    public static volatile float loudThreshold = -18f; // 当前大声阈值（随底噪自适应）
    public static volatile int emotionAlerts = 0;      // 情绪提醒次数
    public static volatile long emotionAt = 0L;        // 上次情绪提醒时间（墙钟）
    public static volatile float lastEmotionDb = 0f;   // 触发时的 dB
    /** 情绪音量校准状态：""（空闲）/ quiet / loud / done / fail */
    public static volatile String emotionCalib = "";
    public static volatile String emotionCalibMsg = "";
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
