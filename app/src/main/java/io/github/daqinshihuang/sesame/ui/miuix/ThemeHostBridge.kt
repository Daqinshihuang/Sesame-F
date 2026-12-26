package io.github.daqinshihuang.sesame.ui.miuix

import android.content.Intent
import android.os.Build
import androidx.compose.runtime.Composable
import io.github.daqinshihuang.sesame.ui.theme.resolveThemePalette
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowCompat
import io.github.daqinshihuang.sesame.BuildConfig
import io.github.daqinshihuang.sesame.R
import io.github.daqinshihuang.sesame.data.AppConfig
import io.github.daqinshihuang.sesame.data.RunType
import io.github.daqinshihuang.sesame.data.ViewAppInfo
import io.github.daqinshihuang.sesame.ui.theme.IllustratedDayValue
import io.github.daqinshihuang.sesame.ui.theme.LocalHostThemeStyle
import io.github.daqinshihuang.sesame.ui.theme.LocalThemeHostActivity
import io.github.daqinshihuang.sesame.ui.theme.IllustratedHomeActions
import io.github.daqinshihuang.sesame.ui.theme.IllustratedHomeState
import io.github.daqinshihuang.sesame.ui.theme.StatusBarIconMode
import io.github.daqinshihuang.sesame.ui.theme.ThemeBackgroundSampler
import io.github.daqinshihuang.sesame.ui.theme.ThemeDeclarativePage
import io.github.daqinshihuang.sesame.ui.theme.ThemeNode
import io.github.daqinshihuang.sesame.ui.theme.ThemePackage
import io.github.daqinshihuang.sesame.ui.theme.ThemePrefs
import io.github.daqinshihuang.sesame.ui.theme.IllustratedLogCategory
import io.github.daqinshihuang.sesame.ui.theme.IllustratedStatPage
import io.github.daqinshihuang.sesame.ui.theme.IllustratedStatus
import io.github.daqinshihuang.sesame.model.task.antMember.MemberPointLedger
import io.github.daqinshihuang.sesame.util.DailyStatsHistory
import io.github.daqinshihuang.sesame.util.FarmFertilizerStats
import io.github.daqinshihuang.sesame.util.GitHubApkVerifier
import io.github.daqinshihuang.sesame.util.Log
import io.github.daqinshihuang.sesame.util.PermissionUtil
import io.github.daqinshihuang.sesame.util.Statistics
import io.github.daqinshihuang.sesame.util.Statistics.DataType
import io.github.daqinshihuang.sesame.util.Statistics.TimeType
import io.github.daqinshihuang.sesame.util.ToastUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.theme.MiuixTheme
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId

/**
 * 插画主页桥接层：唯一允许同时接触 MiuixMainActivity / Statistics 与主题 UI 接口的文件。
 * 如果改动主页状态、统计读取方式或日志页入口，只需改这里和 MainScreen 的一处分支，
 * ui/theme 下的皮肤文件无需跟随改动。
 */
