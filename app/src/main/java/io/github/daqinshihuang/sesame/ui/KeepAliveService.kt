package io.github.daqinshihuang.sesame.ui

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import io.github.daqinshihuang.sesame.R
import io.github.daqinshihuang.sesame.data.AppConfig
import io.github.daqinshihuang.sesame.ui.miuix.MiuixMainActivity
import io.github.daqinshihuang.sesame.util.LivenessCheck

/**
 * 模块 App 的前台服务常驻（默认关闭）。
 *
 * <p>模块 App 自己的进程活着，存活巡检与秒杀唤醒闹钟才有落点；否则这两个闹钟只是把
 * App 拉起来再被系统随手清掉。开启后会有一条常驻通知，所以默认关闭、由用户显式打开。
 */
class KeepAliveService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel(this)
        startForeground()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground()
        // 被系统回收后自动重建，常驻通知才不会时有时无
        return START_STICKY
    }

    private fun startForeground() {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, buildNotification(this), type)
    }

    companion object {
        private const val CHANNEL_ID = "sesame_f_keepalive"
        private const val NOTIFICATION_ID = 18082
        private const val TAG = "Sesame-KeepAlive"

        /** 按当前开关同步服务状态：开启则拉起，关闭则停止。可在启动与开关切换时调用。 */
        @JvmStatic
        fun apply(context: Context) {
            val app = context.applicationContext
            val enabled = try {
                AppConfig.load().keepAliveForeground == true
            } catch (t: Throwable) {
                false
            }
            // 存活巡检与常驻服务同开同关：没有常驻进程时，巡检闹钟只会把 App
            // 拉起来再被系统清掉，每 15 分钟一次的唤醒纯属耗电
            if (enabled) {
                LivenessCheck.schedule(app)
            } else {
                LivenessCheck.cancel(app)
            }
            try {
                val intent = Intent(app, KeepAliveService::class.java)
                if (enabled) {
                    app.startForegroundService(intent)
                } else {
                    app.stopService(intent)
                }
            } catch (t: Throwable) {
                // Android 12+ 在后台起前台服务会被拒；用户下次打开界面时会再试一次
                android.util.Log.w(TAG, "常驻服务切换失败", t)
            }
        }

        private fun ensureChannel(context: Context) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return
            if (manager.getNotificationChannel(CHANNEL_ID) != null) {
                return
            }
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "后台保持", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "芝麻粒-F 自身进程常驻时显示"
                    setShowBadge(false)
                }
            )
        }

        private fun buildNotification(context: Context) =
            NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_sesame)
                .setContentTitle("芝麻粒-F 正在后台保持")
                .setContentText("用于定时唤醒与存活巡检；到配置里关闭开关即可停止")
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setContentIntent(
                    PendingIntent.getActivity(
                        context,
                        18082,
                        Intent(context, MiuixMainActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                )
                .build()
    }
}
