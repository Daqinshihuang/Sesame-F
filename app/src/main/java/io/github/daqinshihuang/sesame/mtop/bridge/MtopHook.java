/*
 * ===== Sesame-F 能力融合 =====
 * 本文件移植自上游：Sesame-GR (Dragon813)
 * 原包名：见对应上游仓库（已隔离）
 * 现包名：io.github.daqinshihuang.sesame
 * 说明：保留上游版权与原有能力，仅统一包名、导入与兼容接口。
 */
package io.github.daqinshihuang.sesame.mtop.bridge;

import io.github.daqinshihuang.sesame.util.XHelpers;
import io.github.daqinshihuang.sesame.util.Log;

/**
 * 主动获取 mtop 服务实例。
 * 走框架服务查询，不依赖任何既有请求。
 * 线程安全；失败会打日志。
 */
public class MtopHook {
    private static final String TAG = "MtopHook";
    private static volatile Object instance;

    public static Object resolveInstance(ClassLoader loader) {
        Object local = instance;
        if (local != null) return local;
        synchronized (MtopHook.class) {
            if (instance != null) return instance;
            try {
                Class<?> laa = XHelpers.findClass(
                    "com.alipay.mobile.framework.LauncherApplicationAgent", loader);
                Object app = XHelpers.callStaticMethod(laa, "getInstance");
                Object ctx = XHelpers.callMethod(app, "getMicroApplicationContext");
                Object svc = XHelpers.callMethod(ctx, "findServiceByInterface",
                    "com.alipay.android.phone.mobilesdk.mtop.MtopService");
                if (svc != null) {
                    instance = svc;
                } else {
                    Log.i(TAG, "MtopService 为 null（findServiceByInterface 未返回）");
                }
                return svc;
            } catch (Throwable t) {
                Log.i(TAG, "resolveInstance 失败: " + t);
                Log.printStackTrace(TAG, t);
                return null;
            }
        }
    }
}
