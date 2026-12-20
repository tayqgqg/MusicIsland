package com.example.musicisland;

import android.app.Application;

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
            XposedHelpers.findAndHookMethod(
                    "com.android.systemui.SystemUIApplication",
                    lpparam.classLoader,
                    "onCreate",
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            if (hooked) return;
                            hooked = true;
                            try {
                                Application app = (Application) param.thisObject;
                                new IslandController(app).start();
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
