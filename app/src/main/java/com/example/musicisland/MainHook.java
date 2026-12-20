package com.example.musicisland;

import android.app.Application;
import android.content.Context;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class MainHook implements IXposedHookLoadPackage {

    private static IslandController controller;

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (!"com.android.systemui".equals(lpparam.packageName)) return;

        try {
            XposedHelpers.findAndHookMethod(
                    "com.android.systemui.SystemUIApplication",
                    lpparam.classLoader,
                    "onCreate",
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            if (controller != null) return;
                            try {
                                Context ctx = (Application) param.thisObject;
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
            IslandController.log("gagal hook SystemUIApplication: " + t);
        }
    }
}