@Composable
fun ThemeDeclarativePageHost(
    activity: MiuixMainActivity,
    theme: ThemePackage,
    page: ThemeNode,
    onOpenTab: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    // 订阅 Activity 的可观察状态，状态回包/统计刷新后自动重组
    val statisticsVersion = activity.statisticsVersion
    val statisticsPages = activity.statisticsPages
    val runType = activity.uiRunType
    val hasPermission = activity.hasPermission
    val frameworkName = activity.frameworkName
    val frameworkInjection = activity.frameworkInjection
    val frameworkRoot = activity.frameworkRoot
    val buildState = githubBuildState.value
    val dark = LocalHostThemeStyle.current?.dark ?: uiIsDark()

    val basePages = remember(statisticsPages) {
        statisticsPages.map { it.toIllustratedPage(emptyMap()) }
    }
    var histories by remember(statisticsPages) {
        mutableStateOf<Map<Int, Map<LocalDate, IllustratedDayValue>>>(emptyMap())
    }
    LaunchedEffect(statisticsPages, statisticsVersion) {
        // 宿主后台记账不会改变 Activity 状态；轮询让任务结束后的肥料数据自动出现在首页。
        while (true) {
            val snapshot = statisticsPages
            histories = withContext(Dispatchers.IO) {
                buildIllustratedHistories(snapshot)
            }
            delay(10_000L)
        }
    }
    // 会员积分流水/余额由模块后台同步到共享目录，定时轻量读取让首页自动刷新
    var memberData by remember(statisticsPages.map { it.userId }) {
        mutableStateOf<Map<Int, MemberPointSnapshot>>(emptyMap())
    }
    LaunchedEffect(statisticsPages, statisticsVersion) {
        while (true) {
            val snapshot = statisticsPages
            memberData = withContext(Dispatchers.IO) { buildMemberPointSnapshots(snapshot) }
            delay(3_000L)
        }
    }
    val pages = basePages.mapIndexed { index, page ->
        val member = memberData[index]
        page.copy(
            history = histories[index] ?: emptyMap(),
            memberEarnedByDay = member?.earnedByDay ?: emptyMap(),
            memberPointBalance = member?.balance
        )
    }

    val status = when (runType) {
        RunType.MODEL -> IllustratedStatus.LOADED
        RunType.DISABLE -> IllustratedStatus.DISCONNECTED
        else -> IllustratedStatus.DETECTING
    }
    val versionName = ViewAppInfo.getAppVersion()?.takeIf { it.isNotBlank() } ?: BuildConfig.VERSION_NAME
    val environmentRows = remember(frameworkName, frameworkInjection, frameworkRoot, buildState, runType) {
        buildEnvironmentRows(frameworkName, frameworkInjection, frameworkRoot, buildState)
    }

    // 状态栏图标明暗跟随主题 tokens；离开主题页面恢复系统默认。
    val statusBarController = remember(activity) {
        WindowCompat.getInsetsController(activity.window, activity.window.decorView)
    }
    val statusMode = theme.tokens.statusBarIcons
    val bgPath = remember(theme, dark) { theme.backgroundFile(dark)?.absolutePath }
    val autoDark by produceState(initialValue = true, statusMode, dark, bgPath) {
        value = if (statusMode == StatusBarIconMode.AUTO && !dark) {
            if (bgPath == null) true else withContext(Dispatchers.IO) {
                ThemeBackgroundSampler.shouldUseDarkIcons(bgPath)
            }
        } else {
            false
        }
    }
    val appearanceLightStatusBars = when (statusMode) {
        StatusBarIconMode.LIGHT -> false
        StatusBarIconMode.DARK -> true
        StatusBarIconMode.AUTO -> if (dark) false else autoDark
    }
    SideEffect { statusBarController.isAppearanceLightStatusBars = appearanceLightStatusBars }
    DisposableEffect(activity, dark) {
        onDispose { statusBarController.isAppearanceLightStatusBars = !dark }
    }

    val openTab by rememberUpdatedState(onOpenTab)
    val actions = remember(activity, context) {
        object : IllustratedHomeActions {
            override fun refreshStatus() {
                // 重新探测模块状态并刷新统计，和 APK 状态胶囊点击行为一致
                try { activity.sendStatus() } catch (t: Throwable) { Log.debug("illustrated status: $t") }
                try { activity.refreshStatistics() } catch (t: Throwable) { Log.debug("illustrated stats: $t") }
            }

            override fun requestPermission() {
                try {
                    PermissionUtil.checkOrRequestFilePermissions(activity)
                    activity.hasRequestedPermission = true
                } catch (t: Throwable) {
                    ToastUtil.show(context, "申请权限失败")
                }
            }

            override fun openLog(category: IllustratedLogCategory) {
                val logType = when (category) {
                    IllustratedLogCategory.FOREST -> LogType.FOREST
                    IllustratedLogCategory.FARM -> LogType.FARM
                    IllustratedLogCategory.RUNTIME -> LogType.RUNTIME
                    IllustratedLogCategory.OTHER -> LogType.OTHER
                }
                val enabled = when (category) {
                    IllustratedLogCategory.FOREST -> AppConfig.INSTANCE.enableForestLog ?: true
                    IllustratedLogCategory.FARM -> AppConfig.INSTANCE.enableFarmLog ?: true
                    IllustratedLogCategory.RUNTIME -> true
                    IllustratedLogCategory.OTHER -> AppConfig.INSTANCE.enableOtherLog ?: true
                }
                if (!enabled) {
                    ToastUtil.show(context, "请先在设置中的日志开关开启")
                    return
                }
                try {
                    context.startActivity(
                        Intent(context, MiuixLogViewerActivity::class.java)
                            .putExtra(LogType.EXTRA_LOG_TYPE, logType.name)
                            .putExtra(LogType.EXTRA_CATEGORY_DROPDOWN, ThemePrefs.logCategoryDropdown(false))
                    )
                } catch (t: Throwable) {
                    Log.debug("illustrated open log: $t")
                }
            }

            override fun openUpdates() {
                try {
                    context.startActivity(Intent(context, MiuixUpdateLogActivity::class.java))
                } catch (t: Throwable) {
                    Log.debug("illustrated open updates: $t")
                }
            }

            override fun openConfig() = openTab(2)

            override fun openSettings() = openTab(3)

            override fun openTheme() {
                try {
                    context.startActivity(Intent(context, MiuixThemeActivity::class.java))
                } catch (t: Throwable) {
                    Log.debug("illustrated open theme: $t")
                }
            }
        }
    }

    val state = IllustratedHomeState(
        // ViewAppInfo.appTitle 是「名称 + 版本」拼接串，这里只要名称，版本由右侧胶囊单独显示
        appTitle = runCatching { context.getString(R.string.app_name) }.getOrDefault("芝麻粒-F"),
        versionName = versionName,
        status = status,
        hasPermission = hasPermission,
        statsLoaded = statisticsPages.isNotEmpty(),
        pages = pages,
        darkTheme = dark,
        fontScale = 1f,
        environmentRows = environmentRows
    )
    CompositionLocalProvider(LocalThemeHostActivity provides activity) {
        ThemeDeclarativePage(
            theme = theme,
            page = page,
            state = state,
            actions = actions,
            modifier = modifier
        )
    }
}

