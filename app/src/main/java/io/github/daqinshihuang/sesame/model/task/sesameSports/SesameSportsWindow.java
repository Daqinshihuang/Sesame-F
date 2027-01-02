package io.github.daqinshihuang.sesame.model.task.sesameSports;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.Window;
import android.view.WindowManager;

import java.io.File;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import io.github.daqinshihuang.sesame.hook.ApplicationHook;
import io.github.daqinshihuang.sesame.util.Log;

/**
 * 让「真 Nebula 容器」打开的目标页对用户隐形。
 *
 * <p>背景: 2026-12-13 真机对照证明 —— 服务端认的是支付宝 Nebula 容器在 native 层上报的
 * 「页面已打开」事件。模块自己 new 的不可见 WebView 绕开了容器, 页面渲染得再完整也不计数
 * (8 个版本、20+ 任务、服务端计数 0)。用 startActivity 走真容器是能计数的, 代价是界面被拉到前台。
 *
 * <p>所以这里不换容器, 只改容器窗口的显示属性: 尺寸保持全屏, 让 WebView 的布局、viewport、
 * IntersectionObserver 全按正常手机屏幕算; alpha=0 让用户看不见, FLAG_NOT_TOUCHABLE 让触摸
 * 穿透到底下的窗口, FLAG_NOT_FOCUSABLE 让它不抢输入焦点。页面在里面照常跑, 用户照常干别的。
 *
 * <p>2026-12-13 实测容器类名: com.alipay.mobile.nebulax.xriver.activity.XRiverActivity
 *
 * <p>为避免误伤用户自己划出来的 H5, 只在「模块刚发起打开」的短时间窗口内生效, 且必须命中容器类名。
 */
public final class SesameSportsWindow {

    private static final String TAG = "SPORTS";

    /** 触发隐形的有效时间窗: 覆盖模块发起打开到容器 resume 的整段(含首次冷启动)。 */
    private static final long ARM_WINDOW_MS = 60000L;

    private static volatile long armUntil = 0L;
    /** 模块的体育乐游记流程是否正在跑: 在跑期间出现的 H5 容器一律隐形, 不依赖单次 arm。 */
    private static volatile boolean running = false;
    private static volatile boolean reportedSkip = false;
    private static volatile long hiddenLifetimeMs = 45000L;
    private static WeakReference<Activity> lastHidden = new WeakReference<>(null);
    /** 最近一次隐形的容器是否走「移出屏幕」模式（乐园真实试玩需要页面真渲染）。 */
    private static volatile boolean lastHiddenOffscreen = false;
    private static final List<WeakReference<Activity>> hiddenActivities = new ArrayList<>();

    /**
     * 乐园真实试玩的有效期（毫秒时间戳）。
     * <p>试玩任务要等页面自己跑出游玩事件，容器得活 3~4 分钟，比体育乐游记的 45 秒长得多。
     */
    private static volatile long stealthUntilMs = 0L;

    /** 跨进程隐形标记：游戏页可能跑在 :lite1 等独立进程，主进程只能靠文件共享状态。 */
    private static final String STEALTH_MARKER = "sesame_stealth_until";

    /**
     * 隐形保持线程的复检间隔。
     * <p>容器页面加载完成、横竖屏切换、WebView 首次布局时都会重新设置窗口属性，
     * 只在 resume 前后改几次会出现「先隐形、几十秒后又自己冒出来」——实机反馈的
     * 「游戏前台弹出」就是这种形态，所以隐形有效期内要持续复检。
     */
    private static final long KEEP_REAPPLY_MS = 800L;
    private static volatile Thread keeper;
    /** 本次试玩有效期内出现过的「不认识的页面类名」，每个类名只记一次，便于定位漏判。 */
    private static final java.util.Set<String> STEALTH_SKIPPED =
            java.util.concurrent.ConcurrentHashMap.newKeySet();

    private SesameSportsWindow() {
    }

