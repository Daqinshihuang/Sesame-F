package io.github.daqinshihuang.sesame.hook;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import io.github.daqinshihuang.sesame.util.XHelpers;
import io.github.daqinshihuang.sesame.util.compat.XC_MethodHook;

/**
 * 支付宝 :lite 系列进程里的轻量隐形 hook。
 *
 * <p>游戏容器 XRiverActivity 常运行在 :lite1 独立进程，主进程的静态状态无法传递过去。
 * 这里只读取主进程写入的隐形标记文件：标记有效期间把全尺寸容器移出屏幕，标记消失后自动关闭。
 * 不依赖模块主逻辑，避免 :lite 进程未初始化完整上下文时出问题。
 *
 * <p>与 {@code SesameSportsWindow} 的 alpha=0 隐形不同，这里必须保持 alpha=1：
 * 乐园真实试玩只认容器页面自己发出的游玩事件，透明窗口会被 WebView 判成不可见而停掉渲染。
 */
public final class LiteStealthHook {

    /** 与 SesameSportsWindow.STEALTH_MARKER 保持一致。 */
    private static final String MARKER = "sesame_stealth_until";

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
                                if (activity == null || !isContainer(activity)) {
                                    return;
                                }
                                if (markerUntil(activity) <= System.currentTimeMillis()) {
                                    return;
                                }
                                runOnUi(activity, () -> applyHidden(activity));
                                postHide(activity, 80L);
                                postHide(activity, 260L);
                                postHide(activity, 700L);
                                postHide(activity, 1500L);
                                watch(activity);
                            } catch (Throwable ignored) {
                            }
                        }
                    });
        } catch (Throwable ignored) {
        }
    }

    private static boolean isContainer(Activity activity) {
        String name = activity.getClass().getName();
        return name.contains("XRiverActivity") || name.contains("H5Activity")
                || name.contains("Nebula") || name.contains("nebulax");
    }

    private static long markerUntil(Activity activity) {
        try {
            File file = new File(activity.getFilesDir(), MARKER);
            if (!file.exists()) {
                return 0L;
            }
            String text = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8).trim();
            return Long.parseLong(text);
        } catch (Throwable ignored) {
            return 0L;
        }
    }

    private static void runOnUi(final Activity activity, final Runnable task) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            task.run();
        } else {
            activity.runOnUiThread(task);
        }
    }

    private static void postHide(final Activity activity, long delayMs) {
        if (activity.getMainLooper() == null) {
            return;
        }
        Handler handler = new Handler(activity.getMainLooper());
        handler.postDelayed(() -> applyHidden(activity), delayMs);
    }

    private static void applyHidden(Activity activity) {
        try {
            Window window = activity.getWindow();
            if (window == null) {
                return;
            }
            WindowManager.LayoutParams lp = window.getAttributes();
            lp.width = WindowManager.LayoutParams.MATCH_PARENT;
            lp.height = WindowManager.LayoutParams.MATCH_PARENT;
            lp.gravity = Gravity.TOP | Gravity.START;
            lp.x = activity.getResources().getDisplayMetrics().widthPixels;
            lp.y = 0;
            lp.alpha = 1f;
            lp.dimAmount = 0f;
            lp.flags |= WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                    | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                    | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL;
            window.setAttributes(lp);
            View decor = window.getDecorView();
            if (decor != null) {
                decor.setAlpha(1f);
            }
        } catch (Throwable ignored) {
        }
    }

    private static void watch(final Activity activity) {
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
                    long until = markerUntil(activity);
                    if (until <= System.currentTimeMillis()) {
                        activity.finish();
                        return;
                    }
                    applyHidden(activity);
                    handler.postDelayed(this, 1500L);
                } catch (Throwable ignored) {
                }
            }
        };
        handler.postDelayed(runnable, 1200L);
    }
}