private fun StatisticsPage.toIllustratedPage(
    history: Map<LocalDate, IllustratedDayValue>
): IllustratedStatPage {
    val stat = this.statistics
    fun value(type: TimeType, dataType: DataType): Int = try {
        stat.dataOf(type, dataType)
    } catch (t: Throwable) {
        0
    }
    return IllustratedStatPage(
        uid = this.userId,
        label = this.label,
        yearCollected = value(TimeType.YEAR, DataType.COLLECTED),
        yearHelped = value(TimeType.YEAR, DataType.HELPED),
        yearWatered = value(TimeType.YEAR, DataType.WATERED),
        monthCollected = value(TimeType.MONTH, DataType.COLLECTED),
        monthHelped = value(TimeType.MONTH, DataType.HELPED),
        monthWatered = value(TimeType.MONTH, DataType.WATERED),
        dayCollected = value(TimeType.DAY, DataType.COLLECTED),
        dayHelped = value(TimeType.DAY, DataType.HELPED),
        dayWatered = value(TimeType.DAY, DataType.WATERED),
        dayWateredCount = value(TimeType.DAY, DataType.WATEREDCOUNT),
        monthWateredCount = value(TimeType.MONTH, DataType.WATEREDCOUNT),
        yearWateredCount = value(TimeType.YEAR, DataType.WATEREDCOUNT),
        dayWateringCount = value(TimeType.DAY, DataType.WATERINGCOUNT),
        monthWateringCount = value(TimeType.MONTH, DataType.WATERINGCOUNT),
        yearWateringCount = value(TimeType.YEAR, DataType.WATERINGCOUNT),
        history = history
    )
}

