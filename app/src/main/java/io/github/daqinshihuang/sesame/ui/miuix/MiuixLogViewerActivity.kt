package io.github.daqinshihuang.sesame.ui.miuix

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import java.io.RandomAccessFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.daqinshihuang.sesame.util.FileUtil
import io.github.daqinshihuang.sesame.util.HostLogSync
import io.github.daqinshihuang.sesame.util.Log
import io.github.daqinshihuang.sesame.util.ToastUtil
import io.github.daqinshihuang.sesame.data.AppConfig
import io.github.daqinshihuang.sesame.ui.settings.LogActionPolicy
import io.github.daqinshihuang.sesame.ui.settings.MainSavePolicy
import android.content.Context
import io.github.daqinshihuang.sesame.ui.showLogShare
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.io.File

/**
 * 二级日志页支持的日志类型(与一级页面日志类目一一对应)。
 * 一级页点击哪个类目,二级页就只展示该类。
 */
enum class LogType(val displayName: String) {
    TOTAL("总记录"),
    FOREST("森林记录"),
    FARM("庄园记录"),
    GOLDENBEANS("金豆记录"),
    OTHER("其他记录"),
    INFO("信息记录"),
    DEBUG("抓包记录"),
    ERROR("异常日志"),
    RUNTIME("运行日志"),
    MODULE_FRIEND("好友记录"),
    MODULE_PROTECT("保护记录"),
    MODULE_SPECIES("物种记录"),
    MODULE_OCEAN("海洋记录"),
    MODULE_MEMBER("会员记录"),
    MODULE_ORCHARD("农场记录"),
    MODULE_STALL("新村记录"),
    MODULE_SPORTS("运动记录");

    /** 文件名前缀：沿用现有分段与保留策略，模块分类使用 module-<GROUP>。 */
    val prefix: String
        get() = when (this) {
            TOTAL -> "total"
            FOREST -> "forest"
            GOLDENBEANS -> "goldenbeans"
            FARM -> "farm"
            OTHER -> "other"
            INFO -> "info"
            DEBUG -> "debug"
            ERROR -> "error"
            RUNTIME -> "runtime"
            MODULE_FRIEND -> "module-FRIEND"
            MODULE_PROTECT -> "module-PROTECT"
            MODULE_SPECIES -> "module-SPECIES"
            MODULE_OCEAN -> "module-OCEAN"
            MODULE_MEMBER -> "module-MEMBER"
            MODULE_ORCHARD -> "module-ORCHARD"
            MODULE_STALL -> "module-STALL"
            MODULE_SPORTS -> "module-SPORTS"
        }

    /** 当前保留窗口内的所有分段，按时间升序；每次访问都重新列目录，跨天/切段后自动跟上 */
    val files: List<File>
        get() = mergedLogFiles(prefix)

    companion object {
        /** 一级页跳转时携带的 extra key,值为 LogType.name */
        const val EXTRA_LOG_TYPE = "sesame_log_type"

        /** 声明式主题打开日志页时携带该 extra，分类条改用点击展开列表 */
        const val EXTRA_CATEGORY_DROPDOWN = "sesame_log_category_dropdown"

        fun fromIntent(intent: Intent?): LogType {
            val name = intent?.getStringExtra(EXTRA_LOG_TYPE)
            return entries.firstOrNull { it.name == name } ?: RUNTIME
        }
    }
}

/** 日志页顶部分类：上游细分模块 + 我们已有的信息等分类。 */
enum class LogTab(val label: String, val types: List<LogType>) {
    TOTAL("总记录", listOf(LogType.TOTAL)),
    FOREST("森林", listOf(LogType.FOREST)),
    FARM("庄园", listOf(LogType.FARM)),
    GOLDENBEANS("金豆", listOf(LogType.GOLDENBEANS)),
    OTHER("其他", listOf(LogType.OTHER)),
    FRIEND("好友", listOf(LogType.MODULE_FRIEND)),
    INFO("信息", listOf(LogType.INFO)),
    DEBUG("抓包", listOf(LogType.DEBUG)),
    ERROR("异常", listOf(LogType.ERROR)),
    RUNTIME("运行", listOf(LogType.RUNTIME));

    /** 设置页勾选了才会出现在顶栏分类条。 */
    val enabled: Boolean
        get() = when (this) {
            TOTAL -> AppConfig.INSTANCE.isModuleLogEnabled("TOTAL")
            FOREST -> AppConfig.INSTANCE.enableForestLog ?: true
            GOLDENBEANS -> AppConfig.INSTANCE.enableGoldenBeansLog ?: true
            FARM -> AppConfig.INSTANCE.enableFarmLog ?: true
            OTHER -> AppConfig.INSTANCE.enableOtherLog ?: true
            INFO -> AppConfig.INSTANCE.enableInfoLog ?: true
            DEBUG -> (AppConfig.INSTANCE.enableDebugLog ?: false) ||
                    (AppConfig.INSTANCE.gameAutoCapture ?: true)
            ERROR -> AppConfig.INSTANCE.enableViewErrorLog ?: true
            RUNTIME -> AppConfig.INSTANCE.enableViewRuntimeLog ?: true
            FRIEND -> AppConfig.INSTANCE.isModuleLogEnabled(name)
        }

    companion object {
        fun fromLogType(type: LogType): LogTab =
            entries.firstOrNull { type in it.types } ?: RUNTIME

        /** 已保存顺序优先，未知项忽略，新版本增加的分类自动追加。 */
        val orderedEntries: List<LogTab>
            get() {
                val saved = AppConfig.INSTANCE.logTabOrder.orEmpty().split(',')
                    .mapNotNull { name -> entries.firstOrNull { it.name == name } }
                return (saved + entries).distinct()
            }

        /** 当前启用的分类，顺序与 orderedEntries 一致。 */
        val enabledEntries: List<LogTab> get() = orderedEntries.filter { it.enabled }

        fun updateOrder(order: List<LogTab>) {
            AppConfig.INSTANCE.logTabOrder = (order + entries).distinct().joinToString(",") { it.name }
        }
    }
}

/** 技术类日志分组：抓包、异常、运行；这三类（含英文技术行）只能出现在各自分组里。 */
private val TECHNICAL_LOG_TAGS = setOf("DEBUG", "ERROR", "RUNTIME")

/**
 * 共享目录正本 + 宿主私有目录镜像。
 * <p>Android 17 上宿主把日志写进自己的私有目录，模块 App 经 [HostLogSync] 增量拉回本地镜像；
 * 镜像文件名与宿主侧完全一致，同名时以镜像为准（降级后共享目录里只剩 0 字节空壳），
 * 最后按文件名排序，跨来源仍是时间序。
 */
private fun mergedLogFiles(prefix: String): List<File> {
    val shared = FileUtil.getLogFiles(prefix)
    val mirror = HostLogSync.files(prefix)
    if (mirror.isEmpty()) return shared
    // 同名不能一律以镜像为准：镜像可能是上一版开关或一次失败同步留下的 0 字节空壳，
    // 而共享目录里的正本反而是全的——那样整页日志会显示成「空」。
    // 规则：有内容的优先；都有内容时取较新的那份。
    val byName = LinkedHashMap<String, File>()
    shared.forEach { byName[it.name] = it }
    for (file in mirror) {
        val local = byName[file.name]
        byName[file.name] = when {
            local == null -> file
            local.length() == 0L && file.length() > 0L -> file
            file.length() == 0L && local.length() > 0L -> local
            file.lastModified() > local.lastModified() -> file
            else -> local
        }
    }
    return byName.values.sortedBy { io.github.daqinshihuang.sesame.util.RuntimeLogs.chronological(it.name) }
}

/** 单条日志条目(可能含多行正文) */
data class LogEntry(    val lineNumber: Int,
    val time: String?,
    val tag: String?,
    val body: String,
    val accountTitle: String? = null
)

/**
 * 多文件日志合并（庄园 = 庄园记录 + 金豆记录）：
 * 按时间升序交织；无时间戳的续行沿用上一条的时间，保证多行正文不被拆散。
 * 合并后重新编号 lineNumber，避免 LazyColumn 的 key 冲突。
 */
private fun mergeLogParts(parts: List<List<LogEntry>>): List<LogEntry> {
    if (parts.size <= 1) return parts.firstOrNull().orEmpty()
    data class Keyed(val entry: LogEntry, val key: String, val seq: Int)
    var seq = 0
    val keyed = parts.flatMap { list ->
        var lastTime = ""
        list.map { entry ->
            if (!entry.time.isNullOrEmpty()) lastTime = entry.time
            Keyed(entry, lastTime, seq++)
        }
    }
    return keyed.sortedWith(compareBy({ it.key }, { it.seq }))
        .mapIndexed { index, item -> item.entry.copy(lineNumber = index + 1) }
}

/** 日志视图模式:按单条 / 按执行轮次(以"开始执行"为界) */
enum class LogViewMode { BY_ENTRY, BY_RUN }

/** 一轮执行聚合:从"开始执行"到下一轮之前的所有单条日志 */
data class LogRunEntry(
    val runIndex: Int,
    val startTime: String?,
    val startLineNumber: Int,
    val entries: List<LogEntry>
)

/**
 * 运行日志的轮次开始行正则。覆盖三种形态:
 * "[账号N]开始执行"、"[账号N]开始执行分组【xx】任务"、"[账号N]开始执行全部任务"。
 * 用前缀+tag 双重限定,避免"森林阅读📖开始执行..."、"黄金票[开始执行]"等任务日志被误判为轮次边界。
 */
private val RUN_START_REGEX = Regex("""^\[账号\d+\]开始执行(?:\s*$|分组【[^】]*】任务\s*$|全部任务\s*$)""")

/**
 * 模块加载起点行正则:"模块初始化开始"。
 * 由 ApplicationHook.onModuleLoaded 在主进程、AppConfig.load 之前打印,
 * 是主进程一次加载周期的最早日志。旧版模块无此行,天然不影响历史日志的轮次划分。
 */
private val INIT_START_REGEX = Regex("""^模块初始化开始\s*$""")

/** 运行日志轮次锚点:执行起点("开始执行") + 模块加载起点("模块初始化开始"),均按时间升序 */
private data class RuntimeAnchors(
    val runStarts: List<String>,
    val initStarts: List<String>
)

/**
 * 读取运行日志全文,提取轮次锚点:
 * - 执行起点("[账号N]开始执行...")的时间戳;
 * - 模块加载起点("模块初始化开始")的时间戳。
 * 读取全文而非受 [MAX_LOG_ENTRIES]/[MAX_TAIL_BYTES] 约束的尾部片段,确保全天各轮次的
 * 开始标记都能作为锚点,使森林/庄园/金豆/其他记录也能按统一执行周期正确划分轮次。
 */
private fun readRuntimeAnchors(account: String?): RuntimeAnchors {
    val files = LogType.RUNTIME.forAccount(account)
    if (files.isEmpty()) return RuntimeAnchors(emptyList(), emptyList())
    val runStarts = mutableListOf<String>()
    val initStarts = mutableListOf<String>()
    try {
        for (file in recentLogFiles(files, tailReadBytes())) {
            file.forEachLine(Charsets.UTF_8) { line ->
                val m = TIME_REGEX.find(line) ?: return@forEachLine
                val tag = m.groupValues[2].takeIf { it.isNotEmpty() }
                val body = m.groupValues[3]
                val time = m.groupValues[1].takeIf { it.isNotEmpty() } ?: return@forEachLine
                if (tag == "RUNTIME") {
                    when {
                        RUN_START_REGEX.containsMatchIn(body) -> runStarts.add(time)
                        INIT_START_REGEX.containsMatchIn(body) -> initStarts.add(time)
                    }
                }
            }
        }
    } catch (_: Throwable) {
        // 读取失败时退化为无锚点(各页按单条显示)
    }
    return RuntimeAnchors(runStarts.sorted(), initStarts.sorted())
}

/** 从最新分段往前取，累计字节不超过预算的若干文件（按时间升序返回） */
private fun recentLogFiles(files: List<File>, budget: Long): List<File> {
    if (files.isEmpty()) return emptyList()
    val picked = mutableListOf<File>()
    var used = 0L
    for (file in files.asReversed()) {
        picked.add(file)
        used += if (file.exists()) file.length() else 0L
        if (used >= budget) break
    }
    return picked.asReversed()
}

