package io.github.daqinshihuang.sesame.util.compat;

import java.lang.reflect.Constructor;
import java.lang.reflect.Member;
import java.lang.reflect.Method;
import java.util.LinkedHashSet;
import java.util.Set;

import io.github.daqinshihuang.sesame.util.XHelpers;

/**
 * API 102 临时迁移兼容层：桥接旧 {@code XposedBridge.hookMethod} 到 {@link io.github.daqinshihuang.sesame.util.XHelpers}。
 */
public class XposedBridge {

    public static void hookMethod(Member member, XC_MethodHook callback) {
        XHelpers.hookMember(member, callback);
    }

    /** 等价旧 Xposed 的 hookAllMethods，返回成功挂载的句柄集合（可用 size() 计数）。 */
    public static Set<XC_MethodHook.Unhook> hookAllMethods(Class<?> clazz, String methodName, XC_MethodHook callback) {
        Set<XC_MethodHook.Unhook> hooked = new LinkedHashSet<>();
        for (Method method : clazz.getDeclaredMethods()) {
            if (!method.getName().equals(methodName)) {
                continue;
            }
            try {
                hooked.add(XHelpers.hookMember(method, callback));
            } catch (Throwable ignored) {
                // 单个方法挂载失败不影响其余重载
            }
        }
        return hooked;
    }

    /** 等价旧 Xposed 的 hookAllConstructors，返回成功挂载的句柄集合（可用 size() 计数）。 */
    public static Set<XC_MethodHook.Unhook> hookAllConstructors(Class<?> clazz, XC_MethodHook callback) {
        Set<XC_MethodHook.Unhook> hooked = new LinkedHashSet<>();
        for (Constructor<?> constructor : clazz.getDeclaredConstructors()) {
            try {
                hooked.add(XHelpers.hookMember(constructor, callback));
            } catch (Throwable ignored) {
                // 单个构造器挂载失败不影响其余构造器
            }
        }
        return hooked;
    }
}
