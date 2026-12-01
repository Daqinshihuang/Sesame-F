package io.github.daqinshihuang.sesame.hook;

import java.lang.reflect.Member;

import io.github.daqinshihuang.sesame.util.compat.HookBackend;
import io.github.daqinshihuang.sesame.util.compat.XC_MethodHook;

/** 把统一 before/after 回调适配到传统 Xposed API 82~93。 */
public class LegacyXposedHookBackend implements HookBackend {

    @Override
    public XC_MethodHook.Unhook hook(Member member, XC_MethodHook callback) {
        de.robv.android.xposed.XC_MethodHook.Unhook unhook =
                de.robv.android.xposed.XposedBridge.hookMethod(member,
                        new de.robv.android.xposed.XC_MethodHook() {
                            @Override
                            protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                                XC_MethodHook.MethodHookParam p = createParam(member, param);
                                callback.callBefore(p);
                                applyResult(param, p);
                            }

                            @Override
                            protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                                XC_MethodHook.MethodHookParam p = createParam(member, param);
                                p.result = param.getResult();
                                p.hasResult = true;
                                p.exception = param.getThrowable();
                                callback.callAfter(p);
                                applyResult(param, p);
                            }
                        });
        return unhook::unhook;
    }

    private static XC_MethodHook.MethodHookParam createParam(
            Member member, de.robv.android.xposed.XC_MethodHook.MethodHookParam param) {
        XC_MethodHook.MethodHookParam p = new XC_MethodHook.MethodHookParam();
        p.method = member;
        p.thisObject = param.thisObject;
        p.args = param.args;
        p.originalCall = () -> de.robv.android.xposed.XposedBridge
                .invokeOriginalMethod(member, p.thisObject, p.args);
        return p;
    }

    private static void applyResult(de.robv.android.xposed.XC_MethodHook.MethodHookParam target,
                                    XC_MethodHook.MethodHookParam source) {
        if (source.hasThrowable()) {
            target.setThrowable(source.getThrowable());
        } else if (source.hasResult) {
            target.setResult(source.result);
        }
    }
}
