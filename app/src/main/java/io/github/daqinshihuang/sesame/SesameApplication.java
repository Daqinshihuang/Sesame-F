package io.github.daqinshihuang.sesame;

import android.app.Application;
import android.content.Context;

import io.github.daqinshihuang.sesame.util.CloudBackupScheduler;
import io.github.daqinshihuang.sesame.util.FileUtil;
import io.github.daqinshihuang.sesame.util.HostLogSync;
import io.github.daqinshihuang.sesame.util.Log;

import io.github.libxposed.service.XposedService;
import io.github.libxposed.service.XposedServiceHelper;
import io.github.daqinshihuang.sesame.ui.HostBridge;

/**
 * 模块自身 App 进程的 Application。
 * <p>
 * 服务绑定只表示框架服务可用，不代表模块已启用或已注入宿主。
 * 首页激活状态仅接受支付宝宿主带回包令牌的状态响应。
 */
public class SesameApplication extends Application implements XposedServiceHelper.OnServiceListener {

    @Override
    protected void attachBaseContext(Context base) {
        // 必须在任何 AppConfig.load() 之前执行：独立 App 的配置读取不写运行任务日志。
        // 支付宝宿主中的模块进程不会创建 SesameApplication，真实任务日志不受影响。
        Log.disableRuntimeFileLogging();
        super.attachBaseContext(base);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        installCrashLogger();
        cleanRetiredSecKillSilence();
        XposedServiceHelper.registerListener(this);
        // 首次启动先配对：此时宿主多半没在跑，进前台时 MiuixMainActivity 会再试一次
        HostBridge.ensurePaired(this);
        // 宿主日志改写私有目录后，日志页靠这里把增量拉到本 App
        HostLogSync.init(this);
        // 云备份：闹钟不随进程存活，进程每次启动都按当前配置补排一次（开机由接收器补）
        CloudBackupScheduler.reschedule(this);
        // 存活巡检只在「App 进程常驻」打开时才排：常驻关闭时巡检闹钟到点只会把 App
        // 拉起来再被系统随手清掉，每 15 分钟一次唤醒纯属耗电（宿主离线时还会反复拉起支付宝）
        if (keepAliveForeground()) {
            io.github.daqinshihuang.sesame.util.LivenessCheck.schedule(this);
        } else {
            io.github.daqinshihuang.sesame.util.LivenessCheck.cancel(this);
        }
        // 前台服务常驻（默认关闭）：开关打开时拉起，关闭时顺手停掉
        io.github.daqinshihuang.sesame.ui.KeepAliveService.apply(this);
    }

    /** 「App 进程常驻」开关；读不到配置按关闭处理，避免默认排出每 15 分钟的唤醒闹钟。 */
    private static boolean keepAliveForeground() {
        try {
            return Boolean.TRUE.equals(
                    io.github.daqinshihuang.sesame.data.AppConfig.load().getKeepAliveForeground());
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * 清理已下线的「秒杀静默」留下的记录。
     * <p>该功能已整体移除，但老用户目录里还留着截止时间记录与 SharedPreferences 副本；
     * 这里在模块首次启动时删干净，之后再启动因为文件不存在，什么都不做。
     * <p>只删这几个具体文件，不碰目录里其它配置。
     */
    private void cleanRetiredSecKillSilence() {
        try {
            java.io.File dir = FileUtil.MAIN_DIRECTORY_FILE;
            if (dir != null) {
                new java.io.File(dir, "member-seckill-guard.json").delete();
                // 3.7.4 时代的一次性重置标记，随记录一起作废
                new java.io.File(dir, "member-exchange-reset.v374").delete();
            }
            deleteSharedPreferences("sesame_f_member_guard");
        } catch (Throwable ignored) {
            // 清理失败不影响启动，残留记录已没有任何代码读取
        }
    }

    /**
     * 把未捕获异常写进错误日志后再交回系统处理。
     * <p>此前界面进程崩溃不会有任何堆栈落盘，用户只看到闪退，排查完全无从下手。
     */
    private static void installCrashLogger() {
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> {
            try {
                Log.printStackTrace("AppCrash", throwable);
            } catch (Throwable ignored) {
                // 崩溃处理本身不能再抛异常
            }
            if (previous != null) {
                previous.uncaughtException(thread, throwable);
            }
        });
    }

    @Override
    public void onServiceBind(XposedService service) {
        android.util.Log.i("SesameX", "onServiceBind framework=" + service.getFrameworkName()
                + " scope=" + service.getScope());
        // 不在此设置 MODEL：绑定成功并不等于模块启用，等待宿主鉴权回包确认。
    }

    @Override
    public void onServiceDied(XposedService service) {
        // 框架服务断连不等于模块被停用；保留最后已确认状态，由下一次完整探测更新。
        android.util.Log.i("SesameX", "onServiceDied");
    }
}
