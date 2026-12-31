package io.github.daqinshihuang.sesame.ui.settings;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * 设置 →「系统 / 留存 / 外观 / 关于」四分组加强接入复核（CI 可跑）。
 * 在仓库根运行：{@code java io.github.daqinshihuang.sesame.ui.settings.SystemSettingsAudit <repoRoot>}
 *
 * <p>未改基线应 0/12；按 Z8 补丁接入后 12/12。
 */
public final class SystemSettingsAudit {

    private SystemSettingsAudit() {
    }

    public static final class Check {
        public final String name;
        public final boolean pass;
        public final String detail;

        Check(String name, boolean pass, String detail) {
            this.name = name;
            this.pass = pass;
            this.detail = detail;
        }
    }

    private static final String J = "app/src/main/java/io/github/daqinshihuang/sesame/";
    private static final String MAIN = J + "ui/miuix/MiuixMainActivity.kt";
    private static final String NATIVE = J + "ui/theme/layouts/NativeThemeScreen.kt";
    private static final String ABOUT = J + "ui/miuix/MiuixAboutActivity.kt";
    private static final String POLICY = J + "ui/settings/SystemSettingsPolicy.java";

    private static int count(String text, String needle) {
        if (needle == null || needle.isEmpty()) return 0;
        int n = 0;
        int from = 0;
        while (true) {
            int i = text.indexOf(needle, from);
            if (i < 0) return n;
            n++;
            from = i + needle.length();
        }
    }

