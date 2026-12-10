package io.github.daqinshihuang.sesame.ui.miuix

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.core.content.FileProvider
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.drawBehind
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.daqinshihuang.sesame.util.FileUtil
import io.github.daqinshihuang.sesame.util.ToastUtil
import io.github.daqinshihuang.sesame.data.AppConfig
import io.github.daqinshihuang.sesame.dingtalk.DdConfig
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
    FOREST("森林记录"),
    FARM("庄园记录"),
    GOLDENBEANS("金豆记录"),
    OTHER("其他记录"),
    TIETIE("贴贴记录"),
    INFO("信息记录"),
    DEBUG("抓包记录"),
    ERROR("查看异常日志"),
    RUNTIME("查看运行日志");

    /** 文件名前缀：日志按「1 小时 / 4MB」切段，形如 forest.20261208-201012.345.log */
    val prefix: String
        get() = when (this) {
            FOREST -> "forest"
            GOLDENBEANS -> "goldenbeans"
            FARM -> "farm"
            OTHER -> "other"
            TIETIE -> "ddruntime"
            INFO -> "info"
            DEBUG -> "debug"
            ERROR -> "error"
            RUNTIME -> "runtime"
        }

    /** 当前保留窗口内的所有分段，按时间升序；每次访问都重新列目录，跨天/切段后自动跟上 */
    val files: List<File>
        get() = if (this == TIETIE) ddLogFiles() else FileUtil.getLogFiles(prefix)

    companion object {
        /** 一级页跳转时携带的 extra key,值为 LogType.name */
        const val EXTRA_LOG_TYPE = "sesame_log_type"

        fun fromIntent(intent: Intent?): LogType {
            val name = intent?.getStringExtra(EXTRA_LOG_TYPE)
            return entries.firstOrNull { it.name == name } ?: RUNTIME
        }
    }
}

/** 日志页顶部分类标签：每类一个文件，金豆独立展示；是否显示由设置页对应开关控制 */
enum class LogTab(val label: String, val types: List<LogType>) {
    FOREST("森林", listOf(LogType.FOREST)),
    FARM("庄园", listOf(LogType.FARM)),
    GOLDENBEANS("金豆", listOf(LogType.GOLDENBEANS)),
    OTHER("其他", listOf(LogType.OTHER)),
    TIETIE("贴贴", listOf(LogType.TIETIE)),
    INFO("信息", listOf(LogType.INFO)),
    DEBUG("抓包", listOf(LogType.DEBUG)),
    ERROR("异常", listOf(LogType.ERROR)),
    RUNTIME("运行", listOf(LogType.RUNTIME));

    /** 设置页勾选了才会出现在顶栏分类条 */
    val enabled: Boolean
        get() = when (this) {
            FOREST -> AppConfig.INSTANCE.enableForestLog ?: true
            GOLDENBEANS -> AppConfig.INSTANCE.enableGoldenBeansLog ?: true
            FARM -> AppConfig.INSTANCE.enableFarmLog ?: true
            OTHER -> AppConfig.INSTANCE.enableOtherLog ?: true
            TIETIE -> true
            INFO -> AppConfig.INSTANCE.enableInfoLog ?: true
            DEBUG -> AppConfig.INSTANCE.enableDebugLog ?: false
            ERROR -> AppConfig.INSTANCE.enableViewErrorLog ?: true
            RUNTIME -> AppConfig.INSTANCE.enableViewRuntimeLog ?: true
        }

    companion object {
        fun fromLogType(type: LogType): LogTab =
            entries.firstOrNull { type in it.types } ?: RUNTIME

        /** 当前启用的分类（设置页勾选的），保持声明顺序 */
        val enabledEntries: List<LogTab> get() = entries.filter { it.enabled }
    }
}

/** 钉钉侧运行日志（贴贴）：独立媒体目录，按天一个文件 */
private fun ddLogFiles(): List<File> {
    val dir = runCatching { DdConfig.getLogDirectory() }.getOrNull() ?: return emptyList()
    val files = dir.listFiles { f -> f.isFile && f.name.startsWith("runtime.") && f.name.endsWith(".log") }
        ?: return emptyList()
    return files.sortedBy { it.name }
}

