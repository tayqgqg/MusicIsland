package com.example.musicisland;

import android.content.Context;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class MainHook implements IXposedHookLoadPackage {
    private static boolean hooked = false;

    /** Nama kelas HeadsUpManager berbeda-beda antar versi Android/ROM; yang ada saja yang di-hook. */
    private static final String[] HUN_CLASSES = {
            "com.android.systemui.statusbar.AlertingNotificationManager",
            "com.android.systemui.statusbar.notification.AlertingNotificationManager",
            "com.android.systemui.statusbar.policy.HeadsUpManager",
            "com.android.systemui.statusbar.policy.BaseHeadsUpManager",
            "com.android.systemui.statusbar.policy.HeadsUpManagerPhone",
            "com.android.systemui.statusbar.phone.HeadsUpManagerPhone",
            "com.android.systemui.statusbar.notification.headsup.HeadsUpManager",
            "com.android.systemui.statusbar.notification.headsup.HeadsUpManagerImpl",
            "com.android.systemui.statusbar.notification.policy.MiuiHeadsUpManager",
            "com.android.systemui.statusbar.policy.MiuiHeadsUpManager",
    };
    private static final String[] HUN_ADD = {"showNotification", "onAlertEntryAdded"};
    private static final String[] HUN_REMOVE = {"removeNotification", "onAlertEntryRemoved"};

    private static void hookHeadsUp(ClassLoader cl) {
        int n = 0;
        for (String cn : HUN_CLASSES) {
            Class<?> c = XposedHelpers.findClassIfExists(cn, cl);
            if (c == null) continue;
            for (String m : HUN_ADD) n += hookNamed(c, m, true);
            for (String m : HUN_REMOVE) n += hookNamed(c, m, false);
        }
        XposedBridge.log("MusicIsland: hook heads-up terpasang: " + n);
    }

    private static int hookNamed(Class<?> c, String name, final boolean added) {
        try {
            final boolean canTake = added && "showNotification".equals(name);
            int n = XposedBridge.hookAllMethods(c, name, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (!canTake || param.args == null || param.args.length == 0 || param.args[0] == null) return;
                    try {
                        // hanya method void yang aman dilewati
                        if (!(param.method instanceof java.lang.reflect.Method)
                                || ((java.lang.reflect.Method) param.method).getReturnType() != void.class) return;
                        IslandController i = IslandController.instance;
                        if (i != null && i.takeOver(param.args[0])) {
                            param.setResult(null);
                            param.setObjectExtra("taken", Boolean.TRUE);
                        }
                    } catch (Throwable t) {
                        XposedBridge.log("MusicIsland: takeOver gagal: " + t);
                    }
                }

                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (param.getObjectExtra("taken") != null) return;
                    IslandController i = IslandController.instance;
                    if (i != null) i.onHeadsUp(param.thisObject, added);
                }
            }).size();
            if (n > 0) XposedBridge.log("MusicIsland: hook " + c.getName() + "." + name);
            return n;
        } catch (Throwable t) {
            return 0;
        }
    }

    @Override
    public void handleLoadPackage(final XC_LoadPackage.LoadPackageParam lpparam) {
        if (!"com.android.systemui".equals(lpparam.packageName)) return;
        try {
            hookHeadsUp(lpparam.classLoader);
        } catch (Throwable t) {
            XposedBridge.log("MusicIsland: hook heads-up gagal: " + t);
        }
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
