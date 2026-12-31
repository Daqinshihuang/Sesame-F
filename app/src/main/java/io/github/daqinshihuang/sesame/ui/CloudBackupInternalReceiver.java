package io.github.daqinshihuang.sesame.ui;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import io.github.daqinshihuang.sesame.data.AppConfig;
import io.github.daqinshihuang.sesame.util.CloudBackupManager;
import io.github.daqinshihuang.sesame.util.CloudBackupScheduler;

/**
 * 模块内部云备份触发入口（非导出）：每日定时备份闹钟与开机补排。
 * <p>与接收宿主请求的 {@link CloudBackupReceiver} 分开，避免把 BOOT_COMPLETED / 定时广播
 * 暴露给外部应用。闹钟由本 App 自己发出并带本地随机令牌校验。
 */
public final class CloudBackupInternalReceiver extends CloudBackupReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent == null ? null : intent.getAction();
        if (action == null) {
            return;
        }
        Context app = context.getApplicationContext();
        if (Intent.ACTION_BOOT_COMPLETED.equals(action)) {
            // 重启后闹钟会被系统清掉，这里按当前配置补排
            CloudBackupScheduler.reschedule(app);
            // 秒杀唤醒同样随重启丢失：按上次保存的时间点补排，否则整点没有任何人拉起宿主
            SecKillWake.INSTANCE.rescheduleSaved(app);
            return;
        }
        if (CloudBackupManager.ACTION_DAILY.equals(action)) {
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
        }
    }
}
