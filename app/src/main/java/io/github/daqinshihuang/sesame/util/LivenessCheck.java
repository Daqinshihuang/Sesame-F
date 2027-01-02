package io.github.daqinshihuang.sesame.util;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.SystemClock;

import io.github.daqinshihuang.sesame.ui.HostBridge;

/**
 * 低频存活巡检：每 15 分钟看一眼宿主在不在，离线就静默拉起。
 *
 * <p>为什么不靠宿主自己的定时任务：宿主被系统清掉后它自己不会醒，必须由模块 App
 * （独立进程、独立包）来兜底。用不精确重复闹钟而不是精确闹钟：15 分钟级别的巡检
 * 差几分钟无所谓，也就不必再申请精确闹钟权限、不会在状态栏显示闹钟图标。
 *
 * <p>探活走 {@link HostBridge#ping}：状态回包只可能由活着的宿主发出，避免把别的应用
 * 占用回环端口误判成「宿主还活着」而漏拉起。
 */
public final class LivenessCheck {

    public static final String ACTION = "io.github.daqinshihuang.sesame.keepalive.check";

    /** 巡检间隔：3 分钟；宿主被 ROM 清掉后最多 3 分钟即可拉回，避免整段「没动静」 */
    public static final long INTERVAL_MS = 3 * 60_000L;

    /** 探活等待：宿主在线时回包通常在百毫秒内，1.5 秒足够覆盖冷启动边缘 */
    private static final long PING_TIMEOUT_MS = 1500L;

    private static final int REQUEST_CODE = 0x5E5B;
    private static final String TAG = "Sesame-Liveness";

    private LivenessCheck() {
    }

    /** 排下一次巡检；重复排期会先取消旧的，配置页与开机广播都调这个。 */
    public static void schedule(Context context) {
        if (context == null) {
            return;
        }
        try {
            Context app = context.getApplicationContext();
            AlarmManager manager = (AlarmManager) app.getSystemService(Context.ALARM_SERVICE);
            if (manager == null) {
                return;
            }
            PendingIntent pending = pendingIntent(app);
            manager.cancel(pending);
            long first = SystemClock.elapsedRealtime() + INTERVAL_MS;
            manager.setInexactRepeating(AlarmManager.ELAPSED_REALTIME_WAKEUP, first, INTERVAL_MS, pending);
            android.util.Log.i(TAG, "存活巡检已排期：每 " + (INTERVAL_MS / 60_000L) + " 分钟");
        } catch (Throwable t) {
            android.util.Log.w(TAG, "存活巡检排期失败", t);
        }
    }

    public static void cancel(Context context) {
        if (context == null) {
            return;
        }
        try {
            AlarmManager manager = (AlarmManager) context.getApplicationContext()
                    .getSystemService(Context.ALARM_SERVICE);
            if (manager != null) {
                manager.cancel(pendingIntent(context.getApplicationContext()));
            }
        } catch (Throwable t) {
            android.util.Log.w(TAG, "取消存活巡检失败", t);
        }
    }

    /**
     * 巡检一次：宿主在线就什么都不做，离线则用广播/界面把宿主拉起来。
     * <p>会阻塞等待探活回包，必须在子线程调用。
     */
    public static void checkAndRevive(Context context) {
        if (context == null) {
            return;
        }
        Context app = context.getApplicationContext();
        try {
            if (HostBridge.ping(app, PING_TIMEOUT_MS)) {
                android.util.Log.i(TAG, "巡检：宿主在线");
                return;
            }
            android.util.Log.i(TAG, "巡检：宿主离线，开始拉起");
            KeepAliveHelper.wake(app, KeepAliveHelper.HOST_PACKAGE,
                    KeepAliveHelper.hostWakeTargets(), message -> android.util.Log.i(TAG, message));
        } catch (Throwable t) {
            android.util.Log.w(TAG, "巡检失败", t);
        }
    }

    private static PendingIntent pendingIntent(Context context) {
        Intent intent = new Intent(context, io.github.daqinshihuang.sesame.ui.KeepAliveReceiver.class);
        intent.setAction(ACTION);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        return PendingIntent.getBroadcast(context, REQUEST_CODE, intent, flags);
    }
}
