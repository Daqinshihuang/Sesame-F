package io.github.daqinshihuang.sesame.util;

import android.annotation.SuppressLint;
import android.app.*;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import java.lang.reflect.Method;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import lombok.Getter;
import io.github.daqinshihuang.sesame.data.RuntimeInfo;
import io.github.daqinshihuang.sesame.hook.ApplicationHook;
import io.github.daqinshihuang.sesame.util.compat.XC_MethodHook;
import io.github.daqinshihuang.sesame.util.idMap.UserIdMap;

public class NotificationUtil {
    private static Context context;
    // 与同源模块（芝麻粒-GR / 芝麻粒-M 均使用通知 id 99 且不带 tag）错开：
    // 唯一 id + 唯一 tag 双保险，确保常驻通知可与其它同源模块并排共存、互不覆盖。
    private static final int NOTIFICATION_ID = 9901;
    private static final String NOTIFICATION_TAG = "io.github.daqinshihuang.sesame.f";
    private static final String CHANNEL_ID = "io.github.daqinshihuang.sesame.ANTFOREST_NOTIFY_CHANNEL";
    /** 秒杀成功使用独立渠道，铃声、震动与常驻通知互不影响 */
    private static final String SEC_KILL_CHANNEL_ID = "io.github.daqinshihuang.sesame.MEMBER_SECKILL_SUCCESS_CHANNEL";
    private static final int SEC_KILL_NOTIFICATION_ID = 9902;
    /** 登录态恢复等高优先级提醒渠道 */
    private static final String RECOVERY_CHANNEL_ID = "io.github.daqinshihuang.sesame.RECOVERY_CHANNEL";
    /**
     * 独立通知分组：同源模块（芝麻粒-Xu/GR/M 等）都挂在「支付宝」这个宿主 package 下，
     * 部分 ROM（澎湃/MIUI）会把同一应用的多条无分组通知自动折叠成一个带角标的堆叠卡片。
     * 给本模块单独指定一个分组并声明非摘要，可与其它同源模块的通知并排分开显示。
     */
    private static final String NOTIFICATION_GROUP = "io.github.daqinshihuang.sesame.f.GROUP";
    private static NotificationManager mNotifyManager;
    private static Notification.Builder builder;

    @Getter
    private static volatile long lastNoticeTime = 0;
    private static String titleText = "芝麻粒-F";
    /** 当前是否走 startForeground 发布（< Android 14 且 context 为 Service）：
     *  该路径下通知槽位是 (null, id)，刷新通知时不能带 tag，否则会变成第二条 */
    private static boolean foregroundMode = false;
    /**
     * Android 14+ 起 startForeground 必须声明前台服务类型，否则抛
     * MissingForegroundServiceTypeException（用户日志里 targetSdk=36 的宿主就是这种情况）。
     * 前台服务是支付宝的，能用的类型取决于宿主清单声明了哪个，这里按常见顺序试。
     */
    private static final int[] FGS_TYPES = new int[]{
            android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            1 << 30 /* FOREGROUND_SERVICE_TYPE_SPECIAL_USE，API 34 才公开常量 */,
    };
    /** 上一次成功的前台服务类型；命中后只试这一种，避免每次启动都抛一串异常 */
    private static volatile int foregroundType = Integer.MIN_VALUE;
    /** 前台服务当前处于失败退避期（不再每次巡检都撞同一堵墙，但会在退避到期后重试） */
    private static volatile boolean foregroundUnavailable = false;
    private static volatile long foregroundRetryAt = 0L;
    private static volatile int foregroundFailures = 0;
    /** 宿主通知权限/渠道体检结果；被用户关闭时不再空转重发，改为暴露状态供模块 App 提示 */
    private static volatile NotificationHealthPolicy.Problem visibilityProblem =
            NotificationHealthPolicy.Problem.NONE;
    /** 「常驻通知缺失，重新发布」的日志节流（用户日志里这条刷了 3274 次） */
    private static volatile long lastRepublishLogAt = 0L;
    private static String contentText = "";
    /** 活跃任务计数，>0 表示有异步任务仍在执行。由 ModelTask 拿到执行槽后 / finally 里增减 */
    private static final AtomicInteger runningCount = new AtomicInteger(0);
    /** 正在执行中的模块任务名（如「森林」「庄园」），用于状态栏展示当前在跑什么 */
    private static final Set<String> runningTasks = ConcurrentHashMap.newKeySet();
    /** 宿主服务的 onStartCommand / onTaskRemoved 保活 Hook 是否已安装（全局只装一次） */
    private static volatile boolean serviceKeepAliveHooked = false;
    /** 宿主 Service 刚销毁、尚未重建：仍保留普通常驻通知与自愈巡检，直到下次 start() 或模块停用 */
    private static volatile boolean serviceDestroyed = false;
    /**
     * stop() 到真正摘掉通知之间的缓冲时间。
     * <p>重载/切号走的是 stop() → start()，老实现立即 stopForeground(REMOVE)，
     * 常驻通知会闪断一次；后台再重新 startForeground 还可能被系统拒绝，
     * 通知就再也回不来（3.9.1 反馈「通知栏挂不住」）。这里延迟移除，
     * 期间只要 start() 再来一次（重载/切号必然会来）就把移除取消。
     */
    private static final long STOP_DEFER_MS = 15_000L;

    /**
     * 新一轮开始：清零本轮收取能量。由 {@code ApplicationHook.startMainTask} 在起跳成功时调用。
     * <p>不能用 runningCount==0 判定：模块各自拿执行槽、依次跑，模块之间该值会短暂回到 0。
     */
    public static void startRound() {
        Statistics.resetRoundCollected();
    }

    public static void trackTaskStart(String name) {
        if (!StringUtil.isEmpty(name)) {
            runningTasks.add(name);
        }
        runningCount.incrementAndGet();
        // 「保持唤醒」只在真有任务时持锁：任务开始申请，全部结束立刻释放（空闲不再占着 CPU）
        ApplicationHook.syncTaskWakeLock(true);
        updateRunningText();
    }

    public static void trackTaskEnd(String name) {
        // 不再有实例锁串行化，增减来自不同线程 ⇒ 原子操作
        if (runningCount.decrementAndGet() < 0) {
            runningCount.set(0);
        }
        if (!StringUtil.isEmpty(name)) {
            runningTasks.remove(name);
        }
        ApplicationHook.syncTaskWakeLock(runningCount.get() > 0);
        updateRunningText();
    }

