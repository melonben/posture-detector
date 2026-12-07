package com.duoduo.posturecam;

public class Pose {
    public final float[] x = new float[17];
    public final float[] y = new float[17];
    public final float[] s = new float[17];
    public float conf = 0f;
    public boolean valid = false;
}