private fun buildIllustratedHistories(
    pages: List<StatisticsPage>
): Map<Int, Map<LocalDate, IllustratedDayValue>> {
    val today = LocalDate.now(ZoneId.of("Asia/Shanghai"))
    val perUidDays: Map<String, Map<String, DailyStatsHistory.DayRecord>> =
        pages.mapNotNull { it.userId }.distinct().associateWith { uid ->
            try { DailyStatsHistory.readDays(uid) } catch (t: Throwable) { emptyMap() }
        }

    val result = HashMap<Int, Map<LocalDate, IllustratedDayValue>>()
    pages.forEachIndexed { index, page ->
        val days = TreeMapDayMap()
        if (page.userId == null) {
            // 合计页：把各账号的历史按日期相加，避免把“合计”本身当账号重复读
            val collected = HashMap<LocalDate, Int>()
            val collectedKnown = HashSet<LocalDate>()
            val fertilizer = HashMap<LocalDate, Int>()
            val fertilizerKnown = HashSet<LocalDate>()
            for ((_, raw) in perUidDays) {
                for ((key, record) in raw) {
                    val date = parseDateKey(key) ?: continue
                    if (record.collected >= 0) {
                        collected[date] = (collected[date] ?: 0) + record.collected
                        collectedKnown.add(date)
                    }
                    if (record.fertilizer >= 0) {
                        fertilizer[date] = (fertilizer[date] ?: 0) + record.fertilizer
                        fertilizerKnown.add(date)
                    }
                }
            }
            for (date in collectedKnown + fertilizerKnown) {
                days[date] = IllustratedDayValue(
                    collected = if (date in collectedKnown) collected[date] ?: 0 else null,
                    fertilizer = if (date in fertilizerKnown) fertilizer[date] ?: 0 else null
                )
            }
        } else {
            val raw = perUidDays[page.userId].orEmpty()
            for ((key, record) in raw) {
                val date = parseDateKey(key) ?: continue
                days[date] = IllustratedDayValue(
                    collected = record.collected.takeIf { it >= 0 },
                    fertilizer = record.fertilizer.takeIf { it >= 0 }
                )
            }
        }
        // 今日收取以当前 statistics 快照为准（模块当天还没写历史文件时也能显示当天数据）
        val todayCollected = try {
            page.statistics.dataOf(TimeType.DAY, DataType.COLLECTED)
        } catch (t: Throwable) {
            0
        }
        val existingToday = days[today]
        val fallbackFertilizer = if (existingToday?.fertilizer == null) {
            val uids = page.userId?.let { listOf(it) } ?: pages.mapNotNull { it.userId }.distinct()
            // 3.7.0 之前只有 fertilizer_stats.json，没有按日历史；有旧累计时也要显示，不能一直是“—”。
            val gains = uids.map { uid -> FarmFertilizerStats.readTodayGain(uid) }
            gains.sum().takeIf { total -> gains.any { it > 0 } && total > 0 }
        } else {
            null
        }
        days[today] = IllustratedDayValue(
            collected = todayCollected,
            fertilizer = existingToday?.fertilizer ?: fallbackFertilizer
        )
        result[index] = days
    }
    return result
}

private data class MemberPointSnapshot(
    val earnedByDay: Map<LocalDate, Int>,
    val balance: Int?
)

