package io.github.daqinshihuang.sesame.hook;

import android.util.Log;

import java.lang.reflect.Executable;
import java.lang.reflect.Member;
import java.util.concurrent.atomic.AtomicInteger;

import io.github.daqinshihuang.sesame.util.compat.HookBackend;
import io.github.daqinshihuang.sesame.util.compat.XC_MethodHook;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

/** 把统一 before/after 回调适配到 libxposed API 102 的拦截链。 */
public class LibXposedHookBackend implements HookBackend {

    private static final String TAG = "LibXposedHookBackend";
    private static final AtomicInteger HOOK_SEQ = new AtomicInteger(0);
    /** 标记当前线程正在调用原方法，避免 callOriginal 重入本 hook。 */
    private static final ThreadLocal<Boolean> IN_ORIGINAL_CALL =
            ThreadLocal.withInitial(() -> Boolean.FALSE);

    private final XposedModule module;

    public LibXposedHookBackend(XposedModule module) {
        this.module = module;
    }

    @Override
    public XC_MethodHook.Unhook hook(Member member, XC_MethodHook callback) {
        if (!(member instanceof Executable)) {
            throw new IllegalArgumentException("libxposed 仅支持 hook 方法/构造器: " + member);
        }
        XposedInterface.HookHandle handle = module.hook((Executable) member)
                .setId("xh_" + HOOK_SEQ.incrementAndGet())
                .setExceptionMode(XposedInterface.ExceptionMode.DEFAULT)
                .intercept(chain -> {
                    XC_MethodHook.MethodHookParam param = new XC_MethodHook.MethodHookParam();
                    param.method = member;
                    param.thisObject = chain.getThisObject();
                    param.args = chain.getArgs().toArray();
                    param.originalCall = () -> {
                        if (!IN_ORIGINAL_CALL.get()) {
                            IN_ORIGINAL_CALL.set(true);
                            try {
                                return chain.proceed(param.args);
                            } finally {
                                IN_ORIGINAL_CALL.remove();
                            }
                        }
                        return chain.proceed(param.args);
                    };
                    try {
                        callback.callBefore(param);
                    } catch (Throwable t) {
                        Log.e(TAG, "beforeHookedMethod error", t);
                        return chain.proceed(param.args);
                    }
                    if (param.hasResult) {
                        return param.result;
                    }
                    try {
                        param.result = chain.proceed(param.args);
                        param.hasResult = true;
                    } catch (Throwable t) {
                        // 与原 Xposed 一致：原方法抛异常也执行 after，并允许 after 用 setResult 补救。
                        param.exception = t;
                        param.hasResult = true;
                        Log.e(TAG, "proceed error", t);
                    }
                    try {
                        callback.callAfter(param);
                    } catch (Throwable t) {
                        Log.e(TAG, "afterHookedMethod error", t);
                    }
                    if (param.exception != null) {
                        throw param.exception;
                    }
                    return param.result;
                });
        return handle::unhook;
    }
}
