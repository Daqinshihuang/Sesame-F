package io.github.daqinshihuang.sesame.ui.theme.layouts

import io.github.daqinshihuang.sesame.ui.miuix.*

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.os.Bundle
import android.os.Handler
import android.os.Looper

import io.github.daqinshihuang.sesame.data.AccountSwitchConfig
import io.github.daqinshihuang.sesame.ui.HostBridge
import io.github.daqinshihuang.sesame.ui.glass.GlassSupport
import androidx.core.content.ContextCompat
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Info
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.draw.clip
import androidx.compose.animation.core.Animatable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.backdrops.layerBackdrop as dockBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop as rememberDockBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import io.github.daqinshihuang.sesame.R
import io.github.daqinshihuang.sesame.data.Agreement
import io.github.daqinshihuang.sesame.data.AppConfig
import io.github.daqinshihuang.sesame.data.ConfigV2
import io.github.daqinshihuang.sesame.data.RunType
import android.os.SystemClock
import io.github.daqinshihuang.sesame.data.ViewAppInfo
import io.github.daqinshihuang.sesame.util.FileUtil
import io.github.daqinshihuang.sesame.util.GitHubApkVerifier
import io.github.daqinshihuang.sesame.util.GitHubUpdateChecker
import io.github.daqinshihuang.sesame.util.LanguageUtil
import io.github.daqinshihuang.sesame.util.Log
import io.github.daqinshihuang.sesame.util.PermissionUtil
import io.github.daqinshihuang.sesame.util.Statistics
import io.github.daqinshihuang.sesame.util.Statistics.DataType
import io.github.daqinshihuang.sesame.util.Statistics.TimeType
import io.github.daqinshihuang.sesame.util.ToastUtil
import io.github.daqinshihuang.sesame.ui.settings.ConfigDeletePolicy
import io.github.daqinshihuang.sesame.ui.settings.IconVisibilityPolicy
import io.github.daqinshihuang.sesame.ui.settings.MainSavePolicy
import io.github.daqinshihuang.sesame.ui.settings.NativeTabPolicy
import io.github.daqinshihuang.sesame.ui.settings.PermissionRefreshPolicy
import io.github.daqinshihuang.sesame.ui.settings.SettingsFunctionPolicy
import io.github.daqinshihuang.sesame.ui.settings.SystemSettingsPolicy
import kotlinx.coroutines.launch
import androidx.compose.ui.window.Dialog
import kotlin.math.roundToInt
import io.github.daqinshihuang.sesame.ui.theme.LocalHostThemeStyle
import io.github.daqinshihuang.sesame.ui.theme.ThemePrefs
import io.github.daqinshihuang.sesame.ui.theme.resolveThemePalette
import androidx.compose.material.icons.rounded.*