/**
 * 将单条日志按"执行轮次"聚合。轮次边界取自运行日志的"开始执行"时间(全局锚点),
 * 每条日志按其时间戳归入"最近一次开始执行之后、下一次之前"的轮次。
 * 若两轮"开始执行"之间存在模块加载起点(进程重启后的加载阶段),该轮边界提前到加载起点,
 * 使加载阶段日志归于其后一轮执行,而非上一轮末尾。
 * 这样森林/庄园/金豆/其他记录等没有自身轮次标记的类目,也能按统一的执行周期聚合显示。
 * 返回顺序:最早轮在前(runIndex=1 为最早一轮,与时间顺序一致)。时间基于 "HH:mm:ss.SSS" 字典序比较(同日有效)。
 */
private fun aggregateByRun(
    source: List<LogEntry>,
    runStarts: List<String>,
    initStarts: List<String>
): List<LogRunEntry> {
    // 多账号/多模块并发写日志时，落盘先后不等于时间戳先后；按轮展示前先统一按时间升序。
    // 同一时间戳沿用原始行号，保持文件内的稳定顺序。
    val orderedSource = source.sortedWith(compareBy({ it.time ?: "" }, { it.lineNumber }))
    val anchors = effectiveRunStarts(runStarts, initStarts)
    if (anchors.isEmpty()) {
        // 无锚点(从未运行过):退化为单轮,全部日志归一轮
        if (orderedSource.isEmpty()) return emptyList()
        return listOf(LogRunEntry(1, orderedSource.first().time, orderedSource.first().lineNumber, orderedSource))
    }
    val buckets = MutableList(anchors.size) { mutableListOf<LogEntry>() }
    for (e in orderedSource) {
        val t = e.time
        // 找到 <= t 的最大锚点索引;早于所有锚点的散落日志归入第 1 轮(最早)
        val k = if (t == null) -1 else anchors.indexOfLast { it <= t }
        val b = if (k < 0) 0 else k
        buckets[b].add(e)
    }
    return buckets.mapIndexedNotNull { index, list ->
        if (list.isEmpty()) null
        else LogRunEntry(
            runIndex = index + 1,
            startTime = list.first().time,
            startLineNumber = list.first().lineNumber,
            entries = list.toList()
        )
    }
}

/**
 * 加载起点与"开始执行"的最大时间差。只接受紧邻轮次开始前的加载标记,
 * 避免执行中途其他子进程的偶发标记把下一轮边界拖到本轮中间(轮次卡片错位/消失)。
 * 正常冷启动加载到开始执行通常不足 1 秒,10 秒上限足够覆盖慢设备。
 */
private const val INIT_BOUNDARY_WINDOW_MS = 10_000L

/** "HH:mm:ss.SSS" → 当天毫秒数(同日有效);格式异常返回 null */
private fun timeToMillis(t: String): Long? {
    return try {
        val parts = t.split(':', '.')
        if (parts.size != 4) return null
        (((parts[0].toLong() * 60 + parts[1].toLong()) * 60 + parts[2].toLong()) * 1000) + parts[3].toLong()
    } catch (_: Throwable) {
        null
    }
}

/**
 * 每轮有效起点:默认取该轮"开始执行"时间;若开始执行前 [INIT_BOUNDARY_WINDOW_MS] 内存在
 * 模块加载起点(取离开始执行最近的一条),则提前到该加载起点,使加载阶段日志归于本轮开头。
 * 第 1 轮不调整——早于所有锚点的散落日志本就归入第 1 轮。
 * 旧版模块不打印"模块初始化开始",initStarts 为空时行为与原来完全一致。
 */
private fun effectiveRunStarts(runStarts: List<String>, initStarts: List<String>): List<String> {
    if (runStarts.isEmpty() || initStarts.isEmpty()) return runStarts
    return runStarts.mapIndexed { index, start ->
        if (index == 0) {
            start
        } else {
            val prev = runStarts[index - 1]
            val startMs = timeToMillis(start) ?: return@mapIndexed start
            // initStarts 已升序:区间内最后一条即离开始执行最近的标记
            val marker = initStarts.lastOrNull { it > prev && it < start }?.takeIf { m ->
                val mMs = timeToMillis(m)
                mMs != null && startMs - mMs in 0..INIT_BOUNDARY_WINDOW_MS
            }
            marker ?: start
        }
    }
}

class MiuixLogViewerActivity : MiuixBaseActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setAppContent {
            ThemeSectionFontScale("logs") {
                LogScreen(
                    this,
                    LogType.fromIntent(intent),
                    onBack = { finish() },
                    categoryDropdown = intent.getBooleanExtra(LogType.EXTRA_CATEGORY_DROPDOWN, false)
                )
            }
        }
    }
}

