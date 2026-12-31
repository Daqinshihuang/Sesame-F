package io.github.daqinshihuang.sesame.ui.settings;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * 「外观 → 主题」框架加强接入复核（CI 可跑）。在仓库根运行：
 * {@code java io.github.daqinshihuang.sesame.ui.settings.ThemeFrameworkAudit <repoRoot>}
 *
 * <p>未改基线应 0/13；按 Z9 补丁接入后 13/13。
 */
public final class ThemeFrameworkAudit {

    private ThemeFrameworkAudit() {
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
    private static final String PREFS = J + "ui/theme/ThemePrefs.kt";
    private static final String STORE = J + "ui/theme/ThemeStore.kt";
    private static final String THEME_ACT = J + "ui/miuix/MiuixThemeActivity.kt";
    private static final String ONLINE_ACT = J + "ui/miuix/MiuixThemeOnlineActivity.kt";
    private static final String POLICY = J + "ui/settings/ThemeFrameworkPolicy.java";

    private static int count(String text, String needle) {
        if (text == null || needle == null || needle.isEmpty()) return 0;
        int n = 0;
        int from = 0;
        while (true) {
            int i = text.indexOf(needle, from);
            if (i < 0) return n;
            n++;
            from = i + needle.length();
        }
    }

    private static String between(String text, String start, String end) {
        if (text == null || start == null || end == null) return "";
        int a = text.indexOf(start);
        if (a < 0) return "";
        int b = text.indexOf(end, a + start.length());
        if (b < 0) return text.substring(a);
        return text.substring(a, b);
    }

    public static List<Check> run(String repoRoot) {
        List<Check> out = new ArrayList<>();
        String prefs = read(repoRoot, PREFS);
        String store = read(repoRoot, STORE);
        String themeAct = read(repoRoot, THEME_ACT);
        String onlineAct = read(repoRoot, ONLINE_ACT);
        String policy = read(repoRoot, POLICY);

        String setThemeBlock = between(prefs, "fun setThemeId(", "/** 经典布局页面跟随主题时的文字/强调色 */");
        String bindingBlock = between(prefs, "private fun applyBindingsToApp(", "private fun migrateThemeConfigVersion(");
        String deleteBlock = between(store, "fun deleteInstalled(", "private fun parseThemeDir(");

        out.add(new Check("切换主题事务化：返回 Boolean，异常时回滚 id/内存状态并重新应用旧主题",
                prefs.contains("fun setThemeId(context: Context, prefId: String): Boolean")
                        && setThemeBlock.contains("val previousId = themeId")
                        && setThemeBlock.contains("themeId = previousId")
                        && setThemeBlock.contains("activeTheme = previousTheme")
                        && setThemeBlock.contains("runCatching { applyActive(app, previousTheme) }")
                        && setThemeBlock.contains("Log.err(\"ThemePrefs\", \"切换主题失败"),
                "基线 setThemeId 返回 Unit，applyActive 抛异常时 themeId 已改、界面却没应用，且无提示、无法回滚"));

        out.add(new Check("切换主题按签名跳过全量重载，且目标不在内存列表时才扫盘",
                setThemeBlock.contains("var resolved = resolve(prefId)")
                        && setThemeBlock.contains("refreshInstalledInternal(app)")
                        && setThemeBlock.contains("prefsCache.shouldReload(signature)")
                        && setThemeBlock.contains("SettingMetrics.onThemeReloadSkipped()"),
                "基线每次切换都无条件 refreshInstalled + reloadAllThemeValues，切换内置/已安装主题仍全量重读和清孤儿 key"));

        out.add(new Check("主题绑定四项各自隔离，单个 LiquidGlass setter 异常不再阻断其余绑定",
                bindingBlock.contains("fun applySafely(binding: String, action: () -> Unit)")
                        && count(prefs, "applySafely(BINDING_") == 4
                        && bindingBlock.contains("应用主题绑定失败"),
                "基线 applyBindingsToApp 四项顺序执行且无异常保护，任一 LiquidGlass setter 抛错后面几项全部不生效"));

        out.add(new Check("删除主题走单次原子刷新：清配置、重扫列表、回退失效主题一次完成",
                prefs.contains("fun onThemeDeleted(context: Context, prefId: String)")
                        && prefs.contains("private fun removeThemeSettingsKeys(app: Context, prefId: String)")
                        && themeAct.contains("ThemePrefs.onThemeDeleted(context, pkg.prefId)")
                        && !themeAct.contains("ThemePrefs.clearThemeSettings(context, pkg.prefId)"),
                "基线先 clearThemeSettings（此时 installedThemes 仍含已删主题）再 refreshInstalled，重复全量重载且暴露中间态"));

        out.add(new Check("覆盖导入成功后清除旧解析缓存，避免同大小同 mtime 命中旧主题",
                store.contains("themeCache.remove(finalDir.absolutePath)"),
                "ThemeStore 解析缓存只按 stamp/size/appVersion 命中，覆盖导入同 id 时可能继续返回旧 ThemePackage"));

        out.add(new Check("提交替换与删除互斥，避免主题页与在线主题页并发操作同一 id",
                store.contains("private val storeLock = Any()")
                        && count(store, "synchronized(storeLock)") == 2
                        && store.contains("fun commitImport(context: Context, prepared: PreparedThemeImport): ThemePackage = synchronized(storeLock)")
                        && store.contains("fun deleteInstalled(context: Context, id: String): Boolean = synchronized(storeLock)"),
                "基线 commitImport 与 deleteInstalled 无互斥，两个页面同时操作同 id 时 rename/备份回滚会交叉错位"));

        out.add(new Check("删除结果以目录实际消失为准，不再被 deleteRecursively 的假阴性误导",
                deleteBlock.contains("dir.deleteRecursively()")
                        && !deleteBlock.contains("val deleted = dir.deleteRecursively()")
                        && deleteBlock.contains("themeCache.remove(dir.absolutePath)")
                        && deleteBlock.contains("        !dir.exists()"),
                "基线 deleteRecursively 遇到个别文件失败返回 false 即当作未删除，目录可能已被部分删除，下次列表残留半个主题"));

        out.add(new Check("主题页销毁时放弃未确认的覆盖导入，及时释放 .tmp- 目录",
                themeAct.contains("DisposableEffect(Unit)")
                        && themeAct.contains("pendingImport?.let { ThemeStore.discardImport(it) }"),
                "基线 pendingImport 只在弹窗取消/确认时处理，页面直接销毁会留下临时目录等到 1 小时后的残留清理"));

        out.add(new Check("主题页操作门禁：忙碌或待确认导入时拒绝切换/再导入，并给出提示",
                count(themeAct, "ThemeFrameworkPolicy.canStartAction(busy, pendingImport != null)") >= 3
                        && themeAct.contains("ThemeFrameworkPolicy.busyText()")
                        && themeAct.contains("if (busy) {\n            ThemeStore.discardImport(prepared)"),
                "基线 select/导入回调只判断 busy 或完全不判断，待确认覆盖时再次选择文件会被静默丢弃"));

        out.add(new Check("切换/导入/删除结果统一走 ThemeFrameworkPolicy，删除当前主题提示已回退",
                themeAct.contains("if (ThemePrefs.setThemeId(context, prefId))")
                        && themeAct.contains("ThemeFrameworkPolicy.switchSuccessText(")
                        && themeAct.contains("ThemeFrameworkPolicy.switchFailedText(targetName)")
                        && themeAct.contains("val wasActive = ThemePrefs.themeId == pkg.prefId")
                        && themeAct.contains("ThemeFrameworkPolicy.deleteDoneText(pkg.name, wasActive)")
                        && policy.contains("已回退到默认主题"),
                "基线切换无失败分支、删除当前主题只弹「已删除」，用户不知道已自动回退到默认主题"));

        out.add(new Check("主题名展示清洗：控制字符/换行压缩、超长截断，空名回退「未命名主题」",
                policy.contains("public static String displayName(String raw)")
                        && policy.contains("Character.isISOControl(c)")
                        && policy.contains("MAX_DISPLAY_NAME_LENGTH")
                        && policy.contains("未命名主题"),
                "第三方主题包 name 只做 trim/长度校验，换行与控制字符直接拼进 Toast/弹窗会破坏排版"));

        out.add(new Check("主题页提交/删除不可被页面销毁取消，避免「已落盘但状态未刷新」",
                themeAct.contains("import kotlinx.coroutines.NonCancellable")
                        && count(themeAct, "withContext(NonCancellable)") == 2
                        && themeAct.contains("ThemeFrameworkPolicy.importFailedFallbackText()")
                        && themeAct.contains("ThemeFrameworkPolicy.deleteFailedText()"),
                "基线提交/删除协程随 Activity 销毁取消，文件 rename 已完成但 refreshInstalled/setThemeId 未执行，主题包与当前状态不一致"));

        out.add(new Check("在线主题页同步加固：销毁清临时导入、提交与删订阅缓存不被取消",
                onlineAct.contains("import kotlinx.coroutines.NonCancellable")
                        && onlineAct.contains("pendingImport?.let { ThemeStore.discardImport(it) }")
                        && onlineAct.contains("withContext(NonCancellable)")
                        && onlineAct.contains("Dispatchers.IO + NonCancellable")
                        && themeAct.contains("ThemeFrameworkPolicy.openOnlineFailedText()"),
                "在线主题详情页 pendingImport 同样会在销毁时滞留，删订阅后的缓存写入也可能因离页取消；主题页打开在线入口缺异常兜底"));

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
            System.out.println("用法：ThemeFrameworkAudit <repoRoot>");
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
