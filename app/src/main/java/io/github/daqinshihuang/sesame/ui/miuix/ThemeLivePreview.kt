package io.github.daqinshihuang.sesame.ui.miuix

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.daqinshihuang.sesame.ui.theme.IllustratedHomeActions
import io.github.daqinshihuang.sesame.ui.theme.IllustratedHomeState
import io.github.daqinshihuang.sesame.ui.theme.IllustratedLogCategory
import io.github.daqinshihuang.sesame.ui.theme.IllustratedStatPage
import io.github.daqinshihuang.sesame.ui.theme.IllustratedStatus
import io.github.daqinshihuang.sesame.ui.theme.THEME_ID_LIQUID_GLASS
import io.github.daqinshihuang.sesame.ui.theme.BackdropStyle
import com.kyant.backdrop.backdrops.layerBackdrop as kyantLayerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop as rememberKyantLayerBackdrop
import io.github.daqinshihuang.sesame.ui.theme.ThemeDeclarativePage
import io.github.daqinshihuang.sesame.ui.theme.ThemeNode
import io.github.daqinshihuang.sesame.ui.theme.ThemePackage
import io.github.daqinshihuang.sesame.ui.theme.ThemePrefs
import io.github.daqinshihuang.sesame.ui.settings.LiquidGlassPolicy
import io.github.daqinshihuang.sesame.ui.theme.layouts.NativeHomePreview
import io.github.daqinshihuang.sesame.ui.theme.layouts.resolveNativeLayout
import io.github.daqinshihuang.sesame.ui.theme.previewSampleIllustratedPage
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 是否支持实时预览（内置主题或声明了 home 页面的导入主题） */
internal fun supportsLiveThemePreview(theme: ThemePackage): Boolean =
    theme.builtIn || theme.pages["home"] != null

/**
 * 所有主题共用的实时预览入口：
 * - 内置经典/液态玻璃：实时渲染内置首页结构与示例统计；
 * - 声明式主题：ThemeDeclarativePage + 示例状态；
 * - 六套兼容布局：NativeHomePreview + 示例统计/历史/日志/目标。
 */
@Composable
internal fun ThemeLivePreview(
    theme: ThemePackage,
    dark: Boolean,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    if (!supportsLiveThemePreview(theme)) return
    if (theme.builtIn) {
        BuiltInThemePreview(theme, dark, compact, modifier)
        return
    }
    CompositionLocalProvider(
        LocalUiDarkMode provides dark,
        LocalGlassRenderBackend provides GlassRenderBackend.LEGACY_MIUIX
    ) {
        val homePage = theme.pages["home"]
        val native = resolveNativeLayout(theme)
        if (native != null) {
            NativeHomePreview(theme, native, dark, modifier, compact)
        } else if (homePage != null) {
            DeclarativeThemePreview(theme, homePage, dark, modifier)
        }
    }
}

/** 固定 360×800 逻辑画布按比例缩放显示，避免列表缩略图使用超大图层 */
@Composable
internal fun ThemeLivePreviewThumbnail(
    theme: ThemePackage,
    dark: Boolean,
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(modifier.clipToBounds(), contentAlignment = Alignment.Center) {
        val targetW = constraints.maxWidth.toFloat()
        val targetH = constraints.maxHeight.toFloat()
        if (targetW <= 0f || targetH <= 0f) return@BoxWithConstraints
        val scale = minOf(targetW / 360f, targetH / 800f).coerceAtLeast(0.01f)
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                Box(
                    Modifier
                        .requiredSize(360.dp, 800.dp)
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                        }
                ) {
                    ThemeLivePreview(theme, dark, Modifier.fillMaxSize(), compact = true)
                }
            }
        }
    }
}

