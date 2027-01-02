package io.github.daqinshihuang.sesame.util;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Choreographer;

import io.github.daqinshihuang.sesame.data.AppConfig;

/**
 * 卡顿归因（排查用，默认关闭）。
 * <p>打开后宿主主线程挂一个 Choreographer 帧回调，持续测量相邻两帧间隔，
 * 超过 200ms 就记一条日志，带上当时的前台页面与后台动作，形如：
 * <pre>卡顿 340ms | 前台=蚂蚁森林 | 后台=收取[第12好友]</pre>
 * <p>只有在「宿主主进程 + 有 Activity 处于 resumed」时才计时：
 * 子进程没有宿主界面，灭屏/切后台时 Choreographer 也不再发帧，这两种情况下量到的
 * 都是整段静默时长（实机日志里出现过 1515114ms），不是掉帧。
 * <p>关闭时不注册生命周期回调、不挂帧回调、不创建 Handler，等于本类完全不存在，
 * 因此可以常驻调用 {@link #sync(Application)} 而不担心开销。
 * <p>只观测、不干预：不改任何执行节拍、不阻塞主线程、失败一律吞掉。
 */
public final class JankTrace {

    /** 判定为卡顿的帧间隔阈值（200ms，约 12 帧） */
    private static final long JANK_THRESHOLD_NS = 200L * 1000L * 1000L;
    /** 两条日志的最小间隔，避免持续卡顿时把运行日志刷满（3 秒） */
    private static final long REPORT_INTERVAL_NS = 3L * 1000L * 1000L;

    /** 目标状态：配置里的开关值，由 sync() 写入 */
    private static volatile boolean enabled;
    /** 实际状态：帧回调是否已挂上，只在主线程读写 */
    private static volatile boolean installed;

    /** 当前后台动作，由任务链路 mark/clear 维护；空串表示空闲 */
    private static volatile String action = "";
    /**
     * 最近一次在途接口名（只留最后一段，如 queryMiscInfo）。
     * <p>所有子模块的 RPC 都从 ApplicationHook 的两个通道进来，在这里打点就覆盖了
     * 全部模块，不必逐个模块改；与 {@link #action} 分开保存，互相不覆盖。
     */
    private static volatile String rpc = "";
    /** 当前前台页面简称，由 Activity 生命周期回调维护 */
    private static volatile String foreground = "";
    /** 当前是否有 Activity 处于 resumed：没有就不计时，见 {@link FrameWatcher} */
    private static volatile boolean activityResumed;
    /** 回到前台后的第一帧要丢掉：它距上次绘制可能是整段灭屏时间 */
    private static volatile boolean resetPending;
    private static volatile long lastReportAtNs;

    /**
     * 超过这个间隔（5 秒）直接丢弃。
     * <p>灭屏、进程被冻结、宿主把界面整个撤下时，Choreographer 会停发帧，
     * 下一次回调的间隔就是整段静默时长——实机日志里出现过 25 分钟（1515114ms）的「卡顿」，
     * 那不是掉帧，是根本没有帧。
     */
    private static final long MAX_GAP_NS = 5_000L * 1000L * 1000L;

    /** 是否宿主主进程：0=未判定，1=主进程，2=子进程（子进程没有宿主界面，不参与计时） */
    private static volatile int mainProcessState;

    private static Application application;
    /** 已注册生命周期回调的 Application，只在主线程读写 */
    private static Application registeredApp;
    private static Handler mainHandler;
    private static Choreographer.FrameCallback frameCallback;

    private JankTrace() {
    }

