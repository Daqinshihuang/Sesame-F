package io.github.daqinshihuang.sesame.ui.miuix

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.daqinshihuang.sesame.dingtalk.DdConfig
import io.github.daqinshihuang.sesame.dingtalk.DdConfigV2
import io.github.daqinshihuang.sesame.dingtalk.DdEmotionJournal
import io.github.daqinshihuang.sesame.dingtalk.DdGroupCache
import io.github.daqinshihuang.sesame.dingtalk.DdHostEntry
import io.github.daqinshihuang.sesame.util.ToastUtil
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SliderPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToInt

/**
 * 钉钉群配置页：按群设置启用、盲贴参数与合种每日浇水。
 *
 * <p>群列表优先用钉钉进程写下的 DdGroupCache（跨进程缓存），
 * 再合并当前账号配置里已存在的群；配置随 DdConfigV2 一起保存。</p>
 */
class MiuixDdGroupsActivity : MiuixBaseActivity() {

    companion object {
        const val EXTRA_USER_ID = "ddUserId"
    }

    private var userId: String? = null
    private var config: DdConfigV2? = null

    /** 钉钉进程写回成员/榜单缓存后自增，驱动页面重新读取缓存。 */
    private val cacheReload = mutableIntStateOf(0)

    private var cacheReceiver: BroadcastReceiver? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        userId = intent.getStringExtra(EXTRA_USER_ID)
        config = runCatching { DdConfigV2.load(userId) }.getOrNull()
            ?: runCatching { DdConfigV2() }.getOrNull()
        cacheReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                cacheReload.intValue++
            }
        }
        val filter = IntentFilter().apply {
            addAction(DdHostEntry.ACTION_MEMBERS_UPDATED)
            addAction(DdHostEntry.ACTION_WATER_RANK_UPDATED)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                // 发送方是钉钉进程(不同 UID)，必须用 EXPORTED 才能收到；
                // 钉钉侧发送时已 setPackage(模块包名)，其他应用无法定向伪造。
                registerReceiver(cacheReceiver, filter, Context.RECEIVER_EXPORTED)
            } else {
                registerReceiver(cacheReceiver, filter)
            }
        }
        setAppContent { DdGroupsContent(this, config, userId, cacheReload.intValue) }
    }

    override fun onDestroy() {
        cacheReceiver?.let { runCatching { unregisterReceiver(it) } }
        cacheReceiver = null
        super.onDestroy()
    }

    override fun onBackPressed() {
        persist()
        finish()
    }

    /** 落盘并通知钉钉进程重载；群配置改动即时生效。 */
    fun persist() {
        val target = config ?: return
        val ok = runCatching { target.save(userId) }.getOrDefault(false)
        if (ok) {
            runCatching {
                sendBroadcast(
                    Intent(DdHostEntry.ACTION_RELOAD).setPackage(DdHostEntry.PACKAGE_NAME)
                )
            }
        }
    }
}

