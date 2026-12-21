package io.github.daqinshihuang.sesame.ui;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.PowerManager;

import io.github.daqinshihuang.sesame.data.AppConfig;
import io.github.daqinshihuang.sesame.util.CloudBackupManager;
import io.github.daqinshihuang.sesame.util.CloudBackupScheduler;
import io.github.daqinshihuang.sesame.util.Log;

/**
 * 云备份触发入口：每日闹钟、开机补排、宿主任务结束请求。
 * <p>真正上传放在后台线程里做（{@link #goAsync()} + 短时 WakeLock），
 * 这样支付宝进程只需要发一条广播，不必自己跑网络上传。
 */
public final class CloudBackupReceiver extends BroadcastReceiver {

    private static final String TAG = "CloudBackupReceiver";
    /** 上传通常几秒内结束；给一个上限，避免异常时长期占着 WakeLock */
    private static final long WAKE_LOCK_TIMEOUT_MS = 3 * 60_000L;

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent == null ? null : intent.getAction();
        if (action == null) {
            return;
        }
        Context app = context.getApplicationContext();
        switch (action) {
            case Intent.ACTION_BOOT_COMPLETED:
                // 重启后闹钟会被系统清掉，这里按当前配置补排
                CloudBackupScheduler.reschedule(app);
                return;
            case CloudBackupManager.ACTION_DAILY:
                if (!verify(app, intent, true)) {
                    return;
                }
                // 旧闹钟可能在关闭定时备份后仍触发一次，这里以当前配置为准
                AppConfig dailyConfig = AppConfig.load();
                if (!Boolean.TRUE.equals(dailyConfig.getCloudBackupEnabled())
                        || !Boolean.TRUE.equals(dailyConfig.getCloudBackupScheduledEnabled())) {
                    CloudBackupScheduler.reschedule(app);
                    return;
                }
                start(app, "定时备份");
                // 无论成功与否都排下一个时间点，避免一次失败把定时链断掉
                CloudBackupScheduler.reschedule(app);
                return;
            case CloudBackupManager.ACTION_REQUEST:
                if (!verify(app, intent, false)) {
                    Log.i(TAG, "云备份请求令牌校验失败，已忽略");
                    return;
                }
                AppConfig requestConfig = AppConfig.load();
                if (!Boolean.TRUE.equals(requestConfig.getCloudBackupEnabled())
                        || !Boolean.TRUE.equals(requestConfig.getCloudBackupAfterTask())) {
                    return;
                }
                String reason = intent.getStringExtra(CloudBackupManager.EXTRA_REASON);
                start(app, reason == null || reason.isEmpty() ? "任务执行完成" : reason);
                return;
            default:
                return;
        }
    }

    /** daily 用 App 本地令牌（闹钟由自己发出）；宿主请求用配对令牌（与共享目录里的副本比对） */
    private static boolean verify(Context context, Intent intent, boolean daily) {
        String given = intent.getStringExtra(CloudBackupManager.EXTRA_TOKEN);
        if (given == null || given.isEmpty()) {
            return false;
        }
        if (daily) {
            return given.equals(CloudBackupScheduler.localToken(context));
        }
        String expected = CloudBackupScheduler.readSharedToken();
        if (expected == null) {
            // 共享文件还没生成时退回配对令牌：宿主发的是同一份令牌
            expected = HostBridge.getToken(context);
        }
        return expected != null && expected.equals(given);
    }

    private void start(Context context, String reason) {
        final PendingResult pendingResult = goAsync();
        PowerManager.WakeLock lock = null;
        try {
            PowerManager manager = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
            if (manager != null) {
                lock = manager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Sesame:CloudBackup");
                lock.setReferenceCounted(false);
                lock.acquire(WAKE_LOCK_TIMEOUT_MS);
            }
        } catch (Throwable t) {
            Log.debug(TAG + " 获取 WakeLock 失败: " + t);
        }
        final PowerManager.WakeLock wakeLock = lock;
        final Context app = context;
        Thread thread = new Thread(() -> {
            try {
                CloudBackupManager.backupAuto(app, reason);
            } catch (Throwable t) {
                Log.printStackTrace(TAG + "#备份异常", t);
            } finally {
                if (wakeLock != null && wakeLock.isHeld()) {
                    try {
                        wakeLock.release();
                    } catch (Throwable ignored) {
                        // 超时自动释放后再 release 会抛，忽略
                    }
                }
                pendingResult.finish();
            }
        }, "Sesame-CloudBackup");
        thread.setDaemon(true);
        thread.start();
    }
}