    /**
     * 按配置启停：配置打开就补装，关闭就摘干净。
     * <p>可以在任意线程、任意时机反复调用，状态不变时立即返回。
     *
     * @param app 宿主 Application，用于监听前台页面；传 null 时沿用已缓存的那个
     */
    public static synchronized void sync(Application app) {
        boolean appChanged = app != null && app != application;
        if (appChanged) {
            application = app;
        }
        boolean want = Boolean.TRUE.equals(AppConfig.INSTANCE.getJankTrace()) && isHostMainProcess();
        boolean stateChanged = want != enabled;
        enabled = want;
        // 帧回调与生命周期回调都绑主线程，统一切到主线程执行。
        // 目标态未变也需要在「上次 start 失败」或「补拿到 Application」时重投一次幂等安装，
        // 否则前台页面会一直显示「未知」，或开关开启后因一次瞬时异常永久失效。
        if (!stateChanged && (!want || (installed && !appChanged))) {
            return;
        }
        Handler handler = mainHandler();
        if (handler == null) {
            return;
        }
        handler.post(want ? JankTrace::startOnMain : JankTrace::stopOnMain);
    }

    /** 标记当前后台动作（如「森林收取」「收取[第12好友]」），供卡顿日志归因 */
    public static void mark(String what) {
        if (!enabled) {
            return;
        }
        action = what == null ? "" : what;
    }

    /** 标记当前在途接口（全模块共用，覆盖所有子模块），供卡顿日志归因 */
    public static void rpc(String api) {
        if (!enabled) {
            return;
        }
        if (api == null || api.isEmpty()) {
            rpc = "";
            return;
        }
        // 只留最后一段：alipay.antfarm.friendRankingQuery → friendRankingQuery，日志更短更好认
        int dot = api.lastIndexOf('.');
        rpc = dot >= 0 && dot + 1 < api.length() ? api.substring(dot + 1) : api;
    }

    /** 清除后台动作标记，表示这一轮动作已结束 */
    public static void clear() {
        if (!enabled) {
            return;
        }
        action = "";
        rpc = "";
    }

    /**
     * 是否宿主主进程。
     * <p>卡顿归因量的是「宿主界面掉帧」，而 :push、:lite1-5、:tools、:gpu_process、
     * :widgetProvider、:sandboxed_privilege_process0 这些子进程不绘制宿主页面：
     * 实机日志 92 条「卡顿」全部 前台=未知、后台=空闲，就是这些进程在空转时段留下的。
     * 拿不到进程名时按主进程处理（宁可多记一条，也不要漏掉真卡顿）。
     */
    private static boolean isHostMainProcess() {
        int state = mainProcessState;
        if (state != 0) {
            return state == 1;
        }
        boolean main = true;
        try {
            Object name = Class.forName("android.app.ActivityThread")
                    .getMethod("currentProcessName").invoke(null);
            if (name instanceof String && !((String) name).isEmpty()) {
                main = ((String) name).indexOf(':') < 0;
            }
        } catch (Throwable ignored) {
            // 反射失败按主进程处理
        }
        mainProcessState = main ? 1 : 2;
        if (!main) {
            Log.i("卡顿归因跳过：当前不是宿主主进程");
        }
        return main;
    }

    private static Handler mainHandler() {
        Handler handler = mainHandler;
        if (handler == null) {
            try {
                handler = new Handler(Looper.getMainLooper());
                mainHandler = handler;
            } catch (Throwable ignored) {
                return null;
            }
        }
        return handler;
    }

    private static void startOnMain() {
        // 生命周期回调独立跟踪：晚拿到 Application 时补注册，切换 Application 时先摘旧的
        if (application != null && application != registeredApp) {
            if (registeredApp != null) {
                try {
                    registeredApp.unregisterActivityLifecycleCallbacks(LIFECYCLE);
                } catch (Throwable ignored) {
                }
            }
            try {
                application.registerActivityLifecycleCallbacks(LIFECYCLE);
                registeredApp = application;
            } catch (Throwable ignored) {
                registeredApp = null;
            }
        }
        if (installed && frameCallback != null) {
            return;
        }
        try {
            installed = true;
            Choreographer.getInstance().postFrameCallback(frameCallback = new FrameWatcher());
            Log.i("卡顿归因已开启：主线程掉帧超过 200ms 记一条日志");
        } catch (Throwable t) {
            installed = false;
            frameCallback = null;
            Log.err("JankTrace", "start err:", t);
        }
    }