@Composable
private fun DeclarativeThemePreview(
    theme: ThemePackage,
    homePage: ThemeNode,
    dark: Boolean,
    modifier: Modifier
) {
    val previewState = remember(dark, theme.id) {
        IllustratedHomeState(
            appTitle = "芝麻粒-F", versionName = "3.6.0", status = IllustratedStatus.LOADED,
            hasPermission = true, statsLoaded = true, pages = listOf(previewSampleIllustratedPage()),
            darkTheme = dark, environmentRows = listOf("SDK API" to "35", "设备" to "示例预览"),
            memberPointsGained = 58, totalMemberPoints = 1280
        )
    }
    val previewActions = remember {
        object : IllustratedHomeActions {
            override fun refreshStatus() {}
            override fun requestPermission() {}
            override fun openLog(category: IllustratedLogCategory) {}
            override fun openUpdates() {}
            override fun openConfig() {}
            override fun openSettings() {}
        }
    }
    ThemeDeclarativePage(theme, homePage, previewState, previewActions, modifier.fillMaxSize())
}

@Composable
private fun BuiltInThemePreview(
    theme: ThemePackage,
    dark: Boolean,
    compact: Boolean,
    modifier: Modifier
) {
    val sample = remember { previewSampleIllustratedPage() }
    val scheme = MiuixTheme.colorScheme
    val isDark = dark || uiIsDark()
    val backend = backendForThemeId(theme.id)
    val previewGlass = remember(theme) {
        if (theme.id == THEME_ID_LIQUID_GLASS) {
            PreviewGlassVisual(GlassLevel.ENHANCED, GlassRefraction.MEDIUM)
        } else {
            PreviewGlassVisual(GlassLevel.OFF, GlassRefraction.MEDIUM)
        }
    }
    val glassLevel = previewGlass.level
    val accent = scheme.primary
    val backdropKey = if (theme.id == THEME_ID_LIQUID_GLASS) "backdrop" else "backdrop"
    val previewBackdropStyle = remember(theme, isDark, ThemePrefs.settingValueFor(theme, backdropKey)) {
        BackdropStyle.fromValue(ThemePrefs.settingValueFor(theme, backdropKey))
    }
    val backdropSpec = previewBackdropStyle.spec(isDark)
    val pageBackground = backdropSpec?.base ?: scheme.surface
    val backdrop = rememberLayerBackdrop(backgroundColor = pageBackground)
    val useBackdrop = backend == GlassRenderBackend.LEGACY_MIUIX &&
        glassLevel != GlassLevel.OFF && LiquidGlass.realGlassSupported
    val kyantBackdrop = if (backend == GlassRenderBackend.KYANT) {
        rememberKyantLayerBackdrop()
    } else null

    CompositionLocalProvider(
        LocalPreviewGlassVisual provides previewGlass,
        LocalGlassRenderBackend provides backend,
        LocalUiDarkMode provides isDark,
        LocalCardSurfaceOverride provides previewBackdropStyle.cardOverlay(isDark)
            .takeIf { it != Color.Unspecified },
        LocalKyantCardBackdrop provides kyantBackdrop,
        LocalLiquidGlassBackdrop provides if (useBackdrop) backdrop else null
    ) {
        Box(modifier.fillMaxSize().background(pageBackground)) {
            Box(
                Modifier
                    .fillMaxSize()
                    .then(
                        when {
                            kyantBackdrop != null -> Modifier.kyantLayerBackdrop(kyantBackdrop)
                            useBackdrop -> Modifier.layerBackdrop(backdrop)
                            else -> Modifier
                        }
                    )
                    .drawBehind {
                        if (backdropSpec != null) {
                            backdropSpec.draw(this)
                        } else if (glassLevel != GlassLevel.OFF && backend == GlassRenderBackend.LEGACY_MIUIX) {
                            drawPreviewGlassBands(isDark, accent)
                        }
                    }
            )
            Box(Modifier.fillMaxSize()) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .then(if (compact) Modifier else Modifier.statusBarsPadding())
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp)
                ) {
                    val statusColor = if (isDark) Color(0xFFA5D6A7) else Color(0xFF2E7D32)
                    val statusIcon = if (isDark) Color(0xFF81C784) else Color(0xFF2E7D32)
                    GlassCardColumn(
                        modifier = Modifier.fillMaxWidth(),
                        specular = true
                    ) {
                        Column(Modifier.fillMaxWidth().padding(16.dp)) {
                            Box(Modifier.fillMaxWidth()) {
                                Text(
                                    text = "芝麻粒-F",
                                    fontSize = 24.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = statusColor,
                                    modifier = Modifier.align(Alignment.CenterStart)
                                )
                                Text(
                                    text = "已激活",
                                    fontSize = 24.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = statusColor,
                                    modifier = Modifier.align(Alignment.CenterEnd)
                                )
                            }
                            Spacer(Modifier.height(12.dp))
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(
                                        text = "3.6.0",
                                        style = MiuixTheme.textStyles.body2,
                                        color = statusColor
                                    )
                                    Text(
                                        text = "API 102",
                                        style = MiuixTheme.textStyles.body2,
                                        color = statusColor
                                    )
                                }
                                Icon(
                                    imageVector = Icons.Filled.CheckCircle,
                                    contentDescription = null,
                                    tint = statusIcon,
                                    modifier = Modifier.padding(0.dp)
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    SmallTitle(text = "运行环境")
                    GlassCardColumn(modifier = Modifier.fillMaxWidth(), specular = true) {
                        PreviewStatusRow("SDK API", "35")
                        PreviewStatusRow("设备", "示例预览")
                        PreviewStatusRow("系统架构", "示例设备")
                        PreviewStatusRow("GitHub 构建校验", "通过")
                    }
                    Spacer(Modifier.height(16.dp))
                    SmallTitle(text = "数据统计")
                    GlassCardColumn(modifier = Modifier.fillMaxWidth(), specular = true) {
                        PreviewStatisticsTable(sample)
                    }
                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }
}

@Composable
private fun PreviewStatusRow(label: String, value: String) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MiuixTheme.textStyles.headline1,
            color = MiuixTheme.colorScheme.onBackground
        )
        Text(
            text = value,
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.primary
        )
    }
}

