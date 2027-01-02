package io.github.daqinshihuang.sesame.model.task.sesameSports;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;

import java.io.File;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import io.github.daqinshihuang.sesame.hook.ApplicationHook;
import io.github.daqinshihuang.sesame.hook.StealthWindowPainter;
import io.github.daqinshihuang.sesame.util.Log;
import io.github.daqinshihuang.sesame.util.StealthPolicy;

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
 * <p>为避免误伤用户自己划出来的 H5, 体育乐游记的 arm/running 场景只在短时间窗口内按容器类名
 * 生效；乐园真实试玩由 {@link StealthPolicy} 的跨进程标记统一控制：拉起容器后的前
 * {@link StealthPolicy#BLANKET_WINDOW_MS} 毫秒内不认类名一律隐形（首跳容器的类名还没稳定），
 * 之后回落容器白名单；已经接管的窗口由 keeper 复检到标记失效为止。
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
    private static final List<WeakReference<Activity>> hiddenActivities = new ArrayList<>();

    /**
     * 乐园真实试玩的有效期（毫秒时间戳）。
     * <p>试玩任务要等页面自己跑出游玩事件，容器得活 3~4 分钟，比体育乐游记的 45 秒长得多。
     */
    private static volatile long stealthUntilMs = 0L;

    /** 全量兜底窗口的 deadline：这段时间内不认类名一律隐形，之后回落容器白名单。 */
    private static volatile long stealthBlanketUntilMs = 0L;

    /** endStealth 后是否还有一次延迟清标记任务待执行，避免重复调度。 */
    private static volatile boolean pendingClearMarker = false;

    /**
     * 隐形保持线程的复检间隔。
     * <p>容器页面加载完成、横竖屏切换、WebView 首次布局时都会重新设置窗口属性，
     * 只在 resume 前后改几次会出现「先隐形、几十秒后又自己冒出来」——实机反馈的
     * 「游戏前台弹出」就是这种形态，所以隐形有效期内要持续复检。
     */
    private static final long KEEP_REAPPLY_MS = StealthPolicy.REAPPLY_INTERVAL_MS;
    private static volatile Thread keeper;
    /** 本次试玩有效期内没被接管的页面类名，每个类名只记一次，便于定位漏判。 */
    private static final java.util.Set<String> STEALTH_SKIPPED =
            java.util.concurrent.ConcurrentHashMap.newKeySet();

    private SesameSportsWindow() {
    }

    /** 流程开始/结束时调用。结束会清掉一切待命状态, 之后用户自己开的页面不受影响。 */
    public static void setRunning(boolean value) {
        if (!value && StealthPolicy.isStealthActive(markerUntil(), stealthUntilMs,
                System.currentTimeMillis())) {
            // 乐园试玩还在有效期：体育乐游记收尾不能把试玩容器一起放开
            Log.record("体育乐游记🫥 隐形容器关闭(试玩进行中，保留)");
            return;
        }
        running = value;
        if (!value) {
            armUntil = 0L;
            hiddenLifetimeMs = 45000L;
            lastHidden = new WeakReference<>(null);
            synchronized (hiddenActivities) {
                hiddenActivities.clear();
            }
        }
        Log.record("体育乐游记🫥 隐形容器" + (value ? "开启" : "关闭"));
    }

    /**
     * 乐园真实试玩专用：在指定时长内让所有容器「移出屏幕」运行。
     *
     * <p>和体育乐游记的 alpha=0 不同，这里必须让页面真渲染：试玩任务只认容器页面自己
     * 发出的游玩事件，透明窗口会被 WebView 判成不可见而暂停合成。所以改成全尺寸 +
     * alpha=1 + 坐标挪到屏幕右侧之外，窗口不可点、不抢焦点。
     *
     * <p>跨进程标记采用「临时文件 + 原子 rename + 回读校验」；返回 false 表示标记没能可靠
     * 落盘，调用方必须放弃拉起容器 —— 子进程读不到标记，容器会整屏弹到前台。
     */
    public static boolean beginStealth(long lifetimeMs) {
        Context context = ApplicationHook.getContext();
        long lifetime = lifetimeMs > 0 ? lifetimeMs : 45000L;
        if (lifetime > StealthPolicy.MAX_STEALTH_SPAN_MS) {
            lifetime = StealthPolicy.MAX_STEALTH_SPAN_MS;
        }
        long now = System.currentTimeMillis();
        long deadline = now + lifetime;
        if (context == null || !writeStealthMarker(context, deadline)) {
            Log.err(TAG, "乐园试玩🫥 隐形标记写入失败，放弃拉起容器");
            return false;
        }
        hiddenLifetimeMs = lifetime;
        stealthUntilMs = deadline;
        stealthBlanketUntilMs = Math.min(deadline, now + StealthPolicy.BLANKET_WINDOW_MS);
        running = true;
        armUntil = 0L;
        reportedSkip = false;
        pendingClearMarker = false;
        lastHidden = new WeakReference<>(null);
        // 不清空 hiddenActivities：已经接管的窗口仍需在有效期内持续复检，
        // 只剔除已销毁的弱引用，避免把存活窗口从 keeper 列表里摘掉。
        pruneHiddenActivities();
        startKeeper();
        Log.record("乐园试玩🫥 隐形容器开启，最长 " + (lifetime / 1000L) + " 秒");
        return true;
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
            while (StealthPolicy.isStealthActive(markerUntil(), stealthUntilMs,
                    System.currentTimeMillis())) {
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

    /**
     * 结束试玩隐形流程：先关闭已接管的容器，再延后清理跨进程标记。
     * <p>旧版先清标记再 finish 容器，若任务先完成而容器仍在冷启动，标记消失会让容器
     * 直接露在前台。现在给标记留一段宽限期，让各进程在标记有效期内接管并关闭迟到的容器。
     */
    public static void endStealth() {
        List<WeakReference<Activity>> copy;
        synchronized (hiddenActivities) {
            copy = new ArrayList<>(hiddenActivities);
            hiddenActivities.clear();
        }
        Activity last = lastHidden.get();
        if (last != null) {
            boolean exists = false;
            for (WeakReference<Activity> ref : copy) {
                if (ref != null && ref.get() == last) {
                    exists = true;
                    break;
                }
            }
            if (!exists) {
                copy.add(new WeakReference<>(last));
            }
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
                            // 先保持隐形再关闭，避免 finish 动画露出游戏画面
                            StealthWindowPainter.applyHidden(activity, true);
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
        stealthBlanketUntilMs = 0L;
        hiddenLifetimeMs = 45000L;
        armUntil = 0L;
        lastHidden = new WeakReference<>(null);
        // 不立刻中断 keeper：宽限期内标记仍有效，keeper 自然随标记失效退出
        scheduleClearMarker();
        Log.record("乐园试玩🫥 隐形容器关闭(标记延后清理)");
    }

    /** 延后清理跨进程标记；若期间重新开启了新一轮试玩则放弃清理。 */
    private static void scheduleClearMarker() {
        if (pendingClearMarker) {
            return;
        }
        pendingClearMarker = true;
        Thread thread = new Thread(() -> {
            try {
                Thread.sleep(StealthPolicy.END_MARKER_GRACE_MS);
                if (stealthUntilMs > System.currentTimeMillis()) {
                    return;
                }
                Context context = ApplicationHook.getContext();
                if (context != null) {
                    clearStealthMarker(context);
                }
            } catch (InterruptedException ignored) {
            } finally {
                pendingClearMarker = false;
            }
        }, "Sesame-StealthMarkerClear");
        thread.setDaemon(true);
        thread.start();
    }

    private static File markerFile(Context context) {
        return context == null ? null : new File(context.getFilesDir(), StealthPolicy.MARKER_NAME);
    }

    private static long markerUntil() {
        File file = markerFile(ApplicationHook.getContext());
        return file == null ? 0L : StealthPolicy.readMarker(file.getParentFile());
    }

    private static boolean writeStealthMarker(Context context, long deadline) {
        File file = markerFile(context);
        return file != null && StealthPolicy.writeMarker(file.getParentFile(), deadline);
    }

    private static void clearStealthMarker(Context context) {
        File file = markerFile(context);
        if (file != null) {
            StealthPolicy.clearMarker(file.getParentFile());
        }
    }

    private static long stealthMarkerUntil(Activity activity) {
        return StealthPolicy.readMarker(activity.getFilesDir());
    }

    /**
     * 当前有效的试玩 deadline（0 表示没有）。
     * <p>本进程状态优先：本地有效期还在时不必读盘；只有本地已过期、标记仍在宽限期内
     * （endStealth 延后清理的 2 秒）才去读文件，兼顾「迟到的容器仍受保护」与 resume 热路径开销。
     */
    private static long effectiveStealthUntil(Activity activity, long now) {
        long localUntil = stealthUntilMs;
        if (StealthPolicy.isValidMarker(localUntil, now)) {
            return localUntil;
        }
        long markerUntil = stealthMarkerUntil(activity);
        return StealthPolicy.isValidMarker(markerUntil, now) ? markerUntil : 0L;
    }

    /** 隐形标记失效（主进程已结束试玩）时，已接管容器先保持隐形再自行关闭。 */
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
                        StealthWindowPainter.applyHidden(activity, true);
                        activity.finish();
                        return;
                    }
                    StealthWindowPainter.applyHidden(activity, true);
                    handler.postDelayed(this, KEEP_REAPPLY_MS);
                } catch (Throwable ignored) {
                }
            }
        };
        handler.postDelayed(runnable, KEEP_REAPPLY_MS + 400L);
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
        long effectiveStealthUntil = effectiveStealthUntil(activity, now);
        boolean activeStealth = effectiveStealthUntil > 0L;
        String className = activity.getClass().getName();
        boolean armed = armUntil > 0L && now <= armUntil;
        // 试玩标记有效时先走全量兜底窗口（不认类名），过期后回落容器白名单；
        // 体育乐游记没有跨进程标记，始终只按白名单，避免误伤用户自己的页面。
        if (!StealthPolicy.shouldHide(className, effectiveStealthUntil, stealthBlanketUntilMs,
                armUntil, running, now)) {
            if (armed && !reportedSkip) {
                reportedSkip = true;
                Log.record("体育乐游记🫥 待命中但未命中容器: " + className);
            } else if (activeStealth && STEALTH_SKIPPED.add(className)) {
                // 兜底窗口已过且认不出类名：漏判会让游戏界面露在前台，
                // 每个类名记一条，下次日志就能直接把这类页面补进白名单
                Log.record("乐园试玩🫥 未隐形(类名未识别): " + className);
            }
            return;
        }
        if (activeStealth) {
            long remaining = effectiveStealthUntil - now;
            if (remaining > 1000L) {
                hiddenLifetimeMs = remaining;
            }
        } else {
            // 体育乐游记单次 arm 命中后即消费，避免误伤后续窗口
            armUntil = 0L;
        }
        if (isHidden(activity)) {
            // onCreate / onResume 各来一次很常见，重复接管会让日志与复检列表翻倍
            return;
        }
        synchronized (hiddenActivities) {
            hiddenActivities.add(new WeakReference<>(activity));
        }
        lastHidden = new WeakReference<>(activity);
        Log.record((activeStealth ? "乐园试玩🫥" : "体育乐游记🫥")
                + "命中容器, 开始隐形: " + className);
        if (activeStealth) {
            hideOffscreen(activity);
            watchStealthEnd(activity);
        } else {
            hide(activity);
        }
    }

    /** 清理已销毁的弱引用，并判断该 Activity 是否已被接管。 */
    private static boolean isHidden(Activity activity) {
        synchronized (hiddenActivities) {
            for (Iterator<WeakReference<Activity>> it = hiddenActivities.iterator(); it.hasNext(); ) {
                WeakReference<Activity> ref = it.next();
                Activity target = ref == null ? null : ref.get();
                if (target == null) {
                    it.remove();
                } else if (target == activity) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void pruneHiddenActivities() {
        synchronized (hiddenActivities) {
            hiddenActivities.removeIf(ref -> ref == null || ref.get() == null);
        }
    }

    /** 按当前模式对已接管容器补刀；试玩标记有效时保持离屏，否则保持透明。 */
    private static void reapply(Activity activity) {
        boolean activeStealth = effectiveStealthUntil(activity, System.currentTimeMillis()) > 0L;
        StealthWindowPainter.applyHidden(activity, activeStealth);
    }

    /** resume 之后补一次: 容器自己可能在 onCreate/onResume 里重设过窗口属性。 */
    public static void reinforce(Activity activity) {
        if (activity == null || !isHidden(activity)) {
            return;
        }
        reapply(activity);
    }

    /** 在 resume 之后再补一次, 覆盖容器在 onResume 里重新设置窗口的情况。 */
    public static void reinforceDelayed(final Activity activity) {
        if (activity == null || !isHidden(activity)) {
            return;
        }
        Runnable task = () -> {
            if (isHidden(activity)) {
                reapply(activity);
            }
        };
        if (activity.getMainLooper() != null) {
            new Handler(activity.getMainLooper()).postDelayed(task, 400L);
        }
    }

    /**
     * 乐园真实试玩：把容器挪到屏幕右侧之外，保持全尺寸、alpha=1。
     * <p>不能用 alpha=0：WebView 判成不可见会停掉合成与 rAF，页面不再产生游玩事件。
     * 具体参数与 ROM 离屏能力探测统一在 {@link StealthWindowPainter}。
     */
    private static void hideOffscreen(final Activity activity) {
        StealthWindowPainter.applyHidden(activity, true);
        for (long delay : StealthPolicy.reapplyDelays()) {
            postOffscreenHide(activity, delay);
        }
    }

    private static void postOffscreenHide(final Activity activity, long delayMs) {
        if (activity.getMainLooper() == null) {
            return;
        }
        new Handler(activity.getMainLooper()).postDelayed(
                () -> StealthWindowPainter.applyHidden(activity, true), delayMs);
    }

    private static void hide(final Activity activity) {
        // 时机很关键: onResume 之前 Window 还没 attach 到 WindowManager, 那时 setAttributes
        // 会被随后的 addView 覆盖掉, alpha 不生效。所以立刻改一次, 再在 attach 之后连补几次。
        //
        // 2026-12-13 14:xx 实测: 把窗口 x 挪到 -4000 反而整块变黑而且返回键无响应,
        // 所以不用"移出屏幕", 只靠 alpha=0 + 不接收触摸。这套参数是用户实测过"不闪"的组合。
        StealthWindowPainter.applyHidden(activity, false);
        for (long delay : StealthPolicy.reapplyDelays()) {
            postHide(activity, delay);
        }
        // 兜底: 45 秒后这个容器还活着就主动关掉, 防止卡在黑屏里退不出去
        scheduleSafetyFinish(activity, 45000L);
    }

    /** 卡死保护: 超时还在前台就自己关掉, 保证用户一定能退回上一层。 */
    private static void scheduleSafetyFinish(final Activity activity, long delayMs) {
        if (activity.getMainLooper() == null) {
            return;
        }
        new Handler(activity.getMainLooper()).postDelayed(() -> {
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
        if (activity.getMainLooper() == null) {
            return;
        }
        new Handler(activity.getMainLooper()).postDelayed(
                () -> StealthWindowPainter.applyHidden(activity, false), delayMs);
    }
}
