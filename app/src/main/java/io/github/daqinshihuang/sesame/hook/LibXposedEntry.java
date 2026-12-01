package io.github.daqinshihuang.sesame.hook;

import androidx.annotation.NonNull;

import io.github.daqinshihuang.sesame.util.XHelpers;
import io.github.daqinshihuang.sesame.util.compat.XC_LoadPackage;
import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface;

/** libxposed API 102 入口，由 META-INF/xposed/java_init.list 声明。 */
public class LibXposedEntry extends XposedModule {

    private static final String TAG = LibXposedEntry.class.getSimpleName();
    private LibXposedHookBackend backend;

    @Override
    public void onModuleLoaded(@NonNull XposedModuleInterface.ModuleLoadedParam param) {
        backend = new LibXposedHookBackend(this);
        XHelpers.setBackend(backend);
        log(4, TAG, "event=module_loaded api=" + getApiVersion()
                + " framework=" + getFrameworkName() + " version=" + getFrameworkVersion());
        ApplicationHook.onModernModuleLoaded();
    }

    @Override
    public void onPackageReady(@NonNull XposedModuleInterface.PackageReadyParam param) {
        // 某些框架可能跳过 onModuleLoaded，这里兜底注入后端。
        if (backend == null) {
            backend = new LibXposedHookBackend(this);
        }
        XHelpers.setBackend(backend);
        XC_LoadPackage.LoadPackageParam lpparam = new XC_LoadPackage.LoadPackageParam();
        lpparam.packageName = param.getPackageName();
        // 支付宝子进程也会回调；使用真实进程名，避免每个子进程重复初始化。
        lpparam.processName = ApplicationHook.getCurrentProcessName(param.getPackageName());
        lpparam.classLoader = param.getClassLoader();
        new ApplicationHook().handleLoadPackage(lpparam);
    }
}