@Composable
private fun DdGroupsContent(
    activity: MiuixDdGroupsActivity,
    config: DdConfigV2?,
    userId: String?,
    cacheReloadTick: Int
) {
    var version by remember { mutableIntStateOf(0) }
    val cached = remember(version, cacheReloadTick) {
        runCatching { DdGroupCache.loadGroups() }.getOrDefault(emptyMap())
    }
    Scaffold(
        topBar = {
            LogTopBar(
                title = if (userId.isNullOrEmpty()) "钉钉群 · 默认" else "钉钉群 · $userId",
                onBack = {
                    activity.persist()
                    activity.finish()
                }
            )
        },
        containerColor = MiuixTheme.colorScheme.surface
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            if (config == null) {
                SmallTitle(text = "无法读取钉钉配置")
                Text(
                    text = "请先在模块首页授予「所有文件访问权限」。",
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
                )
                return@Column
            }

            // 跨进程操作：群缓存刷新与手动执行都通过钉钉进程的广播处理
            SmallTitle(text = "操作")
            CardColumn {
                ArrowPreference(
                    title = "刷新群列表",
                    summary = "向钉钉请求最新群列表（执行一轮任务也会自动同步）",
                    onClick = {
                        runCatching {
                            activity.sendBroadcast(
                                Intent(DdHostEntry.ACTION_QUERY_GROUPS).setPackage(DdHostEntry.PACKAGE_NAME)
                            )
                        }
                        ToastUtil.show(activity, "已请求刷新，稍后重新进入本页查看")
                    }
                )
                ArrowPreference(
                    title = "立即执行一轮",
                    summary = "触发钉钉侧贴贴与浇水任务",
                    onClick = {
                        runCatching {
                            activity.sendBroadcast(
                                Intent(DdHostEntry.ACTION_RUN).setPackage(DdHostEntry.PACKAGE_NAME)
                            )
                        }
                        ToastUtil.show(activity, "已发送执行指令")
                    }
                )
            }
            Spacer(Modifier.height(16.dp))

            // 合并「配置里的群」与「钉钉进程缓存里的群」，保证新群也能直接勾选
            val cids = LinkedHashSet<String>()
            config.groupsValue().forEach { if (it.cid.isNotEmpty()) cids.add(it.cid) }
            cids.addAll(cached.keys)

            if (cids.isEmpty()) {
                SmallTitle(text = "暂无群")
                Text(
                    text = "钉钉进程执行过一轮任务后会自动同步群列表，稍后返回本页即可看到。",
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
                )
                return@Column
            }

            cids.forEach { cid ->
                val group = config.findGroup(cid)
                val cachedName = cached[cid]?.takeIf { it.isNotBlank() }
                val name = cachedName ?: group?.name?.takeIf { it.isNotBlank() } ?: cid

                var enabled by remember(cid, version) { mutableStateOf(group?.enabled ?: false) }
                var blind by remember(cid, version) { mutableStateOf(group?.blindEmotionEnabled ?: false) }
                var blindEnergy by remember(cid, version) {
                    mutableFloatStateOf((group?.blindEnergy ?: 99).coerceIn(1, 99).toFloat())
                }
                var water by remember(cid, version) {
                    mutableFloatStateOf(config.cooperateWaterOf(cid).coerceIn(0, 1000).toFloat())
                }

                fun target(): DdConfig.Group {
                    val existing = config.findGroup(cid)
                    if (existing != null) {
                        return existing
                    }
                    val created = DdConfig.Group()
                    created.cid = cid
                    created.name = name
                    // 新群以界面当前展示的状态为准，避免默认 true 与开关显示不一致
                    created.enabled = enabled
                    created.blindEmotionEnabled = blind
                    created.blindEnergy = blindEnergy.roundToInt()
                    config.groupsValue().add(created)
                    return created
                }

                SmallTitle(text = name)
                CardColumn {
                    BooleanSwitch("启用该群", enabled, summary = "关闭后该群不参与贴贴与浇水") {
                        enabled = it
                        target().enabled = it
                        activity.persist()
                    }
                    BooleanSwitch("盲贴", blind, summary = "按正则匹配消息并贴指定档位") {
                        blind = it
                        target().blindEmotionEnabled = it
                        activity.persist()
                    }
                    SliderPreference(
                        title = "盲贴能量",
                        summary = "每条匹配消息贴出的克数",
                        value = blindEnergy,
                        valueRange = 1f..99f,
                        valueText = "${blindEnergy.roundToInt()} g",
                        onValueChange = { blindEnergy = it },
                        onValueChangeFinished = {
                            target().blindEnergy = blindEnergy.roundToInt()
                            activity.persist()
                        }
                    )
                    SliderPreference(
                        title = "每日浇水",
                        summary = "该群合种每天自动浇水克数（0 为不浇）",
                        value = water,
                        valueRange = 0f..1000f,
                        valueText = "${water.roundToInt()} g",
                        onValueChange = { water = it },
                        onValueChangeFinished = {
                            config.setCooperateWater(cid, water.roundToInt())
                            activity.persist()
                        }
                    )
                    // 盲贴细节：时间段与正则（GR 的盲贴按正则匹配群消息）
                    TextEditRow(
                        title = "盲贴时间段",
                        value = group?.blindTimeRange ?: "0:00-23:00",
                        summary = group?.blindTimeRange ?: "0:00-23:00",
                        onCommit = {
                            target().blindTimeRange = it
                            activity.persist()
                            version++
                        }
                    )
                    TextEditRow(
                        title = "盲贴正则",
                        value = group?.blindRegex ?: "",
                        summary = group?.blindRegex?.ifBlank { "未设置" } ?: "未设置",
                        singleLine = false,
                        onCommit = {
                            target().blindRegex = it
                            activity.persist()
                            version++
                        }
                    )
                    // 每日群发消息：时间范围 + 内容（一行一条）
                    BooleanSwitch(
                        "每日群发消息",
                        group?.dailyMessageEnabled ?: false,
                        summary = "按时间段发预设消息，供群友贴贴"
                    ) {
                        target().dailyMessageEnabled = it
                        activity.persist()
                        version++
                    }
                    TextEditRow(
                        title = "群发时间段",
                        value = group?.dailyMessageTimeRange ?: "01:00-12:00",
                        summary = group?.dailyMessageTimeRange ?: "01:00-12:00",
                        onCommit = {
                            target().dailyMessageTimeRange = it
                            activity.persist()
                            version++
                        }
                    )
                    TextEditRow(
                        title = "群发内容",
                        value = group?.dailyMessages ?: "",
                        summary = (group?.dailyMessages ?: "").lineSequence().firstOrNull()?.ifBlank { "未设置" } ?: "未设置",
                        singleLine = false,
                        onCommit = {
                            target().dailyMessages = it
                            activity.persist()
                            version++
                        }
                    )
                    // 应贴/互贴：按成员设置每日计划能量（DdConfig.Target.energy）
                    var showTargets by remember(cid) { mutableStateOf(false) }
                    ArrowPreference(
                        title = "成员计划能量",
                        summary = if (showTargets) "收起" else "按成员设置每日互贴/应贴目标",
                        onClick = { showTargets = !showTargets }
                    )
                    if (showTargets) {
                        ArrowPreference(
                            title = "刷新成员列表",
                            summary = "向钉钉请求该群最新成员与昵称",
                            onClick = {
                                runCatching {
                                    activity.sendBroadcast(
                                        Intent(DdHostEntry.ACTION_QUERY_MEMBERS)
                                            .setPackage(DdHostEntry.PACKAGE_NAME)
                                            .putExtra(DdHostEntry.EXTRA_CID, cid)
                                    )
                                }
                                ToastUtil.show(activity, "已请求刷新成员，结果返回后自动更新")
                            }
                        )
                        val memberMap = remember(cid, cacheReloadTick) {
                            runCatching { DdGroupCache.loadMembers(cid) }.getOrDefault(emptyMap())
                        }
                        if (memberMap.isEmpty()) {
                            Text(
                                text = "暂无成员缓存，钉钉进程执行一轮任务后可用",
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                modifier = Modifier.fillMaxWidth().padding(16.dp)
                            )
                        } else {
                            memberMap.forEach { (uid, memberName) ->
                                val planned = group?.targets?.firstOrNull { it.uid == uid }
                                var energy by remember(cid, uid) {
                                    mutableFloatStateOf((planned?.energy ?: 0).coerceIn(0, 999).toFloat())
                                }
                                var beEnergy by remember(cid, uid) {
                                    mutableFloatStateOf((planned?.beEmotionEnergy ?: 0).coerceIn(0, 999).toFloat())
                                }
                                var plannedWater by remember(cid, uid) {
                                    mutableFloatStateOf((planned?.plannedWater ?: 0).coerceIn(0, 1000).toFloat())
                                }
                                fun memberTarget(): DdConfig.Target {
                                    val container = target()
                                    return container.targets.firstOrNull { it.uid == uid }
                                        ?: DdConfig.Target(uid, memberName).also { container.targets.add(it) }
                                }
                                SliderPreference(
                                    title = memberName.ifBlank { "UID $uid" },
                                    summary = "每日计划贴给 TA 的能量",
                                    value = energy,
                                    valueRange = 0f..999f,
                                    valueText = "${energy.roundToInt()} g",
                                    onValueChange = { energy = it },
                                    onValueChangeFinished = {
                                        memberTarget().energy = energy.roundToInt()
                                        activity.persist()
                                    }
                                )
                                SliderPreference(
                                    title = "应贴能量",
                                    summary = "期望 TA 每天贴给你的能量（提醒不怕少贴）",
                                    value = beEnergy,
                                    valueRange = 0f..999f,
                                    valueText = "${beEnergy.roundToInt()} g",
                                    onValueChange = { beEnergy = it },
                                    onValueChangeFinished = {
                                        memberTarget().beEmotionEnergy = beEnergy.roundToInt()
                                        activity.persist()
                                    }
                                )
                                SliderPreference(
                                    title = "计划浇水",
                                    summary = "该成员负责的每日合种浇水克数",
                                    value = plannedWater,
                                    valueRange = 0f..1000f,
                                    valueText = "${plannedWater.roundToInt()} g",
                                    onValueChange = { plannedWater = it },
                                    onValueChangeFinished = {
                                        memberTarget().plannedWater = plannedWater.roundToInt()
                                        activity.persist()
                                    }
                                )
                            }
                        }
                    }
                    // 贴情：当日该群成员的贴出/收到能量（来自 DdEmotionJournal 的互贴事件）
                    var showEmotion by remember(cid) { mutableStateOf(false) }
                    ArrowPreference(
                        title = "今日互贴",
                        summary = if (showEmotion) "收起" else "查看成员贴出 / 收到能量",
                        onClick = { showEmotion = !showEmotion }
                    )
                    if (showEmotion) {
                        val limit = (config.get(DdConfigV2.F_PER_USER_LIMIT)?.value as? Int) ?: 200
                        val members = remember(cid, cacheReloadTick) {
                            runCatching { DdGroupCache.loadMembers(cid) }.getOrDefault(emptyMap())
                        }
                        val totals = remember(cid, limit, cacheReloadTick) {
                            runCatching { DdEmotionJournal.loadMemberTotals(cid, limit) }
                                .getOrDefault(emptyMap())
                        }
                        if (totals.isEmpty()) {
                            Text(
                                text = "今日暂无互贴记录",
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                modifier = Modifier.fillMaxWidth().padding(16.dp)
                            )
                        } else {
                            totals.forEach { (uid, pair) ->
                                val memberName = members[uid]?.takeIf { it.isNotBlank() } ?: "UID $uid"
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = memberName,
                                        style = MiuixTheme.textStyles.body2,
                                        color = MiuixTheme.colorScheme.onBackground,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = "贴出 ${pair[0]}g",
                                        style = MiuixTheme.textStyles.body2,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Text(
                                        text = "收到 ${pair[1]}g",
                                        style = MiuixTheme.textStyles.body2,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                    )
                                }
                            }
                        }
                    }
                    // 我的互贴关系：以已绑定账号为视角，查看与各成员的双向能量
                    var showPairs by remember(cid) { mutableStateOf(false) }
                    ArrowPreference(
                        title = "我的互贴关系",
                        summary = if (showPairs) "收起" else "以绑定账号视角查看与各成员的双向贴贴",
                        onClick = { showPairs = !showPairs }
                    )
                    if (showPairs) {
                        val pivot = config.boundAccountUid()
                        val limit = (config.get(DdConfigV2.F_PER_USER_LIMIT)?.value as? Int) ?: 200
                        val members = remember(cid, cacheReloadTick) {
                            runCatching { DdGroupCache.loadMembers(cid) }.getOrDefault(emptyMap())
                        }
                        val pairs = remember(cid, pivot, limit, cacheReloadTick) {
                            if (pivot <= 0L) {
                                emptyMap()
                            } else {
                                runCatching { DdEmotionJournal.loadPairEmotions(cid, pivot, limit) }
                                    .getOrDefault(emptyMap())
                            }
                        }
                        if (pivot <= 0L) {
                            Text(
                                text = "请先在「账号绑定」中选择本钉钉账号对应的支付宝账号",
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                modifier = Modifier.fillMaxWidth().padding(16.dp)
                            )
                        } else if (pairs.isEmpty()) {
                            Text(
                                text = "今日暂无互贴记录",
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                modifier = Modifier.fillMaxWidth().padding(16.dp)
                            )
                        } else {
                            pairs.forEach { (uid, pair) ->
                                val memberName = members[uid]?.takeIf { it.isNotBlank() } ?: "UID $uid"
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = memberName,
                                        style = MiuixTheme.textStyles.body2,
                                        color = MiuixTheme.colorScheme.onBackground,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = "我贴 ${pair[0]}g",
                                        style = MiuixTheme.textStyles.body2,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Text(
                                        text = "贴我 ${pair[1]}g",
                                        style = MiuixTheme.textStyles.body2,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                    )
                                }
                            }
                        }
                    }
                    // 浇水榜：向钉钉查询合种日榜/总榜，结果写入缓存后自动刷新
                    var showRank by remember(cid) { mutableStateOf(false) }
                    ArrowPreference(
                        title = "浇水榜",
                        summary = if (showRank) "收起" else "查看合种成员当日 / 累计浇水排行",
                        onClick = { showRank = !showRank }
                    )
                    if (showRank) {
                        ArrowPreference(
                            title = "查询日榜",
                            summary = "请求钉钉返回该群今日浇水排行",
                            onClick = {
                                runCatching {
                                    activity.sendBroadcast(
                                        Intent(DdHostEntry.ACTION_QUERY_WATER_RANK)
                                            .setPackage(DdHostEntry.PACKAGE_NAME)
                                            .putExtra(DdHostEntry.EXTRA_CID, cid)
                                            .putExtra(DdHostEntry.EXTRA_RANK_TOTAL, false)
                                    )
                                }
                                ToastUtil.show(activity, "已请求日榜，结果返回后自动更新")
                            }
                        )
                        ArrowPreference(
                            title = "查询累计总榜",
                            summary = "请求钉钉返回该群历史累计浇水排行",
                            onClick = {
                                runCatching {
                                    activity.sendBroadcast(
                                        Intent(DdHostEntry.ACTION_QUERY_WATER_RANK)
                                            .setPackage(DdHostEntry.PACKAGE_NAME)
                                            .putExtra(DdHostEntry.EXTRA_CID, cid)
                                            .putExtra(DdHostEntry.EXTRA_RANK_TOTAL, true)
                                    )
                                }
                                ToastUtil.show(activity, "已请求总榜，结果返回后自动更新")
                            }
                        )
                        val rank = remember(cid, cacheReloadTick) {
                            runCatching { DdGroupCache.loadWaterRank(cid) }.getOrNull()
                        }
                        val rankList = rank?.optJSONArray("list")
                        val remain = rank?.optLong("remainEnergy", -1L) ?: -1L
                        val members = remember(cid, cacheReloadTick) {
                            runCatching { DdGroupCache.loadMembers(cid) }.getOrDefault(emptyMap())
                        }
                        if (rankList == null || rankList.length() == 0) {
                            Text(
                                text = "暂无日榜缓存，点击上方「查询日榜」获取",
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                modifier = Modifier.fillMaxWidth().padding(16.dp)
                            )
                        } else {
                            val count = minOf(rankList.length(), 20)
                            for (i in 0 until count) {
                                val item = rankList.optJSONObject(i) ?: continue
                                val uid = item.optLong("userId", item.optLong("uid", 0L))
                                val water = item.optLong(
                                    "totalEnergy",
                                    item.optLong(
                                        "personalTotalEnergy",
                                        item.optLong("energy", item.optLong("waterEnergy", 0L))
                                    )
                                )
                                val shownName = item.optString("displayName", "")
                                    .ifBlank { item.optString("nickName", "") }
                                    .ifBlank { members[uid]?.takeIf { it.isNotBlank() } ?: "UID $uid" }
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${i + 1}.",
                                        style = MiuixTheme.textStyles.body2,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                        modifier = Modifier.width(28.dp)
                                    )
                                    Text(
                                        text = shownName,
                                        style = MiuixTheme.textStyles.body2,
                                        color = MiuixTheme.colorScheme.onBackground,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = "${water}g",
                                        style = MiuixTheme.textStyles.body2,
                                        color = MiuixTheme.colorScheme.primary
                                    )
                                }
                            }
                            if (remain >= 0L) {
                                Text(
                                    text = "水池剩余能量 $remain g",
                                    style = MiuixTheme.textStyles.body2,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

/** 文本类配置行：点开展开输入框，确认后提交（与设置页 STRING 字段同款交互）。 */
@Composable
private fun TextEditRow(
    title: String,
    value: String,
    summary: String? = null,
    singleLine: Boolean = true,
    onCommit: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    var text by remember(value) { mutableStateOf(value) }
    ArrowPreference(
        title = title,
        summary = if (expanded) "编辑中…" else (summary ?: value),
        onClick = { expanded = !expanded }
    )
    if (expanded) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
            TextField(
                value = text,
                onValueChange = { text = it },
                label = "",
                singleLine = singleLine,
                maxLines = if (singleLine) 1 else 6,
                colors = liquidTextFieldColors()
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Text(
                    text = "确定",
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.primary,
                    modifier = Modifier
                        .clickable {
                            onCommit(text)
                            expanded = false
                        }
                        .padding(8.dp)
                )
            }
        }
    }
}
