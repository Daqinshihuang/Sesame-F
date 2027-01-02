package io.github.daqinshihuang.sesame.hook;

import android.app.Activity;
import android.os.Handler;

import io.github.daqinshihuang.sesame.util.Log;
import io.github.daqinshihuang.sesame.util.StealthPolicy;
import io.github.daqinshihuang.sesame.util.XHelpers;
import io.github.daqinshihuang.sesame.util.compat.XC_MethodHook;

/**
 * 容器子进程里的轻量隐形 hook。
 *
 * <p>游戏容器不只在 {@code :lite*} 里跑，也可能落在 {@code :nebulax}、{@code :quinox}、
 * {@code :miniapp} 等子进程；主进程的静态状态传不过去，只能靠主进程写的跨进程标记。
 *
 * <p>这些进程里 resume 的基本都是容器页面，因此标记有效期内走「全量兜底」——不认容器类名，
 * 只有钱相关/授权页与模块自身 UI 豁免。类名白名单打地鼠正是「修了好几遍还会弹前台」的根因。
 */
public final class LiteStealthHook {

    /** 子进程日志量要小：每个容器类名只记一条。 */
    private static final java.util.Set<String> LOGGED_HIT =
            java.util.concurrent.ConcurrentHashMap.newKeySet();

    private LiteStealthHook() {
    }

    public static void install(ClassLoader classLoader) {
        try {
            XHelpers.findAndHookMethod("android.app.Instrumentation", classLoader,
                    "callActivityOnResume", Activity.class, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            try {
                                Activity activity = (Activity) param.args[0];
                                if (activity == null) {
                                    return;
                                }
                                long until = StealthPolicy.readMarker(activity.getFilesDir());
                                if (!StealthPolicy.shouldHide(activity.getClass().getName(), until,
                                        StealthPolicy.BLANKET_ALWAYS, 0L, false,
                                        System.currentTimeMillis())) {
                                    return;
                                }
                                // 先隐形再记日志：写日志失败不能影响隐形本身
                                StealthWindowPainter.applyHidden(activity, true);
                                for (long delay : StealthPolicy.reapplyDelays()) {
                                    postHide(activity, delay);
                                }
                                watch(activity);
                                if (LOGGED_HIT.add(activity.getClass().getName())) {
                                    Log.record("乐园试玩🫥[子进程] 命中容器, 开始隐形: "
                                            + activity.getClass().getName());
                                }
                            } catch (Throwable ignored) {
                            }
                        }
                    });
            Log.i("LiteStealth", "乐园试玩隐形 hook 已安装(容器子进程)");
        } catch (Throwable ignored) {
        }
    }

    private static void postHide(final Activity activity, long delayMs) {
        try {
            if (activity.getMainLooper() == null) {
                return;
            }
            new Handler(activity.getMainLooper()).postDelayed(
                    () -> StealthWindowPainter.applyHidden(activity, true), delayMs);
        } catch (Throwable ignored) {
        }
    }

    /** 隐形有效期内持续复检；标记失效时先保持隐形再关闭容器，避免 finish 动画期间闪前台。 */
    private static void watch(final Activity activity) {
        try {
            if (activity.getMainLooper() == null) {
                return;
            }
            Handler handler = new Handler(activity.getMainLooper());
            Runnable runnable = new Runnable() {
                @Override
                public void run() {
                    try {
                        if (activity.isFinishing() || activity.isDestroyed()) {
                            return;
                        }
                        long until = StealthPolicy.readMarker(activity.getFilesDir());
                        if (until <= System.currentTimeMillis()) {
                            StealthWindowPainter.applyHidden(activity, true);
                            activity.finish();
                            return;
                        }
                        StealthWindowPainter.applyHidden(activity, true);
                        handler.postDelayed(this, StealthPolicy.REAPPLY_INTERVAL_MS);
                    } catch (Throwable ignored) {
                    }
                }
            };
            handler.postDelayed(runnable, StealthPolicy.REAPPLY_INTERVAL_MS + 400L);
        } catch (Throwable ignored) {
        }
    }
}