/** 全 App 共享的滑块模式状态：普通 Java 字段无法触发 Compose 重组，切换必须走这里。 */
private val sliderModeState = mutableStateOf(AppConfig.INSTANCE.sliderMode ?: true)
@Composable
internal fun NativeThemeScreen(activity: MiuixMainActivity, native: HomeStyle, selectedTab: Int, onTab: (Int) -> Unit) {
    val context = LocalContext.current

    val homeScroll = rememberScrollState()
    val configScroll = rememberScrollState()
    val settingsScroll = rememberScrollState()

    val openThemes = {
        val started = SettingsFunctionPolicy.safeStart(Runnable {
            context.startActivity(Intent(context, io.github.daqinshihuang.sesame.ui.miuix.MiuixThemeActivity::class.java))
        })
        if (!started) ToastUtil.show(context, SettingsFunctionPolicy.activityStartFailedText())
    }
    val activeTheme = ThemePrefs.activeTheme
    val themeName = activeTheme.name
    LaunchedEffect(activity.statisticsVersion) {
        activity.statisticsPages.forEachIndexed { index, page ->
            recordDay(activity, page.userId, snapshot(activity, index))
        }
    }
    val appDark = LocalHostThemeStyle.current?.dark ?: isAppInDarkMode(context)
    val lightPalette = remember(activeTheme) { resolveThemePalette(activeTheme.tokens, false) }
    val currentPalette = remember(activeTheme, appDark) { resolveThemePalette(activeTheme.tokens, appDark) }
    val colors = remember(native, appDark, currentPalette, lightPalette) {
        CrystalColors(
            dark = appDark || native == HomeStyle.SEA,
            primary = currentPalette.selectedGreen,
            style = native,
            palette = currentPalette,
            lightPrimary = if (appDark) lightPalette.selectedGreen else null
        )
    }
    CompositionLocalProvider(LocalHomeStyle provides native, LocalCrystal provides colors) {
    val style = CrystalTheme.colorScheme.style
    val wash = run {
        val top = currentPalette.backgroundTop
        val bottom = currentPalette.backgroundBottom
        when {
            top != null && bottom != null -> Brush.verticalGradient(listOf(top, bottom))
            appDark -> Aqua.wash(true)
            else -> style?.wash ?: Aqua.wash(CrystalTheme.colorScheme.dark)
        }
    }
    val hideDock = listOf("home", "logs", "config", "settings")[selectedTab] in activeTheme.navHideOn
    val floatingNav = io.github.daqinshihuang.sesame.ui.miuix.LiquidGlass.floatingNavEnabled
    // 底栏沉浸后内容会延伸到系统导航栏下方，滚动区域末尾补上导航栏高度，避免最后一行被按键永久遮住
    val navBarInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val pageBackground = CrystalTheme.colorScheme.surface

    // 底栏采样真实滚动内容（官方 layerBackdrop 录制）；底栏是内容层的兄弟节点，不会录进快照。
    val contentBackdrop = rememberDockBackdrop()
    val dockBottom = if (floatingNav) maxOf(14.dp, navBarInset) else navBarInset

    // 卡片不能消费自己所在的 LayerBackdrop（自采样会被官方跳过）；
    // 页面本身是纯色底，用独立采样层提供同样的真实模糊/折射采样源。
    val cardBackdrop = rememberLayerBackdrop()
    val useGlassBackdrop = packLevel != GlassLevel.OFF && LiquidGlass.supported

    CrystalScreen(
        containerColor = pageBackground,
        // 底部不再预留系统导航栏的高度：内容与页面底色一直铺到屏幕底部，
        // 三键导航栏透明悬浮在内容之上，滚动时内容从按键下方穿过。
        contentWindowInsets = WindowInsets.safeDrawing.only(
            WindowInsetsSides.Top + WindowInsetsSides.Horizontal
        )
    ) { padding ->
        CompositionLocalProvider(LocalLiquidGlassBackdrop provides cardBackdrop) {
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
                val dock = DockSize(maxWidth,maxHeight,floatingNav,androidx.compose.ui.platform.LocalDensity.current.fontScale)
                val dockClearance = if (hideDock) navBarInset + 16.dp else dock.height + dockBottom + 12.dp
                if (useGlassBackdrop) {
                    // 卡片不能采样自己所在的图层，之前 cardBackdrop 只带底色，
                    // 卡片实际「模糊的是一块纯色」，所以看起来永远是磨砂白卡。
                    // 这里单独铺一层可采样的底：页面底色 + 首页光带，让卡片也有真实背景可透。
                    Box(
                        Modifier
                            .fillMaxSize()
                            .layerBackdrop(cardBackdrop)
                            .drawBehind { drawRect(wash) }
                    ) {  }
                }
                Box(
                    Modifier
                        .fillMaxSize()
                        .then(
                            if (packLevel != GlassLevel.OFF) Modifier.dockBackdrop(contentBackdrop)
                            else Modifier.background(pageBackground)
                        )
                ) {
                    // 每个标签页都要在内容采样层内绘制底色，空日志页也保留玻璃环境光。
                    Box(Modifier.fillMaxSize().drawBehind { drawRect(wash) })

                    Box(Modifier.fillMaxSize().reveal(selectedTab to themeName)) {
                    ThemeSectionFontScale(listOf("home", "logs", "config", "settings")[selectedTab]) {
                    if (selectedTab == 1) {
                        // 日志 tab：直接全屏嵌入日志查看页（横向分类条 + 日志列表），
                        // 自管理滚动，不套外层 verticalScroll；embedded 模式不再重复预留状态栏
                        LogScreen(
                            activity, LogType.RUNTIME, embedded = true,
                            // 底部留出悬浮底栏高度，最后一行日志不被遮住；滚动时内容从底栏下方穿过
                            bottomInset = dockClearance
                        )
                    } else {
                        Column(
                            Modifier
                                .fillMaxSize()
                                .verticalScroll(when (selectedTab) {
                                    2 -> configScroll
                                    3 -> settingsScroll
                                    else -> homeScroll
                                })
                                .padding(horizontal = CrystalPalette.pad, vertical = CrystalPalette.gap)
                                // 悬浮底栏时留出高度，最后一项不会被永久遮住；
                                // 滚动过程中内容从底栏下方穿过，形成玻璃透视区
                                .padding(bottom = dockClearance)
                        ) {
                            when (selectedTab) {
                                0 -> HomeTab(activity,openThemes) { onTab(it) }
                                2 -> ConfigTab(activity)
                                3 -> SettingsTab(activity,openThemes,themeName)
                            }
                        }
                    }
                }

                }
                }
                // 两种布局共用原生液态导航，开关只决定悬浮间距和底部承托面。
                if (hideDock) ThemeManagerEscapeChip(
                    theme = activeTheme,
                    modifier = Modifier.align(Alignment.TopEnd).padding(12.dp)
                )
                if (!hideDock) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .then(if (floatingNav) Modifier else Modifier.background(
                        Aqua.surface(pageBackground.luminance() < .35f)))
                    .padding(bottom = dockBottom), contentAlignment = Alignment.Center) {
                    SesameLiquidDock(
                        backdrop = contentBackdrop,
                        size = dock,
                        selectedIndex = selectedTab,
                        onSelect = { tab ->
                            onTab(tab)
                            if (tab == 0) activity.refreshStatistics()
                        },
                        modifier = Modifier.padding(horizontal = dock.margin)
                            .widthIn(max = dock.maxWidth)
                    )
                }
            }
        }
    }
}
}
@Composable
fun HomeTab(activity: MiuixMainActivity, openThemes:()->Unit, selectTab: (Int) -> Unit) {
    val context = LocalContext.current
    val state = when (activity.uiRunType) {
        RunType.MODEL -> "已激活"
        RunType.PACKAGE -> "检测中"
        RunType.DISABLE -> "已关闭"
    }
    val pages = activity.statisticsPages
    NativeHome(activity,state,openThemes,selectTab)
    Spacer(Modifier.height(16.dp))
    var details by remember { mutableStateOf(false) }
    CardColumn { ArrowPreference(if(details) "收起详情" else "更多工具与数据统计","账号明细、使用指南与运行环境") { details = !details } }
    if (!details) return
    Spacer(Modifier.height(12.dp))
    CrystalGuideBanner { context.startActivity(Intent(context,MiuixUserGuideActivity::class.java)) }
    Spacer(Modifier.height(12.dp))
    CrystalServiceGrid(selectTab)
    SmallTitle(text = "数据统计")
    if (pages.isEmpty()) {
        CrystalEmpty("暂未读取到统计数据")
    } else {
        CardColumn(specular = true) { StatisticsTable(activity) }
    }
    SmallTitle(text = "运行环境")
    CardColumn(specular = true) {
        // 不再放「模块状态」「版本」两行：顶部状态卡 已经显示激活状态与版本，重复
        StatusRow("SDK API", Build.VERSION.SDK_INT.toString())
        StatusRow("设备", MiuixMainActivity.getDeviceDisplayName())
        StatusRow("系统架构", Build.SUPPORTED_ABIS?.firstOrNull() ?: "")
        val injection = activity.frameworkInjection
        val frameworkDisplay = if (injection.isNullOrBlank() || activity.frameworkName.contains(injection)) {
            activity.frameworkName
        } else {
            "${activity.frameworkName} $injection"
        }
        StatusRow(
            when (activity.frameworkRoot) {
                true -> "root"
                false -> "免root"
                null -> "框架"
            },
            frameworkDisplay
        )
    }
    Spacer(Modifier.height(CrystalPalette.gap))
}