/**
 * 日志详情页:展示指定类目的全部条目卡片。
 * 仿 LSPosed 日志界面:每条目一张卡(标签 + 时间 + 正文)。
 *
 * 列表从底部开始排(reverseLayout),而列表初始位置就是最新一条,
 * 所以一打开页面看到的就是最新日志;之后每 [LOG_REFRESH_INTERVAL_MS] 检查一次日志文件,
 * 有新内容就刷新并跟到最新;上滑翻历史时暂停跟随(不会被新日志顶跑),滑回最新后自动恢复。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LogScreen(activity: ComponentActivity, initialLogType: LogType, onBack: (() -> Unit)? = null, embedded: Boolean = false, bottomInset: Dp = 0.dp, categoryDropdown: Boolean = false, active: Boolean = true) {
    val context = LocalContext.current
    // 是否正被显示：日志页在主界面里常驻（保留已读列表），隐藏时停止刷新，避免后台白读盘
    val screenActive by rememberUpdatedState(active)
    // 页内分类标签：初始选 initialLogType 对应的 tab，若被设置页禁用则取第一个启用的
    val initialTab = remember {
        val target = LogTab.fromLogType(initialLogType)
        if (target.enabled) target else LogTab.enabledEntries.firstOrNull() ?: LogTab.RUNTIME
    }
    // HorizontalPager 远处分页会完全销毁组合，主 Activity 持有并持久化当前分类；
    // 独立二级日志页仍只使用本地状态。
    val retainedTab = if (embedded) (activity as? MiuixMainActivity)?.selectedLogTab else null
    // 只持久化分类名（String）：枚举直接交给 rememberSaveable 在部分 ROM/R8 组合下
    // 恢复时会因 Bundle 反序列化失败导致切换分类即闪退。
    var currentTabName by rememberSaveable {
        mutableStateOf((retainedTab?.takeIf { it.enabled } ?: initialTab).name)
    }
    var categoryMenuExpanded by remember { mutableStateOf(false) }
    val currentTab = LogTab.entries.firstOrNull { it.name == currentTabName && it.enabled }
        ?: LogTab.enabledEntries.firstOrNull() ?: LogTab.RUNTIME
    LaunchedEffect(currentTab, embedded) {
        if (embedded) (activity as? MiuixMainActivity)?.updateSelectedLogTab(currentTab)
    }
    // 开关或顺序变化都触发分类条重组；当前 tab 被取消勾选则切到第一个可用分类。
    var tabsVersion by remember { mutableIntStateOf(0) }
    // 拖动是否真的换过位置：没移动过就不写盘，避免轻触标签也保存
    var orderDirty by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        var last = LogTab.orderedEntries.joinToString(",") { "${it.name}:${it.enabled}" }
        while (true) {
            delay(500)
            val cur = LogTab.orderedEntries.joinToString(",") { "${it.name}:${it.enabled}" }
            if (cur != last) {
                last = cur
                tabsVersion++
            }
        }
    }
    LaunchedEffect(tabsVersion) {
        if (!currentTab.enabled) {
            currentTabName = (LogTab.enabledEntries.firstOrNull() ?: LogTab.RUNTIME).name
        }
    }
    // 每个文件一个增量读取器:只在文件真有新增时解析新增部分,避免运行日志每秒整份重读重解析
    // 抓包/异常/运行页按精简模式解析（保留短的接口名，去掉报文、路径与长英文）；
    // 其余记录页只保留中文与数字，英文技术信息一律不展示。
    var selectedAccount by rememberSaveable { mutableStateOf("") }
    val account = if (currentTab == LogTab.RUNTIME) selectedAccount else null
    val compactLog = currentTab == LogTab.DEBUG || currentTab == LogTab.ERROR || currentTab == LogTab.RUNTIME
    val readers = remember(currentTab, account) {
        currentTab.types.associateWith { LogTailReader(compact = compactLog) }
    }
    // 首帧只留空列表:整份日志在组合之后的 IO 线程读取,解析压在组合阶段会卡住首帧
    var entries by remember(currentTab, account) { mutableStateOf<List<LogEntry>>(emptyList()) }
    var loaded by remember(currentTab, account) { mutableStateOf(false) }
    var revision by remember(currentTab, account) { mutableStateOf(0) }
    // 搜索文本与展开状态：平时只显示顶栏图标，展开后用 < 收拢
    var searchQuery by remember { mutableStateOf("") }
    var searchExpanded by remember(currentTab, account) { mutableStateOf(false) }
    // Runtime 页面额外支持 tag 过滤
    var selectedTag by remember { mutableStateOf<String?>(null) }
    // 设置"日志查看切换"开启时,所有类目日志都按轮次聚合(每轮一格);
    // 轮次边界取自运行日志的"开始执行"时间(全局锚点),使森林/庄园/金豆/其他记录也按统一执行周期显示
    var viewMode by remember(currentTab, account) {
        mutableStateOf(
            if (AppConfig.INSTANCE.logViewByRun ?: false) LogViewMode.BY_RUN else LogViewMode.BY_ENTRY
        )
    }
    // 按轮模式的一键收拢/展开:把所有轮次卡片折叠成标题行
    var collapseAll by remember(currentTab, account) { mutableStateOf(false) }
    // 展开某一轮后需要定位的列表下标:展开时把该轮第一条顶到视口顶部
    var revealIndex by remember(currentTab, account) { mutableStateOf<Int?>(null) }
    // 点击展开前该卡片的收起高度:用于判断"展开后的高度是否已测量完成"
    var revealBaseline by remember(currentTab, account) { mutableStateOf(-1) }

    // 全局轮次锚点:从运行日志全文提取"开始执行"(执行起点)与"模块初始化开始"(加载起点)
    // 行的时间戳(升序)。读取全文(不受单页 500 条/尾部字节上限约束),确保全天各轮次的
    // 开始标记都能作为锚点,使森林/庄园/金豆/其他记录也能按统一执行周期正确划分轮次。
    // 同上,读取全文也在 IO 线程进行;读完前用空锚点(各页退化为单轮显示)
    var runtimeAnchors by remember { mutableStateOf(RuntimeAnchors(emptyList(), emptyList())) }
    // 记录页(总记录/森林…运动等分类)只展示一句话结果：报文原文、链接、探测/注入过程、
    // 服务器时间与堆栈只在运行日志/抓包记录/异常日志里看。历史日志里的旧噪音同样按此隐藏。
    val isRecordPage = currentTab != LogTab.DEBUG && currentTab != LogTab.ERROR && currentTab != LogTab.RUNTIME
    val logNames = rememberLogAccountNames(activity)
    val visibleEntries = remember(entries, isRecordPage) {
        if (!isRecordPage) entries
        else entries.filter {
            // 抓包/异常/运行三类日志（含英文技术行）只出现在各自分组，记录页一律不展示
            it.tag?.uppercase() !in TECHNICAL_LOG_TAGS && !Log.isRecordNoise(it.body)
        }
    }
    val shownEntries = remember(visibleEntries, logNames) {
        visibleEntries.map { entry ->
            val raw = logAccountOf(entry.body)
            val text = logNames.render(entry.body, keepPrefix = true)
            if (raw == null && text == entry.body) entry else entry.copy(
                body = text, accountTitle = raw?.let { logNames.title("a" + it.removePrefix("账号")) })
        }
    }
    // 按轮聚合;搜索在聚合后的轮次内逐条匹配
    val runEntries = remember(shownEntries, runtimeAnchors) {
        aggregateByRun(shownEntries, runtimeAnchors.runStarts, runtimeAnchors.initStarts)
    }
    val filteredRuns = remember(runEntries, searchQuery) {
        if (searchQuery.isBlank()) runEntries
        else runEntries.filter { run ->
            run.entries.any {
                (it.tag?.contains(searchQuery, ignoreCase = true) == true) ||
                        it.matchesBody(searchQuery)
            }
        }
    }

    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    // 标配自动跟随到最新：reverseLayout 下索引 0 即最新一条（与右侧滚轮同向），
    // firstVisibleItemIndex==0 表示人停在底部。用户手动向上翻看历史时（不在底部 /
    // 正在滑动）暂停跟随，回到底部后自动恢复，无需设置开关。
    val autoFollow = true
    // 滚轮拖动期间跳过玻璃头录制：scrollToItem 瞬时跳转不触发 isScrollInProgress，
    // 若仍每帧 record 整表会卡顿
    var quickScrolling by remember { mutableStateOf(false) }
    val atBottom by remember {
        derivedStateOf {
            // reverseLayout 下索引 0 即最新一条（底部）。按轮模式下单轮卡片可能占满整屏，
            // 向上翻看历史时 firstVisibleItemIndex 仍是 0 但已有偏移，若不看 scrollOffset
            // 会误判成「在底部」，导致回到底部按钮一直隐藏。
            listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0
        }
    }
    // 是否手动翻看过历史：用手指拖动/甩动那一刻置位，滑回最新一条后复位。
    // 不能用 firstVisibleItemIndex==0 当「要不要继续跟随」的判据：新日志插在索引 0，
    // 列表按 key 锚住旧内容后索引会变成 N，读循环把它当成「人在翻历史」而停止读取与跟随，
    // 画面就永远停在中间、内容一路压到底栏下面，且再也不自己回来。
    var userLeftBottom by remember { mutableStateOf(false) }
    LaunchedEffect(listState) {
        // 只在「滚动中且已离开最新一条」时置位：程序 scrollToItem(0) 也会短暂触发
        // isScrollInProgress，不看 atBottom 会把程序跟随误判成「用户在翻历史」。
        snapshotFlow { listState.isScrollInProgress && !atBottom }
            .collect { if (it) userLeftBottom = true }
    }
    LaunchedEffect(listState) {
        snapshotFlow { atBottom }.collect { if (it) userLeftBottom = false }
    }

    // 切换分类时回到最新（列表 reverseLayout，0 即最新一条）
    LaunchedEffect(currentTab, account) {
        userLeftBottom = false
        listState.scrollToItem(0)
    }

    // 切回日志 tab（页面常驻，隐藏期间不读日志）：没在翻历史就贴回最新一条，
    // 否则页面停在隐藏前的位置，最新日志全在底栏下面。
    LaunchedEffect(active) {
        if (active && entries.isNotEmpty() && !userLeftBottom && !listState.isScrollInProgress) {
            listState.scrollToItem(0)
        }
    }

    // 宿主私有目录日志的增量拉取：内部带节流，可以在每秒的刷新循环里直接调用。
    // 运行日志一并同步：轮次锚点要从运行日志全文里提取，别的分类页也依赖它。
    val syncHostLogs: () -> Unit = {
        HostLogSync.sync((currentTab.types.map { it.prefix } + LogType.RUNTIME.prefix).distinct())
    }

    // 定时刷新:只读新增的字节并增量解析;有新条目才更新列表与滚动标记
    LaunchedEffect(currentTab, account) {
        // 首次读取:整份日志与轮次锚点都在 IO 线程解析,读完才置 loaded,
        // 中间的空列表显示「加载中」而不是「(空)」
        var lastParts: List<List<LogEntry>> = emptyList()
        // 先只读本页日志（增量、很轻），立刻放行首屏；
        // 轮次要扫运行日志全文，放到首屏之后再算，否则切到日志页要干等「加载中」。
        val firstParts = withContext(Dispatchers.IO) {
            syncHostLogs()
            currentTab.types.map { readers.getValue(it).poll(it.forAccount(account)) }
        }
        lastParts = firstParts
        entries = mergeLogParts(firstParts)
        loaded = true
        // 首屏直接停在最新一条：reverseLayout 下索引 0 在底部。数据没到位时前面的 scrollToItem 是空操作，
        // 不补这一下会停在最旧的一条，用户得手动往上滑才能看到最新日志。
        listState.scrollToItem(0)
        runtimeAnchors = withContext(Dispatchers.IO) { readRuntimeAnchors(account) }
        while (true) {
            delay(LOG_REFRESH_INTERVAL_MS)
            if (!screenActive) {
                continue
            }
            if (!activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                continue
            }
            // 用户翻看历史或正在拖动时先暂停读取。读取器会推进文件偏移，
            // 如果先读后丢弃新增内容，回到底部后就再也看不到这批日志。
            if (!autoFollow || listState.isScrollInProgress || userLeftBottom) {
                continue
            }
            /*
             * 先记下「读取前是否贴底」。新日志是插到索引 0（底部）的，列表会按 key 锚住原来那条，
             * 插入完成后再看 firstVisibleItemIndex 已经不是 0 —— 原来放在重组后判断的跟随因此永远错过，
             * 表现就是新日志来了要手动往上滑一下才看得到。
             */
            val stickToNewest = !listState.isScrollInProgress && !userLeftBottom
            val parts = withContext(Dispatchers.IO) {
                syncHostLogs()
                currentTab.types.map { readers.getValue(it).poll(it.forAccount(account)) }
            }
            // 无新增时各读取器返回原实例:据此跳过重组(否则每秒都要重建整份列表)
            if (parts.indices.all { parts[it] === lastParts.getOrNull(it) }) {
                continue
            }
            // 读取前已确认在最新位置，避免历史浏览期间推进读取器偏移后丢失日志。
            lastParts = parts
            entries = mergeLogParts(parts)
            revision++
            // 读取期间用户如果已经开始自己滑，就不再抢滚动位置
            if (stickToNewest && !listState.isScrollInProgress) {
                listState.scrollToItem(0)
            }
        }
    }

    // 有新日志时仅在「人没有手动翻历史、也不在滑动中」时跟随:
    // 手动翻看历史期间绝不改动滚动位置,否则每秒新增的日志会把你反复顶跑；
    // 反过来，只要没手动翻过，插入新日志后一律贴回最新一条，避免内容沉到底栏下面。
    LaunchedEffect(revision) {
        if (entries.isNotEmpty() && autoFollow && !listState.isScrollInProgress && !userLeftBottom) {
            listState.scrollToItem(0)
        }
    }

    // 点开某一轮后定位到该轮开头(第一条):reverseLayout 展开时默认停在末尾,
    // 这里按"条目高度 - 视口高度"把卡片顶部(标题+第一条)对齐到视口顶部。
    // 逐帧检查,一旦测到展开后的高度立即定位,把中间"停在末尾"的闪烁帧压到最少
    LaunchedEffect(revealIndex) {
        val index = revealIndex ?: return@LaunchedEffect
        val baseline = revealBaseline
        var attempts = 0
        while (attempts < 8) {
            delay(16)
            attempts++
            val info = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
                ?: continue
            if (baseline > 0 && info.size <= baseline) continue // 展开后的高度还没测出来
            val viewport = listState.layoutInfo.viewportEndOffset - listState.layoutInfo.viewportStartOffset
            if (viewport > 0) {
                listState.scrollToItem(index, (info.size - viewport).coerceAtLeast(0))
            }
            break
        }
        // 必须放在滚动之后:提前清空会改变 LaunchedEffect 的 key,
        // 协程在 delay 处被取消,定位根本不会执行
        revealIndex = null
    }

    // 计算可见条目:根据搜索文本和 tag 过滤
    val filteredEntries = shownEntries.filter { e ->
        val matchSearch = searchQuery.isBlank() ||
                (e.tag?.contains(searchQuery, ignoreCase = true) == true) ||
                e.matchesBody(searchQuery)
        val matchTag = selectedTag == null || e.tag == selectedTag
        matchSearch && matchTag
    }
    // 按轮模式用聚合后的轮次列表,按条模式用原始单条列表；右侧快速滚轮也基于该列表
    val displayList: List<Any> = if (viewMode == LogViewMode.BY_RUN) {
        filteredRuns.asReversed()
    } else {
        filteredEntries.asReversed()
    }

    // 沉浸式液玻头：顶栏 + 搜索作为一层磨砂玻璃覆盖在列表之上，
    // 列表滚动时内容从玻璃下方穿过。列表单独录制到 logBackdrop 供玻璃头采样，
    // 玻璃头自身不被录制，避免采样到自己。
    val density = LocalDensity.current
    LaunchedEffect(context) { LiquidGlass.ensureLoaded(context) }
    // 是否需要把列表录进玻璃头的背景层：低版本/低端机不做采样，
    // 顶栏退化成不透明表面色，省掉每帧整表录制（滑动掉帧的主要来源）
    val glassActive = LiquidGlass.effectiveLevel != GlassLevel.OFF && LiquidGlass.backdropSampling
    val logBackdrop = rememberGraphicsLayer()
    var headerPx by remember { mutableIntStateOf(0) }
    val headerDp = with(density) { headerPx.toDp() }
    // standalone 模式由组件自己处理底部系统导航栏 inset；embedded 由外层 bottomInset 负责
    val systemNavBarBottom = if (embedded) 0.dp
        else WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val listBottomPad = bottomInset + systemNavBarBottom

    Scaffold(
        topBar = {},
        containerColor = glassPageContainerColor(),
        // 两种模式都由组件自己处理 inset，Scaffold 不再重复预留
        contentWindowInsets = WindowInsets(0, 0, 0, 0)
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            // ── 底层：可滚动内容（录制供玻璃头采样），顶部预留 headerDp ──
            Box(
                Modifier
                    .fillMaxSize()
                    .drawWithContent {
                        // 滚动/甩动期间跳过重录整表到图形层：每帧 record 整个可滚动列表是
                        // 滑动卡顿的主因（2.9.0 之前无玻璃头录制故更顺）。滚动中直接画内容，
                        // 玻璃头采样停留在滚动前的画面；手指抬起、滚动结束后下一帧自动重录刷新。
                        if (glassActive && !listState.isScrollInProgress && !quickScrolling) {
                            logBackdrop.record(
                                density = this@drawWithContent,
                                layoutDirection = layoutDirection,
                                size = IntSize(size.width.toInt(), size.height.toInt())
                            ) {
                                this@drawWithContent.drawContent()
                            }
                            drawLayer(logBackdrop)
                        } else {
                            drawContent()
                        }
                    }
            ) {
                // ── 日志列表 ────────────────────────────────────────────
                if (filteredEntries.isEmpty()) {
                    Box(
                        Modifier.fillMaxSize().padding(top = headerDp).padding(16.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = when {
                                !loaded -> "加载中…"
                                searchQuery.isNotEmpty() || selectedTag != null -> "无匹配日志"
                                else -> "暂无日志"
                            },
                            fontSize = 14.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                        )
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        reverseLayout = true,
                        // 左右只留 2dp：日志行长、折行多，边距越大可用宽度越少
                        modifier = Modifier.fillMaxSize().padding(horizontal = 2.dp),
                        verticalArrangement = Arrangement.Top,
                        // top/bottom 仍是物理方向：reverseLayout 只把「起点」挪到屏幕底部，
                        // 起点留白取的是 contentPadding.bottom，top 依然留给屏幕顶部。
                        // 底部要留出悬浮底栏（含系统导航栏）的高度，否则最新一条会被压在底栏下；
                        // 顶部留出玻璃头高度，滚到最早一条时不会穿到玻璃头下面。
                        contentPadding = PaddingValues(top = 8.dp + headerDp, bottom = 8.dp + listBottomPad)
                    ) {
                        itemsIndexed(
                            displayList,
                            // key 与内容解耦:按轮卡片若把 startLineNumber 纳入 key,500 条滑动窗口
                            // 丢弃旧条目时 key 会变化,锚点失效、卡片被重建,手动翻看时视图会自己跳
                            key = { _, item ->
                                when (item) {
                                    is LogEntry -> "e-${item.lineNumber}"
                                    is LogRunEntry -> "r-${item.runIndex}"
                                    else -> item.hashCode().toString()
                                }
                            }
                        ) { index, item ->
                            when (item) {
                                is LogEntry -> {
                                    // 账号分组：与更早那条日志账号不同，说明这里是本组最早一条，
                                    // 在它上方插分割线与账号标题（组内各行不再重复 [账号N]）
                                    val account = logAccountOf(item.body)
                                    val previous = (displayList.getOrNull(index + 1) as? LogEntry)
                                        ?.let { logAccountOf(it.body) }
                                    Column {
                                        if (account != null && account != previous) {
                                            AccountHeader(item.accountTitle ?: account, showDivider = index + 1 < displayList.size)
                                        }
                                        LogEntryCard(item, showIcon = !compactLog)
                                    }
                                }
                                is LogRunEntry -> RunEntryCard(
                                    run = item,
                                    selectedTag = selectedTag,
                                    searchQuery = searchQuery,
                                    collapseAll = collapseAll,
                                    itemIndex = index,
                                    showIcon = !compactLog,
                                    onExpand = { idx ->
                                        // 记录展开前的收起高度,供定位时判断"高度已测量完成"
                                        revealBaseline = listState.layoutInfo.visibleItemsInfo
                                            .firstOrNull { it.index == idx }?.size ?: -1
                                        revealIndex = idx
                                    }
                                )
                                else -> Unit
                            }
                        }
                    }
                }
            }
            // ── 右侧快速滑动滚轮：仅在当前列表可滚动时显示，点击/拖动可快速跳转 ──
            if (displayList.size > 1) {
                LogQuickScrollbar(
                    listState = listState,
                    itemCount = displayList.size,
                    // 滚轮是瞬时 scrollToItem，不会触发 isScrollInProgress，
                    // 这里同步记下「人手动跳走了」，否则下一次日志刷新会把位置抢回最新一条
                    onScrollingChanged = { quickScrolling = it; if (it) userLeftBottom = true },
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(top = headerDp + 8.dp, bottom = listBottomPad, end = 3.dp)
                        .width(12.dp)
                        .fillMaxHeight()
                )
            }
            // ── 上层：沉浸式玻璃头（顶栏 + 分类条 + 条数 + 搜索）──
            GlassSurface(
                backdrop = if (glassActive) logBackdrop else null,
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .onSizeChanged { headerPx = it.height }
            ) {
                Column(Modifier.fillMaxWidth()) {
                    if (searchExpanded) {
                        // 与参考交互一致：搜索展开后顶栏变为 < + 搜索框，< 只收拢搜索、不退出页面。
                        Column(Modifier.fillMaxWidth().then(if (!embedded) Modifier.statusBarsPadding() else Modifier)) {
                            Row(
                                Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IconButton(onClick = { searchExpanded = false }) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                        contentDescription = "收拢搜索",
                                        tint = MiuixTheme.colorScheme.onBackground
                                    )
                                }
                                LiquidGlassSearchField(
                                    value = searchQuery,
                                    onValueChange = { searchQuery = it },
                                    modifier = Modifier.weight(1f).padding(end = 12.dp),
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Filled.Search,
                                            contentDescription = "搜索",
                                            tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                            modifier = Modifier.padding(start = 12.dp)
                                        )
                                    },
                                    trailingIcon = {
                                        if (searchQuery.isNotEmpty()) {
                                            Text(
                                                "×",
                                                fontSize = 16.sp,
                                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                                modifier = Modifier.padding(end = 12.dp).clickable { searchQuery = "" }
                                            )
                                        }
                                    }
                                )
                            }
                        }
                    } else {
                        LogTopBar(
                            // 标题不再重复当前分类名（分类条上已有选中态），条数并到标题里，
                            // 省掉原来常驻的第二行文字，页面更干净。
                            title = "日志 · 共 ${filteredEntries.size} 条",
                            statusBars = !embedded,
                            transparentBackground = true,
                            actions = {
                                // 按轮查看时提供一键收拢/展开:折叠后只剩各轮标题行,便于快速定位轮次
                                if (viewMode == LogViewMode.BY_RUN) {
                                    Text(
                                        text = if (collapseAll) "展开" else "收拢",
                                        fontSize = 14.sp,
                                        color = MiuixTheme.colorScheme.primary,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable { collapseAll = !collapseAll }
                                            .padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                    // 收拢与搜索均为高频操作，独立留空避免误触。
                                    Spacer(Modifier.width(8.dp))
                                }
                                IconButton(onClick = { searchExpanded = true }) {
                                    Icon(
                                        imageVector = Icons.Filled.Search,
                                        contentDescription = "展开搜索",
                                        tint = MiuixTheme.colorScheme.onBackground
                                    )
                                }
                            },
                            onBack = onBack,
                            onExport = {
                                // 导出当前能看到的全部分段（总量受读取预算约束），分段后仍是若干小文件
                                val targets = currentTab.types.flatMap { recentLogFiles(it.forAccount(account), tailReadBytes()) }
                                if (targets.isEmpty()) {
                                    ToastUtil.show(context, LogActionPolicy.exportEmptyText())
                                } else {
                                    scope.launch {
                                        // 导出要读本地日志并写共享目录，放到 IO 线程避免大日志卡主线程
                                        val exported = withContext(Dispatchers.IO) {
                                            targets.mapNotNull { FileUtil.exportFile(it) }
                                        }
                                        if (exported.size == targets.size) {
                                            ToastUtil.show(
                                                context,
                                                LogActionPolicy.exportedText(exported.size, exported.first().path)
                                            )
                                        } else {
                                            ToastUtil.show(context, LogActionPolicy.exportFailedText())
                                        }
                                    }
                                }
                            },
                            onClear = {
                                scope.launch {
                                    val types = currentTab.types
                                    val targets = types.flatMap { it.forAccount(account) }
                                    // 清空本地镜像 + 宿主私有目录正本都在 IO 线程完成：只清本地镜像的话，
                                    // 下一轮增量拉取会按「远端更长」把内容再补回来，看起来像清空失败
                                    val ok = withContext(Dispatchers.IO) {
                                        var allCleared = true
                                        targets.forEach { if (!FileUtil.clearFile(it)) allCleared = false }
                                        if (account != "") HostLogSync.clear(types.map { if (account == null) it.prefix else "runtime.$account" })
                                        allCleared
                                    }
                                    // 部分删除失败也刷新列表并明确提示，不再静默跳过
                                    entries = withContext(Dispatchers.IO) {
                                        mergeLogParts(
                                            types.map {
                                                readers.getValue(it).reload(it.forAccount(account))
                                            }
                                        )
                                    }
                                    searchQuery = ""
                                    selectedTag = null
                                    ToastUtil.show(
                                        context,
                                        if (ok) LogActionPolicy.clearDoneText()
                                        else LogActionPolicy.clearFailedText()
                                    )
                                }
                            },
                            onShare = {
                                // 分享弹窗支持「最新整份」与按时间筛选，选中时段只导出该分类的原始日志
                                showLogShare(activity, currentTab, account, logNames)
                            }
                        )
                    }
                    // ── 分类标签条:横向滚动,选中项胶囊高亮；长按拖动自由排序 ──
                    if (account != null) RuntimeAccountBar(account, logNames) { selectedAccount = it }
                    val enabledTabs = remember(tabsVersion) { LogTab.enabledEntries }
                    val tabListState = rememberLazyListState()
                    var draggingTab by remember { mutableStateOf<LogTab?>(null) }
                    var dragAnchorCenter by remember { mutableFloatStateOf(0f) }
                    var dragDistance by remember { mutableFloatStateOf(0f) }
                    val reorderDragging: () -> Unit = reorder@{
                        val dragged = draggingTab ?: return@reorder
                        val tabs = LogTab.enabledEntries
                        val from = tabs.indexOf(dragged)
                        if (from < 0) return@reorder
                        val pointer = dragAnchorCenter + dragDistance
                        val target = tabListState.layoutInfo.visibleItemsInfo
                            .filter { it.index in tabs.indices }
                            .minByOrNull { kotlin.math.abs(it.offset + it.size / 2f - pointer) }
                            ?: return@reorder
                        if (target.index != from) {
                            val reordered = tabs.toMutableList()
                            reordered.add(target.index, reordered.removeAt(from))
                            LogTab.updateOrder(reordered)
                            orderDirty = true
                            tabsVersion++
                        }
                    }
                    // 拖到左右边缘时继续滚动，长分类列表也能一次拖到任意位置。
                    LaunchedEffect(draggingTab) {
                        if (draggingTab == null) return@LaunchedEffect
                        val edge = with(density) { 40.dp.toPx() }
                        while (draggingTab != null) {
                            val layout = tabListState.layoutInfo
                            val pointer = dragAnchorCenter + dragDistance
                            val delta = when {
                                pointer < layout.viewportStartOffset + edge -> -10f
                                pointer > layout.viewportEndOffset - edge -> 10f
                                else -> 0f
                            }
                            if (delta != 0f) {
                                tabListState.dispatchRawDelta(delta)
                                reorderDragging()
                            }
                            delay(16)
                        }
                    }
                    // 只有选中项不可见或边缘被裁切时才滚动；完整可见时保留用户当前浏览位置。
                    LaunchedEffect(currentTab, enabledTabs) {
                        if (draggingTab != null) return@LaunchedEffect
                        val index = enabledTabs.indexOf(currentTab)
                        if (index < 0) return@LaunchedEffect
                        val layout = tabListState.layoutInfo
                        val item = layout.visibleItemsInfo.firstOrNull { it.index == index }
                        val clipped = item != null &&
                            (item.offset < layout.viewportStartOffset ||
                                item.offset + item.size > layout.viewportEndOffset)
                        if (item == null || clipped) {
                            tabListState.scrollToItem(index)
                        }
                    }
                    if (!searchExpanded && categoryDropdown) {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                GlassCapsule(modifier = Modifier.clickable { categoryMenuExpanded = !categoryMenuExpanded }) {
                                    Text(
                                        text = currentTab.label,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MiuixTheme.colorScheme.primary
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = if (categoryMenuExpanded) "▴" else "▾",
                                        fontSize = 12.sp,
                                        color = MiuixTheme.colorScheme.primary
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "点击切换分类",
                                    fontSize = 12.sp,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                )
                            }
                            if (categoryMenuExpanded) {
                                Spacer(Modifier.height(6.dp))
                                Column(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(MiuixTheme.colorScheme.surface)
                                        .padding(6.dp)
                                ) {
                                    enabledTabs.forEach { tab ->
                                        val selected = tab == currentTab
                                        Row(
                                            Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(10.dp))
                                                .clickable {
                                                    if (tab != currentTab) {
                                                        currentTabName = tab.name
                                                        searchQuery = ""
                                                        selectedTag = null
                                                    }
                                                    categoryMenuExpanded = false
                                                }
                                                .padding(horizontal = 12.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = tab.label,
                                                fontSize = 14.sp,
                                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                                color = if (selected) MiuixTheme.colorScheme.primary
                                                else MiuixTheme.colorScheme.onSurface,
                                                modifier = Modifier.weight(1f)
                                            )
                                            if (selected) {
                                                Text(
                                                    text = "当前",
                                                    fontSize = 12.sp,
                                                    color = MiuixTheme.colorScheme.primary
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (!searchExpanded && !categoryDropdown) {
                        LazyRow(
                            Modifier.fillMaxWidth(),
                            state = tabListState,
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            items(enabledTabs, key = { it.name }) { tab ->
                                val selected = tab == currentTab
                                val onSelect = {
                                    if (tab != currentTab) {
                                        currentTabName = tab.name
                                        searchQuery = ""
                                        selectedTag = null
                                    }
                                }
                                val dragModifier = Modifier.pointerInput(tab) {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = {
                                            val tabs = LogTab.enabledEntries
                                            val index = tabs.indexOf(tab)
                                            val item = tabListState.layoutInfo.visibleItemsInfo
                                                .firstOrNull { it.index == index }
                                            if (item != null) {
                                                dragAnchorCenter = item.offset + item.size / 2f
                                                dragDistance = 0f
                                                draggingTab = tab
                                            }
                                        },
                                        onDrag = { change, amount ->
                                            change.consume()
                                            dragDistance += amount.x
                                            reorderDragging()
                                        },
                                        onDragEnd = {
                                            draggingTab = null
                                            if (LogActionPolicy.shouldSaveOrder(orderDirty)) {
                                                orderDirty = false
                                                saveLogTabOrder(context)
                                            }
                                        },
                                        onDragCancel = {
                                            draggingTab = null
                                            if (LogActionPolicy.shouldSaveOrder(orderDirty)) {
                                                orderDirty = false
                                                saveLogTabOrder(context)
                                            }
                                        }
                                    )
                                }
                                val label: @Composable () -> Unit = {
                                    Text(
                                        text = tab.label,
                                        fontSize = 14.sp,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (selected) MiuixTheme.colorScheme.primary
                                        else MiuixTheme.colorScheme.onSurfaceVariantSummary
                                    )
                                }
                                // 选中态用独立液玻胶囊，与底栏选中液滴同一套观感；未选中保持纯文字。
                                if (selected) {
                                    GlassCapsule(modifier = dragModifier.clickable(onClick = onSelect)) { label() }
                                } else {
                                    Box(
                                        dragModifier
                                            .clickable(onClick = onSelect)
                                            .padding(horizontal = 14.dp, vertical = 6.dp)
                                    ) { label() }
                                }
                            }
                        }
                        // 条数已并入顶栏标题，这里平时不再占一行；只在拖动分类时提示松手保存。
                        if (draggingTab != null) {
                            Text(
                                text = "拖动分类排序，松手保存",
                                fontSize = 12.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 4.dp)
                            )
                        }
                    }
                }
            }
            // 不在底部时显示「回到底部」，滑回底部自动隐藏；点击即跳到最新一条
            // 只留一个悬浮箭头：不再画白色圆形底，和底栏一样直接“浮”在内容上
            if (!atBottom && displayList.isNotEmpty()) {
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 6.dp, bottom = listBottomPad + 22.dp)
                        .clickable {
                            scope.launch { listState.scrollToItem(0) }
                        }
                        .padding(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.KeyboardArrowDown,
                        contentDescription = "回到底部",
                        tint = MiuixTheme.colorScheme.primary,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }
        }
    }
}

