package io.github.daqinshihuang.sesame.hook;

import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;

import io.github.daqinshihuang.sesame.util.KeepAliveHelper;

/**
 * 模块进程中的支付宝闹钟恢复入口。
 * <p>系统闹钟到期时，无论支付宝进程是否存活，都由本静态接收器接住：
 * 先转发执行指令给支付宝主进程（其动态 ACTION_ALARM_EXECUTE 接收器校验 nonce 后执行本轮任务），
 * 再用 KeepAliveHelper 静默拉起支付宝（进程已死时转发落空，靠它兜底，进程启动后自行重排下一轮）。
 */
public final class AlipayAlarmRecoveryReceiver extends BroadcastReceiver {

    private static final String TAG = "Sesame-AlarmRecovery";

    /** 闹钟可能因系统补发、重复排程或进程恢复而在短时间内重复到达。 */
    private static final long RECOVERY_MIN_INTERVAL_MS = 15_000L;
    private static final String RECOVERY_PREFS = "sesame_alarm_recovery";
    private static final String LAST_RECOVERY_AT = "last_recovery_at";
    private static final Object RECOVERY_LOCK = new Object();

    private static final String ALIPAY_PACKAGE = "com.eg.android.AlipayGphone";

    @Override
    public void onReceive(Context context, Intent intent) {
        try {
            // 模块 App 进程默认不写运行日志文件（日志页看的是宿主日志），
            // 关掉这一行就没有任何「闹钟是否送达」的证据，排查只能靠 adb
            android.util.Log.i(TAG, "alarm delivered, action=" + (intent == null ? null : intent.getAction()));
            if (!tryAcquireRecoverySlot(context)) {
                io.github.daqinshihuang.sesame.util.Log.record(
                        "保活⏰闹钟恢复触发过于频繁，已跳过本次拉起，避免支付宝重启风暴");
                return;
            }
            // 拉起事件写进模块运行日志：此前只打系统 logcat，用户没有 adb 就完全看不到，
            // 导致「支付宝被谁反复拉起」始终缺证据
            io.github.daqinshihuang.sesame.util.Log.record("保活⏰闹钟恢复触发，开始转发执行指令并拉起支付宝");
            String nonce = intent == null ? null : intent.getStringExtra("nonce");
            // 1) 转发执行指令：支付宝进程还活着时，由其动态接收器校验 nonce 并执行本定时点任务
            Intent forward = new Intent(ApplicationHook.ACTION_ALARM_EXECUTE);
            forward.setPackage(ALIPAY_PACKAGE);
            if (nonce != null) {
                forward.putExtra("nonce", nonce);
            }
            try {
                context.sendBroadcast(forward);
            } catch (Throwable ignored) {
            }
            // 2) 拉起支付宝：进程已死时转发落空，静默唤醒主进程兜底
            KeepAliveHelper.wake(context, ALIPAY_PACKAGE, KeepAliveHelper.hostWakeTargets(),
                    message -> {
                        android.util.Log.i(TAG, message);
                        // 同步进模块日志：拉起方式（广播/ Activity /服务）是定位重启风暴的关键证据
                        io.github.daqinshihuang.sesame.util.Log.record("保活⏰" + message);
                    });
            // 3) 拉起后尝试启动支付宝电源保活服务：触发模块 Service.onCreate 初始化链路，
            //    让任务在进程被拉起后尽快补跑（非导出或后台受限则静默降级为上面的广播拉起）
            try {
                Intent svc = new Intent();
                svc.setComponent(new ComponentName(ALIPAY_PACKAGE,
                        "com.alipay.dexaop.power.RuntimePowerService"));
                context.startService(svc);
            } catch (Throwable ignored) {
            }
        } catch (Throwable t) {
            // 静态接收器 onReceive 不能抛异常，否则系统会把模块进程标记为崩溃
            android.util.Log.w(TAG, "recover error", t);
        }
    }

    /**
     * 在转发执行指令和唤醒支付宝前做持久化限频。
     * <p>仅靠静态字段无法覆盖模块进程被系统回收后恢复的场景，使用应用私有偏好把时间戳
     * 留下来，避免重复闹钟在多个进程生命周期内持续拉起支付宝。</p>
     */
    private static boolean tryAcquireRecoverySlot(Context context) {
        if (context == null) {
            return true;
        }
        synchronized (RECOVERY_LOCK) {
            try {
                android.content.SharedPreferences prefs = context.getSharedPreferences(
                        RECOVERY_PREFS, Context.MODE_PRIVATE);
                long now = System.currentTimeMillis();
                long last = prefs.getLong(LAST_RECOVERY_AT, 0L);
                if (last > 0L && now >= last && now - last < RECOVERY_MIN_INTERVAL_MS) {
                    return false;
                }
                prefs.edit().putLong(LAST_RECOVERY_AT, now).apply();
            } catch (Throwable ignored) {
                // 偏好不可用时保留原有唤醒能力，不能因限频记录失败阻断任务。
            }
            return true;
        }
    }
}