    private static void stopOnMain() {
        if (!installed && registeredApp == null) {
            return;
        }
        installed = false;
        try {
            Choreographer.FrameCallback callback = frameCallback;
            frameCallback = null;
            if (callback != null) {
                Choreographer.getInstance().removeFrameCallback(callback);
            }
            if (registeredApp != null) {
                registeredApp.unregisterActivityLifecycleCallbacks(LIFECYCLE);
                registeredApp = null;
            }
            foreground = "";
            action = "";
            rpc = "";
            activityResumed = false;
            resetPending = false;
            lastReportAtNs = 0L;
        } catch (Throwable ignored) {
            // 摘回调失败不影响功能，下次开启会覆盖
        }
    }

    /** 逐帧测量间隔：只在开启期间存在，多一个字段比较，不做任何其它事 */
    private static final class FrameWatcher implements Choreographer.FrameCallback {
        private long lastNs;

        @Override
        public void doFrame(long frameTimeNanos) {
            long now = System.nanoTime();
            long delta = lastNs == 0 ? 0 : now - lastNs;
            lastNs = now;
            if (!installed) {
                return;
            }
            Choreographer.getInstance().postFrameCallback(this);
            if (resetPending) {
                // 刚回到前台：这一帧距上一次绘制可能是几分钟前的灭屏间隙
                resetPending = false;
                return;
            }
            if (delta > MAX_GAP_NS) {
                // 灭屏/进程冻结后的首帧，不是掉帧
                return;
            }
            // 没有 resumed 的 Activity 就不计时：此时根本没人在看这个界面
            if (activityResumed && delta > JANK_THRESHOLD_NS) {
                report(delta / 1000000L);
            }
        }
    }

    private static void report(long elapsedMs) {
        long now = System.nanoTime();
        if (now - lastReportAtNs < REPORT_INTERVAL_NS) {
            return;
        }
        lastReportAtNs = now;
        String fg = foreground.isEmpty() ? "未知" : foreground;
        String bg = action.isEmpty() ? "空闲" : action;
        String api = rpc;
        Log.i("卡顿 " + elapsedMs + "ms | 前台=" + fg + " | 后台=" + bg
                + (api.isEmpty() ? "" : " | 接口=" + api));
    }

    private static final Application.ActivityLifecycleCallbacks LIFECYCLE =
            new Application.ActivityLifecycleCallbacks() {
                @Override
                public void onActivityCreated(Activity activity, Bundle savedInstanceState) {
                }

                @Override
                public void onActivityStarted(Activity activity) {
                }

                @Override
                public void onActivityResumed(Activity activity) {
                    foreground = pageName(activity);
                    activityResumed = true;
                    // 灭屏/切后台期间帧回调是停的，这里的重置保证恢复后第一帧不被当成卡顿
                    resetPending = true;
                }

                @Override
                public void onActivityPaused(Activity activity) {
                    activityResumed = false;
                }

                @Override
                public void onActivityStopped(Activity activity) {
                    activityResumed = false;
                }

                @Override
                public void onActivitySaveInstanceState(Activity activity, Bundle outState) {
                }

                @Override
                public void onActivityDestroyed(Activity activity) {
                }
            };

    /** 前台页面简称：宿主页面类名大多无意义，常见的几个按业务页改名 */
    private static String pageName(Activity activity) {
        if (activity == null) {
            return "";
        }
        String simple;
        try {
            simple = activity.getClass().getSimpleName();
        } catch (Throwable t) {
            return "";
        }
        if (simple == null || simple.isEmpty()) {
            return "";
        }
        if (simple.contains("AntForest")) {
            return "蚂蚁森林";
        }
        if (simple.contains("AntFarm") || simple.contains("AntManor")) {
            return "蚂蚁庄园";
        }
        return simple;
    }
}