private enum class LogEntryTone { NORMAL, MUTED, ERROR }

/** 按正文关键词把日志分成普通/中性/错误三档，用于时间轴圆点和错误高亮。 */
private fun logEntryTone(body: String): LogEntryTone = when {
    body.contains("封禁") || body.contains("暂时无法使用蚂蚁森林") || body.contains("失败") || body.contains("错误") ||
            body.contains("异常") || body.contains("崩溃") || body.contains("🚫") -> LogEntryTone.ERROR
    body.contains("比赛") || body.contains("情况") || body.contains("VS") || body.contains("跳过") -> LogEntryTone.MUTED
    else -> LogEntryTone.NORMAL
}

// ── 日志行排版规格 ───────────────────────────────────────────────────────────
// 每一行是一段话：`时间 + 模块名 + 图标 + 正文`，四段同字号同行高，正文折行回到行首。
// 时间用等宽数字（tnum），模块名补到固定四列，图标与正文因此永远从同一列开始。
private val LOG_TEXT_SIZE = 13.sp
// 行高只比字号高 3sp：日志常两三行折行，原来 18sp 的行距在密集列表里显得很空
private val LOG_TEXT_LINE = 16.sp

/** 短模块名补回完整名字（同一模块在日志里有多种写法）；不认识的保持原样。 */
private val LOG_TITLE_ALIAS = mapOf(
    "森林" to "蚂蚁森林",
    "海洋" to "神奇海洋",
    "物种" to "神奇物种",
    "庄园" to "蚂蚁庄园",
    "新村" to "蚂蚁新村",
    "农场" to "芭芭农场",
    "金豆" to "金豆乐园",
    "收能量" to "收取能量",
    "经营" to "绿色经营",
    "会员" to "会员任务",
    "运动" to "运动任务",
    "账号级限制" to "账号限制",
    "账号已限制" to "账号限制",
    "会员积分秒杀" to "积分秒杀"
)

