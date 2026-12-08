package io.github.daqinshihuang.sesame;

import android.app.Application;
import android.content.Context;

import io.github.daqinshihuang.sesame.util.Log;

import io.github.libxposed.service.XposedService;
import io.github.libxposed.service.XposedServiceHelper;
import io.github.daqinshihuang.sesame.data.RunType;
import io.github.daqinshihuang.sesame.data.ViewAppInfo;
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
        XposedServiceHelper.registerListener(this);
        // 首次启动先配对：此时宿主多半没在跑，进前台时 MiuixMainActivity 会再试一次
        HostBridge.ensurePaired(this);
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
        android.util.Log.i("SesameX", "onServiceDied");
        ViewAppInfo.setRunTypeByCode(RunType.DISABLE.getCode());
    }
}
