package io.github.daqinshihuang.sesame.hook;

import android.app.Activity;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import io.github.daqinshihuang.sesame.util.Log;

/**
 * 隐形窗口参数统一实现（主进程与子进程共用，避免两套参数漂移）。
 *
 * <p>乐园真实试玩必须保持 alpha=1 且页面参与合成（服务端只认真容器上报的游玩事件），
 * 因此优先把全尺寸窗口挪到屏幕右侧之外；若 ROM 把坐标夹回屏幕内或 setAttributes 失败，
 * 降级为 alpha≈0 的近透明窗口（而非 alpha=0，避免 WebView 停合成），并只记一次日志。
 *
 * <p>体育乐游记沿用实机验证「不闪」的 alpha=0 + 不聚焦/不可点组合，不做屏外偏移。
 */
public final class StealthWindowPainter {

    /** 已降级过的页面类名，避免 800ms 复检反复刷日志。 */
    private static final Set<String> DEGRADED = ConcurrentHashMap.newKeySet();
    /** 降级后的近透明 alpha：肉眼不可见，但 WebView 仍参与合成。 */
    private static final float FALLBACK_ALPHA = 0.01f;

    private StealthWindowPainter() {
    }

    /** 在 UI 线程应用隐形参数。preferOffscreen=true 用于乐园试玩，false 用于体育乐游记。 */
    public static void applyHidden(final Activity activity, final boolean preferOffscreen) {
        if (activity == null) {
            return;
        }
        Runnable task = () -> paint(activity, preferOffscreen);
        if (Looper.myLooper() == Looper.getMainLooper()) {
            task.run();
        } else {
            try {
                activity.runOnUiThread(task);
            } catch (Throwable ignored) {
            }
        }
    }

    private static void paint(Activity activity, boolean preferOffscreen) {
        try {
            Window window = activity.getWindow();
            if (window == null) {
                return;
            }
            int width = activity.getResources().getDisplayMetrics().widthPixels;
            WindowManager.LayoutParams lp = window.getAttributes();
            lp.width = WindowManager.LayoutParams.MATCH_PARENT;
            lp.height = WindowManager.LayoutParams.MATCH_PARENT;
            lp.gravity = Gravity.TOP | Gravity.START;
            lp.dimAmount = 0f;
            lp.flags |= WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                    | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                    | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL;
            if (preferOffscreen) {
                lp.x = width;
                lp.y = 0;
                lp.alpha = 1f;
                window.setAttributes(lp);
                // 能力探测：部分 ROM 会把窗口坐标夹回屏幕内，导致游戏整屏露前台
                WindowManager.LayoutParams applied = window.getAttributes();
                if (applied == null || width <= 0 || applied.x < (int) (width * 0.8f)) {
                    degrade(activity, window, "离屏坐标被夹取");
                    return;
                }
                View decor = window.getDecorView();
                if (decor != null) {
                    decor.setAlpha(1f);
                    // attach 后用真实屏幕坐标二次探测：部分 ROM 的 getAttributes()
                    // 仍返回请求值，但 WindowManager 实际把窗口夹回屏幕内
                    if (decor.getParent() != null && width > 0) {
                        int[] pos = new int[2];
                        try {
                            decor.getLocationOnScreen(pos);
                            if (pos[0] < (int) (width * 0.8f)) {
                                degrade(activity, window, "离屏坐标被系统夹取");
                                return;
                            }
                        } catch (Throwable ignored) {
                        }
                    }
                }
            } else {
                lp.x = 0;
                lp.y = 0;
                lp.alpha = 0f;
                window.setAttributes(lp);
                View decor = window.getDecorView();
                if (decor != null) {
                    decor.setAlpha(0f);
                }
            }
        } catch (Throwable t) {
            if (preferOffscreen) {
                degrade(activity, null, "离屏设置失败(" + t.getClass().getSimpleName() + ")");
            }
        }
    }

    private static void degrade(Activity activity, Window window, String reason) {
        try {
            Window target = window != null ? window : activity.getWindow();
            if (target == null) {
                return;
            }
            WindowManager.LayoutParams lp = target.getAttributes();
            lp.x = 0;
            lp.y = 0;
            lp.alpha = FALLBACK_ALPHA;
            lp.dimAmount = 0f;
            target.setAttributes(lp);
            View decor = target.getDecorView();
            if (decor != null) {
                decor.setAlpha(FALLBACK_ALPHA);
            }
        } catch (Throwable ignored) {
        }
        if (DEGRADED.add(activity.getClass().getName())) {
            Log.record("乐园试玩🫥 离屏降级(近透明): " + activity.getClass().getName()
                    + " " + reason);
        }
    }
}
