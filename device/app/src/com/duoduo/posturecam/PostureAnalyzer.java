package com.duoduo.posturecam;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.util.Log;

import java.util.Arrays;

public class PostureAnalyzer {
    private static final String TAG = "PostureCam";
    private static final int CAL_N = 24;
    private static final long BAD_MS = 5000;
    private static final long BAD_GAP_MS = 1500;
    private static final int VALID_MIN = 9;
    private static final boolean VERBOSE_LOG = true;
    private long lastWhyLog = 0;
    private float sink0 = Float.NaN;
    private boolean bow = false;
    private static final int VOICE_MIN = 6;   // 最近 10 帧里至少 6 帧检测到人声
    private static final long SILENT_BAD_MS = 5000;   // 安静时：坏姿势持续 5 s 也算
    private static final float SILENT_SCALE_MIN = 0.80f; // 安静提醒要求骨骼大小与基线接近   // 连续有效帧少于此数不提醒，抑制零星误检
    private static final long ALERT_COOLDOWN_MS = 20000;  // 提醒之间至少间隔 20 s（纯时间冷却）
    private static final long SIT_LIMIT_MS = 40 * 60 * 1000L;

    // 阈值（按实际使用反馈放宽：低头 45° 以内算正常）
    private static final float HEAD_LIMIT = 45f;
    private static final float PITCH_LIMIT = 45f;
    private static final float HEAD_MARGIN = 15f;
    private static final float PITCH_MARGIN = 12f;
    private static final float DIST_RATIO = 0.85f;
    private static final float MIN_SIZE_RATIO = 0.65f;  // 骨骼太小时视为背景误检
    // 头-手臂关系：leaning = 头(鼻/耳)到手腕的距离 / 耳-肩距离
    private static final float LEAN_RATIO = 1.05f;      // 低于此值视为头贴/趴到手臂
    private static final float BOW_LEAN = 1.35f;          // 头离手臂不远
    private static final float BOW_NOSE_DY = 0.12f;       // 鼻明显低于耳（头埋下去）
    private static final float BOW_WRIST_DY = -0.15f;     // 鼻低于手腕
    private static final int ARM_SAMPLE = 6;

    private final SharedPreferences sp;

    private float baseHead = Float.NaN, basePitch = Float.NaN, baseDist = Float.NaN;
    private float baseScale = Float.NaN, baseX = Float.NaN, baseY = Float.NaN, baseLean = Float.NaN;
    private float baseFx = Float.NaN, baseArm = Float.NaN;
    private boolean calibrated = false;
    private boolean collecting = false;

    private float calHeadMin = 999f, calHeadMax = -999f;
    private float calPitchMin = 999f, calPitchMax = -999f;
    private float calDistMin = 999f, calDistMax = -999f;
    private final float[] cHead = new float[CAL_N];
    private final float[] cPitch = new float[CAL_N];
    private final float[] cDist = new float[CAL_N];
    private final float[] cScale = new float[CAL_N];
    private final float[] cX = new float[CAL_N];
    private final float[] cY = new float[CAL_N];
    private final float[] cLean = new float[CAL_N];
    private final float[] cFx = new float[CAL_N];
    private final float[] cArm = new float[CAL_N];
    private int cN = 0;

    private float emaHead, emaPitch, emaDist, emaLean;
    private float emaHeadY = Float.NaN, emaNoseY = Float.NaN, emaWristY = Float.NaN;
    private boolean emaReady = false;

    private long badSince = 0, lastAlert = -600000, sitStart = 0, lastStand = 0, absentSince = 0;
    private long goodSince = 0;
    private long lastCalLog = 0;
    private long lastBadMs = 0;
    private long badStartMs = 0;
    private int validStreak = 0;
    private boolean badAlerted = false;
    private long calibStartAt = 0;
    private int lockedSide = -1;
    private int absentStreak = 0;
    private final float[] armBuf = new float[ARM_SAMPLE];
    private int armN = 0, armIdx = 0;
    private final boolean[] voiceWin = new boolean[10];
    private int voiceIdx = 0, voiceCount = 0;
    private int switchVotes = 0;
    private int alerts = 0;
    private String state = "INIT";
    private String message = "启动中";

