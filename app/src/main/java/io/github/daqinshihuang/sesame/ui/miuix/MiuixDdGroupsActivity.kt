package io.github.daqinshihuang.sesame.ui.miuix

import android.content.Intent
import android.os.Bundle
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
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        userId = intent.getStringExtra(EXTRA_USER_ID)
        config = runCatching { DdConfigV2.load(userId) }.getOrNull()
        setAppContent { DdGroupsContent(this, config, userId) }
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
    userId: String?
) {
    var version by remember { mutableIntStateOf(0) }
    val cached = remember(version) {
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
                    // 贴情：当日该群成员的贴出/收到能量（来自 DdEmotionJournal 的互贴事件）
                    var showEmotion by remember(cid) { mutableStateOf(false) }
                    ArrowPreference(
                        title = "今日互贴",
                        summary = if (showEmotion) "收起" else "查看成员贴出 / 收到能量",
                        onClick = { showEmotion = !showEmotion }
                    )
                    if (showEmotion) {
                        val limit = (config.get(DdConfigV2.F_PER_USER_LIMIT)?.value as? Int) ?: 200
                        val members = remember(cid) {
                            runCatching { DdGroupCache.loadMembers(cid) }.getOrDefault(emptyMap())
                        }
                        val totals = remember(cid) {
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
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}