/** 单条日志条目(可能含多行正文) */
data class LogEntry(    val lineNumber: Int,
    val time: String?,
    val tag: String?,
    val body: String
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
private fun readRuntimeAnchors(): RuntimeAnchors {
    val files = LogType.RUNTIME.files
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
    val anchors = effectiveRunStarts(runStarts, initStarts)
    if (anchors.isEmpty()) {
        // 无锚点(从未运行过):退化为单轮,全部日志归一轮
        if (source.isEmpty()) return emptyList()
        return listOf(LogRunEntry(1, source.first().time, source.first().lineNumber, source))
    }
    val buckets = MutableList(anchors.size) { mutableListOf<LogEntry>() }
    for (e in source) {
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
            LogScreen(this, LogType.fromIntent(intent), onBack = { finish() })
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
fun LogScreen(activity: ComponentActivity, initialLogType: LogType, onBack: (() -> Unit)? = null, embedded: Boolean = false, bottomInset: Dp = 0.dp) {
    val context = LocalContext.current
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
    val currentTab = LogTab.entries.firstOrNull { it.name == currentTabName && it.enabled }
        ?: LogTab.enabledEntries.firstOrNull() ?: LogTab.RUNTIME
    LaunchedEffect(currentTab, embedded) {
        if (embedded) (activity as? MiuixMainActivity)?.updateSelectedLogTab(currentTab)
    }
    // 轮询设置页开关：勾选变化触发重组，分类条随之增删；当前 tab 被取消勾选则切走
    var switchVersion by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        var last = LogTab.entries.joinToString("") { if (it.enabled) "1" else "0" }
        while (true) {
            delay(500)
            val cur = LogTab.entries.joinToString("") { if (it.enabled) "1" else "0" }
            if (cur != last) {
                last = cur
                switchVersion++
            }
        }
    }
    LaunchedEffect(switchVersion) {
        if (!currentTab.enabled) {
            currentTabName = (LogTab.enabledEntries.firstOrNull() ?: LogTab.RUNTIME).name
        }
    }
    // 每个文件一个增量读取器:只在文件真有新增时解析新增部分,避免运行日志每秒整份重读重解析
    val readers = remember(currentTab) { currentTab.types.associateWith { LogTailReader() } }
    // 首帧只留空列表:整份日志在组合之后的 IO 线程读取,解析压在组合阶段会卡住首帧
    var entries by remember(currentTab) { mutableStateOf<List<LogEntry>>(emptyList()) }
    var loaded by remember(currentTab) { mutableStateOf(false) }
    var revision by remember(currentTab) { mutableStateOf(0) }
    // 搜索文本
    var searchQuery by remember { mutableStateOf("") }
    // Runtime 页面额外支持 tag 过滤
    var selectedTag by remember { mutableStateOf<String?>(null) }
    // 设置"日志查看方式切换"开启时,所有类目日志都按轮次聚合(每轮一格);
    // 轮次边界取自运行日志的"开始执行"时间(全局锚点),使森林/庄园/金豆/其他记录也按统一执行周期显示
    var viewMode by remember(currentTab) {
        mutableStateOf(
            if (AppConfig.INSTANCE.logViewByRun ?: false) LogViewMode.BY_RUN else LogViewMode.BY_ENTRY
        )
    }
    // 按轮模式的一键收拢/展开:把所有轮次卡片折叠成标题行
    var collapseAll by remember(currentTab) { mutableStateOf(false) }
    // 展开某一轮后需要定位的列表下标:展开时把该轮第一条顶到视口顶部
    var revealIndex by remember(currentTab) { mutableStateOf<Int?>(null) }
    // 点击展开前该卡片的收起高度:用于判断"展开后的高度是否已测量完成"
    var revealBaseline by remember(currentTab) { mutableStateOf(-1) }

    // 全局轮次锚点:从运行日志全文提取"开始执行"(执行起点)与"模块初始化开始"(加载起点)
    // 行的时间戳(升序)。读取全文(不受单页 500 条/尾部字节上限约束),确保全天各轮次的
    // 开始标记都能作为锚点,使森林/庄园/金豆/其他记录也能按统一执行周期正确划分轮次。
    // 同上,读取全文也在 IO 线程进行;读完前用空锚点(各页退化为单轮显示)
    var runtimeAnchors by remember { mutableStateOf(RuntimeAnchors(emptyList(), emptyList())) }
    // 按轮聚合;搜索在聚合后的轮次内逐条匹配
    val runEntries = remember(entries, runtimeAnchors) {
        aggregateByRun(entries, runtimeAnchors.runStarts, runtimeAnchors.initStarts)
    }
    val filteredRuns = remember(runEntries, searchQuery) {
        if (searchQuery.isBlank()) runEntries
        else runEntries.filter { run ->
            run.entries.any {
                (it.tag?.contains(searchQuery, ignoreCase = true) == true) ||
                        it.body.contains(searchQuery, ignoreCase = true)
            }
        }
    }

    val listState = rememberLazyListState()

    // 切换分类时回到最新（列表 reverseLayout，0 即最新一条）
    LaunchedEffect(currentTab) {
        listState.scrollToItem(0)
    }

    // 定时刷新:只读新增的字节并增量解析;有新条目才更新列表与滚动标记
    LaunchedEffect(currentTab) {
        // 首次读取:整份日志与轮次锚点都在 IO 线程解析,读完才置 loaded,
        // 中间的空列表显示「加载中」而不是「(空)」
        var lastParts: List<List<LogEntry>> = emptyList()
        val (firstParts, anchors) = withContext(Dispatchers.IO) {
            currentTab.types.map { readers.getValue(it).poll(it.files) } to readRuntimeAnchors()
        }
        lastParts = firstParts
        entries = mergeLogParts(firstParts)
        runtimeAnchors = anchors
        loaded = true
        while (true) {
            delay(LOG_REFRESH_INTERVAL_MS)
            if (!activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                continue
            }
            val parts = withContext(Dispatchers.IO) {
                currentTab.types.map { readers.getValue(it).poll(it.files) }
            }
            // 无新增时各读取器返回原实例:据此跳过重组(否则每秒都要重建整份列表)
            if (parts.indices.all { parts[it] === lastParts.getOrNull(it) }) {
                continue
            }
            // 手动滑动/翻看历史期间冻结列表:按轮卡片高度随新增日志变化,reverseLayout 下
            // 任何内容变化都会把当前视图顶跑;用户回到底部后下一轮刷新自动补上
            if (listState.isScrollInProgress || listState.canScrollBackward) {
                continue
            }
            lastParts = parts
            entries = mergeLogParts(parts)
            revision++
        }
    }

    // 有新日志时仅在「人就在最新处、且没有手动滑动」时跟随:
    // 手动翻看历史期间绝不改动滚动位置,否则每秒新增的日志会把你反复顶跑
    LaunchedEffect(revision) {
        if (entries.isNotEmpty() && !listState.isScrollInProgress && !listState.canScrollBackward) {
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
    val filteredEntries = entries.filter { e ->
        val matchSearch = searchQuery.isBlank() ||
                (e.tag?.contains(searchQuery, ignoreCase = true) == true) ||
                e.body.contains(searchQuery, ignoreCase = true)
        val matchTag = selectedTag == null || e.tag == selectedTag
        matchSearch && matchTag
    }
    // 按轮模式用聚合后的轮次列表,按条模式用原始单条列表；右侧快速滚轮也基于该列表
    val displayList: List<Any> = if (viewMode == LogViewMode.BY_RUN) {
        filteredRuns.asReversed()
    } else {
        filteredEntries.asReversed()
    }

    // Runtime 页面:统计各 tag 出现次数,用于 Chip 显示
    val tagCounts = remember(entries) {
        entries.mapNotNull { it.tag }.groupBy { it }.mapValues { it.value.size }
    }

    // 沉浸式液玻头：顶栏 + 分类条 + 搜索 + tag 过滤作为一层磨砂玻璃覆盖在列表之上，
    // 列表滚动时内容从玻璃下方穿过。列表单独录制到 logBackdrop 供玻璃头采样，
    // 玻璃头自身不被录制，避免采样到自己。
    val density = LocalDensity.current
    LaunchedEffect(context) { LiquidGlass.ensureLoaded(context) }
    val glassActive = LiquidGlass.effectiveLevel != GlassLevel.OFF
    val logBackdrop = rememberGraphicsLayer()
    var headerPx by remember { mutableIntStateOf(0) }
    val headerDp = with(density) { headerPx.toDp() }
    // standalone 模式由组件自己处理底部系统导航栏 inset；embedded 由外层 bottomInset 负责
    val systemNavBarBottom = if (embedded) 0.dp
        else WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val listBottomPad = bottomInset + systemNavBarBottom

    Scaffold(
        topBar = {},
        containerColor = MiuixTheme.colorScheme.surface,
        // 两种模式都由组件自己处理 inset，Scaffold 不再重复预留
        contentWindowInsets = WindowInsets(0, 0, 0, 0)
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            // ── 底层：可滚动内容（录制供玻璃头采样），顶部预留 headerDp ──
            Box(
                Modifier
                    .fillMaxSize()
                    .drawWithContent {
                        if (glassActive) {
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
                                else -> "(空)"
                            },
                            fontSize = 14.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                        )
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        reverseLayout = true,
                        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                        verticalArrangement = Arrangement.Top,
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
                                is LogEntry -> LogEntryCard(item)
                                is LogRunEntry -> RunEntryCard(
                                    run = item,
                                    selectedTag = selectedTag,
                                    searchQuery = searchQuery,
                                    collapseAll = collapseAll,
                                    itemIndex = index,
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
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(top = headerDp + 8.dp, bottom = listBottomPad + 10.dp, end = 3.dp)
                        .width(12.dp)
                        .fillMaxHeight()
                )
            }
            // ── 上层：沉浸式玻璃头（顶栏 + 分类条 + 搜索 + tag 过滤）──
            GlassSurface(
                backdrop = if (glassActive) logBackdrop else null,
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .onSizeChanged { headerPx = it.height }
            ) {
                Column(Modifier.fillMaxWidth()) {
                    LogTopBar(
                        title = currentTab.label + "记录",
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
                            }
                        },
                        onBack = onBack,
                        onExport = {
                            // 导出当前能看到的全部分段（总量受读取预算约束），分段后仍是若干小文件
                            val targets = currentTab.types.flatMap { recentLogFiles(it.files, tailReadBytes()) }
                            if (targets.isEmpty()) {
                                ToastUtil.show(context, "暂无可导出的日志")
                            } else {
                                val exported = targets.mapNotNull { FileUtil.exportFile(it) }
                                if (exported.size == targets.size) {
                                    val tip = if (exported.size == 1) "已导出: " + exported.first().path
                                    else "已导出 " + exported.size + " 个文件"
                                    ToastUtil.show(context, tip)
                                } else {
                                    ToastUtil.show(context, "导出失败")
                                }
                            }
                        },
                        onClear = {
                            var ok = true
                            val targets = currentTab.types.flatMap { it.files }
                            targets.forEach { if (!FileUtil.clearFile(it)) ok = false }
                            if (ok) {
                                entries = mergeLogParts(
                                    currentTab.types.map {
                                        readers.getValue(it).reload(it.files)
                                    }
                                )
                                searchQuery = ""
                                selectedTag = null
                                ToastUtil.show(context, "已清空")
                            }
                        },
                        onShare = if (currentTab == LogTab.RUNTIME) {
                            {
                                val file = FileUtil.getLatestLogFile("runtime")
                                if (file == null) {
                                    ToastUtil.show(context, "暂无可分享的日志")
                                } else {
                                    val uri = FileProvider.getUriForFile(
                                        context,
                                        "${context.packageName}.fileprovider",
                                        file
                                    )
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_STREAM, uri)
                                        putExtra(Intent.EXTRA_SUBJECT, file.name)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    activity.startActivity(Intent.createChooser(shareIntent, "分享日志"))
                                }
                            }
                        } else null
                    )
                    // ── 分类标签条:横向滚动,选中项胶囊高亮 ──
                    // 仅显示设置页勾选的分类；开关变化时 switchVersion 触发重算
                    val enabledTabs = remember(switchVersion) { LogTab.enabledEntries }
                    val tabListState = rememberLazyListState()
                    // 只有选中项不可见或边缘被裁切时才滚动；完整可见时保留用户当前浏览位置。
                    LaunchedEffect(currentTab, enabledTabs) {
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
                                GlassCapsule(modifier = Modifier.clickable(onClick = onSelect)) { label() }
                            } else {
                                Box(
                                    Modifier
                                        .clickable(onClick = onSelect)
                                        .padding(horizontal = 14.dp, vertical = 6.dp)
                                ) { label() }
                            }
                        }
                    }
                    // ── 搜索框 ──
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        LiquidGlassSearchField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            modifier = Modifier.weight(1f),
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
                    if (filteredEntries.isNotEmpty()) {
                        Text(
                            text = "共 ${entries.size} 条 · 仅显示最近 ${entries.size.coerceAtMost(maxLogEntries)} 条",
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 4.dp),
                            fontSize = 12.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                        )
                    }
                    // ── Runtime 过滤条:按条/按轮两种模式下都提供 tag 过滤 ──
                    if (currentTab == LogTab.RUNTIME && tagCounts.isNotEmpty()) {
                        val tags = tagCounts.keys.sorted()
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 16.dp)
                                .padding(bottom = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            TagChip(
                                label = "全部",
                                count = entries.size,
                                selected = selectedTag == null,
                                onClick = { selectedTag = null }
                            )
                            for (tag in tags) {
                                TagChip(
                                    label = tag,
                                    count = tagCounts[tag]!!,
                                    selected = selectedTag == tag,
                                    onClick = { selectedTag = if (selectedTag == tag) null else tag }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Tag 过滤 Chip:圆角小药片,选中时高亮 */
@Composable
private fun TagChip(label: String, count: Int, selected: Boolean, onClick: () -> Unit) {
    val fg = if (selected) MiuixTheme.colorScheme.primary
        else MiuixTheme.colorScheme.onSurfaceVariantSummary
    val clickable = Modifier.clickable(
        interactionSource = remember { MutableInteractionSource() },
        indication = null,
        onClick = onClick
    )
    val chipContent: @Composable RowScope.() -> Unit = {
        Text(text = label, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = fg)
        Text(
            text = count.toString(),
            fontSize = 11.sp,
            color = fg.copy(alpha = 0.7f)
        )
    }
    if (selected) {
        // 选中态与底栏液滴同观感；未选中保留扁平淡底，避免整排都是玻璃。
        GlassCapsule(
            modifier = Modifier.height(30.dp).then(clickable),
            contentPadding = PaddingValues(horizontal = 10.dp),
            content = chipContent
        )
    } else {
        Row(
            Modifier
                .height(30.dp)
                .clip(RoundedCornerShape(15.dp))
                .background(MiuixTheme.colorScheme.surfaceContainer)
                .then(clickable)
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            content = chipContent
        )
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

/** 参照 GR 的记录页：左侧时间 + 中间圆点竖线 + 右侧正文；封禁/失败等错误行会整行淡红高亮。 */
@Composable
fun LogTimelineRow(entry: LogEntry, showTag: Boolean = false) {
    val tone = logEntryTone(entry.body)
    val dotColor = when (tone) {
        LogEntryTone.ERROR -> Color(0xFFFF3B30)
        LogEntryTone.MUTED -> Color(0xFFB8B8B8)
        else -> Color(0xFF34C759)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (tone == LogEntryTone.ERROR) Color(0x16FF3B30) else Color.Transparent)
            .drawBehind {
                // 直接按整条日志的实际高度绘制，避免子 Box 在 Row 内测量不到高度导致竖线消失。
                val x = 82.dp.toPx()
                drawLine(
                    color = Color(0xFFC7C7C7),
                    start = Offset(x, 0f),
                    end = Offset(x, size.height),
                    strokeWidth = 2.dp.toPx()
                )
            }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.Top
    ) {
        // 时间固定占位保证多行日志的圆点、竖线纵向对齐；文字左对齐，避免左侧出现大片空白
        Box(Modifier.width(72.dp), contentAlignment = Alignment.CenterStart) {
            Text(
                text = entry.time ?: "",
                fontSize = 10.sp,
                maxLines = 1,
                softWrap = false,
                color = MiuixTheme.colorScheme.onSurface
            )
        }
        Box(Modifier.width(20.dp).height(18.dp), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .size(8.dp)
                    .background(dotColor, CircleShape)
            )
        }
        // 圆点后再留 4dp，使圆点在时间与正文之间的视觉位置居中
        Spacer(Modifier.width(4.dp))
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            if (showTag && !entry.tag.isNullOrBlank()) {
                Text(
                    text = entry.tag + ":",
                    fontSize = 10.sp,
                    color = MiuixTheme.colorScheme.primary
                )
            }
            Text(
                text = entry.body,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                color = MiuixTheme.colorScheme.onBackground
            )
        }
    }
}

/** 单条日志卡片沿用统一时间轴格式。 */
@Composable
fun LogEntryCard(entry: LogEntry) {
    LogTimelineRow(entry)
}

/** 右侧快速滑动滚轮：点击/拖动快速跳转日志位置。 */
@Composable
private fun LogQuickScrollbar(listState: LazyListState, itemCount: Int, modifier: Modifier = Modifier) {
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
                    onDragStart = { offset -> scope.launch { scrollTo(offset.y) } },
                    onDrag = { change, _ ->
                        change.consume()
                        scope.launch { scrollTo(change.position.y) }
                    }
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
    onExpand: (Int) -> Unit = {}
) {
    val shown = when {
        searchQuery.isNotBlank() -> run.entries.filter {
            (it.tag?.contains(searchQuery, ignoreCase = true) == true) ||
                    it.body.contains(searchQuery, ignoreCase = true)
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
            .padding(12.dp)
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
                text = "第 ${run.runIndex} 轮" + (run.startTime?.let { "  $it" } ?: ""),
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.primary
            )
            Text(
                text = shown.size.toString() + " 条" + if (expanded) " ▾" else " ▸",
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
            )
        }
        if (expanded) {
            Spacer(Modifier.height(6.dp))
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                for (entry in shown) {
                    LogTimelineRow(entry, showTag = true)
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
    actions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {},
) {
    Column(
        Modifier
            .fillMaxWidth()
            .then(if (transparentBackground) Modifier else Modifier.background(MiuixTheme.colorScheme.surface))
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
            Text(
                text = title,
                modifier = Modifier
                    .weight(1f)
                    .basicMarquee(),
                fontSize = 18.sp,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.onBackground,
                maxLines = 1
            )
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

/** 日志查看时默认从文件尾部读取的字节数(避免大文件全量加载导致卡顿) */
private const val MAX_TAIL_BYTES = 1024 * 1024L

/** 尾部读取字节上限:条数设置调大时同步放宽读取范围,但仍封顶避免超大文件拖垮页面 */
private const val TAIL_BYTES_CEILING = 8 * 1024 * 1024L

/** 日志查看时最多展示的条目数：由「日志设置 | 显示条数」配置，未配置时默认 500 */
private val maxLogEntries: Int
    get() = (AppConfig.INSTANCE.logMaxEntries ?: 500).coerceAtLeast(1)

/**
 * 单条日志正文最多保留的字符数。
 * 抓包/运行日志里偶有整行几百 KB 甚至 MB 级的原始报文，按原文交给 Compose 排版会直接
 * OOM/ANR（切换分类时最明显），这里截断并显式标注，保证任何一条日志都不再拖垮页面。
 */
private const val MAX_ENTRY_BODY_CHARS = 8 * 1024

private fun capEntryBody(body: String): String =
    if (body.length <= MAX_ENTRY_BODY_CHARS) body
    else body.take(MAX_ENTRY_BODY_CHARS) +
        "…（已截断 " + (body.length - MAX_ENTRY_BODY_CHARS) + " 字符）"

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
private class LogTailReader {
    private val entries = ArrayDeque<LogEntry>()

    /** 每个分段已解析到的偏移，下次从这里继续读 */
    private val consumedByFile = mutableMapOf<File, Long>()

    /** 尚无换行的尾部残行:写入方可能只写了一半,留到下次与新增内容拼接 */
    private var pending = ""
    private var lineNumber = 0
    private var currentFiles: List<File> = emptyList()
    private var snapshot: List<LogEntry> = emptyList()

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
            lineNumber++
            val match = TIME_REGEX.find(line)
            if (match != null) {
                entries.addLast(
                    LogEntry(
                        lineNumber = lineNumber,
                        time = match.groupValues[1],
                        tag = match.groupValues[2].takeIf { it.isNotEmpty() },
                        body = capEntryBody(match.groupValues[3])
                    )
                )
            } else if (entries.isNotEmpty()) {
                val last = entries.removeLast()
                // 续行同样要封顶：超长报文被截断后不再继续拼接，避免 n² 复制与内存膨胀
                val merged = if (last.body.length >= MAX_ENTRY_BODY_CHARS) last.body
                else capEntryBody(last.body + "\n" + line)
                entries.addLast(last.copy(body = merged))
            } else {
                entries.addLast(LogEntry(lineNumber, null, null, capEntryBody(line)))
            }
            // 超出上限时丢弃最早的条目,保证内存占用可控
            while (entries.size > maxLogEntries) {
                entries.removeFirst()
            }
        }
    }
}