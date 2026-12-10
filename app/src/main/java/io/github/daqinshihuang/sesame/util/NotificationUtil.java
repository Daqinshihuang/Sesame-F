package io.github.daqinshihuang.sesame.util;

import android.annotation.SuppressLint;
import android.app.*;
import android.content.Context;
import android.content.Intent;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Build;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import lombok.Getter;
import io.github.daqinshihuang.sesame.data.RuntimeInfo;

public class NotificationUtil {
    private static Context context;
    // 与同源模块（芝麻粒-GR / 芝麻粒-M 均使用通知 id 99 且不带 tag）错开：
    // 唯一 id + 唯一 tag 双保险，确保常驻通知可与其它同源模块并排共存、互不覆盖。
    private static final int NOTIFICATION_ID = 9901;
    private static final String NOTIFICATION_TAG = "io.github.daqinshihuang.sesame.f";
    private static final String CHANNEL_ID = "io.github.daqinshihuang.sesame.ANTFOREST_NOTIFY_CHANNEL";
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
    private static String titleText = "芝麻粒";
    /** 当前是否走 startForeground 发布（< Android 14 且 context 为 Service）：
     *  该路径下通知槽位是 (null, id)，刷新通知时不能带 tag，否则会变成第二条 */
    private static boolean foregroundMode = false;
    private static String contentText = "";
    /** 活跃任务计数，>0 表示有异步任务仍在执行。由 ModelTask 拿到执行槽后 / finally 里增减 */
    private static final AtomicInteger runningCount = new AtomicInteger(0);
    /** 正在执行中的模块任务名（如「森林」「庄园」），用于状态栏展示当前在跑什么 */
    private static final Set<String> runningTasks = ConcurrentHashMap.newKeySet();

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
            NotificationUtil.context = context;
            NotificationUtil.stop();
            titleText = "芝麻粒";
            contentText = "启动中";
            mNotifyManager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            Intent it = new Intent(Intent.ACTION_VIEW);
            it.setData(Uri.parse("alipays://platformapi/startapp?appId="));
            PendingIntent pi = PendingIntent.getActivity(context, 0, it,
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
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
                    .setSmallIcon(android.R.drawable.sym_def_app_icon)
                    .setLargeIcon(BitmapFactory.decodeResource(context.getResources(), android.R.drawable.sym_def_app_icon))
                    .setAutoCancel(false)
                    .setContentIntent(pi)
                    // 独立分组 + 非摘要：避免被 ROM 与其它同源模块的通知自动折叠成一条堆叠卡片
                    .setGroup(NOTIFICATION_GROUP)
                    .setGroupSummary(false);
            if (io.github.daqinshihuang.sesame.data.AppConfig.INSTANCE.getEnableOnGoing()) {
                builder.setOngoing(true);
            }
            // 先把标题/正文/展开区填上：否则重载后不跑任务时，状态栏只剩一个没有文字的空通知
            // （正常路径随后会被 setRunning/updateLastExecText 覆盖，这里只是保证不会空）
            applyText();
            Notification mNotification = builder.build();
            if (context instanceof Service) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    foregroundMode = false;
                    mNotifyManager.notify(NOTIFICATION_TAG, NOTIFICATION_ID, mNotification);
                } else {
                    foregroundMode = true;
                    ((Service) context).startForeground(NOTIFICATION_ID, mNotification);
                }
            } else {
                foregroundMode = false;
                mNotifyManager.notify(NOTIFICATION_TAG, NOTIFICATION_ID, mNotification);
            }
        } catch (Exception e) {
            Log.printStackTrace(e);
        }
    }

    public static void stop() {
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
        } catch (Exception e) {
            Log.printStackTrace(e);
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
     * <p>原因：定时切号是抢占式的 —— 到点会终止当前任务、切到保持账号并重跑一轮。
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
     * 标题行：{@code 芝麻粒-F·帐号1·收1234g}。
     * <p>账号取当前登录账号简称（与日志/配置页一致），未登录或取不到时省略该段；
     * 日志里用「账号」，通知按用户偏好显示为「帐号」。
     * <p>「收」后紧跟今日已收取能量（日收，随收取刷新）；今日为 0 时只显示「收」。
     * 折叠与展开都只保持「标题 + 正文」两行。
     */
    private static String buildTitle() {
        StringBuilder sb = new StringBuilder(titleText);
        String label = Log.currentAccountLabel();
        if (!StringUtil.isEmpty(label)) {
            sb.append("·").append(label.replace("账号", "帐号"));
        }
        sb.append("·收");
        try {
            int todayCollected = Statistics.getData(Statistics.TimeType.DAY, Statistics.DataType.COLLECTED);
            if (todayCollected > 0) {
                sb.append(todayCollected).append("g");
            }
        } catch (Throwable ignored) {
            // 统计未就绪（未登录/切号瞬间）时只显示「收」，不能让取数异常把标题打空
        }
        return sb.toString();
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
            applyText();
            if (foregroundMode) {
                // startForeground 发布的通知槽位是 (null, id)，刷新不能带 tag，否则会变成第二条
                mNotifyManager.notify(NOTIFICATION_ID, builder.build());
            } else {
                mNotifyManager.notify(NOTIFICATION_TAG, NOTIFICATION_ID, builder.build());
            }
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
                end = nextExecTime;
                nextExecTime = 0;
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