    /** 流程开始/结束时调用。结束会清掉一切待命状态, 之后用户自己开的页面不受影响。 */
    public static void setRunning(boolean value) {
        if (!value && stealthUntilMs > System.currentTimeMillis()) {
            // 乐园试玩还在有效期：体育乐游记收尾不能把试玩容器一起放开
            Log.record("体育乐游记🫥 隐形容器关闭(试玩进行中，保留)");
            return;
        }
        running = value;
        if (!value) {
            armUntil = 0L;
            hiddenLifetimeMs = 45000L;
            lastHidden = new WeakReference<>(null);
            lastHiddenOffscreen = false;
            synchronized (hiddenActivities) {
                hiddenActivities.clear();
            }
        }
        Log.record("体育乐游记🫥 隐形容器" + (value ? "开启" : "关闭"));
    }

    /**
     * 乐园真实试玩专用：在指定时长内让所有 H5 容器「移出屏幕」运行。
     *
     * <p>和体育乐游记的 alpha=0 不同，这里必须让页面真渲染：试玩任务只认容器页面自己
     * 发出的游玩事件，透明窗口会被 WebView 判成不可见而暂停合成。所以改成全尺寸 +
     * alpha=1 + 坐标挪到屏幕右侧之外，窗口不可点、不抢焦点。
     *
     * <p>同时写一份跨进程标记，`:lite*` 子进程里的容器由 {@code LiteStealthHook} 读取。
     */
    public static void beginStealth(long lifetimeMs) {
        hiddenLifetimeMs = lifetimeMs > 0 ? lifetimeMs : 45000L;
        stealthUntilMs = System.currentTimeMillis() + hiddenLifetimeMs;
        running = true;
        armUntil = 0L;
        reportedSkip = false;
        lastHidden = new WeakReference<>(null);
        lastHiddenOffscreen = false;
        synchronized (hiddenActivities) {
            hiddenActivities.clear();
        }
        STEALTH_SKIPPED.clear();
        Context context = ApplicationHook.getContext();
        if (context != null) {
            writeStealthMarker(context, stealthUntilMs);
        }
        startKeeper();
        Log.record("乐园试玩🫥 隐形容器开启，最长 " + (hiddenLifetimeMs / 1000L) + " 秒");
    }