    // 桌面基准线
    private float lx1, ly1, lx2, ly2;
    private boolean hasLine = false;

    public PostureAnalyzer(Context ctx) {
        sp = ctx.getSharedPreferences("posture", Context.MODE_PRIVATE);
        load();
        if (!calibrated) {
            state = "UNCALIB";
            message = hasLine ? "请坐正后点「校准」" : "请先点「桌面」标定，再校准";
        }
    }

    public synchronized void setDeskLine(float x1, float y1, float x2, float y2) {
        lx1 = x1; ly1 = y1; lx2 = x2; ly2 = y2;
        hasLine = true;
        sp.edit().putFloat("lx1", lx1).putFloat("ly1", ly1)
                .putFloat("lx2", lx2).putFloat("ly2", ly2)
                .putBoolean("hasLine", true).apply();
        calibrated = false;
        collecting = false;
        baseDist = Float.NaN;
        baseScale = Float.NaN;
        baseX = Float.NaN;
        baseY = Float.NaN;
        lastBadMs = 0;
        sp.edit().putBoolean("calibrated", false).apply();
        state = "UNCALIB";
        message = "桌面已标定，请坐正后点「校准」";
        publish();
        Log.i(TAG, String.format("desk line %.3f,%.3f -> %.3f,%.3f", x1, y1, x2, y2));
    }

    public synchronized float[] getDeskLine() {
        return hasLine ? new float[]{lx1, ly1, lx2, ly2} : null;
    }

    public synchronized void startCalibration() {
        collecting = true;
        calibrated = false;
        sp.edit().putBoolean("calibrated", false).apply();
        cN = 0;
        calHeadMin = 999f; calHeadMax = -999f;
        calPitchMin = 999f; calPitchMax = -999f;
        calDistMin = 999f; calDistMax = -999f;
        lastCalLog = 0;
        lastBadMs = 0;
        badAlerted = false;
        calibStartAt = SystemClock.elapsedRealtime() + 3000;
        lockedSide = -1;
        switchVotes = 0;
        state = "CALIB";
        message = hasLine ? "请坐正，正在校准" : "请坐正（可先标定桌面）";
        Log.i(TAG, "calibration start hasLine=" + hasLine);
    }

    public synchronized void addVoiceSample(boolean voice) {
        if (voiceWin[voiceIdx]) voiceCount--;
        voiceWin[voiceIdx] = voice;
        if (voice) voiceCount++;
        voiceIdx = (voiceIdx + 1) % voiceWin.length;
    }

    public synchronized boolean voiceActive() {
        return voiceCount >= VOICE_MIN;
    }

