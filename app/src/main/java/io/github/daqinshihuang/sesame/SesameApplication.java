package io.github.daqinshihuang.sesame;

import android.app.Application;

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
    public void onCreate() {
        super.onCreate();
        XposedServiceHelper.registerListener(this);
        // 首次启动先配对：此时宿主多半没在跑，进前台时 MiuixMainActivity 会再试一次
        HostBridge.ensurePaired(this);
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
