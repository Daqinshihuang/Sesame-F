package io.github.daqinshihuang.sesame.ui.miuix

import io.github.daqinshihuang.sesame.ui.settings.SettingsFunctionPolicy
import android.os.Bundle
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.daqinshihuang.sesame.ui.settings.TodayStatusPolicy
import io.github.daqinshihuang.sesame.util.TodayReportClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 今日概览：把「为什么没动」从翻日志变成一眼可见。
 *
 * <p>数据由宿主 `/today` 只读快照提供（限停、各模块最近执行、接口冷却、今日次数），
 * 本页只在进入时拉一次、以及用户点「刷新」时再拉，不做轮询——这些是快照状态，
 * 每秒刷新只会白耗电，还会让低端机在页面里发烫。
 */
class MiuixTodayActivity : MiuixBaseActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setAppContent {
            TodayReportScreen(this)
        }
    }
}

@Composable
fun TodayReportScreen(activity: MiuixTodayActivity) {
    val scope = rememberCoroutineScope()
    var report by remember { mutableStateOf<TodayReportClient.Report?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var clearing by remember { mutableStateOf(false) }
    var showClearConfirm by remember { mutableStateOf(false) }

    fun load() {
        if (loading || clearing) {
            return
        }
        // 开始新一轮拉取时先清掉旧错误，避免刷新期间仍挂着上次的「宿主未响应」
        error = null
        loading = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    TodayReportClient.fetch(activity) to null
                } catch (t: Throwable) {
                    null to (t.message ?: t.javaClass.simpleName)
                }
            }
            report = result.first ?: report
            error = result.second
            loading = false
        }
    }

    fun refreshAndClearCooldowns() {
        if (loading || clearing) {
            return
        }
        error = null
        clearing = true
        scope.launch {
            val clearError = withContext(Dispatchers.IO) {
                try {
                    TodayReportClient.clearCooldowns(activity)
                    null
                } catch (t: Throwable) {
                    t.message ?: t.javaClass.simpleName
                }
            }
            if (clearError != null) {
                error = clearError
            }
            clearing = false
            if (clearError == null) {
                load()
            }
        }
    }

    LaunchedEffect(Unit) { load() }

    if (showClearConfirm) {
        ConfirmDialog(
            title = SettingsFunctionPolicy.clearCooldownsConfirmTitle(),
            text = SettingsFunctionPolicy.clearCooldownsConfirmText(),
            confirmText = SettingsFunctionPolicy.clearCooldownsConfirmAction(),
            onConfirm = {
                showClearConfirm = false
                refreshAndClearCooldowns()
            },
            onDismiss = { showClearConfirm = false }
        )
    }

    Scaffold(
        topBar = {
            LogTopBar(
                title = "今日概览",
                onBack = { activity.finish() },
                actions = {
                    IconButton(onClick = { showClearConfirm = true }, enabled = !loading && !clearing) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = TodayStatusPolicy.refreshDescription(loading || clearing),
                            tint = MiuixTheme.colorScheme.onBackground
                        )
                    }
                }
            )
        },
        containerColor = glassPageContainerColor()
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(0.dp)
        ) {
            SmallTitle(
                text = "状态·" + TodayStatusPolicy.statusTitle(
                    report != null, report?.suspended == true, report?.online == true, error, loading
                )
            )
            CardColumn {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    // report 是委托状态，取本地快照才能智能转换
                    val snapshot = report
                    Text(
                        text = TodayStatusPolicy.statusSummary(
                            snapshot != null,
                            snapshot?.version,
                            if (snapshot != null && snapshot.generatedAt > 0) timeOf(snapshot.generatedAt) else "",
                            error,
                            loading
                        ),
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        fontSize = 12.sp
                    )
                    if (TodayStatusPolicy.shouldShowRetry(report != null, error, loading, clearing)) {
                        Spacer(Modifier.height(8.dp))
                        TextButton(text = TodayStatusPolicy.retryText(), onClick = { load() })
                    }
                    Text(
                        text = "进入页面自动拉取一次，手动刷新点右上角",
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        fontSize = 12.sp
                    )
                    Text(
                        text = "接口冷却清除并刷新点右上角",
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        fontSize = 12.sp
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            // 本轮执行概况：全部由已拉到的模块快照聚合，不额外请求宿主。
            // 重点是区分「真的做了」和「检查一遍就结束」，以及「跑完还有待领」——
            // 这两类以前只能靠翻日志猜。
            // report 是 by remember 委托属性，无法智能转换，先取成局部快照再判空
            val snapshot = report
            val enabledModules = snapshot?.modules.orEmpty().filter { it.enabled }
            val doneCount = enabledModules.count { it.state == "done" }
            val noopCount = enabledModules.count { it.state == "done" && it.actions == 0 }
            val pendingCount = enabledModules.count { it.unresolved }
            val failedCount = enabledModules.count { it.state == "failed" || it.state == "cancelled" }
            val idleCount = enabledModules.count { it.state == "skipped" }
            val energyToday = snapshot?.energyToday ?: -1
            SmallTitle(text = "本轮·${enabledModules.size}个启用")
            CardColumn {
                CompactRow(
                    title = "已完成 $doneCount 个",
                    value = if (noopCount > 0) "其中 $noopCount 个无操作" else "均有实际动作"
                )
                CompactRow(
                    title = "仍有待完成 / 待领取",
                    value = if (pendingCount == 0) "无" else "$pendingCount 个模块"
                )
                CompactRow(
                    title = "异常结束 / 未执行",
                    value = "$failedCount / $idleCount 个"
                )
                CompactRow(
                    title = "今日已收能量",
                    value = if (energyToday < 0) "宿主未上报" else "${energyToday}g"
                )
                if (snapshot != null && snapshot.generatedAt > 0) {
                    CompactRow(title = "快照时间", value = timeOf(snapshot.generatedAt))
                }
            }

            Spacer(Modifier.height(12.dp))
            val cooldowns = report?.cooldowns.orEmpty()
            SmallTitle(text = "接口冷却·${cooldowns.size}个")
            CardColumn {
                if (cooldowns.isEmpty()) {
                    CompactRow(title = "当前没有接口冷却", value = "命中限流/繁忙后在这里倒计时")
                } else {
                    val labelCounts = cooldowns.groupingBy { cooldownLabel(it.name) }.eachCount()
                    val sortedCooldowns = cooldowns.sortedWith(
                        compareBy<TodayReportClient.Cooldown> { cooldownLabel(it.name).length }
                            .thenBy { cooldownLabel(it.name) }
                            .thenBy { it.name }
                    )
                    // 三列紧凑排布；同名冷却补接口与来源，避免几个「农场」混在一起
                    sortedCooldowns.chunked(3).forEach { rowItems ->
                        Row(Modifier.fillMaxWidth()) {
                            rowItems.forEach { cooldown ->
                                val label = cooldownLabel(cooldown.name)
                                Column(Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 6.dp)) {
                                    Text(
                                        text = label,
                                        color = MiuixTheme.colorScheme.onBackground,
                                        fontSize = 14.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if ((labelCounts[label] ?: 0) > 1) {
                                        Text(
                                            text = cooldownSource(cooldown.name),
                                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                            fontSize = 10.sp,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Text(
                                        text = SettingsFunctionPolicy.cooldownRemainText(cooldown.remainMs),
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                            repeat(3 - rowItems.size) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            val total = report?.gameTaskToday ?: 0
            SmallTitle(text = if (total < 0) "今日任务" else "今日任务·${total}次")
            CardColumn {
                CompactRow(
                    title = if (total < 0) "读取失败" else "游戏/链接任务",
                    value = if (total < 0) "宿主未能读取状态文件" else "按账号持久化，次日本地清零"
                )
            }

            Spacer(Modifier.height(12.dp))
            // 运行中的置顶，其余按最近活动倒序；分类只过滤，不各自维护一份数据
            val modules = report?.modules.orEmpty()
                .sortedWith(
                    compareByDescending<TodayReportClient.Module> { it.state == "running" }
                        .thenByDescending { it.at }
                )
            val pagerState = rememberPagerState(pageCount = { ModulePage.entries.size })
            SmallTitle(text = "模块·${modules.count { it.enabled }}个")
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ModulePage.entries.forEachIndexed { index, category ->
                    ModulePageChip(
                        label = category.label,
                        selected = pagerState.currentPage == index,
                        onClick = { scope.launch { pagerState.animateScrollToPage(index) } }
                    )
                }
            }
            HorizontalPager(state = pagerState, modifier = Modifier.fillMaxWidth()) { page ->
                val category = ModulePage.entries[page]
                val pageModules = modules.filter { it.belongsTo(category) }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (pageModules.isEmpty()) {
                        CardColumn(showShadow = false) {
                            CompactRow(
                                title = emptyModulePageText(category),
                                value = if (category == ModulePage.ALL) {
                                    TodayStatusPolicy.emptyHint(
                                        report != null, report?.online == true, error, loading
                                    )
                                } else {
                                    ""
                                }
                            )
                        }
                    } else {
                        pageModules.forEach { module -> ModuleCard(module) }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

private enum class ModulePage(val label: String) {
    DONE("已完成"),
    DISABLED("未启用"),
    ALL("全部")
}

private fun TodayReportClient.Module.belongsTo(page: ModulePage): Boolean = when (page) {
    ModulePage.DONE -> enabled && state == "done"
    ModulePage.DISABLED -> !enabled
    ModulePage.ALL -> true
}

private fun emptyModulePageText(page: ModulePage): String = when (page) {
    ModulePage.DONE -> "暂无已完成模块"
    ModulePage.DISABLED -> "没有未启用模块"
    ModulePage.ALL -> "暂无模块记录"
}

/** 与好友统计一致的胶囊筛选；点击与左右滑动都切换到同一页。 */
@Composable
private fun ModulePageChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val textColor = if (selected) {
        MiuixTheme.colorScheme.primary
    } else {
        MiuixTheme.colorScheme.onSurfaceVariantSummary
    }
    if (selected) {
        GlassCapsule(
            modifier = Modifier.height(30.dp).clickable(onClick = onClick),
            contentPadding = PaddingValues(horizontal = 12.dp)
        ) {
            Text(text = label, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = textColor)
        }
    } else {
        Row(
            modifier = Modifier
                .height(30.dp)
                .clip(RoundedCornerShape(15.dp))
                .background(MiuixTheme.colorScheme.surfaceContainer)
                .clickable(onClick = onClick)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = label, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = textColor)
        }
    }
}

/** 好友统计式独立卡片：模块名一行，状态、时间、耗时与原因一行。 */
@Composable
private fun ModuleCard(module: TodayReportClient.Module) {
    CardColumn(showShadow = false) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(
                text = module.name,
                color = MiuixTheme.colorScheme.onBackground,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = compactModuleValue(module),
                color = moduleColor(module),
                fontSize = 12.sp
            )
            if (module.totals.isNotEmpty()) {
                Spacer(Modifier.height(7.dp))
                Text(
                    text = "今日实际（本次启动以来）",
                    color = MiuixTheme.colorScheme.onBackground,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = module.totals.joinToString("・") {
                        "${it.label} ${it.value}${it.unit}"
                    },
                    color = MiuixTheme.colorScheme.primary,
                    fontSize = 12.sp
                )
            }
            module.snapshots.entries.take(6).forEach { (label, value) ->
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "$label：$value",
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    fontSize = 12.sp
                )
            }
            // 每个模块共用这一套明细展示；森林的好友、庄园的饲料来源等仍保留具体语义。
            module.details.takeLast(8).asReversed().forEach { detail ->
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "${detailKindLabel(detail.kind)}｜${detail.text}",
                    color = if (detail.kind == "failed") {
                        MiuixTheme.colorScheme.error
                    } else {
                        MiuixTheme.colorScheme.onSurfaceVariantSummary
                    },
                    fontSize = 12.sp
                )
            }
        }
    }
}

private fun detailKindLabel(kind: String): String = when (kind) {
    "actual" -> "实际"
    "estimate" -> "预计/请求"
    "pending" -> "待支付"
    "failed" -> "失败"
    else -> "记录"
}

/**
 * 概览里的普通信息行：左边标题、右边状态。
 * <p>这些行都不可点击，所以不用 ArrowPreference——右侧的箭头会让人以为能点进去。
 * 行高比偏好项更紧（上下 6dp），把屏幕留给「全部列出」。
 */
@Composable
private fun CompactRow(
    title: String,
    value: String,
    valueColor: Color = MiuixTheme.colorScheme.onSurfaceVariantSummary
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            color = MiuixTheme.colorScheme.onBackground,
            fontSize = 14.sp,
            modifier = Modifier.weight(1f)
        )
        if (value.isNotBlank()) {
            Text(
                text = value,
                color = valueColor,
                fontSize = 12.sp
            )
        }
    }
}

/** 模块状态的颜色：运行中用主色，异常用 error，跳过/完成用次要色 */
@Composable
private fun moduleColor(module: TodayReportClient.Module): Color = when (module.state) {
    "running" -> MiuixTheme.colorScheme.primary
    "failed", "cancelled" -> MiuixTheme.colorScheme.error
    else -> MiuixTheme.colorScheme.onSurfaceVariantSummary
}

/** 紧凑版模块状态：运行中只写状态，其它把时间、耗时、跳过原因串在右侧 */
private fun compactModuleValue(module: TodayReportClient.Module): String {
    if (!module.enabled) {
        return "未启用"
    }
    val parts = ArrayList<String>(4)
    when (module.state) {
        "running" -> parts.add("运行中")
        "done" -> parts.add("已完成")
        "failed" -> parts.add("异常结束")
        "cancelled" -> parts.add("已中断")
        "skipped" -> parts.add("未执行")
        else -> parts.add(module.state.ifBlank { "未知" })
    }
    if (module.state != "running" && module.at > 0) {
        parts.add(timeOf(module.at))
    }
    if (module.costMs > 0) {
        parts.add(costOf(module.costMs))
    }
    // 「1 秒跑完、一条操作都没有」多半只是检查了一遍（或当天已试过），并不等于任务白做
    if (module.state == "done" && module.actions == 0) {
        parts.add("本轮无操作")
    }
    if (module.unresolved) {
        parts.add("有待完成/待领取")
    }
    module.reason.takeIf { it.isNotBlank() }?.let { parts.add(it) }
    return parts.joinToString("・")
}

/**
 * 接口冷却的中文说明。
 * <p>宿主侧记录的是 RPC 方法名（如 {@code com.alipay.antfarm.receiveFarmTaskAward}），
 * 直接展示英文没人看得懂；这里按关键字归类，认不出的只保留方法名最后一段。
 */
private fun cooldownLabel(raw: String): String {
    val name = raw.substringBefore(" / ").substringAfterLast('.')
    val lower = raw.lowercase(Locale.ROOT)
    return when {
        lower.contains("receivefarmaward") || (lower.contains("receive") && lower.contains("award")) -> "庄园领奖"
        lower.contains("tasktrigger") -> "任务领奖"
        lower.contains("taskquery") -> "任务列表"
        lower.contains("sign") -> "签到"
        lower.contains("enterfamily") -> "家庭任务"
        lower.contains("kitchen") -> "小鸡大厨"
        lower.contains("orchard") -> "农场"
        lower.contains("farm") -> "庄园"
        lower.contains("forest") -> "森林"
        lower.contains("energy") -> "能量收取"
        lower.contains("friend") -> "好友"
        lower.contains("member") -> "会员"
        lower.contains("sports") -> "运动"
        lower.contains("game") -> "游戏中心"
        lower.contains("transfer") || lower.contains("pay") -> "支付"
        else -> name.ifBlank { raw }
    }
}

/** 同名冷却的第二行标识：RPC 方法名加上可选的请求来源。 */
private fun cooldownSource(raw: String): String {
    val method = raw.substringBefore(" / ").substringAfterLast('.').ifBlank { raw }
    val scope = raw.substringAfter(" / ", "").substringBefore('|').trim()
    return if (scope.isBlank()) method else "$method · $scope"
}

private fun timeOf(ms: Long): String =
    SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(ms))

private fun costOf(ms: Long): String {
    val seconds = ms / 1000.0
    return if (seconds < 60) {
        String.format(Locale.ROOT, "%.1f秒", seconds)
    } else {
        "${(seconds / 60).toInt()}分${(seconds % 60).toInt()}秒"
    }
}