@Composable
fun StatusRow(label: String, value: String, valueColor: Color? = null) {
    val scheme = CrystalTheme.colorScheme
    val icon = when (label) {
        "SDK API" -> Icons.Rounded.Code
        "设备" -> Icons.Rounded.Smartphone
        "系统架构" -> Icons.Rounded.Memory
        "GitHub 构建校验" -> Icons.Rounded.VerifiedUser
        else -> Icons.Rounded.Layers
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(30.dp).background(scheme.primary.copy(alpha = .10f), RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = scheme.primary, modifier = Modifier.size(17.dp))
        }
        Text(label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = scheme.onBackground,
            modifier = Modifier.padding(horizontal = 10.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
            Text(value, fontSize = 12.sp, fontWeight = FontWeight.Medium,
                color = valueColor ?: scheme.onSurfaceVariantSummary,
                textAlign = androidx.compose.ui.text.style.TextAlign.End)
        }
    }
}
/** 首页「数据统计」的一块：标签 + 该账号的数据；userId 为空表示全部账号合计 */
data class StatisticsPage(val userId: String?, val label: String, val statistics: Statistics)

@Composable
fun StatisticsTable(activity: MiuixMainActivity) {
    // 订阅 statisticsVersion：load / 广播刷新后自增,触发本表重组读取最新数据
    activity.statisticsVersion
    val pages = activity.statisticsPages
    if (pages.isEmpty()) {
        return
    }
    // 左右滑动切换账号，默认停在当前登录账号。
    // 循环滑动：页数取超大值、真实下标取模，滑到最后一页继续滑就回到第一页（两个方向都能一直滑）。
    // 起始页对齐到 0，并放在中间，使左右两侧都有足够页可滑。
    val initialPage = remember(pages.size) {
        val base = Int.MAX_VALUE / 2
        base - base % pages.size
    }
    val pagerState = rememberPagerState(initialPage = initialPage, pageCount = { Int.MAX_VALUE })
    // 登录账号变化时归位，同账号刷新数值保留手动翻页。
    LaunchedEffect(pages.map { it.userId }) {
        pagerState.scrollToPage(initialPage)
    }
    val current = pagerState.currentPage % pages.size
    Column(
        Modifier
            .fillMaxWidth()
            // 左右补 16dp：卡片( CardColumn )自带的 16dp 之外，再补上行内边距，
            // 让表格文字与「模块状态」那些行的标签左边界对齐（都是 48dp），否则整块会贴着卡片边缘更靠左
            // 上下补 16dp：卡片本身不带内边距（各部分自备留白），不补的话表头会贴住卡片上边缘
            .padding(horizontal = CrystalPalette.pad, vertical = 16.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = pages[current].label,
                style = CrystalTheme.textStyles.headline1,
                color = CrystalTheme.colorScheme.primary,
                modifier = Modifier.weight(1f),
                maxLines = 2,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
            )
            Spacer(Modifier.width(8.dp))
            if (pages.size > 1) {
                // 明示这一块可以左右滑动，否则用户不知道还有别的账号
                Text(
                    text = "${current + 1}/${pages.size}  左右滑动",
                    style = CrystalTheme.textStyles.body2,
                    color = CrystalTheme.colorScheme.onSurfaceVariantSummary
                )
            }
        }
        HorizontalPager(state = pagerState, modifier = Modifier.fillMaxWidth()) { page ->
            StatisticsGrid(pages[page % pages.size].statistics)
        }
    }
}

/** 单个账号（或合计）的统计表：行=项目、列=今日/本月/今年 */
@Composable
private fun StatisticsGrid(statistics: Statistics) {
    val rows: List<Pair<String, (TimeType) -> Int>> = listOf(
        "收" to { t -> statistics.dataOf(t, DataType.COLLECTED) },
        "帮" to { t -> statistics.dataOf(t, DataType.HELPED) },
        "浇" to { t -> statistics.dataOf(t, DataType.WATERED) },
        "被水" to { t -> statistics.dataOf(t, DataType.WATEREDCOUNT) },
        "浇水" to { t -> statistics.dataOf(t, DataType.WATERINGCOUNT) }
    )
    val columns = listOf(TimeType.DAY, TimeType.MONTH, TimeType.YEAR)
    val headers = listOf("今日", "本月", "今年")

    val scheme = CrystalTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Row(Modifier.fillMaxWidth().background(scheme.primary.copy(alpha = .10f), RoundedCornerShape(12.dp))
            .padding(vertical = 9.dp)) {
            (listOf("项目") + headers).forEach { header ->
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Text(header, fontSize = 13.sp, color = scheme.primary, fontWeight = FontWeight.Bold)
                }
            }
        }
        rows.forEachIndexed { index, (label, valueOf) ->
            Row(Modifier.fillMaxWidth().background(if (index % 2 == 1) scheme.primary.copy(alpha = .045f)
                else Color.Transparent, RoundedCornerShape(10.dp)).padding(vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Text(label, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = scheme.onSurfaceVariantSummary)
                }
                columns.forEach { period ->
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        Text(valueOf(period).toString(), fontSize = 14.sp,
                            fontWeight = if (period == TimeType.DAY) FontWeight.Bold else FontWeight.Medium,
                            color = if (period == TimeType.DAY) scheme.primary else scheme.onBackground)
                    }
                }
            }
        }
    }
}

@Composable