/**
 * 模块名收敛到四字：命中前缀就把余下的字退给正文，所以「好运卡任务状态」是
 * 「好运卡 + 任务状态」、「健康岛红包碎片兑换」是「健康岛 + 兑换」。
 * <p>第三项是要挪到正文开头的字：「已调度库存刷新」显示成「库存刷新 + 已调度」。
 * <p>只放长名（四字及以上）和明确的短名，避免「森林阅读」这类被误拆成「蚂蚁森林 + 阅读」。
 */
private val LOG_TITLE_PREFIX = listOf(
    Triple("已调度库存刷新", "库存刷新", "已调度"),
    Triple("已调度整点秒杀", "整点秒杀", "已调度"),
    Triple("已调度整点校时", "整点校时", "已调度"),
    Triple("已接收界面推送", "界面推送", "已接收"),
    Triple("运行中途网络", "运行网络", "中途"),
    Triple("有效的合约", "有效合约", ""),
    Triple("执行蹲点收取", "蹲点收取", ""),
    Triple("添加蹲点投喂", "蹲点投喂", ""),
    Triple("添加蹲点收取", "蹲点收取", ""),
    Triple("添加定时睡觉", "定时睡觉", ""),
    Triple("定时点匹配", "定时匹配", ""),
    Triple("领奖接口限流", "接口限流", ""),
    Triple("青春特权道具", "青春道具", ""),
    Triple("收取PK能量", "PK能量", ""),
    Triple("农场肥料汇总", "肥料汇总", ""),
    Triple("金豆芝麻粒换豆", "芝麻换豆", ""),
    Triple("理财稳当当签到", "理财稳当当", ""),
    Triple("视频红包钱包", "视频红包", ""),
    Triple("好运卡任务状态", "好运卡", ""),
    Triple("健康岛红包碎片", "健康岛", ""),
    Triple("会员积分秒杀", "积分秒杀", ""),
    Triple("芝麻粒乐游记", "芝麻乐游记", ""),
    Triple("助农行动", "助农行动", ""),
    Triple("农场广告", "农场广告", ""),
    Triple("限时挑战", "限时挑战", ""),
    Triple("饲料任务", "饲料任务", ""),
    Triple("当前为芭芭农场 team 模式（合种/帮帮种已开启）", "芭芭农场", "当前模式"),
    Triple("已错过小鸡今日睡觉时间", "小鸡睡觉", "今日时间已错过"),
    Triple("当前为普通单人农场模式", "农场模式", "普通单人"),
    Triple("好家无忧卡开始执行", "好家无忧卡", "开始执行"),
    Triple("青春特权执行开始", "青春特权", "执行开始"),
    Triple("检测到支付宝拒绝访问弹窗", "支付宝", "检测到访问弹窗"),
    Triple("未加入PK排行榜", "PK排行榜", "未加入"),
    Triple("清理配置里的废弃键", "清理配置", "废弃键"),
    Triple("合种列表刷新", "合种列表", "刷新"),
    Triple("受控通道触发", "受控通道", "触发"),
    Triple("添加蹲点收摊", "蹲点收摊", ""),
    Triple("排期被覆盖", "排期覆盖", ""),
    Triple("实体红包任务：实体红包任务=", "实体红包", "任务="),
    Triple("自动切号登录", "自动切号", ""),
    Triple("当日奖励已领取", "当日奖励", ""),
    Triple("兑换", "碎片兑换", "")
).sortedByDescending { it.first.length }

/**
 * 句首不是模块名的固定句式。
 * <p>这些行如果照常取名，会把「开始处理第」「开始处理子任」当成模块名，
 * 图标就插到句子中间去了（开始处理第 📃 1 轮…）。命中后整行按正文处理。
 */
private val LOG_TITLE_NOT_NAME = listOf("开始处理")

/** 模块名最多六个汉字宽：够放下「体育乐游记」，再长就整段算正文。 */
private const val LOG_TITLE_MAX = 6

/** 显示列宽：名字补齐到四列，四字名因此紧贴图标，不再空两格。 */
private const val LOG_TITLE_COLUMN = 4

/**
 * 图标被写在名字中间的少数长名。
 * <p>只有拼起来落在这张表里才把图标挪到名字之后，其余行一律按「模块名 + 状态图标 + 正文」切分，
 * 免得把「其他任务✅本轮完成」错并成「其他任务本轮」。
 */
private val LOG_TITLE_WITH_ICON = setOf(
    "种花大作战",
    "体育乐游记",
    "芝麻粒乐游记",
    "会员积分秒杀",
    "添加蹲点收取",
    "添加蹲点收摊"
)

/** 一行拆出来的排版单元：图标、模块名（可空）、正文、所属账号。 */
private data class LogLineParts(
    val icon: String,
    val title: String?,
    val text: String,
    val account: String?
)

/** 用于识别行内图标（emoji）的码点区间，覆盖常见符号/箭头/图形。 */
private val LOG_EMOJI_RANGES = intArrayOf(
    0x2190, 0x21FF, 0x2300, 0x23FF, 0x25A0, 0x25FF, 0x2600, 0x27BF,
    0x2900, 0x297F, 0x2B00, 0x2BFF, 0x1F000, 0x1FAFF
)

private fun isLogEmoji(cp: Int): Boolean {
    var i = 0
    while (i < LOG_EMOJI_RANGES.size) {
        if (cp >= LOG_EMOJI_RANGES[i] && cp <= LOG_EMOJI_RANGES[i + 1]) return true
        i += 2
    }
    return cp == 0x203C || cp == 0x2049 || cp == 0x2122 || cp == 0x2139 ||
            cp == 0x3030 || cp == 0x303D || cp == 0x3297 || cp == 0x3299
}

/** 正文没有自带图标时，按日志分组给一个固定图标，保证每行都有且只有一列图标。 */
private fun logTagIcon(tag: String?): String = when (tag?.uppercase()) {
    "DEBUG" -> "🌐"
    "ERROR" -> "⚠️"
    "RUNTIME" -> "⚙️"
    "FOREST" -> "🌲"
    "FARM" -> "🌱"
    "GOLDENBEANS" -> "🫘"
    "OTHER" -> "📝"
    "INFO" -> "💬"
    "TOTAL" -> "🧾"
    "FRIEND", "MODULE_FRIEND" -> "👥"
    "PROTECT" -> "🛡️"
    "SPECIES" -> "🦕"
    "OCEAN" -> "🌊"
    "MEMBER" -> "🎫"
    "ORCHARD" -> "🌳"
    "STALL" -> "🏘️"
    "SPORTS" -> "🏃"
    else -> "📄"
}

/** 行首的账号前缀：[账号1]；展示时抽出来做分组标题，不再跟着每一行重复。 */
private val LOG_ACCOUNT_PREFIX = Regex("^\\[(账号\\d+)]")

/** 取一条日志所属账号（未识别时为 null）。 */
private fun LogEntry.matchesBody(query: String): Boolean =
    accountTitle?.contains(query, ignoreCase = true) == true ||
        (if (accountTitle != null) body.substringAfter(']') else body).contains(query, ignoreCase = true)

private fun logAccountOf(body: String): String? =
    LOG_ACCOUNT_PREFIX.find(body)?.groupValues?.getOrNull(1)

/** 从 [from] 起取一个完整图标（含变体选择符、零宽连接符与肤色修饰）；不是图标返回 null。 */
private fun logEmojiAt(text: String, from: Int): IntRange? {
    if (from >= text.length) return null
    val cp = Character.codePointAt(text, from)
    if (!isLogEmoji(cp)) return null
    var end = from + Character.charCount(cp)
    while (end < text.length) {
        val next = Character.codePointAt(text, end)
        val joined = next == 0xFE0F || next == 0xFE0E || next == 0x200D ||
                next in 0x1F3FB..0x1F3FF
        if (!joined) break
        end += Character.charCount(next)
        if (next == 0x200D && end < text.length) {
            end += Character.charCount(Character.codePointAt(text, end))
        }
    }
    return from until end
}

