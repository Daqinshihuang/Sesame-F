package io.github.daqinshihuang.sesame.ui.settings;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * 设置 →「功能」全项加强接入复核（CI 可跑）。
 * 在仓库根运行：{@code java io.github.daqinshihuang.sesame.ui.settings.SettingsFunctionAudit <repoRoot>}
 *
 * <p>覆盖好友统计、今日概览、扩展功能、日志开关/留存、云端备份五个入口；
 * 未改基线应 0/12，按 Z7 补丁接入后 12/12。
 */
public final class SettingsFunctionAudit {

    private SettingsFunctionAudit() {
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

    private static final String MIIUX =
            "app/src/main/java/io/github/daqinshihuang/sesame/ui/miuix/";
    private static final String FRIEND = MIIUX + "MiuixFriendStatsActivity.kt";
    private static final String TODAY = MIIUX + "MiuixTodayActivity.kt";
    private static final String EXT = MIIUX + "MiuixExtensionsActivity.kt";
    private static final String MAIN = MIIUX + "MiuixMainActivity.kt";
    private static final String CLOUD = MIIUX + "MiuixCloudBackupActivity.kt";
    private static final String POLICY =
            "app/src/main/java/io/github/daqinshihuang/sesame/ui/settings/SettingsFunctionPolicy.java";

    private static int count(String text, String needle) {
        int n = 0;
        int from = 0;
        while (true) {
            int idx = text.indexOf(needle, from);
            if (idx < 0) break;
            n++;
            from = idx + needle.length();
        }
        return n;
    }

    private static String between(String text, String start, String end) {
        int i = text.indexOf(start);
        if (i < 0) return "";
        int j = text.indexOf(end, i + start.length());
        return j < 0 ? text.substring(i) : text.substring(i, j);
    }

    public static List<Check> run(String repoRoot) {
        List<Check> out = new ArrayList<>();
        String policy = read(repoRoot, POLICY);
        String friend = read(repoRoot, FRIEND);
        String today = read(repoRoot, TODAY);
        String ext = read(repoRoot, EXT);
        String main = read(repoRoot, MAIN);
        String cloud = read(repoRoot, CLOUD);

        String friendDelete = between(friend, ".setPositiveButton(\"删除\")", ".setNegativeButton(\"取消\")");
        String friendMenu = between(friend, "menuTarget?.let { target ->", "// 删除好友要二次确认");
        String todayRefresh = between(today, "var showClearConfirm", "Scaffold(");
        String extSend = between(ext, "fun sendItemsBroadcast(", "@Composable\nfun ExtensionsScreen");
        String extDish = between(ext, "if (showDishDialog) {", "if (showClearQueueDialog)");
        String cloudWrite = between(cloud, "fun writeConfig(): Boolean", "/** 写盘前校验");
        String cloudOps = between(cloud, "SmallTitle(text = \"操作\")", "SmallTitle(text = \"本地整包\")");

        out.add(new Check("统一策略类提供全项文案、延时、钳制与存活守卫",
                policy.contains("FRIEND_DELETE_REFRESH_DELAY_MS = 2500L")
                        && policy.contains("public static String cooldownRemainText(long remainMs)")
                        && policy.contains("public static int clampDays(int days)")
                        && policy.contains("public static boolean safeStart(Runnable action)")
                        && policy.contains("public static boolean isActivityAlive(boolean finishing, boolean destroyed)"),
                "基线没有设置-功能统一策略，提示语与魔法数字散落在五个页面"));

        out.add(new Check("好友统计删除请求校验宿主回执，失败不延时重读且提示",
                friendDelete.contains("val sent = HostBridge.send(activity, \"deleteFriend\", target.id, null, false)")
                        && friendDelete.contains("SettingsFunctionPolicy.friendDeleteSentText(target.name)")
                        && friendDelete.contains("SettingsFunctionPolicy.friendDeleteFailedText()")
                        && friendDelete.contains("if (sent) {")
                        && friendDelete.contains("SettingsFunctionPolicy.FRIEND_DELETE_REFRESH_DELAY_MS"),
                "基线丢弃 HostBridge.send() 的返回值，未送达宿主也提示「已提交删除」并延时重读"));

        out.add(new Check("好友统计后台重读有页面存活守卫与失败提示",
                friendDelete.contains("SettingsFunctionPolicy.isActivityAlive(activity.isFinishing, activity.isDestroyed)")
                        && friendDelete.contains("val reloaded = withContext(Dispatchers.IO) {")
                        && friendDelete.contains("SettingsFunctionPolicy.friendListReloadFailedText()"),
                "基线延时重读无生命周期守卫，页面退出后仍改写状态且读盘异常静默回退旧值"));

        out.add(new Check("好友统计两处 AlertDialog 在组合销毁时 dismiss，剪贴板失败有提示，搜索词 trim",
                count(friend, "DisposableEffect(dialog) {") == 2
                        && friendMenu.contains("SettingsFunctionPolicy.clipboardCopyFailedText()")
                        && friend.contains("SettingsFunctionPolicy.normalizeQuery(query)"),
                "基线 AlertDialog 无 onDispose 保护，剪贴板为空仍提示已复制，搜索词带空格会误报无匹配"));

        out.add(new Check("今日概览清除全部接口冷却改为二次确认，忙碌时禁用刷新按钮",
                todayRefresh.contains("ConfirmDialog(")
                        && todayRefresh.contains("SettingsFunctionPolicy.clearCooldownsConfirmTitle()")
                        && today.contains("IconButton(onClick = { showClearConfirm = true }, enabled = !loading && !clearing)")
                        && today.contains("TodayStatusPolicy.refreshDescription(loading || clearing)"),
                "基线点右上角刷新图标即清除全部冷却，无二次确认且忙碌时无视觉禁用"));

        out.add(new Check("今日概览冷却剩余时间走策略，移除死代码与魔法下限",
                today.contains("SettingsFunctionPolicy.cooldownRemainText(cooldown.remainMs)")
                        && !today.contains("private fun minutesOf(")
                        && !today.contains("private fun moduleSummary(")
                        && today.contains("(lower.contains(\"receive\") && lower.contains(\"award\"))"),
                "基线对不足 1 分钟的冷却显示「还剩 1 分钟」，且留有未调用的 moduleSummary"));

        out.add(new Check("扩展功能受限通道返回发送结果，失败不再提示成功",
                extSend.contains("fun sendItemsBroadcast(type: String, method: String, data: String?): Boolean")
                        && extSend.contains("if (!sent) ToastUtil.show(this, SettingsFunctionPolicy.extensionSendFailedText())")
                        && extSend.contains("GuideExtensionPolicy.unknownRequestText(type)")
                        && count(ext, "if (activity.sendItemsBroadcast(pair.first, pair.second, null))") == 1,
                "基线 sendItemsBroadcast 返回 Unit，森林查询无论宿主是否收到都提示「已发送查询请求」"));

        out.add(new Check("扩展功能光盘行动图片统计与清空全部下沉 IO，统计失败不弹确认",
                extDish.contains("withContext(Dispatchers.IO) {")
                        && extDish.contains("TokenConfig.getDishImageCount()")
                        && extDish.contains("SettingsFunctionPolicy.dishCountText(dishCount)")
                        && ext.contains("if (dishCount == null || dishCount == -1) return@onConfirm")
                        && ext.contains("TokenConfig.clearDishImage()"),
                "基线在组合期主线程扫目录数图片、确认回调主线程删文件，且统计异常时仍显示 0 组可清空"));

        out.add(new Check("扩展功能清空队列与添加路径仅在送达后提示成功",
                ext.contains("if (sent) ToastUtil.show(context, GuideExtensionPolicy.clearQueueSentText())")
                        && ext.contains("if (sent) {"),
                "基线清空队列和添加路径未校验广播返回值"));

        out.add(new Check("日志开关清空日志下沉 IO 并异常提示，黑名单周期初始值钳制",
                main.contains("private fun rememberLogClearer(): (String) -> Unit")
                        && main.contains("FileUtil.clearLog(name)")
                        && main.contains("SettingsFunctionPolicy.logClearFailedText(name)")
                        && main.contains("SettingsFunctionPolicy.clampDays(AppConfig.INSTANCE.blacklistResetDays ?: 1)")
                        && !main.contains("private fun clearLog("),
                "基线关闭日志开关在主线程同步删文件且异常不外露，重置周期初始值未钳制到滑块范围"));

        out.add(new Check("设置-功能五个入口统一安全跳转兜底",
                count(main, "SettingsFunctionPolicy.safeStart(Runnable {") >= 5
                        && count(main, "SettingsFunctionPolicy.activityStartFailedText()") >= 5,
                "基线五个二级页入口直接 startActivity，异常会连带设置页退出"));

        out.add(new Check("云端备份写盘失败中止重排与推送、账号列表异常兜底、云端与整包操作互斥",
                cloudWrite.contains("ToastUtil.show(context, CloudBackupPolicy.saveFailedToast())")
                        && cloudWrite.contains("return false")
                        && count(cloud, "SettingsFunctionPolicy.accountsLoadFailedText()") >= 1
                        && cloudOps.contains("enabled = !busy && !fullBusy")
                        && cloud.contains("if (busy || showConfirm) return@onConfirm"),
                "基线写盘失败仍重排定时并通知宿主，账号列表加载异常穿透崩溃，云端与整包操作可并发写盘"));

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
            System.out.println("用法：SettingsFunctionAudit <repoRoot>");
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