    public static List<Check> run(String repoRoot) {
        List<Check> out = new ArrayList<>();
        String main = read(repoRoot, MAIN);
        String screen = read(repoRoot, NATIVE);
        String about = read(repoRoot, ABOUT);
        String policy = read(repoRoot, POLICY);

        out.add(new Check("通知设置入口校验包名，直达与详情页都失败时给出明确提示",
                main.contains("fun openNotificationSettings(targetPackage: String): Boolean")
                        && main.contains("SystemSettingsPolicy.isValidPackage(targetPackage)")
                        && main.contains("SystemSettingsPolicy.notificationInvalidText()")
                        && main.contains("SystemSettingsPolicy.notificationOpenFailedText()"),
                "基线 openNotificationSettings 不校验包名、吞掉全部异常且无返回值，调用方无法知道是否跳转成功"));

        out.add(new Check("图标状态读取异常保守兜底，并移除未回读校验的 toggleHideIcon",
                main.contains("fun isIconHidden(): Boolean")
                        && main.contains("packageManager.getComponentEnabledSetting(alias) == PackageManager.COMPONENT_ENABLED_STATE_DISABLED")
                        && !main.contains("fun toggleHideIcon()"),
                "基线 isIconHidden 无异常保护，组件查询异常会直接让设置页崩溃；toggleHideIcon 是无调用方的旧入口且不回读校验"));

        out.add(new Check("文件权限读取异常按未授权处理，已授权时刷新摘要",
                main.contains("SystemSettingsPolicy.filePermissionGranted(PermissionUtil.checkFilePermissions(context))")
                        && main.contains("SystemSettingsPolicy.filePermissionGranted(null)")
                        && main.contains("if (PermissionUtil.checkOrRequestFilePermissions(activity))")
                        && main.contains("activity.permissionRefreshKey++")
                        && screen.contains("SystemSettingsPolicy.filePermissionGranted(PermissionUtil.checkFilePermissions(context))")
                        && screen.contains("SystemSettingsPolicy.filePermissionGranted(null)")
                        && screen.contains("if (PermissionUtil.checkOrRequestFilePermissions(activity))"),
                "基线读取异常回退陈旧 activity.hasPermission，可能把未授权误报为已授权；已授权时点击也不刷新摘要"));

        out.add(new Check("系统布尔开关写盘失败回滚内存值，界面与磁盘保持一致",
                main.contains("AppConfig.INSTANCE.logViewByRun = !it")
                        && main.contains("AppConfig.INSTANCE.keepWifiOnWake = !it")
                        && main.contains("AppConfig.INSTANCE.batteryPerm = !it")
                        && main.contains("AppConfig.INSTANCE.wakeScreenOnNetworkFail = !it")
                        && screen.contains("AppConfig.INSTANCE.logViewByRun = !it")
                        && screen.contains("AppConfig.INSTANCE.keepWifiOnWake = !it")
                        && screen.contains("AppConfig.INSTANCE.batteryPerm = !it")
                        && screen.contains("AppConfig.INSTANCE.wakeScreenOnNetworkFail = !it"),
                "基线保存失败仍把开关状态改成新值，界面显示与磁盘配置不一致"));

        out.add(new Check("深浅色模式保存失败给出提示，recreate 前校验页面存活",
                main.contains("val saved = saveUiMode(context, darkMode = it, followSystem = false)")
                        && screen.contains("val saved = saveUiMode(activity, darkMode = it, followSystem = false)")
                        && count(main, "SystemSettingsPolicy.uiModeSaveFailedText()") >= 2
                        && count(screen, "SystemSettingsPolicy.uiModeSaveFailedText()") >= 2
                        && main.contains("SettingsFunctionPolicy.isActivityAlive(activity.isFinishing, activity.isDestroyed)")
                        && screen.contains("SettingsFunctionPolicy.isActivityAlive(activity.isFinishing, activity.isDestroyed)"),
                "基线 saveUiMode 返回值被丢弃，共享目录写失败无提示；页面销毁时仍 post recreate"));

        out.add(new Check("后台权限申请入口校验包名并统一失败文案",
                main.contains("SystemSettingsPolicy.isValidPackage(targetPackage)")
                        && main.contains("SystemSettingsPolicy.batteryRequestFailedText()")
                        && !main.contains("\"申请权限失败\"")
                        && screen.contains("SystemSettingsPolicy.isValidPackage(targetPackage)")
                        && screen.contains("SystemSettingsPolicy.batteryRequestFailedText()")
                        && !screen.contains("\"申请权限失败\""),
                "基线直接拼接固定包名且异常提示硬编码，ROM 缺页面时无统一说明"));

        out.add(new Check("留存滑块钳制到合法范围、未变化不写盘、失败回滚",
                main.contains("SystemSettingsPolicy.clampKeepDays(")
                        && main.contains("SystemSettingsPolicy.clampMaxEntries(")
                        && main.contains("SystemSettingsPolicy.shouldPersist(previous, value)")
                        && main.contains("SystemSettingsPolicy.DEFAULT_LOG_KEEP_DAYS")
                        && screen.contains("SystemSettingsPolicy.clampKeepDays(")
                        && screen.contains("SystemSettingsPolicy.clampMaxEntries(")
                        && screen.contains("SystemSettingsPolicy.shouldPersist(previous, value)")
                        && screen.contains("SettingsFunctionPolicy.clampDays(AppConfig.INSTANCE.blacklistResetDays ?: 1)"),
                "基线原生主题页黑名单周期初始值未钳制；滑块每次拖动结束都写盘广播，保存失败也不回滚内存与滑块"));

        out.add(new Check("黑名单重置保存失败回滚开关与下次执行时间",
                main.contains("val previousNext = AppConfig.INSTANCE.blacklistResetNextAt ?: 0L")
                        && main.contains("AppConfig.INSTANCE.blacklistResetNextAt = previousNext")
                        && screen.contains("val previousNext = AppConfig.INSTANCE.blacklistResetNextAt ?: 0L")
                        && screen.contains("AppConfig.INSTANCE.blacklistResetNextAt = previousNext"),
                "基线保存失败仍显示开启且内存调度时间已改写，重启后开关与磁盘不一致"));

        out.add(new Check("外观主题与关于入口走安全跳转，失败给出提示",
                count(main, "SettingsFunctionPolicy.safeStart(") >= 3
                        && main.contains("MiuixThemeActivity::class.java)")
                        && main.contains("MiuixAboutActivity::class.java)")
                        && count(screen, "SettingsFunctionPolicy.safeStart(") >= 2
                        && screen.contains("MiuixAboutActivity::class.java)"),
                "基线主题/关于/主题管理入口直接 startActivity，目标页缺失时设置页直接崩溃"));

        out.add(new Check("关于页使用说明安全跳转，更新渠道切换后给出反馈",
                about.contains("SettingsFunctionPolicy.safeStart(Runnable {")
                        && about.contains("MiuixUserGuideActivity::class.java)")
                        && about.contains("SystemSettingsPolicy.updateChannelSwitchedText("),
                "基线使用说明跳转无异常保护，切换更新渠道后无任何确认提示"));

        out.add(new Check("关于页 QQ 群回退写入剪贴板失败不再误报已复制",
                about.contains("val copied = try {")
                        && about.contains("SystemSettingsPolicy.clipboardUnavailableText(QQ_GROUP_NUMBER)"),
                "基线剪贴板不可用时仍提示「已复制」，用户拿不到群号也不知道失败"));

        out.add(new Check("系统分组策略类保持纯 JVM，可在 CI 直接回归",
                policy.contains("public static boolean isValidPackage(String pkg)")
                        && policy.contains("public static boolean filePermissionGranted(Boolean checked)")
                        && !policy.contains("import android")
                        && !policy.contains("import androidx"),
                "策略类不应依赖 Android SDK，否则无法在纯 JVM 单元测试中直接验证"));

        return out;
    }

    private static String read(String root, String relative) {
        try {
            File file = new File(root, relative);
            if (!file.isFile()) return "";
            return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    public static void main(String[] args) {
        if (args.length < 1) {
            System.out.println("用法：SystemSettingsAudit <repoRoot>");
            return;
        }
        List<Check> checks = run(args[0]);
        int passed = 0;
        for (Check check : checks) {
            System.out.println((check.pass ? "[PASS] " : "[FAIL] ") + check.name);
            if (!check.pass) {
                System.out.println("       " + check.detail);
            }
            if (check.pass) passed++;
        }
        System.out.println("结果：" + passed + "/" + checks.size() + " 通过");
        if (passed != checks.size()) System.exit(1);
    }
}