/** 模块名允许的字符：汉字与全角字母数字，英文字母数字也算（AI、NPC 这类名字）。 */
private fun isLogTitleChar(c: Char): Boolean =
    c in '\u4e00'..'\u9fff' || (c.isLetterOrDigit() && c.code < 0x2E80)

/** 模块名首字必须是汉字或大写字母：避免把「147胜」「1v1赛」这类比分行当成模块名。 */
private fun canStartLogTitle(c: Char): Boolean =
    c in '\u4e00'..'\u9fff' || c in 'A'..'Z'

/** 去掉正文开头的分隔符与残留图标，正文不再以符号开头。 */
private fun trimLogSeparator(text: String): String =
    text.dropWhile {
        it.isWhitespace() || it == '\uFE0F' || it == '|' || it == '，' || it == ',' ||
                it == '、' || it == ':' || it == '：' || it == '-' || it == '—' ||
                it == '#' || it == '·'
    }

/**
 * 按固定列拆行：`模块名 + 图标 + 正文`。
 *
 * <p>模块名不再「取前四个字」：那样会把「种花大作战」「体育乐游记」切成
 * 「种花大作💐战」「体育乐游✅记」。现在整段取连续的汉字/字母/数字，
 * 中间夹一个图标也算进名字（种花大作💐战 → 种花大作战），
 * 只有超过 [LOG_TITLE_MAX] 个字才把多出来的部分退回正文。
 * <p>行首图标（⛔账号级限制）一并摘下来放到模块名之后，
 * 因此图标永远在名字右边，正文起点固定在同一列。
 */
/**
 * 详细日志的白话注解：只解释容易误解的术语，按顺序取第一条命中，命中不到就不加。
 * <p>简略模式（关闭「日志详略」）完全不加，保持原始短句。
 */
private val LOG_VERBOSE_NOTES = listOf(
    "熔断" to "（请求失败太多，已自动暂停该模块，属保护不是故障）",
    "本轮无操作" to "（这一轮没有需要执行的任务）",
    "无响应" to "（服务端没有返回数据）",
    "风控" to "（触发了支付宝账号风控）",
    "限流" to "（请求太快被服务端限速）",
    "已暂停至" to "（到时间会自动恢复）",
    "待领取" to "（有奖励还没领）"
)

private fun logVerboseNote(text: String): String {
    if (text.isEmpty()) {
        return ""
    }
    for (pair in LOG_VERBOSE_NOTES) {
        if (pair.second.isNotEmpty() && text.contains(pair.first)) {
            return pair.second
        }
    }
    return ""
}

private fun splitLogLine(body: String, tag: String?, showIcon: Boolean = true): LogLineParts {
    val accountMatch = LOG_ACCOUNT_PREFIX.find(body)
    val account = accountMatch?.groupValues?.getOrNull(1)
    var content = if (accountMatch == null) body else body.substring(accountMatch.range.last + 1).trimStart()
    // 固定句式单独排版：开始执行全部任务 → 全部任务 ⭐ 开始执行
    if (content == "开始执行全部任务") {
        return LogLineParts("⭐️", "全部任务", "开始执行", account)
    }
    // 行首图标属于图标列，不属于正文
    var leadingIcon: String? = null
    logEmojiAt(content, 0)?.let { range ->
        leadingIcon = content.substring(range.first, range.last + 1)
        content = trimLogSeparator(content.substring(range.last + 1))
    }
    // 模块名：连续的名字字符，最多 LOG_TITLE_MAX 个
    val name = StringBuilder()
    var cursor = 0
    // 长模块名先按前缀收敛（好运卡任务状态 → 好运卡），余下的字自然退回正文
    val prefixHit = LOG_TITLE_PREFIX.firstOrNull { content.startsWith(it.first) }
    if (prefixHit != null) {
        name.append(prefixHit.first)
        cursor = prefixHit.first.length
    } else {
        while (cursor < content.length && name.length < LOG_TITLE_MAX) {
            val c = content[cursor]
            if (!isLogTitleChar(c) || (name.isEmpty() && !canStartLogTitle(c))) {
                break
            }
            name.append(c)
            cursor++
        }
    }
    var rawTitle = name.toString()
    var innerIcon: String? = null
    // 只有「图标写在名字中间」且拼起来正好是已知长名时才合并（种花大作💐战 → 种花大作战）；
    // 否则图标一律算状态图标（其他任务✅本轮完成 → 模块名「其他任务」+ ✅ + 本轮完成）
    if (cursor < content.length && rawTitle.isNotEmpty()) {
        val emoji = logEmojiAt(content, cursor)
        if (emoji != null) {
            var next = emoji.last + 1
            val tail = StringBuilder()
            while (next < content.length && rawTitle.length + tail.length < LOG_TITLE_MAX &&
                isLogTitleChar(content[next])
            ) {
                tail.append(content[next])
                next++
            }
            val merged = rawTitle + tail
            if (tail.isNotEmpty() && merged in LOG_TITLE_WITH_ICON) {
                rawTitle = merged
                innerIcon = content.substring(emoji.first, emoji.last + 1)
                cursor = next
            }
        }
    }
    var afterName = trimLogSeparator(content.substring(cursor))
    val statusIcon = logEmojiAt(afterName, 0)?.let { afterName.substring(it.first, it.last + 1) }
    if (statusIcon != null) {
        afterName = trimLogSeparator(afterName.substring(statusIcon.length))
    }
    // 原名里的定语挪到正文开头：已调度库存刷新 → 库存刷新 + 已调度
    val moved = prefixHit?.third.orEmpty()
    if (moved.isNotEmpty()) {
        afterName = if (afterName.isEmpty()) moved else moved + afterName
    }
    val title = prefixHit?.second ?: LOG_TITLE_ALIAS[rawTitle] ?: rawTitle
    val icon = if (!showIcon) "" else (innerIcon ?: statusIcon ?: leadingIcon ?: logTagIcon(tag))
    // 固定句式的行整体当正文：否则「开始处理第」「开始处理子任」会被当成模块名，图标插进句子中间
    if (rawTitle.length < 2 || (afterName.isEmpty() && prefixHit == null) ||
        LOG_TITLE_NOT_NAME.any { content.startsWith(it) }
    ) {
        // PK 森友的能量球日志原文不带模块名，空白列补成「收取能量」，后面不再空一大格
        if (content.contains("(PK森友)")) {
            return LogLineParts(icon, "收取能量", content, account)
        }
        return LogLineParts(icon, null, afterName.ifEmpty { trimLogSeparator(content) }, account)
    }
    return LogLineParts(icon, title, afterName, account)
}

/**
 * 参照 GR 的记录页：`时间 · 模块名 图标 正文`。
 *
 * <p>整行一个 Text、同一字号：时间用等宽数字（tnum），毫秒位不会左右跳；
 * 模块名补到固定四列，图标与正文因此落在同一竖列；正文折行后回到行首，整行宽度都能用上。
 * 级别只由分隔圆点的颜色表达，时间与正文始终保持正常文字色，不做整片飘红。
 */
@Composable
fun LogTimelineRow(entry: LogEntry, showIcon: Boolean = true) {
    val tone = logEntryTone(entry.body)
    val dotColor = when (tone) {
        LogEntryTone.ERROR -> Color(0xFFFF3B30)
        LogEntryTone.MUTED -> Color(0xFFB8B8B8)
        else -> Color(0xFF34C759)
    }
    val timeColor = MiuixTheme.colorScheme.onSurface
    val bodyColor = MiuixTheme.colorScheme.onBackground
    val parts = remember(entry.body, entry.tag, showIcon) { splitLogLine(entry.body, entry.tag, showIcon) }
    // 详细模式：给术语补一句白话说明，省得看不懂「熔断/无响应」到底是不是故障
    val verbose = AppConfig.INSTANCE.logVerboseDetail ?: true
    val note = remember(entry.body, verbose) { if (verbose) logVerboseNote(parts.text) else "" }
    val line = remember(entry.body, entry.tag, dotColor, timeColor, bodyColor, showIcon, note) {
        buildAnnotatedString {
            withStyle(SpanStyle(color = timeColor, fontFeatureSettings = "tnum")) {
                append(entry.time ?: "")
                append(' ')
            }
            // 圆点比分隔符再大一号：颜色就是级别（绿=正常、灰=中性、红=错误），文字不染色
            withStyle(SpanStyle(
                color = dotColor,
                fontWeight = FontWeight.Bold,
                fontSize = LOG_TEXT_SIZE * 1.4f
            )) {
                append('·')
            }
            append(' ')
            // 模块名一律占满四列：四字名不加空格直接接图标，短名才补，图标列因此不会左右晃
            val title = parts.title
            if (title != null) {
                withStyle(SpanStyle(fontWeight = FontWeight.Medium, color = bodyColor)) {
                    append(title)
                }
                // 去掉图标的行不再补满四列，文字直接顺位接上，不留空档
                if (showIcon && title.length < LOG_TITLE_COLUMN) {
                    append("\u3000".repeat(LOG_TITLE_COLUMN - title.length))
                }
            } else if (showIcon) {
                append("\u3000".repeat(LOG_TITLE_COLUMN))
            }
            append(parts.icon)
            if (parts.text.isNotEmpty()) {
                append(' ')
                append(parts.text)
            }
            if (note.isNotEmpty()) {
                withStyle(SpanStyle(color = Color(0xFFB8B8B8))) {
                    append(' ')
                    append(note)
                }
            }
        }
    }
    Text(
        text = line,
        // 行间距交给 lineHeight，这里只留 1dp 视觉分隔，右侧不再额外留白
        modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp),
        fontSize = LOG_TEXT_SIZE,
        lineHeight = LOG_TEXT_LINE,
        color = bodyColor
    )
}

/** 单条日志卡片沿用统一时间轴格式。 */
@Composable
fun LogEntryCard(entry: LogEntry, showIcon: Boolean = true) {
    LogTimelineRow(entry, showIcon)
}

/** 账号分组标题：切换账号时插一条分割线，组内每行不再重复 [账号N]。 */
@Composable
private fun AccountHeader(account: String, showDivider: Boolean) {
    Column(Modifier.fillMaxWidth().padding(top = if (showDivider) 6.dp else 1.dp, bottom = 2.dp)) {
        if (showDivider) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(MiuixTheme.colorScheme.onBackground.copy(alpha = 0.16f))
            )
            Spacer(Modifier.height(5.dp))
        }
        Text(
            text = account,
            fontSize = LOG_TEXT_SIZE,
            fontWeight = FontWeight.SemiBold,
            color = MiuixTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 2.dp)
        )
    }
}

/** 右侧快速滑动滚轮：点击/拖动快速跳转日志位置。 */
@Composable
private fun LogQuickScrollbar(listState: LazyListState, itemCount: Int, onScrollingChanged: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    var trackHeightPx by remember { mutableIntStateOf(0) }
    Box(
        modifier
            .onSizeChanged { trackHeightPx = it.height }
            .pointerInput(itemCount, trackHeightPx) {
                suspend fun scrollTo(y: Float) {
                    if (itemCount <= 1 || trackHeightPx <= 0) return
                    val reverseIndex = (y / trackHeightPx * itemCount).toInt().coerceIn(0, itemCount - 1)
                    // reverseLayout 下列表索引与视觉时间方向相反：上方旧时间，下方最新时间
                    listState.scrollToItem(itemCount - 1 - reverseIndex)
                }
                detectDragGestures(
                    onDragStart = { offset ->
                        onScrollingChanged(true)
                        scope.launch { scrollTo(offset.y) }
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        scope.launch { scrollTo(change.position.y) }
                    },
                    onDragEnd = { onScrollingChanged(false) },
                    onDragCancel = { onScrollingChanged(false) }
                )
            }
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawRoundRect(color = Color.Black.copy(alpha = 0.06f), cornerRadius = CornerRadius(6.dp.toPx()))
            val layout = listState.layoutInfo
            val viewport = layout.viewportEndOffset - layout.viewportStartOffset
            val first = listState.firstVisibleItemIndex +
                    if (viewport > 0) listState.firstVisibleItemScrollOffset.toFloat() / viewport else 0f
            val thumbHeight = (size.height / itemCount).coerceAtLeast(40.dp.toPx())
            val progress = if (itemCount <= 1) 0f else (1f - first / (itemCount - 1)).coerceIn(0f, 1f)
            val top = progress * (size.height - thumbHeight)
            drawRoundRect(
                color = Color.Black.copy(alpha = 0.28f),
                topLeft = Offset(0f, top),
                size = Size(size.width, thumbHeight),
                cornerRadius = CornerRadius(6.dp.toPx())
            )
        }
    }
}