@Composable
private fun PreviewStatisticsTable(page: IllustratedStatPage) {
    val headers = listOf("今日", "本月", "今年")
    val rows = listOf(
        "收" to listOf(page.dayCollected, page.monthCollected, page.yearCollected),
        "帮" to listOf(page.dayHelped, page.monthHelped, page.yearHelped),
        "浇" to listOf(page.dayWatered, page.monthWatered, page.yearWatered),
        "贴收" to listOf(12, 48, 120),
        "贴送" to listOf(4, 18, 60),
        "被水" to listOf(page.dayWateredCount, page.monthWateredCount, page.yearWateredCount),
        "浇水" to listOf(page.dayWateringCount, page.monthWateringCount, page.yearWateringCount)
    )
    Column(Modifier.fillMaxWidth().padding(16.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Box(Modifier.weight(1f))
            headers.forEach { header ->
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Text(
                        text = header,
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.primary,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
        rows.forEach { (label, values) ->
            Row(
                Modifier.fillMaxWidth().padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.weight(1f)) {
                    Text(
                        text = label,
                        style = MiuixTheme.textStyles.headline1,
                        color = MiuixTheme.colorScheme.onBackground
                    )
                }
                values.forEach { value ->
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        Text(
                            text = value.toString(),
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onBackground
                        )
                    }
                }
            }
        }
    }
}

private fun DrawScope.drawPreviewGlassBands(dark: Boolean, accent: Color) {
    drawRect(
        Brush.verticalGradient(
            listOf(Color.White.copy(alpha = if (dark) 0.05f else 0.55f), Color.Transparent),
            startY = 0f,
            endY = size.height * 0.42f
        )
    )
    drawRect(
        Brush.verticalGradient(
            listOf(Color.Transparent, accent.copy(alpha = if (dark) 0.08f else 0.05f)),
            startY = size.height * 0.55f,
            endY = size.height
        )
    )
}
