package io.github.daqinshihuang.sesame.hook;

import de.robv.android.xposed.IXposedHookLoadPackage;
import io.github.daqinshihuang.sesame.util.XHelpers;
import io.github.daqinshihuang.sesame.util.compat.XC_LoadPackage;

/** 传统 Xposed API 82~93 入口，由 assets/xposed_init 声明。 */
public class LegacyEntry implements IXposedHookLoadPackage {

    @Override
    public void handleLoadPackage(de.robv.android.xposed.callbacks.XC_LoadPackage.LoadPackageParam lpparam) {
        XHelpers.setBackend(new LegacyXposedHookBackend());
        XC_LoadPackage.LoadPackageParam param = new XC_LoadPackage.LoadPackageParam();
        param.packageName = lpparam.packageName;
        param.processName = lpparam.processName;
        param.classLoader = lpparam.classLoader;
        new ApplicationHook().handleLoadPackage(param);
    }
}