fun LogRetentionSettings(onReloadConfig: () -> Unit) {
    val context = LocalContext.current
    SmallTitle(text = "留存")
    CardColumn {
        var keepDays by remember {
            mutableFloatStateOf((AppConfig.INSTANCE.logKeepDays ?: 3).coerceIn(1, 30).toFloat())
        }
        SliderModePreference(
            title = "保留天数",
            summary = "超过 ${keepDays.roundToInt()} 天的日志会自动清理",
            value = keepDays,
            valueRange = 1f..30f,
            onValueChange = { keepDays = it },
            onValueChangeFinished = {
                val value = SystemSettingsPolicy.clampKeepDays(keepDays.roundToInt())
                keepDays = value.toFloat()
                val previous = AppConfig.INSTANCE.logKeepDays ?: SystemSettingsPolicy.DEFAULT_LOG_KEEP_DAYS
                if (SystemSettingsPolicy.shouldPersist(previous, value)) {
                    AppConfig.INSTANCE.logKeepDays = value
                    if (saveAppConfigOrToast(context)) {
                        onReloadConfig()
                    } else {
                        AppConfig.INSTANCE.logKeepDays = previous
                        keepDays = SystemSettingsPolicy.clampKeepDays(previous).toFloat()
                    }
                }
            }
        )
        var maxEntries by remember {
            mutableFloatStateOf((AppConfig.INSTANCE.logMaxEntries ?: 500).coerceIn(50, 10000).toFloat())
        }
        SliderModePreference(
            title = "显示条数",
            summary = "更改后重新打开日志生效",
            value = maxEntries,
            valueRange = 50f..10000f,
            onValueChange = { maxEntries = it },
            onValueChangeFinished = {
                val value = SystemSettingsPolicy.clampMaxEntries(maxEntries.roundToInt())
                maxEntries = value.toFloat()
                val previous = AppConfig.INSTANCE.logMaxEntries ?: SystemSettingsPolicy.DEFAULT_LOG_MAX_ENTRIES
                if (SystemSettingsPolicy.shouldPersist(previous, value)) {
                    AppConfig.INSTANCE.logMaxEntries = value
                    if (saveAppConfigOrToast(context)) {
                        onReloadConfig()
                    } else {
                        AppConfig.INSTANCE.logMaxEntries = previous
                        maxEntries = SystemSettingsPolicy.clampMaxEntries(previous).toFloat()
                    }
                }
            }
        )

        var blacklistReset by remember {
            mutableStateOf(AppConfig.INSTANCE.blacklistResetEnabled ?: false)
        }
        SwitchPreference(
            title = "黑名单重置",
            summary = "自动取消勾选所有黑名单（按时间00:00时执行）",
            checked = blacklistReset,
            onCheckedChange = { enabled ->
                val previous = AppConfig.INSTANCE.blacklistResetEnabled ?: false
                val previousNext = AppConfig.INSTANCE.blacklistResetNextAt ?: 0L
                AppConfig.INSTANCE.blacklistResetEnabled = enabled
                if (enabled) {
                    AppConfig.INSTANCE.scheduleBlacklistResetFromNow()
                }
                if (saveAppConfigOrToast(context)) {
                    blacklistReset = enabled
                    onReloadConfig()
                } else {
                    // 保存失败回滚开关与调度时间，界面与磁盘保持一致
                    AppConfig.INSTANCE.blacklistResetEnabled = previous
                    AppConfig.INSTANCE.blacklistResetNextAt = previousNext
                }
            }
        )
        if (blacklistReset) {
            var resetDays by remember {
                mutableFloatStateOf(SettingsFunctionPolicy.clampDays(AppConfig.INSTANCE.blacklistResetDays ?: 1).toFloat())
            }
            SliderModePreference(
                title = "黑名单周期",
                summary = "到达所选周期后的 00:00 执行",
                value = resetDays,
                valueRange = 1f..30f,
                onValueChange = { resetDays = it },
                onValueChangeFinished = {
                    val value = SettingsFunctionPolicy.clampDays(resetDays.roundToInt())
                    resetDays = value.toFloat()
                    val previous = AppConfig.INSTANCE.blacklistResetDays ?: SystemSettingsPolicy.DEFAULT_RESET_DAYS
                    if (SystemSettingsPolicy.shouldPersist(previous, value)) {
                        val previousNext = AppConfig.INSTANCE.blacklistResetNextAt ?: 0L
                        AppConfig.INSTANCE.blacklistResetDays = value
                        AppConfig.INSTANCE.scheduleBlacklistResetFromNow()
                        if (saveAppConfigOrToast(context)) {
                            onReloadConfig()
                        } else {
                            AppConfig.INSTANCE.blacklistResetDays = previous
                            AppConfig.INSTANCE.blacklistResetNextAt = previousNext
                            resetDays = SettingsFunctionPolicy.clampDays(previous).toFloat()
                        }
                    }
                }
            )
        }
    }
    Spacer(Modifier.height(16.dp))
}

/**
 * 独立「日志开关」页：设置-功能-日志开关进入。
 * 与日志页共享同一份配置，改完立即广播宿主重载。
@Composable
fun LogSwitchRow(
    title: String,
    checked: Boolean,
    onClick: () -> Unit,
    summary: String? = null,
    onCheckedChange: (Boolean) -> Unit
) {
    Box(Modifier.fillMaxWidth()) {
        SwitchPreference(
            title = title,
            summary = summary,
            checked = checked,
            onCheckedChange = onCheckedChange,
            // 覆写库默认的 16dp 上下内边距，尽量贴近日志页原来的行距（左右仍是 16dp，与设置页一致）
            insideMargin = PaddingValues(horizontal = CrystalPalette.pad, vertical = CrystalPalette.gap)
        )
        // 库的 preference 行自带 clickable/ripple，会把触摸吞掉（实测套在外层的 clickable 收不到事件），
        // 所以压在它**上层**盖一层透明可点区域：只盖标题侧，右侧给开关留出 72dp，
        // 这样"点标题进日志、点开关只切开关"
        Box(
            Modifier
                .matchParentSize()
                .padding(end = 72.dp)
                .clickable(onClick = onClick)
                // 这层盖在库的 SwitchPreference 之上，miuix 0.9.4 的 semantics 合并会把下层的行标题吞掉
                // （无障碍树里读不到「森林记录」等标题），这里把标题补回语义
                .semantics { contentDescription = title }
        )
    }
}

/** 打开日志查看器(显示指定日志类型的全部条目) */
 */
