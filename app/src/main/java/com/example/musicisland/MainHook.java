package com.example.musicisland;

import android.content.Context;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class MainHook implements IXposedHookLoadPackage {
    private static boolean hooked = false;

    @Override
    public void handleLoadPackage(final XC_LoadPackage.LoadPackageParam lpparam) {
        if (!"com.android.systemui".equals(lpparam.packageName)) return;
        try {
            Class<?> appClass = XposedHelpers.findClassIfExists(
                    "com.android.systemui.SystemUIApplication", lpparam.classLoader);
            if (appClass == null) {
                XposedBridge.log("MusicIsland: SystemUIApplication tidak ada di proses ini, dilewati");
                return;
            }
            XposedHelpers.findAndHookMethod(appClass, "onCreate", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (hooked) return;
                    try {
                        // Tanpa cast ke Application: ambil lewat ActivityThread (cara yang aman di MIUI).
                        Object app = XposedHelpers.callStaticMethod(
                                XposedHelpers.findClass("android.app.ActivityThread", null),
                                "currentApplication");
                        if (app == null) {
                            XposedBridge.log("MusicIsland: context null, batal");
                            return;
                        }
                        Context ctx = (Context) XposedHelpers.callMethod(app, "getApplicationContext");
                        if (ctx == null) {
                            XposedBridge.log("MusicIsland: context null, batal");
                            return;
                        }
                        hooked = true;
                        new IslandController(ctx).start();
                    } catch (Throwable t) {
                        XposedBridge.log("MusicIsland: gagal start: " + t);
                    }
                }
            });
        } catch (Throwable t) {
            XposedBridge.log("MusicIsland: gagal hook SystemUIApplication: " + t);
        }
    }
}
