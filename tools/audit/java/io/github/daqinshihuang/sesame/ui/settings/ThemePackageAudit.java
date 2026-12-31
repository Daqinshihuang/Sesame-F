package io.github.daqinshihuang.sesame.ui.settings;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 「外观 → 主题 → 主题包」加强接入复核（CI 可跑）。在仓库根运行：
 * {@code java io.github.daqinshihuang.sesame.ui.settings.ThemePackageAudit <repoRoot>}
 *
 * <p>检查 12 项是否已在主题包解析、存储、导入导出与主题页接入。未改基线应 0/12；按 Z11 接入后 12/12。
 */
public final class ThemePackageAudit {

    private ThemePackageAudit() {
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
    private static final String PARSER = J + "ui/theme/ThemeParser.kt";
    private static final String STORE = J + "ui/theme/ThemeStore.kt";
    private static final String THEME_ACT = J + "ui/miuix/MiuixThemeActivity.kt";
    private static final String INSTALLER = J + "model/task/localTheme/ThemeArchiveInstaller.java";
    private static final String POLICY = J + "ui/settings/ThemePackagePolicy.java";

    public static List<Check> run(String repoRoot) {
        List<Check> out = new ArrayList<>();
        String parser = read(repoRoot, PARSER);
        String store = read(repoRoot, STORE);
        String themeAct = read(repoRoot, THEME_ACT);
        String installer = read(repoRoot, INSTALLER);
        String policy = read(repoRoot, POLICY);

        out.add(new Check("主题包 props 深度/键数/键长/字符串/数组预算走 ThemePackagePolicy",
                policy.contains("public static final int MAX_PROPS_DEPTH = 8")
                        && parser.contains("ThemePackagePolicy.isPropsDepthAllowed(depth)")
                        && parser.contains("ThemePackagePolicy.isPropsKeyAllowed(e.key)")
                        && parser.contains("ThemePackagePolicy.isPropsStringAllowed(text)")
                        && parser.contains("ThemePackagePolicy.isPropsArrayAllowed(node.size())")
                        && parser.contains("ThemePackagePolicy.isPropsCountAllowed(node.size())"),
                "基线 theme.json 的 props 可任意深层嵌套与超长字符串，解析/渲染/序列化时可能被畸形包拖垮"));

        out.add(new Check("主题包文本字段清洗控制字符与换行",
                parser.contains("ThemePackagePolicy.cleanText(node.asText())"),
                "基线 requireText/optionalText 只 trim，name/description/updateSummary 夹带控制字符或换行会破坏弹窗排版"));

        out.add(new Check("minAppVersion 版本号格式校验",
                parser.contains("ThemePackagePolicy.isValidVersion(minAppVersion)"),
                "基线 minAppVersion 只做长度限制，非法字符串会被 compareAppVersions 解析为 0 并绕过最低版本要求"));

        out.add(new Check("同一外观能力禁止声明重复 binding",
                parser.contains("val bindings = HashSet<String>()")
                        && parser.contains("if (!bindings.add(binding))"),
                "基线只校验 settings key 重复，两个设置项绑到同一外观能力会互相覆盖且界面出现冲突开关"));

        out.add(new Check("nav.hideOn 只保留 pages 中已定义的页面",
                parser.contains("if (pageId in pages) hideOn.add(pageId)"),
                "基线 nav.hideOn 可声明不存在的页面 id，留下无效隐藏配置"));

        out.add(new Check("zip 目录与文件条目路径统一安全校验",
                store.contains("ThemePackagePolicy.isValidZipEntryPath(name)")
                        && policy.contains("public static boolean isValidZipEntryPath(String name)"),
                "基线目录条目不做任何路径校验，仅普通文件经过 isSafeAssetName"));

        out.add(new Check("自动预览图候选按文件名确定性排序",
                store.contains("?.sortedBy { it.name.lowercase(Locale.ROOT) }"),
                "基线多张 preview.* 时 listFiles 顺序不确定，同一主题包可能选中不同预览图"));

        out.add(new Check("主题解析缓存有容量上限",
                store.contains("if (themeCache.size > 48)"),
                "基线 themeCache 无界，频繁安装/覆盖主题会持续累积解析缓存"));

        out.add(new Check("已安装主题可重新打包导出为 .sftheme",
                store.contains("fun exportInstalled(context: Context, id: String, output: OutputStream): Boolean")
                        && store.contains("ThemeParser.toJson(pkg).toByteArray(Charsets.UTF_8)")
                        && store.contains("zip.putNextEntry(ZipEntry(name))"),
                "基线 ThemeParser.toJson 已实现却没有导出入口，用户无法把已装主题备份或分享"));

        out.add(new Check("主题页提供导出按钮与系统文件选择器",
                themeAct.contains("ActivityResultContracts.CreateDocument(\"application/zip\")")
                        && themeAct.contains("ThemeStore.exportInstalled(context, pkg.id, out)")
                        && themeAct.contains("ThemePackagePolicy.exportFileName(pkg.id, pkg.version)")
                        && themeAct.contains("ThemeActionButton(text = \"导出\", onClick = {"),
                "基线第三方主题卡片只有「设置」「删除」，不能导出备份"));

        out.add(new Check("导入/覆盖/删除文案统一走 ThemePackagePolicy",
                themeAct.contains("ThemePackagePolicy.importFailedText(t.message)")
                        && themeAct.contains("ThemePackagePolicy.overwriteDialogText(oldLabel, newLabel, prepared.theme.updateSummary)")
                        && themeAct.contains("ThemePackagePolicy.deleteDialogText(pkg.name)")
                        && themeAct.contains("ThemePackagePolicy.exportDoneText(pkg.name)"),
                "基线导入失败、覆盖确认与删除确认直接拼接第三方主题名，控制字符/超长文本会破坏弹窗"));

        out.add(new Check("导入按钮门禁前移 + 本地主题 ZIP 拒绝控制字符路径",
                Pattern.compile("canStartAction\\(busy, pendingImport != null\\)\\)\\s*\\{\\s*importLauncher\\.launch\\(arrayOf\\(\"\\*/\\*\"\\)\\)")
                        .matcher(themeAct).find()
                        && installer.contains("if (Character.isISOControl(str.charAt(i)))"),
                "基线有待确认覆盖导入时仍能再选文件，且本地主题安装器未拒绝带控制字符的 zip 条目路径"));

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
            System.out.println("用法：ThemePackageAudit <repoRoot>");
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