    /**
     * 执行中刷新通知正文：列出当前正在跑的模块任务；全部结束时交由「等待执行」文案。
     */
    private static void updateRunningText() {
        long now = System.currentTimeMillis();
        if (runningTasks.isEmpty()) {
            if (runningCount.get() == 0) {
                updateLastExecText();
            }
            return;
        }
        contentText = "执行中：" + String.join(" / ", runningTasks);
        lastNoticeTime = now;
        sendText();
    }

    public static int getRunningCount() {
        return runningCount.get();
    }

    // 通知由宿主（支付宝）进程发出，POST_NOTIFICATIONS 属于宿主清单；模块清单里的声明在宿主进程不生效
    @SuppressLint("NotificationPermission")
    public static void start(Context context) {
        try {
            // 借宿主 Service 走前台服务：入口只拿到 Application 时，也尝试升级为当前宿主 Service
            if (!(context instanceof Service)) {
                Service hostService = ApplicationHook.getHostService();
                if (hostService != null) {
                    context = hostService;
                }
            }
            NotificationUtil.context = context;
            // 不再先 stop()：stop() 会 stopForeground(REMOVE) 把常驻通知摘掉，
            // 而重载/切号/恢复都会立刻再进 start()，通知会闪断一次，后台还可能回不来。
            // 同一个 (tag, id) 直接覆盖即可，只需要取消上一次 stop() 排下的延迟移除。
            cancelDeferredStop();
            serviceDestroyed = false;
            // 新一次启动重新从常规巡检间隔开始，沿用上一进程/上一轮累积的退避没有意义
            selfHealMisses = 0;
            titleText = "芝麻粒-F";
            contentText = "启动中";
            mNotifyManager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (mNotifyManager == null) {
                // 极少数机型/进程状态会取不到通知服务；后面 createNotificationChannel / notify 都会 NPE
                Log.i("NotificationUtil", "取不到通知服务，跳过常驻通知");
                return;
            }
            visibilityProblem = checkVisibility(context, mNotifyManager);
            if (visibilityProblem != NotificationHealthPolicy.Problem.NONE) {
                // 权限/渠道被关时 notify() 不会抛异常，却永远发不出去；
                // 不再每 20 秒空转重发，降频巡检等用户重新开启，并把原因暴露给模块 App 提示
                logVisibilityProblemOnce(visibilityProblem);
                scheduleSelfHealWatchdog();
                return;
            }
            Intent it = new Intent(Intent.ACTION_VIEW);
            it.setData(Uri.parse("alipays://platformapi/startapp?appId="));
            PendingIntent pi = PendingIntent.getActivity(context, 0, it,
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            // 提前创建渠道，用户在第一次抢到前就能到系统设置里调整铃声和震动
            createMemberSecKillSuccessChannel(mNotifyManager);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                NotificationChannel notificationChannel = new NotificationChannel(CHANNEL_ID, "芝麻粒-F 常驻通知",
                        NotificationManager.IMPORTANCE_LOW);
                notificationChannel.enableLights(false);
                notificationChannel.enableVibration(false);
                notificationChannel.setShowBadge(false);
                mNotifyManager.createNotificationChannel(notificationChannel);
                builder = new Notification.Builder(context, CHANNEL_ID);
            } else {
                builder = new Notification.Builder(context).setPriority(Notification.PRIORITY_LOW);
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                builder.setCategory(Notification.CATEGORY_NAVIGATION);
            }
            builder
                    .setSmallIcon(android.R.drawable.stat_notify_sync)
                    .setAutoCancel(false)
                    .setContentIntent(pi)
                    // 独立分组 + 非摘要：避免被 ROM 与其它同源模块的通知自动折叠成一条堆叠卡片
                    .setGroup(NOTIFICATION_GROUP)
                    .setGroupSummary(false);
            /*
             * 常驻通知一律不可清除：3.8.2 时代前台服务通知天然不显示清除按钮，
             * 3.9.x 为了修「后台被杀」把 startForeground 改成可降级，一旦降级成普通通知，
             * realme / ColorOS 的「全部清除」就会连它一起清掉（用户反馈「一 X 就掉」）。
             * 这里不再依赖「开启状态栏禁删」开关，只要这条通知存在就强制 ongoing。
             */
            builder.setOngoing(true);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                // 前台服务通知立即展示，避免系统把首帧延后导致通知栏短暂空白
                builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
            }
            // 先把标题/正文/展开区填上：否则重载后不跑任务时，状态栏只剩一个没有文字的空通知
            // （正常路径随后会被 setRunning/updateLastExecText 覆盖，这里只是保证不会空）
            applyText();
            Notification mNotification = builder.build();
            NotificationManager manager = mNotifyManager;
            if (manager == null) {
                return;
            }
            if (context instanceof Service) {
                /*
                 * 只要宿主服务在跑就尽量让它保持前台：Android 14+ 原先直接跳过 startForeground，
                 * 进程退回普通后台进程，系统随时可以回收（3.9.1 反馈「后台会被杀」）。
                 * 本模块没有自己的 Service（前台服务是支付宝的），前台服务类型由支付宝清单声明：
                 * 未声明类型、或后台起前台被系统拒绝时会抛异常，此时退回普通通知，至少保住通知不掉。
                 */
                try {
                    if (startForegroundCompat((Service) context, mNotification)) {
                        foregroundMode = true;
                        // 上一次若退回普通通知，留下的是 (tag, id) 槽位；进前台后清掉，避免出现两条
                        manager.cancel(NOTIFICATION_TAG, NOTIFICATION_ID);
                    } else {
                        foregroundMode = false;
                        // 同理清掉上一次留在前台槽位 (null, id) 的那条，只留一条
                        manager.cancel(NOTIFICATION_ID);
                        manager.notify(NOTIFICATION_TAG, NOTIFICATION_ID, mNotification);
                    }
                } catch (Throwable t) {
                    foregroundMode = false;
                    Log.i("NotificationUtil", "startForeground 被系统拒绝，退回普通通知：" + t);
                    manager.cancel(NOTIFICATION_ID);
                    manager.notify(NOTIFICATION_TAG, NOTIFICATION_ID, mNotification);
                }
                // 宿主服务保活：被杀后按 START_STICKY 重新拉起，滑掉任务列表时不自杀
                installServiceKeepAlive((Service) context);
            } else {
                foregroundMode = false;
                manager.notify(NOTIFICATION_TAG, NOTIFICATION_ID, mNotification);
            }
            scheduleStartupWatchdog();
            scheduleSelfHealWatchdog();
        } catch (Exception e) {
            Log.printStackTrace(e);
        }
    }

    /**
     * 「启动中」兜底自检。
     * <p>进程起来时先写「启动中」，之后要靠任务起跑/收尾来刷新正文；只要这一轮因为
     * 执行间隔太短、跨账号执行、账号未就绪、轮次等待等原因整轮跳过，就没有任何人刷新，
     * 状态栏会一直停在「启动中」（用户实测要强杀支付宝才恢复）。
     * <p>这里在启动 30 秒后检查一次：仍无任务在跑且正文还是「启动中」，就改写为
     * 「等待执行 + 下次执行」。
     */
    private static final long STARTUP_WATCHDOG_DELAY_MS = 30_000L;
    private static final Handler watchdogHandler = new Handler(Looper.getMainLooper());
    private static final Runnable startupWatchdog = () -> {
        try {
            if (runningCount.get() == 0 && !StringUtil.isEmpty(contentText)
                    && contentText.startsWith("启动中")) {
                Log.i("NotificationUtil", "启动后未执行任务，通知正文仍为启动中，改为等待执行");
                updateIdleText();
            }
        } catch (Throwable t) {
            Log.err("NotificationUtil", "startupWatchdog err:", t);
        }
    };

    private static void scheduleStartupWatchdog() {
        try {
            watchdogHandler.removeCallbacks(startupWatchdog);
            watchdogHandler.postDelayed(startupWatchdog, STARTUP_WATCHDOG_DELAY_MS);
        } catch (Throwable ignored) {
        }
    }

    /** 常驻通知自愈巡检间隔：国产 ROM 的「一键清理」会连前台服务通知一起清掉。 */
    private static final long SELF_HEAL_INTERVAL_MS = 20_000L;
    /** 补发一直挂不住（被 ROM 反复清）时巡检的最长间隔：不再每 20 秒重发一次，改为最多 5 分钟一次 */
    private static final long SELF_HEAL_MAX_INTERVAL_MS = 300_000L;
    /**
     * 连续补发次数：通知补一次就没了的机型（用户日志里 18 小时补了 3257 次）说明
     * 「每 20 秒重发」并不能让通知挂住，只会白白唤醒 CPU 并刷通知栏。
     * 连续补发越多，巡检间隔按倍数退避，挂得住时立刻回到 20 秒。
     */
    private static volatile int selfHealMisses = 0;

    /**
     * 通知被清掉后自动补发。
     * <p>realme / ColorOS / MIUI 的「全部清除」按钮并不遵守 ongoing 标记，会把前台服务通知一起摘掉，
     * 表现就是「下拉通知栏挂不住，一点 X 就没了」。系统没有「通知被删除」的可靠回调
     * （NotificationListenerService 需要额外授权），这里改成每 20 秒查一次本应用活跃通知，
     * 发现常驻通知不在了就按当前标题正文重新发布，通知栏会在一个巡检周期内自动恢复。
     */
    private static final Runnable selfHealWatchdog = () -> {
        boolean keepWatching = true;
        try {
            if (!wantsPersistentNotification()) {
                // 用户已关闭「状态栏禁删」且没走前台服务：不再补发，也不再排下一次巡检
                keepWatching = false;
            } else {
                NotificationManager manager = mNotifyManager;
                NotificationHealthPolicy.Problem problem = checkVisibility(context, manager);
                if (problem != NotificationHealthPolicy.Problem.NONE) {
                    // 权限/渠道被关：发不出去，只有等用户重新开启。降频巡检，并保留状态供 App 提示。
                    visibilityProblem = problem;
                    logVisibilityProblemOnce(problem);
                } else {
                    if (visibilityProblem != NotificationHealthPolicy.Problem.NONE) {
                        // 用户刚重新开启权限/渠道：重置退避，立刻尝试恢复前台资格并补发
                        visibilityProblem = NotificationHealthPolicy.Problem.NONE;
                        foregroundRetryAt = 0L;
                        foregroundFailures = 0;
                        selfHealMisses = 0;
                    }
                    if (!isNotificationAlive()) {
                        // 只补发真正消失的通知；普通 ongoing 通知仍在时无需处理
                        long now = System.currentTimeMillis();
                        if (selfHealMisses < 8) {
                            selfHealMisses++;
                        }
                        if (now - lastRepublishLogAt >= 300_000L) {
                            lastRepublishLogAt = now;
                            Log.i("NotificationUtil", "常驻通知缺失，重新发布"
                                    + (selfHealMisses > 1 ? "（连续第 " + selfHealMisses + " 次，巡检间隔已退避）" : ""));
                        }
                        republish();
                    } else {
                        // 通知挂住了，巡检回到常规间隔
                        selfHealMisses = 0;
                    }
                }
            }
        } catch (Throwable t) {
            Log.err("NotificationUtil", "selfHealWatchdog err:", t);
        }
        if (keepWatching) {
            scheduleSelfHealWatchdog();
        }
    };

    private static void scheduleSelfHealWatchdog() {
        try {
            watchdogHandler.removeCallbacks(selfHealWatchdog);
            long delay = NotificationHealthPolicy.selfHealInterval(
                    visibilityProblem, !foregroundUnavailable, selfHealMisses);
            watchdogHandler.postDelayed(selfHealWatchdog, delay);
        } catch (Throwable ignored) {
        }
    }

    private static void cancelSelfHealWatchdog() {
        try {
            watchdogHandler.removeCallbacks(selfHealWatchdog);
        } catch (Throwable ignored) {
        }
    }

    /** 只有「前台服务通知」或用户主动开启「状态栏禁删」时才需要常驻并自愈。 */
    private static boolean wantsPersistentNotification() {
        if (context == null) {
            return false;
        }
        return (context instanceof Service) || foregroundMode || serviceDestroyed
                || io.github.daqinshihuang.sesame.data.AppConfig.INSTANCE.getEnableOnGoing();
    }

    /** 查询本应用当前是否还有这条常驻通知；查询失败时按「仍在」处理，避免反复重发。 */
    private static boolean isNotificationAlive() {
        NotificationManager manager = mNotifyManager;
        if (manager == null) {
            return false;
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            return true;
        }
        try {
            android.service.notification.StatusBarNotification[] active = manager.getActiveNotifications();
            if (active == null) {
                return true;
            }
            String expectedTag = foregroundMode ? null : NOTIFICATION_TAG;
            String expectedPkg = context == null ? null : context.getPackageName();
            for (android.service.notification.StatusBarNotification sbn : active) {
                if (sbn != null && NotificationHealthPolicy.isOurNotification(
                        sbn.getId(), sbn.getTag(), sbn.getPackageName(),
                        NOTIFICATION_ID, expectedTag, expectedPkg)) {
                    return true;
                }
            }
            return false;
        } catch (Throwable t) {
            return true;
        }
    }

    /** 体检宿主通知总开关与常驻通知渠道，定位「通知权限被关导致怎么补发都看不到」的根因。 */
    static NotificationHealthPolicy.Problem checkVisibility(Context ctx, NotificationManager manager) {
        if (ctx == null || manager == null) {
            return NotificationHealthPolicy.Problem.NONE;
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && !manager.areNotificationsEnabled()) {
                return NotificationHealthPolicy.Problem.PERMISSION_DISABLED;
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                NotificationChannel channel = manager.getNotificationChannel(CHANNEL_ID);
                if (channel != null && channel.getImportance() == NotificationManager.IMPORTANCE_NONE) {
                    return NotificationHealthPolicy.Problem.CHANNEL_DISABLED;
                }
            }
        } catch (Throwable ignored) {
        }
        return NotificationHealthPolicy.Problem.NONE;
    }

    private static void logVisibilityProblemOnce(NotificationHealthPolicy.Problem problem) {
        long now = System.currentTimeMillis();
        if (now - lastRepublishLogAt >= 300_000L) {
            lastRepublishLogAt = now;
            Log.i("NotificationUtil", "常驻通知不可见：" + NotificationHealthPolicy.problemText(problem));
        }
    }

    /** 当前通知健康问题，供模块 App 首页/设置页提示用户去开权限，而不是静默失败。 */
    public static NotificationHealthPolicy.Problem health() {
        NotificationHealthPolicy.Problem problem = visibilityProblem;
        if (problem != NotificationHealthPolicy.Problem.NONE) {
            return problem;
        }
        if (foregroundUnavailable) {
            return NotificationHealthPolicy.Problem.FOREGROUND_UNAVAILABLE;
        }
        return NotificationHealthPolicy.Problem.NONE;
    }

    /** 面向用户的通知健康提示文案；一切正常时返回空串。 */
    public static String healthText() {
        return NotificationHealthPolicy.problemText(health());
    }

    /** 按当前标题正文重新发布常驻通知（不重置进度文案，区别于 start()）。 */
    private static void republish() {
        Context ctx = context;
        NotificationManager manager = mNotifyManager;
        if (ctx == null || manager == null || builder == null) {
            return;
        }
        visibilityProblem = checkVisibility(ctx, manager);
        if (visibilityProblem != NotificationHealthPolicy.Problem.NONE) {
            logVisibilityProblemOnce(visibilityProblem);
            return;
        }
        applyText();
        Notification n = builder.build();
        if (ctx instanceof Service) {
            if (startForegroundCompat((Service) ctx, n)) {
                foregroundMode = true;
                manager.cancel(NOTIFICATION_TAG, NOTIFICATION_ID);
                return;
            }
            foregroundMode = false;
            manager.cancel(NOTIFICATION_ID);
        }
        manager.notify(NOTIFICATION_TAG, NOTIFICATION_ID, n);
    }

    /**
     * 启动前台服务，Android 14+ 必须带类型。
     * <p>前台服务是支付宝的，可用类型取决于宿主清单；按 {@link #FGS_TYPES} 依次尝试，
     * 命中后记住该类型只试这一种。全部被拒时退回两参写法，再失败就标记
     * {@link #foregroundUnavailable}，之后只发普通通知，不再每次巡检都抛一遍异常。
     */
    private static boolean startForegroundCompat(Service service, Notification notification) {
        long now = System.currentTimeMillis();
        // 退避期内不再反复撞同一堵墙；到期后自动重试，宿主升级/系统升级后可恢复前台资格
        if (now < foregroundRetryAt) {
            return false;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            for (int type : candidateForegroundTypes(service)) {
                try {
                    service.startForeground(NOTIFICATION_ID, notification, type);
                    foregroundType = type;
                    foregroundFailures = 0;
                    foregroundRetryAt = 0L;
                    foregroundUnavailable = false;
                    return true;
                } catch (Throwable ignored) {
                }
            }
        }
        try {
            service.startForeground(NOTIFICATION_ID, notification);
            foregroundFailures = 0;
            foregroundRetryAt = 0L;
            foregroundUnavailable = false;
            return true;
        } catch (Throwable t) {
            foregroundFailures++;
            foregroundRetryAt = now + NotificationHealthPolicy.foregroundRetryDelay(foregroundFailures);
            foregroundUnavailable = true;
            logForegroundFailureOnce(t);
            return false;
        }
    }

    /** 优先使用宿主清单为该 Service 声明的前台服务类型，避免盲猜必被拒的类型。 */
    private static int[] candidateForegroundTypes(Service service) {
        int remembered = foregroundType;
        if (remembered != Integer.MIN_VALUE) {
            return new int[]{remembered};
        }
        int declared = 0;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                android.content.pm.ServiceInfo info = service.getPackageManager().getServiceInfo(
                        new android.content.ComponentName(service, service.getClass()), 0);
                if (info != null) {
                    // 本工程 android.jar 里 ServiceInfo.foregroundServiceType 只有隐藏字段，
                    // 直接访问编译不过；公开 getter 语义等价，且已由 SDK_INT >= Q 与 try/catch 兜住。
                    declared = info.getForegroundServiceType();
                }
            } catch (Throwable ignored) {
            }
        }
        return NotificationHealthPolicy.candidateForegroundTypes(declared);
    }

    private static void logForegroundFailureOnce(Throwable t) {
        long now = System.currentTimeMillis();
        if (now - lastRepublishLogAt >= 300_000L) {
            lastRepublishLogAt = now;
            Log.i("NotificationUtil", "startForeground 被系统拒绝，退回普通通知，"
                    + (foregroundRetryAt - now) / 60_000L + " 分钟后重试：" + t);
        }
    }

    private static void cancelStartupWatchdog() {
        try {
            watchdogHandler.removeCallbacks(startupWatchdog);
        } catch (Throwable ignored) {
        }
    }

    /**
     * 创建会员秒杀成功渠道。系统只在首次创建时采用这些默认值，
     * 之后重复调用不会覆盖用户自行修改的铃声、震动等设置。
     */
    private static void createMemberSecKillSuccessChannel(NotificationManager manager) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || manager == null) {
            return;
        }
        NotificationChannel channel = new NotificationChannel(SEC_KILL_CHANNEL_ID,
                "芝麻粒-F 秒杀成功", NotificationManager.IMPORTANCE_HIGH);
        channel.setDescription("会员积分秒杀成功与待支付提醒");
        channel.enableLights(true);
        channel.enableVibration(true);
        channel.setShowBadge(true);
        channel.setSound(Settings.System.DEFAULT_NOTIFICATION_URI,
                new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).build());
        manager.createNotificationChannel(channel);
    }

    /**
     * 摘掉常驻通知（只在模块被关闭 / 宿主服务销毁时调用）。
     * <p>不要拿它做「重载 / 切号 / 轮次等待」的收尾：卸载通知会被 {@link #start(Context)} 立刻重建，
     * 中间这段空档里进程不是前台服务，通知也回不来。轮次等待与空闲期只更新正文，见
     * {@link #updateIdleText(long)} / {@link #updateLastExecText()}。
     * <p>这里再延迟 {@link #STOP_DEFER_MS} 才真正移除：重载/切号会先 stop() 再 start()，
     * 立刻移除会让通知闪断，start() 里会取消这次延迟移除。
     */
    public static void stop() {
        cancelStartupWatchdog();
        cancelSelfHealWatchdog();
        cancelDeferredStop();
        serviceDestroyed = false;
        watchdogHandler.postDelayed(deferredStop, STOP_DEFER_MS);
    }

    /** 延迟执行的真正移除（主线程）：到时仍没有 start() 才认为模块已停用/服务已销毁。 */
    private static final Runnable deferredStop = () -> {
        try {
            if (context instanceof Service) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    ((Service) context).stopForeground(Service.STOP_FOREGROUND_REMOVE);
                } else {
                    ((Service) context).stopForeground(true);
                }
            } else {
                // tag 版与无 tag 版都尝试取消，避免模式切换后残留
                if (mNotifyManager != null) {
                    mNotifyManager.cancel(NOTIFICATION_TAG, NOTIFICATION_ID);
                    mNotifyManager.cancel(NOTIFICATION_ID);
                } else if (context != null) {
                    NotificationManager systemService = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
                    if (systemService != null) {
                        systemService.cancel(NOTIFICATION_TAG, NOTIFICATION_ID);
                        systemService.cancel(NOTIFICATION_ID);
                    }
                }
            }
            mNotifyManager = null;
            foregroundMode = false;
            foregroundRetryAt = 0L;
            foregroundFailures = 0;
            serviceDestroyed = false;
        } catch (Exception e) {
            Log.printStackTrace(e);
        }
    };

    /**
     * 宿主 Service 被销毁时只解绑前台资格，不取消自愈巡检、也不立刻移除通知。
     * <p>此前 onDestroy 直接走 {@link #stop()}：先取消巡检，再延迟 15 秒移除通知；
     * 若这期间重启失败或被切号状态挡住，通知和巡检一起消失，用户看到「通知栏挂不住」。
     * 现在退回 Application 上下文继续维持普通常驻通知，等 Service 重建后再由 start() 升回前台。
     */
    public static void stopForServiceDestroy() {
        cancelStartupWatchdog();
        cancelDeferredStop();
        serviceDestroyed = true;
        if (context instanceof Service) {
            context = ApplicationHook.getContext();
        }
        foregroundMode = false;
        foregroundRetryAt = 0L;
        foregroundFailures = 0;
        scheduleSelfHealWatchdog();
    }

    /** 取消上一次 stop() 排下的延迟移除（重载/切号重新发布通知时调用）。 */
    private static void cancelDeferredStop() {
        try {
            watchdogHandler.removeCallbacks(deferredStop);
        } catch (Throwable ignored) {
        }
    }

    /**
     * 宿主服务保活：START_STICKY + 滑掉任务列表不自杀。
     * <p>本模块自己没有 Service（前台服务是支付宝的），只能在宿主服务类上挂钩。
     * 缺这两点时，服务一旦被系统回收就再也不会回来，用户看到的就是「后台会被杀」。
     */
    private static void installServiceKeepAlive(Service service) {
        if (serviceKeepAliveHooked) {
            return;
        }
        serviceKeepAliveHooked = true;
        // 宿主服务多半没有重写这两个方法，挂钩子会落在 android.app.Service 上，
        // 那样会改到宿主的全部服务；这里按类名过滤，只接管我们注入的那一个。
        final Class<?> serviceClass = service.getClass();
        try {
            Method onStartCommand = XHelpers.findMethodUpwards(serviceClass,
                    "onStartCommand", Intent.class, int.class, int.class);
            XHelpers.hookMember(onStartCommand, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (param.thisObject == null || param.thisObject.getClass() != serviceClass) {
                        return;
                    }
                    // 宿主服务多半显式返回 START_NOT_STICKY：改成 START_STICKY，
                    // 让系统在进程被回收后把服务拉回来（拉起即重新注入，任务链随之恢复）。
                    param.setResult(Service.START_STICKY);
                }
            });
            Log.i("NotificationUtil", "宿主服务 onStartCommand 已改为 START_STICKY: " + serviceClass.getName());
        } catch (Throwable t) {
            Log.i("NotificationUtil", "宿主服务 onStartCommand 不可用，跳过保活Hook：" + t);
        }
        try {
            Method onTaskRemoved = XHelpers.findMethodUpwards(serviceClass,
                    "onTaskRemoved", Intent.class);
            XHelpers.hookMember(onTaskRemoved, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (param.thisObject == null || param.thisObject.getClass() != serviceClass) {
                        return;
                    }
                    // 从最近任务滑掉支付宝时不执行宿主原实现（里面通常会 stopSelf），
                    // 让常驻前台服务继续跑，后台任务不至于被一次误滑清掉。
                    param.setResult(null);
                }
            });
            Log.i("NotificationUtil", "宿主服务 onTaskRemoved 已接管（滑掉任务列表不退出）");
        } catch (Throwable t) {
            Log.i("NotificationUtil", "宿主服务 onTaskRemoved 不可用，跳过保活Hook：" + t);
        }
    }

    public static void updateStatusText(String status) {
        try {
            long forestPauseTime = RuntimeInfo.getInstance().getLong(RuntimeInfo.RuntimeInfoKey.ForestPauseTime);
            if (forestPauseTime > System.currentTimeMillis()) {
                status = "触发异常，等待至" + TimeUtil.getCommonDate(forestPauseTime);
            }
            contentText = status;
            lastNoticeTime = System.currentTimeMillis();
            sendText();
        } catch (Exception e) {
            Log.printStackTrace(e);
        }
    }

    /** 下次执行时间，由 execDelayedHandler 设置，updateLastExecText 时一并写入 */
    private static volatile long nextExecTime = 0;
    /**
     * 「下次执行」区间的终点：执行间隔排出来的那一跳时刻（轮次等待时是轮次到期时刻）。
     * <p>与 {@link #nextExecTime} 分开存：nextExecTime 写进通知时会被消费清零，
     * 而配置变更后重算显示还要用这个终点 —— 它不该被消费掉。
     */
    private static volatile long intervalEndTime = 0;
    /**
     * 「下次执行」区间的起点：本轮结束（或进入轮次等待）的时刻。
     * <p>规则是「本轮结束 → 下次执行」之间若有定时切号时间点就显示它，
     * 起点必须是本轮结束时刻而不是当前时刻 ——
     * 当前时刻已经越过本轮结束点，用它会把区间左边界推后，漏掉本轮之后排的时间点。
     */
    private static volatile long intervalStartTime = 0;
    /**
     * 进入轮次等待的时刻：轮次等待期间算区间起点用。
     * <p>轮次等待期间 {@link #updateIdleText(long)} 会被反复调用，
     * 每次都拿当前时刻当区间起点的话会把早先排的定时点挤出区间。
     * 所以单独记一份「进入等待的时刻」，在等待期间保持不变。
     */
    private static volatile long roundWaitStartTime = 0;
    /** 正文里「下次执行」那一段的前缀：两处空格分隔，刷新时要靠它定位替换 */
    private static final String NEXT_EXEC_PREFIX = "  下次执行 ";

    public static void setNextExecTime(long nextExecTime) {
        NotificationUtil.nextExecTime = nextExecTime;
    }

    /**
     * 所有任务完成时调用：写入「等待执行」与「下次执行」时间。
     * 由 ModelTask.finally 中 runningCount == 0 时统一触发。
     * <p>不写「上次执行」：那行字在状态栏里没什么用，还占地方，
     * 「等待执行 + 下次执行」两行信息就够用了。
     */
    public static void updateLastExecText() {
        try {
            long now = System.currentTimeMillis();
            long interval = nextExecTime;
            if (interval <= 0) {
                /*
                 * 兜底：排期值没写入、或已被别处消费过时，沿用通知上正在显示且尚未到期的终点。
                 * 典型场景是手动跑完一个分组（issue #44）：排期早已排好，但上一次空闲刷新
                 * 把时刻显示掉之后这里读不到，只剩「等待执行」。只认还没到期的时刻，不写回过期值。
                 */
                interval = intervalEndTime > now ? intervalEndTime : 0;
            }
            nextExecTime = 0;
            // 区间：起点 = 本轮结束时刻，终点 = 执行间隔排出来的那一跳
            intervalStartTime = now;
            intervalEndTime = interval;
            // 本轮已结束，不在轮次等待中
            roundWaitStartTime = 0;
            long shown = pickNextExecTime(now, interval);
            String text = "等待执行";
            if (shown > 0) {
                text += NEXT_EXEC_PREFIX + TimeUtil.getTimeStr(shown);
            }
            contentText = text;
            lastNoticeTime = now;
            sendText();
        } catch (Exception e) {
            Log.printStackTrace(e);
        }
    }

    /**
     * 在「本轮结束 → 下次执行」区间内挑该显示的时刻：区间内落有定时切号时间点就用它，
     * 否则用执行间隔排出来的时刻。{@code intervalTime} &le; 0 时返回 0。
     * <p>规则：**本轮结束 → 下次执行**这个区间内如果落有「切换账号定时执行」时间点，
     * 就显示那个时间点；否则显示执行间隔排出来的时刻。
     * <p>原因：定时切号是抢占式的 —— 到点会终止当前任务、从切号顺序列表第一个可用账号开始重跑一轮。
     * 那一刻之前这一轮里不会再有别的动作，所以「下次执行」应该是那个定时点，
     * 而不是更晚的执行间隔时刻。
     * <p>例：本轮 7:05 结束、执行间隔排到 7:30:25，定时切号设在 7:20
     * → 显示「下次执行 7:20」（而不是 7:30:25）。
     */
    private static long pickNextExecTime(long from, long intervalTime) {
        if (intervalTime <= 0) {
            return 0L;
        }
        try {
            long scheduled = io.github.daqinshihuang.sesame.hook.AccountSwitchController
                    .findSchedulePointIn(from, intervalTime);
            if (scheduled > 0) {
                return scheduled;
            }
        } catch (Throwable ignored) {
            // 定时切号功能不可用时按普通执行间隔显示
        }
        return intervalTime;
    }

    /**
     * 重算并刷新「下次执行」的显示，不动下一跳的排期。
     * <p>用于配置变了但任务链没变的场合（改了定时切号时间点）：
     * 通知正文要按新配置重算一次，但 {@code nextExecTime} 必须留着 ——
     * 它是下一跳真正会执行的时刻，写进通知时被消费掉的话，
     * 后续任务跑完显示的「下次执行」就少了信息。
     */
    public static void refreshNextExecTime() {
        try {
            long end = intervalEndTime;
            if (end <= 0) {
                // 没有正在显示的「下次执行」时刻：没什么可重算的
                Log.record("刷新通知：未记录下次执行时刻，跳过");
                return;
            }
            String text = contentText;
            // 只替换正文里已有的「下次执行」那一段。
            // 正文若是「执行中：xxx」（没有那一段），就别往里追加 ——
            // 那会变成「执行中：森林  下次执行 07:20」，把执行中的显示弄乱了。
            int idx = text.indexOf(NEXT_EXEC_PREFIX);
            if (idx < 0) {
                Log.record("刷新通知：正文无下次执行段（" + text + "），跳过");
                return;
            }
            /*
             * 区间起点用「写出这段文字时的时刻」，不是当前时刻：
             * 规则是「本轮结束 → 下次执行」之间若有定时点就显示它。
             * 用当前时刻会把左边界推后，漏掉本轮结束之后、下次执行之前排的定时点。
             */
            long from = intervalStartTime > 0 ? intervalStartTime : System.currentTimeMillis();
            long shown = pickNextExecTime(from, end);
            if (shown <= 0) {
                Log.record("刷新通知：未算出下次执行时刻，跳过");
                return;
            }
            long now = System.currentTimeMillis();
            String oldText = text.substring(idx + NEXT_EXEC_PREFIX.length());
            contentText = text.substring(0, idx) + NEXT_EXEC_PREFIX + TimeUtil.getTimeStr(shown);
            lastNoticeTime = now;
            sendText();
            Log.record("刷新通知：下次执行 " + oldText + " → " + TimeUtil.getTimeStr(shown));
        } catch (Exception e) {
            Log.printStackTrace(e);
        }
    }

    /**
     * 任务运行中持续刷新通知，防止系统因「长时间无更新」将通知折叠/隐藏。
     * 每次调用只更新 lastNoticeTime，不改变文本内容。
     */
    public static void setRunning() {
        try {
            lastNoticeTime = System.currentTimeMillis();
            sendText();
        } catch (Exception e) {
            Log.printStackTrace(e);
        }
    }

    /**
     * 标题行：{@code 芝麻粒-F·执行中·1·收1000}。
     * <p>状态词固定四个字以内、不加括号，按「需登录 &gt; 任务暂停 &gt; 风控降速 &gt; 接口冷却 &gt; 收取中/执行中 &gt; 等待中」
     * 只取一个，避免标题过长被系统截断。
     * <p>账号只显示序号（账号1 → 1，取自 {@link UserIdMap#getAccountIndex(String)}），未登录或取不到时省略该段。
     * <p>「收」后紧跟今日已收取能量（日收，随收取刷新）；今日为 0 时只显示「收」。
     */
    private static String buildTitle() {
        StringBuilder sb = new StringBuilder(titleText);
        String status = statusWord();
        if (!StringUtil.isEmpty(status)) {
            sb.append("·").append(status);
        }
        String index = accountIndexText();
        if (!StringUtil.isEmpty(index)) {
            sb.append("·").append(index);
        }
        sb.append("·收");
        try {
            int todayCollected = Statistics.getData(Statistics.TimeType.DAY, Statistics.DataType.COLLECTED);
            if (todayCollected > 0) {
                sb.append(todayCollected);
            }
        } catch (Throwable ignored) {
            // 统计未就绪（未登录/切号瞬间）时只显示「收」，不能让取数异常把标题打空
        }
        return sb.toString();
    }

    /**
     * 通知标题里的状态词：最多四个字，只取优先级最高的一个。
     * <p>离线时先提示需登录；全局限停是任务暂停；验证类接口冷却算风控降速；其余接口冷却单列；
     * 有任务在跑时按是否在收能量区分「收取中 / 执行中」，空闲统一「等待中」。
     */
    private static String statusWord() {
        try {
            if (ApplicationHook.isOffline()) {
                return "需登录";
            }
            if (ServerGuard.isSuspended()) {
                return "任务暂停";
            }
            if (ServerGuard.hasVerifyCooldown()) {
                return "风控降速";
            }
            if (ServerGuard.hasInterfaceCooldown()) {
                return "接口冷却";
            }
            if (runningCount.get() > 0) {
                return isCollectingEnergy() ? "收取中" : "执行中";
            }
        } catch (Throwable ignored) {
            // 状态取不到时退回「等待中」，不因为一个异常把标题打成空白
        }
        return "等待中";
    }

    /** 正在跑的任务里是否包含森林/能量相关模块：用于区分「收取中」与「执行中」。 */
    private static boolean isCollectingEnergy() {
        for (String name : runningTasks) {
            if (name != null && (name.contains("森林") || name.contains("能量"))) {
                return true;
            }
        }
        return false;
    }

    /** 标题里的账号序号：账号1 显示 1；未登录或序号未知时返回空串（整段省略）。 */
    private static String accountIndexText() {
        try {
            int index = UserIdMap.getAccountIndex(UserIdMap.getCurrentUserId());
            return index > 0 ? String.valueOf(index) : "";
        } catch (Throwable ignored) {
            return "";
        }
    }

    /** 把标题/正文/展开区样式应用到 builder（不发通知） */
    private static void applyText() {
        builder.setContentTitle(buildTitle());
        if (!StringUtil.isEmpty(contentText)) {
            builder.setContentText(contentText);
        }
        // 展开区只保留正文，不再追加「本轮/本日收取能量」第三行
        builder.setStyle(new Notification.BigTextStyle().bigText(contentText));
    }

    @SuppressLint("NotificationPermission")
    private static void sendText() {
        try {
            NotificationManager manager = mNotifyManager;
            if (manager == null || builder == null) {
                // 重载/切号窗口期 stop() 会把管理器置空，此时任务线程收尾仍可能刷新正文。
                // 直接跳过即可，别让 NPE 打断任务收尾（日志里已出现多次这条空指针）。
                return;
            }
            applyText();
            if (foregroundMode) {
                // startForeground 发布的通知槽位是 (null, id)，刷新不能带 tag，否则会变成第二条
                manager.notify(NOTIFICATION_ID, builder.build());
            } else {
                manager.notify(NOTIFICATION_TAG, NOTIFICATION_ID, builder.build());
            }
        } catch (Exception e) {
            Log.printStackTrace(e);
        }
    }

    /**
     * 发送会员秒杀成功通知。通知挂在支付宝宿主下，但使用独立高优先级渠道，
     * 不复用常驻通知的低重要性渠道，也不改变常驻通知正文。
     */
    @SuppressLint("NotificationPermission")
    public static void notifyMemberSecKillSuccess(String content) {
        try {
            Context notifyContext = context;
            if (notifyContext == null) {
                notifyContext = io.github.daqinshihuang.sesame.hook.ApplicationHook.getContext();
            }
            if (notifyContext == null) {
                Log.i("NotificationUtil", "秒杀成功通知缺少宿主上下文，已跳过");
                return;
            }
            NotificationManager manager = mNotifyManager;
            if (manager == null) {
                manager = (NotificationManager) notifyContext.getSystemService(Context.NOTIFICATION_SERVICE);
            }
            if (manager == null) {
                Log.i("NotificationUtil", "取不到通知服务，秒杀成功通知已跳过");
                return;
            }
            createMemberSecKillSuccessChannel(manager);
            Intent it = new Intent(Intent.ACTION_VIEW);
            it.setData(Uri.parse("alipays://platformapi/startapp?appId="));
            PendingIntent pi = PendingIntent.getActivity(notifyContext, SEC_KILL_NOTIFICATION_ID, it,
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            Notification.Builder alertBuilder;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                alertBuilder = new Notification.Builder(notifyContext, SEC_KILL_CHANNEL_ID);
            } else {
                alertBuilder = new Notification.Builder(notifyContext)
                        .setPriority(Notification.PRIORITY_HIGH)
                        .setDefaults(Notification.DEFAULT_ALL);
            }
            alertBuilder.setSmallIcon(android.R.drawable.stat_notify_sync)
                    .setContentTitle("会员秒杀成功")
                    .setContentText(content)
                    .setStyle(new Notification.BigTextStyle().bigText(content))
                    .setContentIntent(pi)
                    .setAutoCancel(true)
                    // 秒杀提醒是瞬时消息：10 分钟后自动消退，不长期占用通知栏位置
                    .setTimeoutAfter(10 * 60 * 1000L)
                    .setCategory(Notification.CATEGORY_REMINDER)
                    .setWhen(System.currentTimeMillis())
                    .setShowWhen(true)
                    .setGroup(NOTIFICATION_GROUP + ".MEMBER_SECKILL")
                    .setGroupSummary(false);
            manager.notify(NOTIFICATION_TAG + ".member.seckill", SEC_KILL_NOTIFICATION_ID,
                    alertBuilder.build());
        } catch (Exception e) {
            Log.printStackTrace(e);
        }
    }

    /**
     * 发送可点击的恢复提醒（登录态失效等）。
     * <p>后台启动 Activity 被系统拦截时，用户点击通知即可完成恢复，避免任务链长期停在「需登录」。
     */
    public static void notifyAlert(String tag, int id, String title, String content, Intent clickIntent) {
        try {
            Context notifyContext = context != null ? context : ApplicationHook.getContext();
            if (notifyContext == null || clickIntent == null) {
                return;
            }
            NotificationManager manager = mNotifyManager;
            if (manager == null) {
                manager = (NotificationManager) notifyContext.getSystemService(Context.NOTIFICATION_SERVICE);
            }
            if (manager == null) {
                return;
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                NotificationChannel channel = new NotificationChannel(RECOVERY_CHANNEL_ID,
                        "芝麻粒-F 恢复提醒", NotificationManager.IMPORTANCE_HIGH);
                channel.enableVibration(true);
                channel.setShowBadge(true);
                manager.createNotificationChannel(channel);
            }
            PendingIntent pi = PendingIntent.getActivity(notifyContext, id, clickIntent,
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            Notification.Builder alertBuilder;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                alertBuilder = new Notification.Builder(notifyContext, RECOVERY_CHANNEL_ID);
            } else {
                alertBuilder = new Notification.Builder(notifyContext)
                        .setPriority(Notification.PRIORITY_HIGH);
            }
            alertBuilder.setSmallIcon(android.R.drawable.stat_notify_sync)
                    .setContentTitle(title)
                    .setContentText(content)
                    .setStyle(new Notification.BigTextStyle().bigText(content))
                    .setContentIntent(pi)
                    .setAutoCancel(true)
                    .setOnlyAlertOnce(true)
                    .setTimeoutAfter(10 * 60 * 1000L)
                    .setCategory(Notification.CATEGORY_REMINDER)
                    .setWhen(System.currentTimeMillis())
                    .setShowWhen(true);
            manager.notify(tag == null ? "recovery" : tag, id, alertBuilder.build());
        } catch (Exception e) {
            Log.printStackTrace(e);
        }
    }

    /**
     * 重载后未执行时刷新一次：只写「等待执行 + 下次执行时间」与能量行。
     */
    public static void updateIdleText() {
        updateIdleText(0L);
    }

    /**
     * 同 {@link #updateIdleText()}，但「下次执行」可以由调用方指定。
     * <p>需要显式指定的情形：轮次等待中，任务链排的是「执行间隔」，
     * 而下一轮真正开始的时刻是轮次间隔到期时刻，两者不是一回事，
     * 不指定的话状态栏会显示一个偏早的「下次执行」。
     *
     * @param explicitNextExecTime 下次执行时刻；&gt;0 时用它，&le;0 时用排期里的时刻
     */
    public static void updateIdleText(long explicitNextExecTime) {
        try {
            long now = System.currentTimeMillis();
            long end;
            if (explicitNextExecTime > 0) {
                /*
                 * 轮次等待中：调用方给的是轮次到期时刻，那才是下一轮真正开跑的时间。
                 * <p>区间起点用「进入轮次等待的时刻」，不是此刻 ——
                 * 这个方法在轮次等待期间会被反复调用（每次 tick、每次刷新通知），
                 * 每次都把起点推成当前时刻的话，
                 * 本轮结束之后排的定时点就会被挤出区间，漏掉。
                 */
                end = explicitNextExecTime;
                if (roundWaitStartTime <= 0) {
                    roundWaitStartTime = now;
                }
                intervalStartTime = roundWaitStartTime;
            } else {
                /*
                 * 不清零 nextExecTime：它是下一跳真正会执行的时刻，这里只是把它显示出来。
                 * 显示一次就消费掉的话，紧接着手动跑一个分组，跑完 updateLastExecText 再读就是 0，
                 * 通知只剩「等待执行」（issue #44）。与 refreshNextExecTime 的口径保持一致：
                 * 显示不动排期值，真正的消费方只有 updateLastExecText。
                 * 已经过期的时刻不显示（定时链被拖慢时不至于挂着上一跳的旧时间）。
                 */
                end = nextExecTime > now ? nextExecTime : 0;
                // 非轮次等待：区间起点 = 此刻（本轮已不再有动作）
                roundWaitStartTime = 0;
                intervalStartTime = now;
            }
            intervalEndTime = end;
            /*
             * 轮次等待中同样套定时点规则：定时切号的判定排在轮次等待判定之前，
             * 轮次等待期间到点照样会触发切号 —— 那才是下一个动作，
             * 比更晚的轮次到期时刻更该显示。
             */
            long shown = pickNextExecTime(intervalStartTime, end);
            String text = "等待执行";
            if (shown > 0) {
                text += NEXT_EXEC_PREFIX + TimeUtil.getTimeStr(shown);
            }
            contentText = text;
            lastNoticeTime = now;
            sendText();
        } catch (Exception e) {
            Log.printStackTrace(e);
        }
    }

}
