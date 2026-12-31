package io.github.daqinshihuang.sesame.ui.settings;

import static org.junit.Assert.assertEquals;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class LiquidGlassAuditTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static final String J = "app/src/main/java/io/github/daqinshihuang/sesame/";

    private void write(String relative, String content) throws Exception {
        File file = new File(tmp.getRoot(), relative);
        file.getParentFile().mkdirs();
        Files.write(file.toPath(), content.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    public void emptyBaselineFailsAllChecks() {
        List<LiquidGlassAudit.Check> checks =
                LiquidGlassAudit.run(tmp.getRoot().getAbsolutePath());
        int passed = 0;
        for (LiquidGlassAudit.Check c : checks) {
            if (c.pass) passed++;
        }
        assertEquals(0, passed);
        assertEquals(12, checks.size());
    }

    @Test
    public void patchedTreePassesAllChecks() throws Exception {
        write(J + "ui/settings/LiquidGlassPolicy.java",
                "public final class LiquidGlassPolicy {\n"
                        + "    public static int effectiveLevelCode(int levelCode, boolean supported, boolean backdropSampling) {\n"
                        + "        if (code == LEVEL_ENHANCED && !backdropSampling) return LEVEL_STANDARD;\n"
                        + "        return code;\n"
                        + "    }\n"
                        + "    public static boolean isValidLevelCode(int code) { return code >= LEVEL_OFF && code <= LEVEL_ENHANCED; }\n"
                        + "    public static boolean shouldSkipWrite(boolean loaded, String currentName, String nextName) { return true; }\n"
                        + "}\n");

        write(J + "ui/miuix/LiquidGlass.kt",
                "object LiquidGlass {\n"
                        + "    val effectiveLevel: GlassLevel\n"
                        + "        get() = GlassLevel.fromCode(\n"
                        + "            LiquidGlassPolicy.effectiveLevelCode(level.code, supported, backdropSampling)\n"
                        + "        )\n"
                        + "    @Synchronized\n"
                        + "    fun ensureLoaded(context: Context) {\n"
                        + "        if (LiquidGlassPolicy.isValidLevelCode(stored)) GlassLevel.fromCode(stored) else defaultLevel\n"
                        + "    }\n"
                        + "    fun setLevel(context: Context, value: GlassLevel): Boolean {\n"
                        + "        if (LiquidGlassPolicy.shouldSkipWrite(loaded, level.name, value.name)) return true\n"
                        + "        if (!saved) { level = previous; Log.err(TAG, \"保存液态玻璃档位失败：x\") }\n"
                        + "        return saved\n"
                        + "    }\n"
                        + "    fun setRefraction(context: Context, value: GlassRefraction): Boolean {\n"
                        + "        if (LiquidGlassPolicy.shouldSkipWrite(loaded, refraction.name, value.name)) return true\n"
                        + "        if (!saved) { refraction = previous }\n"
                        + "    }\n"
                        + "    fun setMonetEnabled(context: Context, value: Boolean): Boolean { return true }\n"
                        + "    fun setFloatingNavEnabled(context: Context, value: Boolean): Boolean { return true }\n"
                        + "}\n"
                        + "fun GlassCardColumn() {\n"
                        + "    val glassStyle = remember(dark, activeRefraction) { liquidGlassStyle(dark, activeRefraction) }\n"
                        + "    style = glassStyle\n"
                        + "}\n"
                        + "fun GlassSurface() {\n"
                        + "    val blur = remember(level, darkGlass) {\n"
                        + "        if (glass && LiquidGlass.realGlassSupported) LiquidGlass.blurEffect(42f) else null\n"
                        + "    }\n"
                        + "}\n"
                        + "fun FloatingGlassNavBar() {\n"
                        + "    val glassStyle = remember(darkGlass, LiquidGlass.refraction) { liquidGlassStyle(darkGlass) }\n"
                        + "    style = glassStyle\n"
                        + "    LaunchedEffect(dropletState) { dropletState.snapToIndex(dropletScope, selectedIndex) }\n"
                        + "    LaunchedEffect(dropletState, selectedIndex) { dropletState.animateToIndex(dropletScope, selectedIndex) }\n"
                        + "    Modifier.pointerInput(items.size, rowSize.width) {\n"
                        + "        if (items.isEmpty()) return@pointerInput\n"
                        + "    }\n"
                        + "}\n"
                        + "fun DropletOverlay() {\n"
                        + "    val glassStyle = remember(darkGlass, LiquidGlass.refraction) { liquidGlassStyle(darkGlass) }\n"
                        + "    style = glassStyle\n"
                        + "    style = glassStyle\n"
                        + "}\n");

        write(J + "ui/theme/ThemePalette.kt",
                "fun ThemeCard() {\n"
                        + "    val glassStyle = remember(dark, LiquidGlass.refraction) { liquidGlassStyle(dark) }\n"
                        + "    if (glassOn && backdrop != null && LiquidGlass.realGlassSupported) {\n"
                        + "        style = glassStyle\n"
                        + "    }\n"
                        + "}\n");

        write(J + "ui/miuix/MiuixMainActivity.kt",
                "fun SettingsTab() {\n"
                        + "    LiquidGlass.ensureLoaded(context)\n"
                        + "}\n");

        write(J + "ui/miuix/MiuixThemeActivity.kt",
                "fun ThemeSettingsScreen() {\n"
                        + "    LiquidGlassPolicy.fallbackHint(LiquidGlass.supported, LiquidGlass.backdropSampling)\n"
                        + "    val capabilityHint = LiquidGlassPolicy.optionHint(\n"
                        + "        option.value, LiquidGlass.supported, LiquidGlass.backdropSampling)\n"
                        + "    if (def.binding == BINDING_GLASS_LEVEL && ThemePrefs.activeTheme.prefId == theme.prefId) {\n"
                        + "        if (LiquidGlass.level != expected) {\n"
                        + "            ToastUtil.show(context, LiquidGlassPolicy.saveFailedText())\n"
                        + "        } else {\n"
                        + "            ToastUtil.show(context, LiquidGlassPolicy.levelSwitchText(\n"
                        + "                expected.name, LiquidGlass.supported, LiquidGlass.backdropSampling))\n"
                        + "        }\n"
                        + "    } else if (def.binding == BINDING_GLASS_REFRACTION && !LiquidGlass.supported) {\n"
                        + "        ToastUtil.show(context, LiquidGlassPolicy.refractionUnsupportedText())\n"
                        + "    }\n"
                        + "}\n");

        write(J + "ui/miuix/ThemeLivePreview.kt",
                "fun BuiltInThemePreview() {\n"
                        + "    val glassLevelValue = ThemePrefs.settingValueFor(theme, \"glassLevel\")\n"
                        + "    val glassRefractionValue = ThemePrefs.settingValueFor(theme, \"glassRefraction\")\n"
                        + "    val previewGlass = remember(\n" + "        theme,\n" + "        glassLevelValue,\n" + "        glassRefractionValue,\n" + "    ) {\n"
                        + "        val level = LiquidGlassPolicy.effectiveLevelCode(rawLevel.code, true, true)\n"
                        + "    }\n"
                        + "}\n");

        write(J + "ui/theme/ThemePrefs.kt",
                "object ThemePrefs {\n"
                        + "    fun applyGlobalBinding(context: Context, binding: String, value: String): Boolean {\n"
                        + "        return try {\n"
                        + "            setSettingFor(app, source, def.key, value)\n"
                        + "            true\n"
                        + "        } catch (t: Throwable) {\n"
                        + "            Log.err(\"ThemePrefs\", \"应用外观绑定失败（$binding）\")\n"
                        + "            false\n"
                        + "        }\n"
                        + "    }\n"
                        + "}\n");

        List<LiquidGlassAudit.Check> checks =
                LiquidGlassAudit.run(tmp.getRoot().getAbsolutePath());
        int passed = 0;
        for (LiquidGlassAudit.Check c : checks) {
            if (c.pass) passed++;
            else System.out.println("FAIL " + c.name + " | " + c.detail);
        }
        assertEquals(12, passed);
    }
}