/**
 * 一轮执行卡片:头部显示轮次序号与起止时间,点击展开/折叠本轮日志。
 * 默认展开;搜索时仅渲染匹配行(精确定位);选中 tag 时仅显示本轮内该 tag 的日志。
 */
@Composable
fun RunEntryCard(
    run: LogRunEntry,
    selectedTag: String? = null,
    searchQuery: String = "",
    collapseAll: Boolean = false,
    itemIndex: Int = -1,
    showIcon: Boolean = true,
    onExpand: (Int) -> Unit = {}
) {
    val shown = when {
        searchQuery.isNotBlank() -> run.entries.filter {
            (it.tag?.contains(searchQuery, ignoreCase = true) == true) ||
                    it.matchesBody(searchQuery)
        }
        selectedTag != null -> run.entries.filter { it.tag == selectedTag }
        else -> run.entries
    }
    // 单卡手动展开与全局收拢互不干扰:全局切换时统一重置,之后仍可单独点开某一轮
    var expanded by remember { mutableStateOf(!collapseAll) }
    LaunchedEffect(collapseAll) { expanded = !collapseAll }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(liquidGlassCardBrush())
            .padding(horizontal = 8.dp, vertical = 6.dp)
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {
                    expanded = !expanded
                    if (expanded && itemIndex >= 0) onExpand(itemIndex)
                },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "第 ${run.runIndex} 轮" + (run.startTime?.let { " · $it" } ?: ""),
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.primary
            )
            Text(
                text = "${shown.size} 条 · ${if (expanded) "收起" else "展开"}",
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
            )
        }
        if (expanded) {
            Spacer(Modifier.height(4.dp))
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                // 一轮里也可能切过账号：账号变化处同样用分割线隔开
                var lastAccount: String? = null
                for (entry in shown) {
                    val account = logAccountOf(entry.body)
                    if (account != null && account != lastAccount) {
                        AccountHeader(entry.accountTitle ?: account, showDivider = lastAccount != null)
                    }
                    if (account != null) {
                        lastAccount = account
                    }
                    LogTimelineRow(entry, showIcon)
                }
            }
        }
    }
}

/**
 * 通用顶部栏:返回图标 + 可选的操作图标(导入/导出/删除) + 横向 marquee 滚动的标题。
 * 仿 LSPosed 日志页样式。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LogTopBar(
    title: String,
    statusBars: Boolean = true,
    transparentBackground: Boolean = false,
    onBack: (() -> Unit)? = null,
    onImport: (() -> Unit)? = null,
    onExport: (() -> Unit)? = null,
    onClear: (() -> Unit)? = null,
    onShare: (() -> Unit)? = null,
    onExecute: (() -> Unit)? = null,
    subtitle: String? = null,
    actions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {},
) {
    Column(
        Modifier
            .fillMaxWidth()
            // 选了内置壁纸时顶栏改为透明：继续用 surface 会在页面上方留下一条与壁纸不连通的色带，
            // 顶栏文字已随壁纸反色，透出壁纸反而更整体。
            .then(
                if (transparentBackground || glassAmbientActive()) Modifier
                else Modifier.background(MiuixTheme.colorScheme.surface)
            )
            .then(if (statusBars) Modifier.statusBarsPadding() else Modifier)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "返回",
                        tint = MiuixTheme.colorScheme.onBackground
                    )
                }
            } else {
                // 嵌入主界面时无返回按钮，标题左对齐留出与有返回键时一致的边距
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(text = title, modifier = Modifier.basicMarquee(),
                    fontSize = if (subtitle == null) 18.sp else 16.sp,
                    fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onBackground,
                    maxLines = 1)
                if (!subtitle.isNullOrEmpty()) {
                    Text(text = subtitle, modifier = Modifier.basicMarquee(),
                        fontSize = 12.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        maxLines = 1)
                }
            }
            actions()
            if (onImport != null) {
                IconButton(onClick = onImport) {
                    // 导入图标:把 Upload 旋转 180°(朝下)与导出(朝上)区分
                    Icon(
                        imageVector = Icons.Filled.Upload,
                        contentDescription = "导入",
                        tint = MiuixTheme.colorScheme.onBackground,
                        modifier = Modifier.rotate(180f)
                    )
                }
            }
            if (onExport != null) {
                IconButton(onClick = onExport) {
                    Icon(
                        imageVector = Icons.Filled.Upload,
                        contentDescription = "导出",
                        tint = MiuixTheme.colorScheme.onBackground
                    )
                }
            }
            if (onClear != null) {
                IconButton(onClick = onClear) {
                    Icon(
                        imageVector = Icons.Filled.Delete,
                        contentDescription = "删除",
                        tint = MiuixTheme.colorScheme.onBackground
                    )
                }
            }
            if (onShare != null) {
                IconButton(onClick = onShare) {
                    Icon(
                        imageVector = Icons.Filled.Share,
                        contentDescription = "分享",
                        tint = MiuixTheme.colorScheme.onBackground
                    )
                }
            }
            if (onExecute != null) {
                IconButton(onClick = onExecute) {
                    Icon(
                        imageVector = Icons.Filled.PlayArrow,
                        contentDescription = "执行",
                        tint = MiuixTheme.colorScheme.onBackground
                    )
                }
            }
        }
    }
}

/**
 * 顶栏搜索展开态：与日志页一致，整条顶栏替换为「返回 + 搜索框」。
 * <p>返回只收拢搜索、不退出页面；收起后各页仍按自己的顶栏渲染。
 */
@Composable
fun SearchTopBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onCollapse: () -> Unit,
    statusBars: Boolean = true,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .then(if (statusBars) Modifier.statusBarsPadding() else Modifier)
            .background(MiuixTheme.colorScheme.surface)
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onCollapse) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "收拢搜索",
                    tint = MiuixTheme.colorScheme.onBackground
                )
            }
            LiquidGlassSearchField(
                value = query,
                onValueChange = onQueryChange,
                modifier = Modifier.weight(1f).padding(end = 12.dp),
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Filled.Search,
                        contentDescription = "搜索",
                        tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(start = 12.dp)
                    )
                },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        Text(
                            "×",
                            fontSize = 16.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.padding(end = 12.dp).clickable { onQueryChange("") }
                        )
                    }
                }
            )
        }
    }
}

/** 日志查看时默认从文件尾部读取的字节数(避免大文件全量加载导致卡顿) */
private const val MAX_TAIL_BYTES = 1024 * 1024L

/** 尾部读取字节上限:条数设置调大时同步放宽读取范围,但仍封顶避免超大文件拖垮页面 */
private const val TAIL_BYTES_CEILING = 8 * 1024 * 1024L

/** 日志查看时最多展示的条目数：由「日志设置 | 显示条数」配置，未配置时默认 500 */
private val maxLogEntries: Int
    get() = (AppConfig.INSTANCE.logMaxEntries ?: 500).coerceAtLeast(1)

// ── 日志正文精简（只作用于展示层，磁盘上的原始日志不动，导出/分享仍拿到全文）──
// 解析时就把整行报文/堆栈压成一句话，正文再也不会出现几百 KB 的原始报文，
// 因此不再需要按 8KB 截断正文。

/** 精简后单条正文上限：够读完一句话，又不会被长英文撑成豆腐块。 */
private const val SIMPLIFIED_BODY_MAX = 140

private fun Char.isCjkChar(): Boolean = this in '\u4e00'..'\u9fa5'

/** 报文里带中文结论的字段，例如 {"desc":"非法用户"}。 */
private val LOG_JSON_CN_MESSAGE = Regex(
    "\"(?:desc|errorMsg|resultDesc|resultDetail|memo|errorMessage|resultMessage|tips|message)\"\\s*:\\s*\"([^\"]{1,80})\""
)
private val LOG_URL = Regex("(?:https?|alipays?)://[^\\s\"'）)]+")
private val LOG_UUID = Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")
/** 追踪号/哈希：16 位以上的连续十六进制串。 */
private val LOG_TRACE = Regex("(?<![0-9A-Za-z])[0-9a-fA-F]{16,}(?![0-9A-Za-z])")
/** 包名 / 带点的类名：精简模式只留最后一段，记录页整段去掉。 */
private val LOG_PACKAGE = Regex("[A-Za-z_$][\\w$]*(?:\\.[A-Za-z_$][\\w$]*)+")
private val LOG_LONG_TOKEN = Regex("[\\w$+/=.:-]{24,}")
/** 10 个字母以上的驼峰标识（ApplicationHook、CaptchaProcessBar 之类），对用户没有意义。 */
private val LOG_CAMEL_LONG = Regex("[A-Za-z_$][\\w$]{9,}")
/** 英文键名，如 module=、host=、tips:、TextView：，只去掉键、保留值。 */
private val LOG_ASCII_LABEL = Regex("[A-Za-z][A-Za-z0-9_]{1,11}\\s*[=:：]\\s*")
/** 纯英文的括号内容（[qr, move, ...]、(EATING/HOME)）；含中文的括号（[账号1]）与短括号（(6354g)）保留。 */
private val LOG_ASCII_BRACKET = Regex("\\[[^\\[\\]\\u4e00-\\u9fa5]{10,300}]|\\([^()\\u4e00-\\u9fa5]{10,200}\\)")
/** 英文单词/缩写：记录页只删除技术性英文，保留 VS、PK、VPN、NPC 等短缩写。 */
private val LOG_LATIN_TOKEN = Regex("[A-Za-z][A-Za-z0-9_'’.-]*")
/**
 * 记录页允许保留的英文：只有单位与社区简称。
 * <p>抓包、异常、运行三类之外的分组要求全中文，接口名、类名、异常信息等英文一律不展示，
 * 它们只在抓包/异常/运行页出现。
 */
private val LOG_LATIN_KEEP = setOf("MS", "S", "G", "KG", "MB", "KB", "PK", "VS", "NPC", "AI", "LV", "VIP")
/** 动作与结果之间的分隔符统一收成空格：「施肥#消耗」→「施肥 消耗」。 */
private val LOG_HASH_SEPARATOR = Regex("[#＃]")
/** 去掉英文单词后残留的逗号/分号（前面不是汉字时才是残留，中文里的逗号不动）。 */
private val LOG_ASCII_SEPARATOR = Regex("(?<![\\u4e00-\\u9fa5])\\s*[,;]\\s*")
/** ===== / ---- 之类的分隔装饰线。 */
private val LOG_FILLER_LINE = Regex("[=\\-—*_~]{3,}")
private val LOG_MULTI_SPACE = Regex("[ \\t]{2,}")
/** 删掉英文后中文标点前会留下空格，收掉更整齐。 */
private val LOG_SPACE_BEFORE_PUNCT = Regex("\\s+([，。；：、）】」])")
private val LOG_EMPTY_BRACKET = Regex("\\(\\s*\\)|（\\s*）|\\[\\s*]|【\\s*】")
private val LOG_EDGE_JUNK = Regex("^[\\s|,，;；:：、\\-—]+|[\\s|,，;；:：、\\-—]+$")
private val LOG_RPC_METHOD = Regex("方法[:：]\\s*([\\w.$]+)")
private val LOG_MTOP_API = Regex("api=([\\w.$]+)")

/**
 * 把一行日志压成短小的中文摘要。
 *
 * @param compact true=抓包/异常/运行页：保留短的接口名，去掉报文、路径与长英文；
 *                false=记录页：只去掉技术性英文，保留 VS、PK 等有含义的短缩写。
 * @return 精简后的正文；没有任何中文内容时返回空串，由调用方直接丢弃该条。
 */
