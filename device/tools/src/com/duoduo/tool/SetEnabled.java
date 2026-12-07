package com.duoduo.tool;

import android.os.IBinder;

import java.lang.reflect.Method;

public class SetEnabled {
    public static void main(String[] args) throws Exception {
        if (args.length < 2) {
            System.out.println("usage: SetEnabled <package> <state 0/1/2/3/4>");
            return;
        }
        String pkg = args[0];
        int state = Integer.parseInt(args[1]);
        Class<?> sm = Class.forName("android.os.ServiceManager");
        IBinder binder = (IBinder) sm.getMethod("getService", String.class)
                .invoke(null, "package");
        Class<?> stub = Class.forName("android.content.pm.IPackageManager$Stub");
        Object pm = stub.getMethod("asInterface", IBinder.class).invoke(null, binder);
        Method m = pm.getClass().getMethod("setApplicationEnabledSetting",
                String.class, int.class, int.class, int.class, String.class);
        m.invoke(pm, pkg, state, 0, 0, "com.android.shell");
        System.out.println("OK " + pkg + " -> " + state);
    }
}
