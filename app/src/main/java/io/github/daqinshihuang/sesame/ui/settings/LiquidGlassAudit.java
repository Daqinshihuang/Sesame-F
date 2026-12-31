package io.github.daqinshihuang.sesame.ui.settings;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * 「外观 → 主题 → 液态玻璃效果」MIUIX 框架加强接入复核（CI 可跑）。
 * 在仓库根运行：
 * {@code java io.github.daqinshihuang.sesame.ui.settings.LiquidGlassAudit <repoRoot>}
 *
 * <p>未改基线（apply35）应 0/12；按 Z10 补丁接入后 12/12。
 */
public final class LiquidGlassAudit {

    private LiquidGlassAudit() {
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
    private static final String GLASS = J + "ui/miuix/LiquidGlass.kt";
    private static final String MAIN = J + "ui/miuix/MiuixMainActivity.kt";
    private static final String THEME_ACT = J + "ui/miuix/MiuixThemeActivity.kt";
    private static final String PREVIEW = J + "ui/miuix/ThemeLivePreview.kt";
    private static final String PALETTE = J + "ui/theme/ThemePalette.kt";
    private static final String PREFS = J + "ui/theme/ThemePrefs.kt";
    private static final String POLICY = J + "ui/settings/LiquidGlassPolicy.java";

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

    public static List<Check> run(String repoRoot) {
        List<Check> out = new ArrayList<>();
        String glass = read(repoRoot, GLASS);
        String main = read(repoRoot, MAIN);
        String themeAct = read(repoRoot, THEME_ACT);
        String preview = read(repoRoot, PREVIEW);
        String palette = read(repoRoot, PALETTE);
        String prefs = read(repoRoot, PREFS);
        String policy = read(repoRoot, POLICY);

        out.add(new Check("档位解析统一走 LiquidGlassPolicy：不支持的设备与低端机都把增强档降为标准",
                glass.contains("LiquidGlassPolicy.effectiveLevelCode(level.code, supported, backdropSampling)")
                        && policy.contains("public static int effectiveLevelCode(int levelCode, boolean supported, boolean backdropSampling)")
                        && policy.contains("code == LEVEL_ENHANCED && !backdropSampling")
                        && !glass.contains("level == GlassLevel.ENHANCED && !supported -> GlassLevel.STANDARD"),
                "基线 effectiveLevel 只判断 supported，低端机仍报告「增强」；设置页显示与渲染层实际降级口径不一致"));

        out.add(new Check("偏好加载并发安全，损坏/越界的档位码回退默认档",
                glass.contains("@Synchronized\n    fun ensureLoaded(context: Context)")
                        && glass.contains("LiquidGlassPolicy.isValidLevelCode(stored)")
                        && policy.contains("public static boolean isValidLevelCode(int code)")
                        && policy.contains("code >= LEVEL_OFF && code <= LEVEL_ENHANCED"),
                "基线 ensureLoaded 无同步保护，多个页面首帧同时调用会重复读盘迁移；非法档位码被 fromCode 兜底成开销最高的增强档"));

        out.add(new Check("四个 setter 返回 Boolean：未变化跳过写盘，异常回滚内存值并留痕",
                glass.contains("fun setLevel(context: Context, value: GlassLevel): Boolean")
                        && glass.contains("fun setRefraction(context: Context, value: GlassRefraction): Boolean")
                        && glass.contains("fun setMonetEnabled(context: Context, value: Boolean): Boolean")
                        && glass.contains("fun setFloatingNavEnabled(context: Context, value: Boolean): Boolean")
                        && count(glass, "LiquidGlassPolicy.shouldSkipWrite(loaded,") == 2
                        && glass.contains("level = previous")
                        && glass.contains("refraction = previous")
                        && glass.contains("Log.err(TAG, \"保存液态玻璃档位失败")
                        && policy.contains("public static boolean shouldSkipWrite(boolean loaded, String currentName, String nextName)"),
                "基线四个 setter 每次调用无条件 apply 且返回 Unit，重复点同一档位也写盘，写盘异常时内存状态与持久化值割裂且无提示"));

        out.add(new Check("卡片/底栏/液滴/主题卡片的玻璃样式 remember 复用，滚动与拖拽不再每次重组分配",
                glass.contains("val glassStyle = remember(dark, activeRefraction) { liquidGlassStyle(dark, activeRefraction) }")
                        && count(glass, "val glassStyle = remember(darkGlass, LiquidGlass.refraction) { liquidGlassStyle(darkGlass) }") == 2
                        && count(glass, "style = glassStyle") >= 3
                        && palette.contains("val glassStyle = remember(dark, LiquidGlass.refraction) { liquidGlassStyle(dark) }"),
                "基线 glassPanel 每次重组都重新构造 GlassStyle 数据类，列表滚动与底栏拖拽每帧产生额外分配"));

        out.add(new Check("底栏液滴在条目数变化后重新吸附，不再沿用旧 LaunchedEffect key",
                glass.contains("LaunchedEffect(dropletState) { dropletState.snapToIndex(dropletScope, selectedIndex) }")
                        && glass.contains("LaunchedEffect(dropletState, selectedIndex) { dropletState.animateToIndex(dropletScope, selectedIndex) }"),
                "基线 LaunchedEffect(Unit)/LaunchedEffect(selectedIndex) 不感知 dropletState 重建，底栏标签数量变化后选中胶囊不再吸附"));

        out.add(new Check("底栏手势对空标签列表做防御，避免除零与越界",
                glass.contains("if (items.isEmpty()) return@pointerInput"),
                "基线 pointerInput 内直接除以 items.size，空列表时会出现除零/负索引越界"));

        out.add(new Check("真玻璃门禁统一到 realGlassSupported：GlassSurface 与主题卡片不会在降级设备继续模糊",
                glass.contains("if (glass && LiquidGlass.realGlassSupported) LiquidGlass.blurEffect")
                        && palette.contains("glassOn && backdrop != null && LiquidGlass.realGlassSupported"),
                "基线 GlassSurface 只看 glass、ThemeCard 只看 LiquidGlass.supported，低端机不采样背景时仍可能创建 RenderEffect/走真玻璃分支"));

        out.add(new Check("外观页液态玻璃弹窗：能力提示、切换/失败/降级反馈与折射不可用提示齐全",
                themeAct.contains("LiquidGlassPolicy.fallbackHint(LiquidGlass.supported, LiquidGlass.backdropSampling)")
                        && themeAct.contains("LiquidGlassPolicy.optionHint(")
                        && themeAct.contains("LiquidGlassPolicy.levelSwitchText(")
                        && themeAct.contains("LiquidGlassPolicy.saveFailedText()")
                        && themeAct.contains("LiquidGlassPolicy.refractionUnsupportedText()")
                        && themeAct.contains("if (def.binding == BINDING_GLASS_REFRACTION && !LiquidGlass.supported)"),
                "基线点增强/折射没有结果反馈，不支持设备点折射直接静默无反应，失败也无法感知"));

        out.add(new Check("玻璃强度可用性判定统一为 LiquidGlass.supported，不再用仅比系统版本的 canRefract",
                !main.contains("GlassSupport.canRefract")
                        && !themeAct.contains("GlassSupport.canRefract")
                        && themeAct.contains("LiquidGlass.supported")
                        && themeAct.contains("LiquidGlass.backdropSampling")
                        && themeAct.contains("if (LiquidGlass.level != expected)"),
                "基线用 GlassSupport.canRefract（只看 API 33）判断，设备无 RuntimeShader 时仍允许选择强度但渲染无效"));

        out.add(new Check("主题设置页「液态玻璃效果」选项卡展示能力提示，切换后反馈保存失败或降级",
                themeAct.contains("LiquidGlassPolicy.optionHint(")
                        && themeAct.contains("ThemePrefs.activeTheme.prefId == theme.prefId")
                        && themeAct.contains("LiquidGlassPolicy.saveFailedText()")
                        && themeAct.contains("LiquidGlassPolicy.levelSwitchText(")
                        && themeAct.contains("LiquidGlassPolicy.refractionUnsupportedText()"),
                "基线主题设置页选项不解释设备能力，切换静默写入；保存/降级/折射无效都无反馈"));

        out.add(new Check("主题实时预览随「液态玻璃效果/玻璃强度」变更即时刷新",
                preview.contains("val glassLevelValue = ThemePrefs.settingValueFor(theme, \"glassLevel\")")
                        && preview.contains("val glassRefractionValue = ThemePrefs.settingValueFor(theme, \"glassRefraction\")")
                        && preview.contains("glassRefractionValue,")
                        && preview.contains("LiquidGlassPolicy.effectiveLevelCode("),
                "基线 previewGlass = remember(theme) 把设置读取包在缓存里，改档位后主题对象不变，预览不会重建"));

        out.add(new Check("外观绑定写入异常兜底返回 false，避免主题设置页把崩溃当成功",
                prefs.contains("应用外观绑定失败（$binding）")
                        && prefs.contains("return try {\n            setSettingFor(app, source, def.key, value)\n            true\n        } catch (t: Throwable)"),
                "基线 applyGlobalBinding 直接调用 setSettingFor 并固定返回 true，写入异常会抛到 Compose 点击回调且失败无法感知"));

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
            System.out.println("用法：LiquidGlassAudit <repoRoot>");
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