    public synchronized Result update(Pose p, long now) {
        Result r = new Result();
        if (p == null || !p.valid) return r;

        float sl = min(p.s[3], p.s[5]);
        float sr = min(p.s[4], p.s[6]);
        if (lockedSide < 0) {
            lockedSide = sl >= sr ? 0 : 1;
            switchVotes = 0;
        } else {
            float cur = lockedSide == 0 ? sl : sr;
            float other = lockedSide == 0 ? sr : sl;
            if (other > cur + 0.12f) {
                if (++switchVotes > 8) {
                    lockedSide = 1 - lockedSide;
                    switchVotes = 0;
                }
            } else {
                switchVotes = 0;
            }
            if (cur < 0.15f) lockedSide = -1;
        }
        int ear, shoulder;
        if (lockedSide == 0) { ear = 3; shoulder = 5; }
        else { ear = 4; shoulder = 6; }
        float core = min(p.s[ear], p.s[shoulder]);

        if (core < 0.18f) {
            markAbsent(now, "离开 / 看不清");
            return r;
        }
        // 趴下时头会低到桌面以下，鼻/耳/肩可能一起变弱；只要有一侧肩仍可信，就认为人还在画面里
        absentStreak = 0;

        float ex = p.x[ear], ey = p.y[ear];
        float sx = p.x[shoulder], sy = p.y[shoulder];
        float earShoulder = (float) Math.hypot(ex - sx, ey - sy);
        float earNose = p.s[0] >= 0.30f
                ? (float) Math.hypot(ex - p.x[0], ey - p.y[0]) : 0f;
        float scale = Math.max(earShoulder, earNose);
        float hx0 = (ex + sx) / 2f, hy0 = (ey + sy) / 2f;
        float shX = sx, shY = sy;
        r.scale = scale;

        if (scale < 0.02f || scale > 0.60f) {
            markAbsent(now, "骨骼大小异常，忽略");
            return r;
        }
        // 背景误报单独统计，不作为“人”：画面里只有假骨架时，核心置信度通常 < 0.35
        r.coreConf = core;
        if (calibrated && !collecting && !Float.isNaN(baseScale)) {
            float ratio = scale / baseScale;
            if (ratio < MIN_SIZE_RATIO || ratio > 2.00f) {
                markAbsent(now, "骨骼大小不符，忽略");
                return r;
            }
            float sizeRatio = Math.abs(scale - baseScale) / baseScale;
            if (!Float.isNaN(shX) && Math.hypot(shX - baseX, shY - baseY) > 0.50f
                    && sizeRatio > 0.80f) {
                // 只有“位置偏 + 大小也不对”才判背景；孩子挪动位置/距离略变不算
                markAbsent(now, "位置偏离，忽略");
                return r;
            }
        }
        r.conf = core;
        r.coreConf = core;
        PostureState.conf = core;
        absentSince = 0;
        if (sitStart == 0) sitStart = now;

        float head = deg((float) Math.atan2(Math.abs(ex - sx), Math.abs(ey - sy) + 1e-6f));

        // 可见侧手腕/肘（与锁定侧无关，取置信度高的一侧）
        int wr = p.s[9] >= p.s[10] ? 9 : 10;
        int el = p.s[7] >= p.s[8] ? 7 : 8;
        float lean = Float.NaN;
        float wristY = (p.s[wr] >= 0.20f) ? p.y[wr] : Float.NaN;
        if (p.s[wr] >= 0.20f && earShoulder > 1e-4f) {
            float hx1 = p.s[0] >= 0.30f ? p.x[0] : ex;
            float hy1 = p.s[0] >= 0.30f ? p.y[0] : ey;
            lean = (float) Math.hypot(hx1 - p.x[wr], hy1 - p.y[wr]) / earShoulder;
            armBuf[armIdx] = lean;
            armIdx = (armIdx + 1) % ARM_SAMPLE;
            if (armN < ARM_SAMPLE) armN++;
        } else if (p.s[el] >= 0.20f && earShoulder > 1e-4f) {
            float hx1 = p.s[0] >= 0.30f ? p.x[0] : ex;
            float hy1 = p.s[0] >= 0.30f ? p.y[0] : ey;
            lean = (float) Math.hypot(hx1 - p.x[el], hy1 - p.y[el]) / earShoulder * 0.85f;
        }

        float pitch = Float.NaN;
        float noseDx = Math.abs(p.x[0] - ex);
        float noseDyRaw = p.y[0] - ey;
        float noseD = (float) Math.hypot(noseDx, noseDyRaw);
        // 鼻必须可信且与耳的距离合理（头高约 0.5–2 倍耳-肩距离），否则不用它
        boolean noseOk = p.s[0] >= 0.30f && noseD > 0.12f * earShoulder && noseD < 2.5f * earShoulder;
        if (noseOk) {
            pitch = deg((float) Math.atan2(noseDyRaw, noseDx + 1e-6f));
        }

        float dist = Float.NaN;
        if (hasLine) {
            float hx = noseOk ? p.x[0] : ex;
            float hy = noseOk ? p.y[0] : ey;
            dist = distanceToLine(hx, hy);
        }

        if (!emaReady) {
            emaHead = head;
            emaPitch = pitch;
            emaDist = dist;
            emaLean = lean;
            emaHeadY = ey;
            emaNoseY = p.y[0];
            emaWristY = Float.isNaN(wristY) ? Float.NaN : wristY;
            emaReady = true;
        } else {
            emaHead = emaHead * 0.7f + head * 0.3f;
            if (!Float.isNaN(pitch)) emaPitch = Float.isNaN(emaPitch) ? pitch : emaPitch * 0.7f + pitch * 0.3f;
            if (!Float.isNaN(dist)) emaDist = Float.isNaN(emaDist) ? dist : emaDist * 0.55f + dist * 0.45f;
            if (!Float.isNaN(lean)) emaLean = Float.isNaN(emaLean) ? lean : emaLean * 0.7f + lean * 0.3f;
            emaHeadY = emaHeadY * 0.7f + ey * 0.3f;
            emaNoseY = p.s[0] >= 0.30f ? (Float.isNaN(emaNoseY) ? p.y[0] : emaNoseY * 0.7f + p.y[0] * 0.3f) : emaNoseY;
            if (!Float.isNaN(wristY)) emaWristY = Float.isNaN(emaWristY) ? wristY : emaWristY * 0.7f + wristY * 0.3f;
        }

        if (collecting) {
            if (now < calibStartAt) {
                state = "CALIB";
                message = "请坐正看前方， " + Math.max(1, (calibStartAt - now + 999) / 1000) + " 秒后开始";
                publish();
                return r;
            }
            String why = null;
            if (core < 0.30f) why = String.format(java.util.Locale.US, "耳/肩不清楚 %.2f", core);
            else if (head < -5f || head > 90f) why = String.format(java.util.Locale.US, "头角度异常 %.0f°", head);
            else if (!Float.isNaN(pitch) && (pitch < -30f || pitch > 80f)) why = String.format(java.util.Locale.US, "低头角异常 %.0f°", pitch);
            else if (hasLine && (Float.isNaN(dist) || dist < 0.02f || dist > 1.2f)) why = "离桌距离异常，请重标桌面线";
            boolean sane = why == null;
            if (now - lastCalLog > 1500) {
                lastCalLog = now;
                Log.i(TAG, String.format(java.util.Locale.US,
                        "calib core=%.2f head=%.1f pitch=%.1f dist=%.2f n=%d why=%s",
                        core, head, pitch, dist, cN, why == null ? "ok" : why));
            }
            if (!sane) {
                state = "CALIB";
                message = "校准中 0%  " + why;
                publish();
                return r;
            }
            cHead[cN] = head;
            cPitch[cN] = Float.isNaN(pitch) ? 0f : pitch;
            cDist[cN] = Float.isNaN(dist) ? 0f : dist;
            cScale[cN] = scale;
            cLean[cN] = Float.isNaN(lean) ? 0f : lean;
            cX[cN] = shX;
            cY[cN] = shY;
            cFx[cN] = Math.max(0f, sx - ex) / earShoulder;
            cArm[cN] = Float.isNaN(lean) ? -1f : lean;
            calHeadMin = Math.min(calHeadMin, head);
            calHeadMax = Math.max(calHeadMax, head);
            if (!Float.isNaN(pitch)) {
                calPitchMin = Math.min(calPitchMin, pitch);
                calPitchMax = Math.max(calPitchMax, pitch);
            }
            if (!Float.isNaN(dist)) {
                calDistMin = Math.min(calDistMin, dist);
                calDistMax = Math.max(calDistMax, dist);
            }
            cN++;
            if (cN >= CAL_N) {
                baseHead = median(cHead);
                basePitch = median(cPitch);
                baseDist = hasLine ? median(cDist) : Float.NaN;
                baseScale = median(cScale);
                baseX = median(cX);
                baseY = median(cY);
                baseLean = median(cLean);
                baseFx = median(cFx);
                int an = 0;
                for (int i = 0; i < CAL_N; i++) {
                    if (cArm[i] >= 0f) cLean[an++] = cArm[i];
                }
                baseArm = an >= 6 ? median(Arrays.copyOf(cLean, an)) : Float.NaN;
                if (baseHead > 45f || (!Float.isNaN(basePitch) && basePitch > 45f)
                        || (hasLine && (Float.isNaN(baseDist) || baseDist < 0.05f))
                        || Float.isNaN(baseScale) || baseScale < 0.05f || baseScale > 0.50f) {
                    collecting = false;
                    state = "UNCALIB";
                    message = String.format(java.util.Locale.US,
                            "基线不合格：头%.0f° 低头%.0f°，请看桌面抬头重试", baseHead, basePitch);
                    Log.i(TAG, "baseline rejected " + message);
                    publish();
                    return r;
                }
                calibrated = true;
                collecting = false;
                emaReady = false;
                save();
                Log.i(TAG, String.format("baseline head=%.1f pitch=%.1f dist=%.2f",
                        baseHead, basePitch, baseDist));
            }
            state = "CALIB";
            message = "校准中 " + Math.min(100, cN * 100 / CAL_N) + "%  坐正保持不动";
            publish();
            return r;
        }

        if (!calibrated) {
            state = "UNCALIB";
            message = "请坐正后点「校准」";
            publish();
            return r;
        }

        float thHead = Math.max(HEAD_LIMIT, baseHead + HEAD_MARGIN);
        float thPitch = Math.max(PITCH_LIMIT, basePitch + PITCH_MARGIN);
        float thDist = hasLine ? Math.max(0.10f, (Float.isNaN(baseDist) ? 0.5f : baseDist) * DIST_RATIO) : 0f;

        boolean badHead = emaHead > thHead;
        boolean badPitch = !Float.isNaN(emaPitch) && emaPitch > thPitch;
        boolean badDist = hasLine && !Float.isNaN(emaDist) && emaDist < thDist;
        // 头-手臂关系：头明显贴近手腕/肘
        float leanLimit = Float.isNaN(baseArm) ? LEAN_RATIO : Math.max(LEAN_RATIO, baseArm * 0.65f);
        boolean badLean = !Float.isNaN(emaLean) && emaLean < leanLimit
                && (p.s[0] < 0.30f || p.y[0] >= sy - 0.5f * earShoulder);
        // 趴桌/埋头：头明显前移（靠近手臂方向）+ 位置整体下沉
        float fx = Math.max(0f, sx - ex) / earShoulder;   // 耳相对肩的前移（归一化）
        boolean forward = (fx - (Float.isNaN(baseFx) ? 0.15f : baseFx)) >= 0.12f
                || fx >= 0.35f;
        float frameDY = Float.NaN;
        if (!Float.isNaN(shY) && !Float.isNaN(baseY)) {
            frameDY = shY - baseY;
        }
        boolean sunk = !Float.isNaN(frameDY) && frameDY >= 0.10f;
        // 趴桌更直接的信号：肩/头整体比校准位置低很多（侧视下趴下时肩明显下沉）
        float drop = (!Float.isNaN(shY) && !Float.isNaN(baseY)) ? (shY - baseY) : Float.NaN;
        sink0 = drop;
        boolean bentOver = !Float.isNaN(drop) && drop >= 0.16f;
        // 头-手臂贴近（臂距变小）
        boolean closeArm = !Float.isNaN(emaLean) && emaLean < Math.max(LEAN_RATIO, leanLimit * 0.85f);
        boolean badBow = bentOver || (forward && sunk) || (closeArm && sunk);
        sink0 = frameDY;
        bow = badBow;
        boolean bad = badHead || badPitch || badDist || badLean || badBow;

        String prompt = null;
        validStreak++;
        if (VERBOSE_LOG && now - lastWhyLog > 3000) {
            lastWhyLog = now;
            Log.i(TAG, String.format(java.util.Locale.US,
                    "why head=%.0f/%.0f pitch=%.0f/%.0f dist=%.2f/%.2f lean=%.2f/%.2f fx=%.2f/%.2f sink=%.2f bow=%b",
                    emaHead, thHead, emaPitch, thPitch, emaDist, thDist,
                    emaLean, leanLimit, fx, baseFx, sink0, bow));
        }
        if (bad) {
            goodSince = 0;
            if (badSince == 0) {
                badSince = now;
                badStartMs = now;
            }
            state = "BAD";
            boolean said = voiceActive();
            // 有人声：4.5 s 即可；安静（写作业/翻书）：需要 15 s，且骨骼大小与校准接近，避免假骨架误报
            boolean sizeOk = Float.isNaN(baseScale) || (scale / baseScale >= SILENT_SCALE_MIN);
            boolean silentOk = (now - badStartMs >= SILENT_BAD_MS) && validStreak >= VALID_MIN && sizeOk;
            boolean ready = said ? (now - badStartMs >= BAD_MS && validStreak >= VALID_MIN)
                                 : silentOk;
            if (ready) {
                state = "BAD";
                if (now - lastAlert >= ALERT_COOLDOWN_MS) {
                    lastAlert = now;
                    alerts++;
                    badAlerted = true;
                    state = "ALERT";
                    if (badDist) prompt = "too_close";
                    else prompt = "head_up";
                    // 提醒后重新累计：下次提醒也必须先“连续不良 5 s”
                    badSince = now;
                    badStartMs = now;
                }
            }
        } else {
            validStreak = 0;
            if (goodSince == 0) goodSince = now;
            // 允许 1–2 帧的抖动：连续良好 2 s 才退出 BAD，避免 5 s 计时被反复清零
            if (now - goodSince >= 2000) {
                badSince = 0;
                badStartMs = 0;
                badAlerted = false;
                state = "GOOD";
            }
        }

        if (prompt == null && now - sitStart >= SIT_LIMIT_MS && now - lastStand >= SIT_LIMIT_MS) {
            lastStand = now;
            prompt = "stand_up";
            alerts++;
            state = "STAND";
        }

        lastBadMs = badSince == 0 ? 0 : Math.max(0, now - badStartMs);
        message = String.format("头 %.0f°  低头 %s  离桌 %s  臂距 %s  下沉 %s",
                emaHead,
                Float.isNaN(emaPitch) ? "--" : String.format("%.0f°", emaPitch),
                Float.isNaN(emaDist) ? "--" : String.format("%.2f", emaDist),
                Float.isNaN(emaLean) ? "--" : String.format("%.2f", emaLean),
                Float.isNaN(frameDY) ? "--" : String.format("%.2f", frameDY));
        r.head = emaHead; r.pitch = emaPitch; r.dist = emaDist; r.lean = emaLean;
        r.noseDy = PostureState.noseDy; r.wristDy = PostureState.wristDy;
        r.streak = validStreak;
        r.sink = Float.isNaN(frameDY) ? 0f : frameDY;
        r.prompt = prompt; r.conf = core;
        publish();
        return r;
    }