@Composable
internal fun SwipeRevealRow(
    rowKey: String,
    revealedKey: String?,
    onRevealChange: (String?) -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val actionWidth = 88.dp
    val actionWidthPx = with(LocalDensity.current) { actionWidth.toPx() }
    val offsetX = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val revealed = revealedKey == rowKey

    LaunchedEffect(revealed) {
        offsetX.animateTo(if (revealed) -actionWidthPx else 0f, tween(180))
    }

    Box(
        modifier
            .fillMaxWidth()
            .clipToBounds()
    ) {
        // 底层：删除操作区。只有开始左滑后才组合出来——miuix 的 preference 行本身不画背景，
        // 常驻的话会从卡片底色里透出来，看起来像「没滑动就展开」
        if (offsetX.value < -0.5f) {
            Row(
                Modifier.matchParentSize(),
                horizontalArrangement = Arrangement.End
            ) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .width(actionWidth)
                        .background(CrystalTheme.colorScheme.error)
                        .clickable {
                            onRevealChange(null)
                            onDelete()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text("删除", color = Color.White)
                }
            }
        }
        // 上层：行内容，跟着手指平移
        Box(
            Modifier
                .offset { IntOffset(offsetX.value.roundToInt(), 0) }
                .pointerInput(rowKey) {
                    detectHorizontalDragGestures(
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            scope.launch {
                                offsetX.snapTo((offsetX.value + dragAmount).coerceIn(-actionWidthPx, 0f))
                            }
                        },
                        onDragEnd = {
                            val shouldReveal = offsetX.value <= -actionWidthPx / 2f
                            onRevealChange(if (shouldReveal) rowKey else null)
                            scope.launch {
                                offsetX.animateTo(if (shouldReveal) -actionWidthPx else 0f, tween(180))
                            }
                        },
                        onDragCancel = {
                            val shouldReveal = offsetX.value <= -actionWidthPx / 2f
                            onRevealChange(if (shouldReveal) rowKey else null)
                            scope.launch {
                                offsetX.animateTo(if (shouldReveal) -actionWidthPx else 0f, tween(180))
                            }
                        }
                    )
                }
        ) {
            content()
        }
    }
}
@Composable
fun ConfigTab(activity: MiuixMainActivity) {
    val context = LocalContext.current
    // 删除账号后自增，触发重新扫描账号目录
    var refreshKey by remember { mutableIntStateOf(0) }
    val display = remember(context) { AccountDisplaySettings(context) }
    val rows = remember(refreshKey, activity.permissionRefreshKey) { configAccountRows() }
    val primary = rows.firstOrNull { it.first != null && it.first == display.visiblePrimaryUid }
    val items = rows.map { (uid, title, summary) ->
        Triple(uid, title, if (uid == null || summary == null) summary else
            NativeTabPolicy.displaySummary(summary, display.showNumber, uid, primary?.first))
    }
    if (display.editing) AccountDisplayDialog(display, items)

    // 删除确认：只有点了左滑露出的「删除」才弹，避免误触不可恢复操作
    var pendingDelete by remember { mutableStateOf<Triple<String, String, String?>?>(null) }
    // 同一时间只允许展开一行
    var revealedUid by remember { mutableStateOf<String?>(null) }

    CrystalHeader("配置", NativeTabPolicy.accountCountLabel(items.size - 1), Icons.Rounded.Tune)
    SmallTitle("支付宝", items.size-1, Icons.Rounded.AccountBalanceWallet)
    CardColumn {
        ArrowPreference(
            title = "账号设置",
            summary = (if (display.showNumber) "显示编号" else "隐藏编号") +
                when {
                    !display.showRoles -> " · 隐藏主号和小号"
                    primary == null -> " · 待选择主号"
                    else -> " · 主号：${primary.second}"
                },
            onClick = { display.editing = true }
        )
        // 全局配置：只存「在这里改过」的字段，账号开启「使用全局配置」后按「账号为底 + 全局覆盖」生效
        ArrowPreference(
            title = "全局配置",
            summary = "所有模块共用一份，账号切到全局模式时生效",
            onClick = {
                context.startActivity(
                    Intent(context, MiuixSettingsActivity::class.java)
                        .putExtra("userId", ConfigV2.GLOBAL_USER_ID)
                )
            }
        )
        items.forEach { (userId, title, summary) ->
            val openSettings = {
                val intent = Intent(context, MiuixSettingsActivity::class.java)
                if (userId != null) intent.putExtra("userId", userId)
                context.startActivity(intent)
            }
            if (userId == null) {
                // 「默认」不是账号，只提供进入配置
                ArrowPreference(title = title, summary = summary, onClick = openSettings)
            } else {
                SwipeRevealRow(
                    rowKey = userId,
                    revealedKey = revealedUid,
                    onRevealChange = { revealedUid = it },
                    onDelete = {
                        revealedUid = null
                        // 宿主运行中它的注入进程会持续写账号目录，删完立刻被重建，所以直接拒绝
                        if (FileUtil.isHostRunning()) {
                            ToastUtil.show(context, NativeTabPolicy.hostRunningHint())
                        } else {
                            pendingDelete = Triple(userId, title, summary)
                        }
                    }
                ) {
                    ArrowPreference(title = title, summary = summary, onClick = openSettings)
                }
            }
        }
    }

    pendingDelete?.let { target ->
        val uid = target.first
        val deleteLabel = NativeTabPolicy.deleteDisplay(target.second, target.third)
        ConfirmDialog(
            title = NativeTabPolicy.deleteTitle(),
            text = NativeTabPolicy.deleteConfirmText(deleteLabel),
            onConfirm = {
                pendingDelete = null
                revealedUid = null
                // 删除账号时连带清理只认 uid 的附属记录，避免下次登录自动套用旧全局模式 / 旧切号顺序 / 旧定时任务
                if (ConfigDeletePolicy.shouldClearGlobalMode(uid)) {
                    AppConfig.setGlobalConfigMode(uid, false)
                }
                val accounts = AccountSwitchConfig.getAccountSwitchAccounts()
                val remainingAccounts = accounts.filterNot { it.uid == uid }
                if (remainingAccounts.size != accounts.size) {
                    AccountSwitchConfig.setAccountSwitchAccounts(remainingAccounts)
                }
                val schedules = AccountSwitchConfig.getAccountTaskSchedules()
                val remainingSchedules = schedules.filterNot { it.uid == uid }
                if (remainingSchedules.size != schedules.size) {
                    AccountSwitchConfig.setAccountTaskSchedules(remainingSchedules)
                }
                val deleted = FileUtil.deleteAccount(uid)
                if (deleted && display.primaryUid == uid) display.choosePrimary(null)
                // 只有当前加载的就是这个账号时才卸载，避免把别的账号配置一起卸掉
                if (ConfigDeletePolicy.shouldUnload(ConfigV2.getCurrentUserId(), uid)) {
                    ConfigV2.unload()
                }
                refreshKey++
                ToastUtil.show(
                    context,
                    if (deleted) NativeTabPolicy.deleteSuccessText(target.second)
                    else NativeTabPolicy.deleteFailedText()
                )
            },
            onDismiss = { pendingDelete = null }
        )
    }
    Spacer(Modifier.height(16.dp))

    // 功能：全局配置（不分账号），与上面的「按账号配置」并列放在配置页更合理
    SmallTitle("账号工具")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        AccountTool("多号切换","切号顺序与常驻",Icons.Rounded.Group,0) { context.startActivity(Intent(context, MiuixAccountSwitchActivity::class.java)) }
        AccountTool("定时任务","按账号设置",Icons.Rounded.Schedule,1) { context.startActivity(Intent(context, MiuixTaskScheduleActivity::class.java)) }
    }
    SmallTitle("功能")
    CardColumn {
        // 滑块模式只影响模块 App 的数值输入方式；共享状态让所有已打开页面立即重组，无需重启。
        BooleanSwitch("滑块模式", sliderModeState.value, summary = "关闭后使用窗口输入数值") {
            AppConfig.INSTANCE.sliderMode = it
            saveAppConfigOrToast(context)
            sliderModeState.value = it
        }
        // 这几项原先是「按账号」存在账号配置里，现改为全局配置 AppConfig（模块级，不分账号）
        var newRpc by remember { mutableStateOf(AppConfig.INSTANCE.newRpc ?: true) }
        BooleanSwitch("最新接口", newRpc, summary = "最低支持 v10.3.96.8100") {
            AppConfig.INSTANCE.newRpc = it
            saveAppConfigOrToast(context)
            newRpc = it
            // 换接口要重挂 RPC bridge，必须让注入进程整体重启（只重载配置不够）
            activity.broadcastRestart()
        }
        var showToast by remember { mutableStateOf(AppConfig.INSTANCE.showToast ?: true) }
        BooleanSwitch("气泡提示", showToast) {
            AppConfig.INSTANCE.showToast = it
            saveAppConfigOrToast(context)
            showToast = it
            activity.broadcastReloadConfig()
        }
        val initialToastOffset = remember { AppConfig.INSTANCE.toastOffsetY ?: 0 }
        var toastOffsetY by remember { mutableFloatStateOf(initialToastOffset.toFloat()) }
        val toastOffsetRange = remember {
            minOf(-1000, initialToastOffset).toFloat()..maxOf(1000, initialToastOffset).toFloat()
        }
        SliderModePreference(
            title = "纵向偏移",
            summary = "正数向下，负数向上",
            value = toastOffsetY,
            valueRange = toastOffsetRange,
            valueText = "${toastOffsetY.roundToInt()} px",
            onValueChange = { toastOffsetY = it },
            onValueChangeFinished = {
                val value = toastOffsetY.roundToInt()
                toastOffsetY = value.toFloat()
                AppConfig.INSTANCE.toastOffsetY = value
                saveAppConfigOrToast(context)
                activity.broadcastReloadConfig()
            }
        )
        var enableOnGoing by remember { mutableStateOf(AppConfig.INSTANCE.enableOnGoing ?: false) }
        BooleanSwitch("开启状态栏禁删", enableOnGoing) {
            AppConfig.INSTANCE.enableOnGoing = it
            saveAppConfigOrToast(context)
            enableOnGoing = it
            activity.broadcastReloadConfig()
        }
        var closeCaptchaDialog by remember { mutableStateOf(AppConfig.INSTANCE.closeCaptchaDialog ?: true) }
        BooleanSwitch("屏蔽部分弹窗", closeCaptchaDialog) {
            AppConfig.INSTANCE.closeCaptchaDialog = it
            saveAppConfigOrToast(context)
            closeCaptchaDialog = it
            activity.broadcastReloadConfig()
        }
        var gameAutoCapture by remember { mutableStateOf(AppConfig.INSTANCE.gameAutoCapture ?: true) }
        var gameCaptureActive by remember { mutableStateOf(AppConfig.INSTANCE.gameCaptureActive ?: false) }
        BooleanSwitch(
            "开启抓包（含小程序数据）", gameAutoCapture,
            summary = "允许手动监控小程序/小游戏网络请求；不开放 PC 调试"
        ) {
            gameAutoCapture = it
            AppConfig.INSTANCE.gameAutoCapture = it
            if (!it) {
                gameCaptureActive = false
                AppConfig.INSTANCE.gameCaptureActive = false
            }
            saveAppConfigOrToast(context)
            activity.broadcastReloadConfig()
        }
        BooleanSwitch(
            "抓包重点监控（手动开始/停止）", gameCaptureActive,
            summary = if (gameAutoCapture) "开始后到支付宝操作目标小程序，报文写入「抓包」分类；停止后立即断记"
            else "请先开启上方的小程序抓包"
        ) {
            if (it && !gameAutoCapture) {
                ToastUtil.show(context, "请先开启小程序抓包")
                return@BooleanSwitch
            }
            gameCaptureActive = it
            AppConfig.INSTANCE.gameCaptureActive = it
            saveAppConfigOrToast(context)
            activity.broadcastReloadConfig()
            if (it && !HostBridge.isPaired(context)) {
                ToastUtil.show(context, "监控已开启，打开支付宝后生效")
            }
        }
    }
}