private fun simplifyLogBody(raw: String, compact: Boolean): String {
    var text = raw

    // 报文（JSON）不展示：先捞出其中的中文结论，再在首个 { 处截断。
    // 抓包日志里一整份报文动辄几十 KB，直接排版会把页面撑成一片英文。
    val conclusions = if (text.indexOf('{') >= 0) {
        LOG_JSON_CN_MESSAGE.findAll(text)
            .map { it.groupValues[1].trim() }
            .filter { v -> v.any { it.isCjkChar() } }
            .distinct()
            .toList()
    } else {
        emptyList()
    }
    val brace = text.indexOf('{')
    if (brace >= 0) text = text.substring(0, brace)

    // 抓包页的「方法: com.alipay.xxx.rpc.querySign」压成「接口 querySign」
    val apiName = if (compact) {
        LOG_RPC_METHOD.find(text)?.groupValues?.getOrNull(1)?.substringAfterLast('.')
            ?.takeIf { it.isNotEmpty() }
            ?: LOG_MTOP_API.find(text)?.groupValues?.getOrNull(1)
                ?.split('.')?.takeLast(2)?.joinToString(".")
                ?.takeIf { it.isNotEmpty() }
    } else {
        null
    }

    text = LOG_PACKAGE.replace(text) { if (compact) it.value.substringAfterLast('.') else " " }
    text = LOG_URL.replace(text, " ")
    text = LOG_UUID.replace(text, " ")
    text = LOG_TRACE.replace(text, " ")
    text = LOG_LONG_TOKEN.replace(text, " ")
    text = LOG_CAMEL_LONG.replace(text, " ")
    text = LOG_ASCII_LABEL.replace(text, " ")
    text = LOG_ASCII_BRACKET.replace(text, " ")
    text = LOG_FILLER_LINE.replace(text, " ")
    text = LOG_ASCII_SEPARATOR.replace(text, " ")
    if (!compact) {
        // 记录页全中文：除单位与社区简称外，其余英文单词整段去掉
        text = LOG_LATIN_TOKEN.replace(text) { m ->
            val word = m.value
            val keep = word.length <= 1 || word.uppercase() in LOG_LATIN_KEEP
            if (keep) word else " "
        }
    }
    // 动作与结果的分隔符统一成空格，页面上不再出现 # 这类手打分隔符
    text = LOG_HASH_SEPARATOR.replace(text, " ")
    text = text.replace("|", " ")
    text = LOG_EMPTY_BRACKET.replace(text, " ")
    text = LOG_SPACE_BEFORE_PUNCT.replace(text, "$1")
    text = LOG_MULTI_SPACE.replace(text, " ")
    text = LOG_EDGE_JUNK.replace(text.trim(), "")

    val extra = conclusions.joinToString("，")
    val body = when {
        apiName != null -> if (extra.isEmpty()) "接口 $apiName" else "接口 $apiName：$extra"
        extra.isEmpty() -> text
        text.isEmpty() || text.contains(extra.take(4)) -> text.ifEmpty { extra }
        else -> "$text $extra"
    }.trim()

    // 只剩英文/符号的条目对用户没有信息量，直接不展示
    if (body.isEmpty() || body.none { it.isCjkChar() }) {
        return ""
    }
    return if (body.length <= SIMPLIFIED_BODY_MAX) body
    else body.take(SIMPLIFIED_BODY_MAX) + "…"
}

/**
 * 按当前显示条数估算需要读取的尾部字节数(每条按 1KB 估)。
 * 森林/庄园等类目条目少、1MB 尾部就装得下,行为与原来一致;
 * 条数设置调大时同步放宽读取范围,否则大日志类目调大条数也看不到更多条目。
 */
private fun tailReadBytes(): Long =
    (maxLogEntries * 1024L).coerceIn(MAX_TAIL_BYTES, TAIL_BYTES_CEILING)

/**
 * 从文件尾部读取文本,最多 maxBytes 字节。
 * 若非从头读取,会丢弃首个可能被截断的行。
 */
private fun readTailText(file: File, maxBytes: Long): String {
    val length = file.length()
    if (length <= 0L) {
        return ""
    }
    val start = maxOf(0L, length - maxBytes)
    RandomAccessFile(file, "r").use { raf ->
        raf.seek(start)
        val bytes = ByteArray((length - start).toInt())
        raf.readFully(bytes)
        var text = String(bytes, Charsets.UTF_8)
        if (start > 0L) {
            val idx = text.indexOf('\n')
            text = if (idx >= 0) text.substring(idx + 1) else ""
        }
        return text
    }
}

/** 日志自动刷新间隔(毫秒) */
private const val LOG_REFRESH_INTERVAL_MS = 1000L

// 两种行格式：
// runtime/system/debug: 13:34:10.251 RUNTIME: 执行结束-庄园
// forest/farm/goldenbeans/other: 19:37:33.150 森林签到...
private val TIME_REGEX = Regex("^(\\d{2}:\\d{2}:\\d{2}\\.\\d{3})\\s+(?:(\\w+):\\s*)?(.*)$")

/**
 * 日志增量读取器：记住已解析到的文件偏移,只解析新增的字节。
 *
 * <p>日志由注入进程持续追加,整份重读会让运行日志页每秒重读 1MB、重解析 500 条并让整
 * 列表重组。这里只读新增部分;无新增时返回上一次的同一个列表实例,调用方据此跳过重组。
 *
 * <p>文件被清空或轮转(长度回退)时自动退回整份重读。
 */
private class LogTailReader(private val compact: Boolean = false) {
    private val entries = ArrayDeque<LogEntry>()

    /** 每个分段已解析到的偏移，下次从这里继续读 */
    private val consumedByFile = mutableMapOf<File, Long>()

    /** 尚无换行的尾部残行:写入方可能只写了一半,留到下次与新增内容拼接 */
    private var pending = ""
    private var lineNumber = 0
    private var currentFiles: List<File> = emptyList()
    private var snapshot: List<LogEntry> = emptyList()

    /** 同一条日志常被两个 Hook 各写一遍：记住上一条的精简正文与秒数，同秒重复只留一条。 */
    private var lastBody = ""
    private var lastBodySecond = ""

    /** 读取新增内容并返回条目快照;无新增时返回上一次的同一个实例 */
    fun poll(targets: List<File>): List<LogEntry> {
        // 分段文件可能正好被清空、轮转或删除：读失败不能把异常抛进 LaunchedEffect，
        // 否则切换分类时偶发一次 FileNotFound 就会整页闪退。
        return try {
            pollOnce(targets.filter { it.exists() })
        } catch (t: Throwable) {
            snapshot
        }
    }

    private fun pollOnce(targets: List<File>): List<LogEntry> {
        if (targets != currentFiles) {
            // 新分段出现或旧分段被清理：整份重读（总量受 tailReadBytes 限制）
            currentFiles = targets
            reset()
            loadTail(targets)
            return publish()
        }
        val last = targets.lastOrNull() ?: return snapshot
        val consumed = consumedByFile[last] ?: 0L
        val length = last.length()
        if (length < consumed) {
            // 当前分段被清空:整份重读
            reset()
            loadTail(targets)
            return publish()
        }
        if (length == consumed) {
            return snapshot
        }
        val appended = readAppended(last, consumed) ?: return snapshot
        consumedByFile[last] = consumed + appended.first
        appendLines(pending + appended.second)
        pending = ""
        return publish()
    }

    /** 强制整份重读(如日志被清空后) */
    fun reload(targets: List<File>): List<LogEntry> {
        val existing = targets.filter { it.exists() }
        reset()
        currentFiles = existing
        loadTail(existing)
        return publish()
    }

    private fun reset() {
        entries.clear()
        consumedByFile.clear()
        pending = ""
        lineNumber = 0
        lastBody = ""
        lastBodySecond = ""
    }

    private fun publish(): List<LogEntry> {
        snapshot = entries.toList()
        return snapshot
    }

    /**
     * 整份读取选中分段的尾部，并把「还没写完的最后一行」留作 pending。
     * <p>从最新分段往前取，累计不超过 tailReadBytes；升级前遗留的超大单日文件只读尾部。
     */
    private fun loadTail(targets: List<File>) {
        if (targets.isEmpty()) {
            return
        }
        val budget = tailReadBytes()
        val picked = mutableListOf<File>()
        var used = 0L
        for (file in targets.asReversed()) {
            val length = try { file.length() } catch (t: Throwable) { 0L }
            picked.add(file)
            used += length
            if (used >= budget) {
                break
            }
        }
        val ordered = picked.asReversed()
        for ((index, file) in ordered.withIndex()) {
            val text = try {
                if (index == 0 && file.length() > budget) {
                    // 单个分段异常大（旧版单日文件）：只读尾部并丢掉可能不完整的第一行
                    readTailText(file, budget)
                } else {
                    FileUtil.readFromFile(file)
                }
            } catch (t: Throwable) {
                ""
            }
            consumedByFile[file] = try { file.length() } catch (t: Throwable) { 0L }
            if (text.isEmpty()) {
                continue
            }
            val cut = text.lastIndexOf('\n')
            if (cut < 0) {
                pending += text
            } else {
                appendLines(pending + text.substring(0, cut + 1))
                pending = text.substring(cut + 1)
            }
        }
    }

    /**
     * 从 consumed 读到文件末尾,返回(已消费字节数, 文本);还没有完整的一行时返回 null。
     *
     * <p>只取到最后一个换行为止:换行字节不会出现在多字节序列中间,这样既不会把半个字符
     * 解成乱码,也不会丢掉「写到一半的那一行」。
     */
    private fun readAppended(target: File, from: Long): Pair<Long, String>? {
        return try {
            RandomAccessFile(target, "r").use { raf ->
                val length = raf.length()
                if (length <= from) {
                    return null
                }
                raf.seek(from)
                val bytes = ByteArray((length - from).toInt())
                raf.readFully(bytes)
                val newline = bytes.lastIndexOf('\n'.code.toByte())
                if (newline < 0) {
                    return null
                }
                (newline + 1).toLong() to String(bytes, 0, newline + 1, Charsets.UTF_8)
            }
        } catch (e: Throwable) {
            null
        }
    }

    /** 按行解析并追加;无时间戳的行视为上一条的续行,合并到同一张卡片 */
    private fun appendLines(text: String) {
        if (text.isEmpty()) {
            return
        }
        val lines = text.split('\n')
        // 结尾的换行不构成一行,split 会多出一个空串,直接跳过
        val count = if (lines.last().isEmpty()) lines.size - 1 else lines.size
        for (i in 0 until count) {
            val line = lines[i].removeSuffix("\r")
            val match = TIME_REGEX.find(line)
            if (match != null) {
                lineNumber++
                val time = match.groupValues[1]
                // 展示层精简：去掉报文、路径、长英文；抓包页额外把方法名压成「接口 xxx」
                val body = simplifyLogBody(match.groupValues[3], compact)
                if (body.isEmpty()) {
                    continue
                }
                // 同一条日志常被两个 Hook 在同一秒各写一遍，重复的直接跳过
                val second = time.take(8)
                if (body == lastBody && second == lastBodySecond) {
                    continue
                }
                lastBody = body
                lastBodySecond = second
                entries.addLast(
                    LogEntry(
                        lineNumber = lineNumber,
                        time = time,
                        tag = match.groupValues[2].takeIf { it.isNotEmpty() },
                        body = body
                    )
                )
            } else if (entries.isNotEmpty()) {
                // 续行（报文/堆栈）同样只保留精简结果，避免 n² 拼接与内存膨胀
                val last = entries.removeLast()
                val merged = if (last.body.length >= SIMPLIFIED_BODY_MAX) last.body
                else simplifyLogBody(last.body + "\n" + line, compact).ifEmpty { last.body }
                entries.addLast(last.copy(body = merged))
            } else {
                lineNumber++
                val body = simplifyLogBody(line, compact)
                if (body.isEmpty()) {
                    continue
                }
                entries.addLast(LogEntry(lineNumber, null, null, body))
            }
            // 超出上限时丢弃最早的条目,保证内存占用可控
            while (entries.size > maxLogEntries) {
                entries.removeFirst()
            }
        }
    }
}

/** 标签顺序保存统一入口：仅真正拖动过才写盘，写盘失败时提示 */
private fun saveLogTabOrder(context: Context) {
    if (!AppConfig.save()) {
        ToastUtil.show(context, MainSavePolicy.failureToast(LogActionPolicy.orderSaveItem()))
    }
}