    private void markAbsent(long now, String msg) {
        if (absentSince == 0) absentSince = now;
        // 短暂丢点时暂停计时（最多容忍 1.5 s），超过才真正清零
        if (now - absentSince > BAD_GAP_MS && badSince != 0) {
            badSince = 0;
            badStartMs = 0;
            badAlerted = false;
            lastBadMs = 0;
        }
        if (now - absentSince > 3000) {
            state = "ABSENT";
            message = msg;
            badSince = 0;
            goodSince = 0;
            lastBadMs = 0;
            badAlerted = false;
        } else if (badSince != 0) {
            // 短暂丢点：暂停计时（badSince 后移），但不清零 badStartMs
            badSince = now;
        }
        if (now - absentSince > 180000) sitStart = 0;
        publish();
    }

    public synchronized boolean hasDeskLine() {
        return hasLine;
    }

    private float distanceToLine(float x, float y) {
        float ax = lx1 * 4f, ay = ly1 * 3f;
        float bx = lx2 * 4f, by = ly2 * 3f;
        float px = x * 4f, py = y * 3f;
        float num = Math.abs((by - ay) * px - (bx - ax) * py + bx * ay - by * ax);
        float den = (float) Math.hypot(bx - ax, by - ay);
        if (den < 1e-4f) return Float.NaN;
        return num / den / 3f;
    }