@Composable
fun SettingsTab(activity: MiuixMainActivity, openThemes: () -> Unit, themeName: String) {
    val context = LocalContext.current

    CrystalHeader("设置", "芝麻粒-F · ${ViewAppInfo.getAppVersion()}", Icons.Rounded.Settings)
    CardColumn { ArrowPreference("主题管理", "当前 · $themeName", openThemes) }
    Spacer(Modifier.height(12.dp))
    CrystalServiceGrid()
    // 日志留存（原「日志设置」）紧跟在功能卡片下方
    LogRetentionSettings { activity.broadcastReloadConfig() }

    SmallTitle(text = "系统")
    CardColumn {
        // 文件权限：常驻显示当前授权状态，未授权时点击直接跳到系统授权页
        val hasFilePerm = remember(activity.permissionRefreshKey) {
            try {
                SystemSettingsPolicy.filePermissionGranted(PermissionUtil.checkFilePermissions(context))
            } catch (e: Exception) {
                // 读取异常时保守按未授权处理，避免陈旧缓存被当成已授权
                SystemSettingsPolicy.filePermissionGranted(null)
            }
        }
        ArrowPreference(
            title = "文件权限",
            summary = PermissionRefreshPolicy.fileSummary(hasFilePerm),
            onClick = {
                if (hasFilePerm) {
                    ToastUtil.show(context, PermissionRefreshPolicy.grantedToast())
                } else {
                    try {
                        if (PermissionUtil.checkOrRequestFilePermissions(activity)) {
                            // 系统里实际已授权但页面缓存还是旧值：立刻刷新摘要
                            activity.permissionRefreshKey++
                        } else {
                            activity.hasRequestedPermission = true
                        }
                    } catch (e: Exception) {
                        ToastUtil.show(context, PermissionRefreshPolicy.requestFailedToast())
                    }
                }
            }
        )
        var iconHidden by remember { mutableStateOf(activity.isIconHidden()) }
        var pendingIconHidden by remember { mutableStateOf<Boolean?>(null) }
        BooleanSwitch("隐藏图标", iconHidden) { target ->
            if (IconVisibilityPolicy.isValidTarget(iconHidden, target)) pendingIconHidden = target
        }
        pendingIconHidden?.let { target ->
            ConfirmDialog(
                title = IconVisibilityPolicy.confirmTitle(target),
                text = IconVisibilityPolicy.confirmText(target),
                confirmText = if (target) "隐藏" else "恢复",
                onConfirm = {
                    pendingIconHidden = null
                    val ok = activity.setIconHidden(target)
                    iconHidden = activity.isIconHidden()
                    ToastUtil.show(context, if (ok) IconVisibilityPolicy.resultText(target) else IconVisibilityPolicy.failText())
                },
                onDismiss = { pendingIconHidden = null }
            )
        }
        var followSystem by remember { mutableStateOf(readUiFollowSystem(activity)) }
        var darkMode by remember { mutableStateOf(readUiDarkMode(activity)) }
        BooleanSwitch("深色模式", darkMode) {
            // 手动切换深色模式时退出「跟随系统」，否则开关看起来没有效果
            val saved = saveUiMode(activity, darkMode = it, followSystem = false)
            if (!saved) ToastUtil.show(context, SystemSettingsPolicy.uiModeSaveFailedText())
            darkMode = it
            followSystem = false
            if (SettingsFunctionPolicy.isActivityAlive(activity.isFinishing, activity.isDestroyed)) {
                activity.window.decorView.post {
                    runCatching { activity.recreate() }
                }
            }
        }
        var logViewByRun by remember { mutableStateOf(AppConfig.INSTANCE.logViewByRun ?: false) }
        BooleanSwitch("日志查看切换", logViewByRun) {
            AppConfig.INSTANCE.logViewByRun = it
            if (saveAppConfigOrToast(context)) {
                logViewByRun = it
            } else {
                // 写盘失败回滚内存值，开关保持原状态，避免界面与磁盘不一致
                AppConfig.INSTANCE.logViewByRun = !it
            }
        }
        BooleanSwitch("跟随系统设置", followSystem) {
            val saved = saveUiMode(activity, followSystem = it)
            if (!saved) ToastUtil.show(context, SystemSettingsPolicy.uiModeSaveFailedText())
            followSystem = it
            if (SettingsFunctionPolicy.isActivityAlive(activity.isFinishing, activity.isDestroyed)) {
                activity.window.decorView.post {
                    runCatching { activity.recreate() }
                }
            }
        }
        var keepWifiOnWake by remember { mutableStateOf(AppConfig.INSTANCE.keepWifiOnWake ?: true) }
        BooleanSwitch("定时唤醒时保持 WiFi 连接", keepWifiOnWake) {
            AppConfig.INSTANCE.keepWifiOnWake = it
            if (saveAppConfigOrToast(context)) {
                keepWifiOnWake = it
            } else {
                AppConfig.INSTANCE.keepWifiOnWake = !it
            }
        }
        var batteryPerm by remember { mutableStateOf(AppConfig.INSTANCE.batteryPerm ?: true) }
        BooleanSwitch("申请支付宝后台权限", batteryPerm) {
            AppConfig.INSTANCE.batteryPerm = it
            if (saveAppConfigOrToast(context)) {
                batteryPerm = it
            } else {
                AppConfig.INSTANCE.batteryPerm = !it
            }
        }
        if (batteryPerm) {
            val hasPerm = remember(activity.permissionRefreshKey) {
                try {
                    val pm = context.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
                    pm?.isIgnoringBatteryOptimizations("com.eg.android.AlipayGphone") == true
                } catch (e: Exception) {
                    false
                }
            }
            if (PermissionRefreshPolicy.shouldShowBatteryRequest(batteryPerm, hasPerm)) {
                ArrowPreference(
                    title = "立即申请权限",
                    summary = "有 root 时直接加入白名单，否则打开系统授权页",
                    onClick = {
                        val targetPackage = "com.eg.android.AlipayGphone"
                        if (!SystemSettingsPolicy.isValidPackage(targetPackage)) {
                            ToastUtil.show(context, SystemSettingsPolicy.batteryRequestFailedText())
                        } else {
                            // root 通道要等 su 授权与命令结束，不能压在 UI 线程；
                            // 拿到白名单就不再弹系统页，拿不到才退回原来的授权页
                            Thread({
                                val granted = io.github.daqinshihuang.sesame.util.DozeWhitelist
                                    .grantWithRoot(context, targetPackage)
                                Handler(Looper.getMainLooper()).post {
                                    if (granted) {
                                        activity.permissionRefreshKey++
                                        ToastUtil.show(context,
                                            io.github.daqinshihuang.sesame.ui.settings.DozeWhitelistPolicy
                                                .rootSuccessText())
                                    } else {
                                        try {
                                            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                                                flags = Intent.FLAG_ACTIVITY_NEW_TASK
                                                data = Uri.parse("package:" + targetPackage)
                                            }
                                            context.startActivity(intent)
                                        } catch (e: Exception) {
                                            ToastUtil.show(context, SystemSettingsPolicy.batteryRequestFailedText())
                                        }
                                    }
                                }
                            }, "Sesame-DozeWhitelist").start()
                        }
                    }
                )
            }
        }
        var wakeScreenOnNetworkFail by remember { mutableStateOf(AppConfig.INSTANCE.wakeScreenOnNetworkFail ?: false) }
        BooleanSwitch("网络失败时点亮屏幕", wakeScreenOnNetworkFail, "夜间深度睡眠下亮屏可打断深度休眠，给网络重连一个机会") {
            AppConfig.INSTANCE.wakeScreenOnNetworkFail = it
            if (saveAppConfigOrToast(context)) {
                wakeScreenOnNetworkFail = it
            } else {
                AppConfig.INSTANCE.wakeScreenOnNetworkFail = !it
            }
        }
        var keepAliveForeground by remember { mutableStateOf(AppConfig.INSTANCE.keepAliveForeground ?: false) }
        BooleanSwitch("进程常驻", keepAliveForeground, "留一条常驻通知；模块 App 活着时存活巡检与秒杀唤醒更可靠（默认关闭）") {
            AppConfig.INSTANCE.keepAliveForeground = it
            if (saveAppConfigOrToast(context)) {
                keepAliveForeground = it
                io.github.daqinshihuang.sesame.ui.KeepAliveService.apply(context)
            } else {
                AppConfig.INSTANCE.keepAliveForeground = !it
            }
        }
        var seckillAlarmClock by remember { mutableStateOf(AppConfig.INSTANCE.seckillAlarmClock ?: false) }
        BooleanSwitch("秒杀唤醒", seckillAlarmClock, "用系统闹钟强唤醒，深度休眠下更准；开启后状态栏会显示闹钟图标（默认关闭）") {
            AppConfig.INSTANCE.seckillAlarmClock = it
            if (saveAppConfigOrToast(context)) {
                seckillAlarmClock = it
                // 立即重排：开关改了不该等到下次进页面才生效
                io.github.daqinshihuang.sesame.ui.SecKillWake.rescheduleFromConfig(context)
            } else {
                AppConfig.INSTANCE.seckillAlarmClock = !it
            }
        }
        var jankTrace by remember { mutableStateOf(AppConfig.INSTANCE.jankTrace ?: false) }
        BooleanSwitch("卡顿归因", jankTrace, "排查用：记录宿主主线程 >200ms 掉帧与当时后台动作，平时保持关闭") {
            AppConfig.INSTANCE.jankTrace = it
            if (saveAppConfigOrToast(context)) {
                jankTrace = it
                // 归因开关要在宿主进程即时启停，不能等下次重启支付宝
                activity.broadcastReloadConfig()
            } else {
                AppConfig.INSTANCE.jankTrace = !it
            }
        }
    }
    Spacer(Modifier.height(16.dp))

    SmallTitle(text = "关于")
    CardColumn {
        ArrowPreference(
            title = "关于应用",
            onClick = {
                val started = SettingsFunctionPolicy.safeStart(Runnable {
                    context.startActivity(Intent(context, MiuixAboutActivity::class.java))
                })
                if (!started) ToastUtil.show(context, SettingsFunctionPolicy.activityStartFailedText())
            }
        )
    }
    Spacer(Modifier.height(16.dp))

}