private fun buildMemberPointSnapshots(pages: List<StatisticsPage>): Map<Int, MemberPointSnapshot> {
    val perUid = HashMap<String, MemberPointSnapshot>()
    for (page in pages) {
        val uid = page.userId ?: continue
        if (perUid.containsKey(uid)) continue
        val root = MemberPointLedger.read(uid)
        val days = HashMap<LocalDate, Int>()
        val daysObj: JSONObject? = root.optJSONObject("days")
        if (daysObj != null) {
            for (key in daysObj.keys()) {
                val date = parseDateKey(key) ?: continue
                val earned = daysObj.optJSONObject(key)?.optInt("earned", 0) ?: 0
                if (earned > 0) days[date] = earned
            }
        }
        val balance = if (root.has("pointBalance")) root.optInt("pointBalance", -1).takeIf { it >= 0 } else null
        perUid[uid] = MemberPointSnapshot(days, balance)
    }
    val result = HashMap<Int, MemberPointSnapshot>()
    pages.forEachIndexed { index, page ->
        if (page.userId == null) {
            val days = HashMap<LocalDate, Int>()
            var balance: Int? = null
            for (snap in perUid.values) {
                for ((d, v) in snap.earnedByDay) days[d] = (days[d] ?: 0) + v
                snap.balance?.let { balance = (balance ?: 0) + it }
            }
            result[index] = MemberPointSnapshot(days, balance)
        } else {
            perUid[page.userId]?.let { result[index] = it }
        }
    }
    return result
}

private fun TreeMapDayMap(): java.util.TreeMap<LocalDate, IllustratedDayValue> =
    java.util.TreeMap()

private fun parseDateKey(key: String): LocalDate? = try {
    LocalDate.parse(key)
} catch (t: Throwable) {
    null
}

private fun buildEnvironmentRows(
    frameworkName: String,
    frameworkInjection: String?,
    frameworkRoot: Boolean?,
    buildState: GitHubApkVerifier.State?
): List<Pair<String, String>> {
    val frameworkDisplay = if (frameworkInjection.isNullOrBlank() || frameworkName.contains(frameworkInjection)) {
        frameworkName
    } else {
        "$frameworkName $frameworkInjection"
    }
    val buildText = when (buildState) {
        GitHubApkVerifier.State.MATCH -> "通过"
        GitHubApkVerifier.State.MISMATCH -> "不通过"
        GitHubApkVerifier.State.UNKNOWN -> "未知"
        null -> "检测中"
    }
    return listOf(
        "SDK API" to Build.VERSION.SDK_INT.toString(),
        "设备" to MiuixMainActivity.getDeviceDisplayName(),
        "系统架构" to (Build.SUPPORTED_ABIS?.firstOrNull() ?: ""),
        (when (frameworkRoot) {
            true -> "root"
            false -> "免root"
            null -> "框架"
        }) to frameworkDisplay,
        "GitHub 构建校验" to buildText
    )
}

@Composable
fun ThemeSectionFontScale(section: String, content: @Composable () -> Unit) {
    val d = LocalDensity.current
    // 全局字体比例与 UI 比例已在 MiuixBaseActivity 顶层统一生效，这里只叠加分界面字体倍率。
    val sectionScale = ThemePrefs.fontPercentFor(ThemePrefs.activeTheme, section) / 100f
    val scaled = remember(d, sectionScale) {
        Density(d.density, d.fontScale * sectionScale)
    }
    CompositionLocalProvider(LocalDensity provides scaled) { content() }
}

/** 宿主固定主题管理入口：任何声明式自定义页（尤其设置页/隐藏底栏页）都保证能回到主题管理 */
@Composable
fun ThemeManagerEscapeChip(theme: ThemePackage, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val palette = LocalHostThemeStyle.current?.palette ?: resolveThemePalette(theme.tokens, false)
    val shape = RoundedCornerShape(50)
    Box(
        modifier
            .clip(shape)
            .background(palette.pillBackground)
            .border(1.dp, palette.cardBorder, shape)
            .clickable { context.startActivity(Intent(context, MiuixThemeActivity::class.java)) }
            .padding(horizontal = 14.dp, vertical = 7.dp)
    ) {
        BasicText(
            text = "主题管理",
            style = TextStyle(color = palette.pillText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
            maxLines = 1
        )
    }
}
