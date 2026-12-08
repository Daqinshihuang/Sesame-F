package io.github.daqinshihuang.sesame.data;

import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Bundle;
import io.github.daqinshihuang.sesame.R;
import io.github.daqinshihuang.sesame.util.Log;

public final class ViewAppInfo {

    private static Context context = null;

    private static String appTitle = "";

    private static String appVersion = "";

    /** 初始为检测中：框架/宿主尚未回答时不能先误导为「已关闭」 */
    private static volatile RunType runType = RunType.PACKAGE;

    private static Runnable runTypeListener = null;

    public static void setRunTypeListener(Runnable listener) {
        runTypeListener = listener;
    }

    public static void init(Context context) {
        if (ViewAppInfo.context == null) {
            ViewAppInfo.context = context;
            appTitle = context.getString(R.string.app_name);
            try {
                PackageInfo packageInfo = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
                appVersion = packageInfo.versionName;
                appTitle = appTitle + " " + appVersion;
            } catch (Exception e) {
                Log.printStackTrace(e);
            }
        }
    }

    public static Context getContext() {
        return context;
    }

    public static String getAppTitle() {
        return appTitle;
    }

    public static String getAppVersion() {
        return appVersion;
    }

    public static RunType getRunType() {
        return runType;
    }

    /**
     * 查询框架报告的模块启用状态。只返回本次探测结果，不改写界面缓存：
     * 调用方还需给宿主状态回包留出时间，避免 IPC 暂时失败时把「已激活」闪成「已关闭」。
     * 该方法可能阻塞，禁止在主线程调用。
     */
    public static RunType checkRunType() {
        try {
            if (context == null) {
                return RunType.DISABLE;
            }
            ContentResolver contentResolver = context.getContentResolver();
            Uri uri = Uri.parse("content://me.weishu.exposed.CP/");
            Bundle result = null;
            try {
                result = contentResolver.call(uri, "active", null, null);
            } catch (RuntimeException e) {
                // TaiChi is killed, try invoke
                try {
                    Intent intent = new Intent("me.weishu.exp.ACTION_ACTIVE");
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    context.startActivity(intent);
                } catch (Throwable e1) {
                    return RunType.DISABLE;
                }
            }
            if (result == null) {
                result = contentResolver.call(uri, "active", null, null);
            }
            if (result != null && result.getBoolean("active", false)) {
                return RunType.MODEL;
            }
        } catch (Throwable t) {
            Log.printStackTrace(t);
        }
        return RunType.DISABLE;
    }

    public static void setRunTypeByCode(Integer runTypeCode) {
        RunType newRunType = RunType.getByCode(runTypeCode);
        if (newRunType == null) {
            newRunType = RunType.DISABLE;
        }
        ViewAppInfo.runType = newRunType;
        if (runTypeListener != null) {
            runTypeListener.run();
        }
    }

    /**
     * 判断当前应用是否是debug状态
     */
    public static boolean isApkInDebug() {
        try {
            ApplicationInfo info = context.getApplicationInfo();
            return (info.flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
        } catch (Exception e) {
            return false;
        }
    }
}