    private void publish() {
        PostureState.state = state;
        PostureState.message = message;
        PostureState.head = emaHead;
        PostureState.pitch = emaPitch;
        PostureState.dist = emaDist;
        PostureState.alerts = alerts;
        PostureState.badMs = lastBadMs;
        PostureState.lean = emaLean;
        PostureState.noseDy = (Float.isNaN(emaNoseY) || Float.isNaN(emaHeadY)) ? 0f : emaNoseY - emaHeadY;
        PostureState.wristDy = (Float.isNaN(emaWristY) || Float.isNaN(emaNoseY)) ? 0f : emaWristY - emaNoseY;
        PostureState.noseS = (PostureState.noseS == 0f) ? 0f : PostureState.noseS;
        PostureState.wristS = PostureState.wristS;
        PostureState.badAlerted = badAlerted;
        PostureState.calibrated = calibrated;
        PostureState.deskReady = hasLine;
    }

    private void load() {
        calibrated = sp.getBoolean("calibrated", false);
        baseHead = sp.getFloat("head", Float.NaN);
        basePitch = sp.getFloat("pitch", Float.NaN);
        baseDist = sp.getFloat("dist", Float.NaN);
        baseScale = sp.getFloat("scale", Float.NaN);
        baseX = sp.getFloat("px", Float.NaN);
        baseY = sp.getFloat("py", Float.NaN);
        baseLean = sp.getFloat("lean", Float.NaN);
        baseFx = sp.getFloat("fx", Float.NaN);
        baseArm = sp.getFloat("arm", Float.NaN);
        hasLine = sp.getBoolean("hasLine", false);
        lx1 = sp.getFloat("lx1", 0f);
        ly1 = sp.getFloat("ly1", 0f);
        lx2 = sp.getFloat("lx2", 1f);
        ly2 = sp.getFloat("ly2", 0f);
        if (calibrated && (Float.isNaN(baseHead) || baseHead > 35f
                || (!Float.isNaN(basePitch) && basePitch > 35f)
                || (hasLine && (Float.isNaN(baseDist) || baseDist <= 0.05f))
                || Float.isNaN(baseScale) || baseScale < 0.05f || baseScale > 0.50f)) {
            calibrated = false;
            sp.edit().putBoolean("calibrated", false).apply();
        }
    }

    private void save() {
        sp.edit().putBoolean("calibrated", true)
                .putFloat("head", baseHead).putFloat("pitch", basePitch)
                .putFloat("dist", baseDist)
                .putFloat("scale", baseScale).putFloat("px", baseX).putFloat("py", baseY)
                .putFloat("lean", baseLean).putFloat("fx", baseFx).putFloat("arm", baseArm).apply();
    }

    private static float min(float a, float b) {
        return Math.min(a, b);
    }

    private static float deg(float r) {
        return (float) Math.toDegrees(r);
    }

    private static float median(float[] a) {
        float[] b = Arrays.copyOf(a, a.length);
        Arrays.sort(b);
        return b[b.length / 2];
    }

    public static class Result {
        public float head, pitch, dist, conf, scale, lean, noseDy, wristDy, sink;
        public int streak;
        public float coreConf;
        public String prompt;
    }
}