@Composable
fun SliderModePreference(
    title: String,
    summary: String? = null,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    valueText: String? = null,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit
) {
    var expanded by remember(title) { mutableStateOf(false) }
    var text by remember(title) { mutableStateOf(value.roundToInt().toString()) }
    val toggleInput = {
        text = value.roundToInt().toString()
        expanded = !expanded
    }
    if (sliderModeState.value) {
        CrystalSlider(
            title = title,
            summary = summary,
            value = value,
            valueRange = valueRange,
            valueText = valueText,
            onClick = toggleInput,
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished
        )
    } else {
        val displaySummary = listOfNotNull(valueText, summary).joinToString(" · ")
        ArrowPreference(
            title = title,
            summary = displaySummary.ifBlank { "点击输入数值" },
            onClick = toggleInput
        )
    }
    if (expanded) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = CrystalPalette.pad, vertical = CrystalPalette.gap)) {
            CrystalInput(
                value = text,
                onValueChange = { input ->
                    val allowNegative = valueRange.start < 0f
                    val filtered = input.filterIndexed { index, c ->
                        c.isDigit() || (c == '-' && index == 0 && allowNegative)
                    }
                    text = filtered
                    filtered.toIntOrNull()?.let { parsed ->
                        val value = parsed.coerceIn(
                            valueRange.start.roundToInt(),
                            valueRange.endInclusive.roundToInt()
                        )
                        onValueChange(value.toFloat())
                        onValueChangeFinished()
                    }
                },
                label = "",
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
fun BooleanSwitch(title: String, checked: Boolean, summary: String? = null, onCheckedChange: (Boolean) -> Unit) {
    SwitchPreference(
        title = title,
        summary = summary,
        checked = checked,
        onCheckedChange = onCheckedChange
    )
}

@Composable
fun CardColumn(
    modifier: Modifier = Modifier,
    showShadow: Boolean = true,
    /** 叠加底栏胶囊同款浅亮玻璃面；目前只在首页试点 */
    specular: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    // 统一走液态玻璃容器：玻璃开关在此读取一次，全 App 卡片同状态；
    // 关闭或设备不支持时，内部自动降级为普通半透明圆角卡片。
    GlassCardColumn(
        modifier = modifier,
        showShadow = showShadow,
        specular = specular,
        content = content
    )
}

/** 原生主题页设置项统一保存入口：写盘失败时提示，不再静默忽略返回值 */
private fun saveAppConfigOrToast(context: Context, item: String? = null): Boolean {
    val saved = AppConfig.save()
    if (!saved) ToastUtil.show(context, MainSavePolicy.failureToast(item))
    return saved
}