    /**
     * 隐形有效期内持续把已接管的容器窗口挪回屏幕外。
     * <p>窗口属性会在页面加载完成、配置变化时被容器自己重设；只改一次就会被「弹回来」。
     */
    private static void startKeeper() {
        Thread alive = keeper;
        if (alive != null && alive.isAlive()) {
            return;
        }
        Thread thread = new Thread(() -> {
            while (stealthUntilMs > System.currentTimeMillis()) {
                List<WeakReference<Activity>> copy;
                synchronized (hiddenActivities) {
                    copy = new ArrayList<>(hiddenActivities);
                }
                for (WeakReference<Activity> ref : copy) {
                    Activity activity = ref == null ? null : ref.get();
                    if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
                        continue;
                    }
                    postOffscreenHide(activity, 0L);
                }
                try {
                    Thread.sleep(KEEP_REAPPLY_MS);
                } catch (InterruptedException e) {
                    return;
                }
            }
            keeper = null;
        }, "Sesame-StealthKeeper");
        thread.setDaemon(true);
        keeper = thread;
        thread.start();
    }

    /** 结束试玩隐形流程：关闭所有处于隐形状态的试玩容器（包括 :lite 独立进程里的游戏页）。 */
    public static void endStealth() {
        Context context = ApplicationHook.getContext();
        if (context != null) {
            clearStealthMarker(context);
        }
        List<WeakReference<Activity>> copy;
        synchronized (hiddenActivities) {
            copy = new ArrayList<>(hiddenActivities);
            hiddenActivities.clear();
        }
        for (WeakReference<Activity> ref : copy) {
            final Activity activity = ref == null ? null : ref.get();
            if (activity == null) {
                continue;
            }
            try {
                activity.runOnUiThread(() -> {
                    try {
                        if (!activity.isFinishing() && !activity.isDestroyed()) {
                            activity.finish();
                        }
                    } catch (Throwable ignored) {
                    }
                });
            } catch (Throwable ignored) {
            }
        }
        running = false;
        stealthUntilMs = 0L;
        hiddenLifetimeMs = 45000L;
        armUntil = 0L;
        lastHidden = new WeakReference<>(null);
        lastHiddenOffscreen = false;
        Thread alive = keeper;
        keeper = null;
        if (alive != null) {
            alive.interrupt();
        }
        STEALTH_SKIPPED.clear();
        Log.record("乐园试玩🫥 隐形容器关闭");
    }

    private static void writeStealthMarker(Context context, long deadline) {
        try {
            File file = new File(context.getFilesDir(), STEALTH_MARKER);
            Files.write(file.toPath(), String.valueOf(deadline).getBytes(StandardCharsets.UTF_8));
        } catch (Throwable t) {
            Log.err(TAG, "写入隐形标记失败", t);
        }
    }

    private static void clearStealthMarker(Context context) {
        try {
            Files.deleteIfExists(new File(context.getFilesDir(), STEALTH_MARKER).toPath());
        } catch (Throwable ignored) {
        }
    }

    private static long stealthMarkerUntil(Activity activity) {
        try {
            File file = new File(activity.getFilesDir(), STEALTH_MARKER);
            if (!file.exists()) {
                return 0L;
            }
            String text = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8).trim();
            return Long.parseLong(text);
        } catch (Throwable ignored) {
            return 0L;
        }
    }

    /** 隐形标记失效（主进程已结束试玩）时，独立进程里被移出屏幕的容器自行关闭。 */
    private static void watchStealthEnd(final Activity activity) {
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
                    if (stealthMarkerUntil(activity) <= System.currentTimeMillis()) {
                        activity.finish();
                        return;
                    }
                    applyHidden(activity);
                    handler.postDelayed(this, KEEP_REAPPLY_MS);
                } catch (Throwable ignored) {
                }
            }
        };
        handler.postDelayed(runnable, 1500L);
    }

    /** openUrl 发起前调用: 声明「接下来打开的容器请隐形」。 */
    public static void arm() {
        armUntil = System.currentTimeMillis() + ARM_WINDOW_MS;
        reportedSkip = false;
        Log.record("体育乐游记🫥 待命: 下一个 H5 容器将隐形");
    }

    /** 收尾: 取消待命, 防止窗口过期后误伤。 */
    public static void disarm() {
        armUntil = 0L;
    }

    /**
     * 容器 resume 之前调用: 命中就立刻改窗口, 赶在真正显示出来之前。
     * 由 {@code Instrumentation.callActivityOnResume} 触发 —— 任何 Activity 都必经这里,
     * 不像 {@code Activity.onResume} 会被子类重写而漏掉。
     */
    public static void applyIfArmed(Activity activity) {
        if (activity == null) {
            return;
        }
        long now = System.currentTimeMillis();
        long until = armUntil;
        boolean armed = until > 0L && now <= until;
        long stealthUntil = stealthUntilMs;
        boolean stealth = stealthUntil > now;
        // 三个入口都算「该隐形」: 单次 arm、体育乐游记流程、乐园真实试玩
        if (!armed && !running && !stealth) {
            return;
        }
        if (stealth) {
            long remaining = stealthUntil - now;
            if (remaining > 1000L) {
                hiddenLifetimeMs = remaining;
            }
        }
        if (!isH5Container(activity)) {
            if (armed && !reportedSkip) {
                reportedSkip = true;
                Log.record("体育乐游记🫥 待命中但未命中容器: " + activity.getClass().getName());
            } else if (stealth && STEALTH_SKIPPED.add(activity.getClass().getName())) {
                // 试玩有效期内却认不出的页面：漏判会让游戏界面直接露在前台，
                // 每个类名记一条，下次日志就能直接补进容器白名单
                Log.record("乐园试玩🫥 未隐形(类名未识别): " + activity.getClass().getName());
            }
            return;
        }
        armUntil = 0L;
        synchronized (hiddenActivities) {
            for (WeakReference<Activity> ref : hiddenActivities) {
                if (ref != null && ref.get() == activity) {
                    // onCreate / onResume 各来一次很常见，重复接管会让日志与复检列表翻倍
                    return;
                }
            }
            hiddenActivities.add(new WeakReference<>(activity));
        }
        lastHidden = new WeakReference<>(activity);
        lastHiddenOffscreen = stealth;
        Log.record((stealth ? "乐园试玩🫥" : "体育乐游记🫥") + "命中容器, 开始隐形: "
                + activity.getClass().getName());
        if (stealth) {
            hideOffscreen(activity);
            watchStealthEnd(activity);
        } else {
            hide(activity);
        }
    }

    /** resume 之后补一次: 容器自己可能在 onCreate/onResume 里重设过窗口属性。 */
    public static void reinforce(Activity activity) {
        if (activity == null) {
            return;
        }
        Activity target = lastHidden.get();
        if (target == null || target != activity) {
            return;
        }
        if (lastHiddenOffscreen) {
            hideOffscreen(activity);
        } else {
            hide(activity);
        }
    }

    /** 在 resume 之后再补一次, 覆盖容器在 onResume 里重新设置窗口的情况。 */
    public static void reinforceDelayed(final Activity activity) {
        if (activity == null) {
            return;
        }
        // 没有待隐形的容器时直接返回: 这是每个 Activity resume 都会走的热路径，
        // 不该为一次永远不会生效的补丁新建 Handler 并 post 400ms 延迟任务
        Activity hidden = lastHidden.get();
        if (hidden == null || hidden != activity) {
            return;
        }
        Runnable task = () -> {
            Activity target = lastHidden.get();
            if (target != null && target == activity) {
                if (lastHiddenOffscreen) {
                    hideOffscreen(activity);
                } else {
                    hide(activity);
                }
            }
        };
        if (activity.getMainLooper() != null) {
            new android.os.Handler(activity.getMainLooper()).postDelayed(task, 400L);
        }
    }

    private static boolean isH5Container(Activity activity) {
        String name = activity.getClass().getName();
        return name.contains("H5Activity")
                || name.contains("H5PageActivity")
                || name.contains("XRiverActivity")
                // 同族页面（如 XRiverTransActivity）类名不固定，按前缀族匹配
                || name.contains("XRiver")
                || name.contains("ariver")
                || name.contains("Nebula")
                || name.contains("nebulacore")
                || name.contains("nebulax")
                || name.contains("MiniappActivity")
                || name.contains("MiniAppActivity")
                // 2026-12-13 实测: 打开任务页前会先起一个 SchemeLauncherActivity 中转,
                // 它不隐形就会短暂闪前台(再跳 XRiverActivity), 是「闪一下」的直接来源。
                || name.contains("SchemeLauncherActivity")
                // 2027-01-02 实机: 乐园试玩只命中了 SchemeLauncherActivity，游戏页却整屏露在前台，
                // 说明真正的页面挂在 quinox 的通用启动器窗口里（它是 scheme/插件页的公共宿主）。
                || name.contains("quinox.LauncherActivity");
    }

    /**
     * 乐园真实试玩：把容器挪到屏幕右侧之外，保持全尺寸、alpha=1。
     * <p>不能用 alpha=0：WebView 判成不可见会停掉合成与 rAF，页面不再产生游玩事件。
     */
    private static void hideOffscreen(final Activity activity) {
        runOnUi(activity, () -> applyHidden(activity));
        postOffscreenHide(activity, 80L);
        postOffscreenHide(activity, 260L);
        postOffscreenHide(activity, 700L);
        postOffscreenHide(activity, 1500L);
    }

    private static void postOffscreenHide(final Activity activity, long delayMs) {
        if (activity.getMainLooper() == null) {
            return;
        }
        new Handler(activity.getMainLooper()).postDelayed(() -> applyHidden(activity), delayMs);
    }

    private static void applyHidden(final Activity activity) {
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
            android.view.View decor = window.getDecorView();
            if (decor != null) {
                decor.setAlpha(1f);
            }
        } catch (Throwable ignored) {
        }
    }

    private static void runOnUi(final Activity activity, final Runnable task) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            task.run();
        } else {
            activity.runOnUiThread(task);
        }
    }

    private static void hide(final Activity activity) {
        // 时机很关键: onResume 之前 Window 还没 attach 到 WindowManager, 那时 setAttributes
        // 会被随后的 addView 覆盖掉, alpha 不生效。所以立刻改一次, 再在 attach 之后连补几次。
        //
        // 2026-12-13 14:xx 实测: 把窗口 x 挪到 -4000 反而整块变黑而且返回键无响应,
        // 所以不用"移出屏幕", 只靠 alpha=0 + 不接收触摸。这套参数是用户实测过"不闪"的组合。
        hideOnce(activity);
        postHide(activity, 80L);
        postHide(activity, 260L);
        postHide(activity, 700L);
        postHide(activity, 1500L);
        // 兜底: 45 秒后这个容器还活着就主动关掉, 防止卡在黑屏里退不出去
        scheduleSafetyFinish(activity, 45000L);
    }

    /** 卡死保护: 超时还在前台就自己关掉, 保证用户一定能退回上一层。 */
    private static void scheduleSafetyFinish(final Activity activity, long delayMs) {
        if (activity.getMainLooper() == null) {
            return;
        }
        new android.os.Handler(activity.getMainLooper()).postDelayed(() -> {
            try {
                if (!activity.isFinishing() && !activity.isDestroyed() && activity.hasWindowFocus()) {
                    Log.record("体育乐游记🫥 容器超时未退, 兜底关闭: "
                            + activity.getClass().getSimpleName());
                    activity.finish();
                }
            } catch (Throwable ignored) {
                // 已销毁就什么都不用做
            }
        }, delayMs);
    }

    private static void postHide(final Activity activity, long delayMs) {
        Runnable task = () -> hideOnce(activity);
        if (activity.getMainLooper() == null) {
            return;
        }
        new android.os.Handler(activity.getMainLooper()).postDelayed(task, delayMs);
    }

    private static void hideOnce(final Activity activity) {
        Runnable task = () -> {
            try {
                Window window = activity.getWindow();
                if (window == null) {
                    return;
                }
                WindowManager.LayoutParams lp = window.getAttributes();
                // 尺寸保持全屏: 页面按正常手机屏幕布局, 曝光判定才不会失败
                lp.width = WindowManager.LayoutParams.MATCH_PARENT;
                lp.height = WindowManager.LayoutParams.MATCH_PARENT;
                // 完全透明 + 不挡触摸 + 不抢焦点。不用 x 偏移, 偏移会让部分 ROM 整块填充黑色。
                lp.x = 0;
                lp.y = 0;
                lp.alpha = 0f;
                lp.dimAmount = 0f;
                lp.flags |= WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL;
                window.setAttributes(lp);
                android.view.View decor = window.getDecorView();
                if (decor != null) {
                    decor.setAlpha(0f);
                }
                Log.record("体育乐游记🫥 容器已移出屏幕: " + activity.getClass().getSimpleName());
            } catch (Throwable t) {
                Log.err(TAG, "容器移出屏幕失败", t);
            }
        };
        if (Looper.myLooper() == Looper.getMainLooper()) {
            task.run();
        } else {
            activity.runOnUiThread(task);
        }
    }
}
