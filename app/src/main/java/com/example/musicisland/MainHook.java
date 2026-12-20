package com.example.musicisland;

import android.content.Context;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class MainHook implements IXposedHookLoadPackage {

    private static IslandController controller;
    private static boolean hooked = false;

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (!"com.android.systemui".equals(lpparam.packageName)) return;
        if (hooked) return;

        Class<?> appClass = XposedHelpers.findClassIfExists(
                "com.android.systemui.SystemUIApplication", lpparam.classLoader);
        if (appClass == null) return;
        hooked = true;

        try {
            XposedHelpers.findAndHookMethod(appClass, "onCreate", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (controller != null) return;
                    try {
                        Object cur = XposedHelpers.callStaticMethod(XposedHelpers.findClass("android.app.ActivityThread", null), "currentApplication"); Context ctx = (cur instanceof Context) ? (Context) cur : null;
                        if (ctx == null) {
                            Object o = XposedHelpers.callMethod(param.thisObject, "getApplicationContext");
                            if (o instanceof Context) ctx = (Context) o;
                        }
                        if (ctx == null) {
                            IslandController.log("context null, batal");
                            return;
                        }
                        controller = new IslandController(ctx);
                        controller.start();
                        IslandController.log("started");
                    } catch (Throwable t) {
                        IslandController.log("gagal start: " + t);
                        XposedBridge.log(t);
                    }
                }
            });
        } catch (Throwable t) {
            hooked = false;
            IslandController.log("gagal hook SystemUIApplication: " + t);
        }
    }
}
