package io.github.daqinshihuang.sesame.ui.miuix

import android.content.Intent
import io.github.daqinshihuang.sesame.util.FileUtil
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import io.github.daqinshihuang.sesame.ui.HostBridge
import io.github.daqinshihuang.sesame.ui.settings.HostDeliveryPolicy
import io.github.daqinshihuang.sesame.ui.settings.SelectionPagePolicy
import android.os.Bundle
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FlipToBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Calendar
import java.util.concurrent.TimeUnit
import io.github.daqinshihuang.sesame.data.ConfigV2
import io.github.daqinshihuang.sesame.data.Model
import io.github.daqinshihuang.sesame.data.ModelField
import io.github.daqinshihuang.sesame.data.ModelFields
import io.github.daqinshihuang.sesame.data.modelFieldExt.SelectAndCountModelField
import io.github.daqinshihuang.sesame.data.modelFieldExt.SelectAndCountOneModelField
import io.github.daqinshihuang.sesame.data.modelFieldExt.IntegerModelField
import io.github.daqinshihuang.sesame.data.modelFieldExt.SelectModelField
import io.github.daqinshihuang.sesame.data.modelFieldExt.SelectOneModelField
import io.github.daqinshihuang.sesame.entity.IdAndName
import io.github.daqinshihuang.sesame.entity.KVNode
import io.github.daqinshihuang.sesame.entity.MemberBenefit
import io.github.daqinshihuang.sesame.model.task.antMember.MemberExchangeStatusStore
import io.github.daqinshihuang.sesame.model.task.antMember.MemberGrabRules
import io.github.daqinshihuang.sesame.model.task.antMember.MemberPointLedger
import io.github.daqinshihuang.sesame.util.Log
import io.github.daqinshihuang.sesame.util.MessageUtil
import io.github.daqinshihuang.sesame.util.ToastUtil
import io.github.daqinshihuang.sesame.util.idMap.CooperationIdMap
import io.github.daqinshihuang.sesame.util.idMap.MemberBenefitIdMap
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.TextButton
import androidx.compose.foundation.layout.heightIn
import top.yukonga.miuix.kmp.preference.CheckboxPreference
import top.yukonga.miuix.kmp.preference.RadioButtonPreference
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToInt

/** 选填编辑页（四级）：编辑 SELECT* 类型字段，Intent 传入 userId/groupCode/fieldCode/modelCode */
class MiuixSelectionEditActivity : MiuixBaseActivity() {

    companion object {
        const val EXTRA_USER_ID = "userId"
        const val EXTRA_GROUP_CODE = "groupCode"
        const val EXTRA_FIELD_CODE = "fieldCode"
        const val EXTRA_MODEL_CODE = "modelCode"
    }

    private var userId: String? = null
    private var groupCode: String? = null
    private var fieldCode: String? = null
    private var modelCode: String? = null

    /** 顶部返回与系统返回键都先调用它再退出，避免 dirty 变更因直接 finish 而丢失 */
    internal var saveHandler: (() -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        userId = intent.getStringExtra(EXTRA_USER_ID)
        groupCode = intent.getStringExtra(EXTRA_GROUP_CODE)
        fieldCode = intent.getStringExtra(EXTRA_FIELD_CODE)
        modelCode = intent.getStringExtra(EXTRA_MODEL_CODE)
        // 系统返回键也走「先保存再退出」；用 OnBackPressedDispatcher 取代已废弃的 onBackPressed 重写
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                saveAndFinish()
            }
        })
        // 合种列表的条目由宿主进程写入文件，App 进程内存里没有：
        // 进入本页时重载一次，才能看到刚刷新出来的合种。
        if (fieldCode == "cooperateWaterList" || fieldCode == "cooperateWaterTotalLimitList") {
            CooperationIdMap.load(userId ?: "")
        }
        // 权益库明细（名称/价格/图片）存在共享目录：列表要展示缩略图与价格，进页前必须已加载
        if (fieldCode == "memberPointExchangeBenefitList" || fieldCode == "memberPointExchangeExtraList") {
            MemberBenefitIdMap.load(userId ?: "")
        }
        setAppContent {
            val modelCodeVal = modelCode
            val fieldCodeVal = fieldCode
            if (fieldCodeVal != null && modelCodeVal != null) {
                @Suppress("UNCHECKED_CAST")
                val field = (ConfigV2.INSTANCE.getModelFields(modelCodeVal) as? ModelFields)?.get(fieldCodeVal) as? ModelField<*>
                if (field != null) {
                    SelectionEditContent(
                        activity = this,
                        field = field,
                        modelCode = modelCodeVal,
                        userId = userId
                    )
                } else {
                    top.yukonga.miuix.kmp.basic.Text("字段不存在: $fieldCodeVal")
                }
            } else {
                top.yukonga.miuix.kmp.basic.Text("缺少参数")
            }
        }
    }

    /** 顶部返回按钮与系统返回统一入口：先保存再退出。 */
    fun saveAndFinish() {
        saveHandler?.invoke()
        finish()
    }
}

@Composable
fun SelectionEditContent(
    activity: MiuixSelectionEditActivity,
    field: ModelField<*>,
    modelCode: String,
    userId: String?
) {
    // 始终以 ConfigV2.INSTANCE 中的实时字段读取当前值，
    // 避免传入引用与单例不一致时读不到已保存的勾选。
    val liveField = ConfigV2.INSTANCE.getModelFields(modelCode)?.get(field.code) ?: field
    val single = liveField.type == "SELECT_ONE" || liveField.type == "SELECT_AND_COUNT_ONE"
    // 所有 SELECT_AND_COUNT 类型字段都带"数量/次数"语义，统一显示次数编辑（滑块），
    // 例如小鸡乐园兑奖、帮喂小鸡、送麦子等"请填写X次数(每日)"字段。
    val withCount = liveField.type == "SELECT_AND_COUNT"
    // withCount 字段的新勾选项默认值取字段数值下限（合种浇水=0、浇水好友=1）；非 withCount 维持 1 不变，避免影响其它列表
    val defaultCount = if (withCount) ((liveField as? SelectAndCountModelField)?.valueRangeMin?.toInt() ?: 1) else 1
    // 合种列表的候选项来自宿主进程查到的合种数据，App 进程拿不到，需要手动触发刷新
    val isCooperateList = liveField.code == "cooperateWaterList" || liveField.code == "cooperateWaterTotalLimitList"
    // 会员权益库同样由宿主进程拉取：列表为空时给一个手动刷新入口，不必等到第二天任务
    val isMemberBenefitList = liveField.code == "memberPointExchangeBenefitList" ||
        liveField.code == "memberPointExchangeExtraList"

    @Suppress("UNCHECKED_CAST")
    val smf = when {
        liveField.type == "SELECT" -> liveField as? SelectModelField
        liveField.type == "SELECT_ONE" -> liveField as? SelectOneModelField
        liveField.type == "SELECT_AND_COUNT" -> liveField as? SelectAndCountModelField
        liveField.type == "SELECT_AND_COUNT_ONE" -> liveField as? SelectAndCountOneModelField
        else -> null
    }

    // 选项列表与初始勾选只在进入页面时解析一次（remember 键为不变量）：
    // getExpandValue() 走 AlipayUser::getList 时是「遍历全部好友 + 逐个 new 对象」的 O(n) 分配，
    // 若每次重组都执行，还会让下游 filteredOptions 的 remember(options, ...) 缓存永久失效。
    val initialState = remember(modelCode, field.code) {
        @Suppress("UNCHECKED_CAST")
        val baseOptions: List<IdAndName> = if (isMemberBenefitList) {
            // 「权益列表」与「额外兑换」统一展示完整权益库；
            // 直接取库，不再先跑一遍字段的候选提供者再把结果丢掉（避免进页时构造两遍几百个条目）
            MemberBenefit.getAllList()
        } else {
            (smf?.expandValue ?: emptyList<Any>()) as List<IdAndName>
        }
        val v = liveField.value
        val ids: Set<String> = when {
            liveField.type == "SELECT" -> (v as? Set<*>)?.mapNotNull { it?.toString() }?.toSet() ?: emptySet()
            liveField.type == "SELECT_ONE" -> {
                val sv = v as? String
                if (sv != null && sv.isNotEmpty()) setOf(sv) else emptySet()
            }
            liveField.type == "SELECT_AND_COUNT_ONE" -> {
                // value 是 KVNode<String, Integer>，取 key
                val key = (v as? KVNode<*, *>)?.key?.toString()
                if (key != null && key.isNotEmpty()) setOf(key) else emptySet()
            }
            else -> {
                // SELECT_AND_COUNT：value 是 Map<String, Integer>，取 key 集合
                (v as? Map<*, *>)?.keys?.mapNotNull { it?.toString() }?.toSet() ?: emptySet()
            }
        }
        val initialCounts: Map<String, Int> = when {
            withCount -> (v as? Map<*, *>)
                ?.mapValues { (_, value) -> (value as? Int) ?: defaultCount }
                ?.mapKeys { (k, _) -> k as? String ?: "" }
                ?.filterKeys { it in ids } ?: emptyMap()
            liveField.type == "SELECT_AND_COUNT_ONE" -> {
                val kv = v as? KVNode<*, *>
                val key = kv?.key?.toString()
                val count = (kv?.value as? Int) ?: 1
                if (key != null && key.isNotEmpty()) mapOf(key to count) else emptyMap()
            }
            else -> emptyMap()
        }
        // 「权益列表」与「额外兑换」都展示完整权益库，不再按是否限量区分；
        // 已勾选但库中已不存在的 id 保持原样写入配置，页面上看不到（与改动前一致）。
        Triple(baseOptions, ids, initialCounts)
    }
    // 手动添加的条目（目前仅会员权益库）：追加进候选列表并自动勾选，退出时随勾选一起落盘
    var manualOptions by remember { mutableStateOf(listOf<IdAndName>()) }
    var removedBenefitIds by remember { mutableStateOf(setOf<String>()) }
    var refreshed by remember { mutableStateOf<List<IdAndName>?>(null) }
    var refreshRequest by remember { mutableStateOf(0) }
    LaunchedEffect(refreshRequest) {
        if (refreshRequest == 0) return@LaunchedEffect
        val previous = withContext(Dispatchers.IO) {
            FileUtil.getMemberBenefitIdMapFile(userId ?: "")?.lastModified()
        }
        val beforeSize = MemberBenefitIdMap.getMap().size
        repeat(12) {
            delay(1000)
            val snapshot = withContext(Dispatchers.IO) {
                val stamp = FileUtil.getMemberBenefitIdMapFile(userId ?: "")?.lastModified()
                val changed = stamp != previous
                if (!changed && it != 11) {
                    null
                } else {
                    MemberBenefitIdMap.load(userId ?: "")
                    changed to MemberBenefit.getAllList()
                }
            }
            if (snapshot != null) {
                refreshed = snapshot.second
                val added = (MemberBenefitIdMap.getMap().size - beforeSize).coerceAtLeast(0)
                ToastUtil.show(
                    activity,
                    if (snapshot.first) "权益库已更新：新增 $added 件，共 ${MemberBenefitIdMap.getMap().size} 件"
                    else "本轮未拉到新权益（可能限流或未到活动放量时间）"
                )
                return@LaunchedEffect
            }
        }
    }
    val options = ((refreshed ?: initialState.first).filter { initial ->
        manualOptions.none { manual -> manual.id == initial.id }
    } + manualOptions).filterNot { it.id in removedBenefitIds }
    val selectedIds = initialState.second
    val initialCounts = initialState.third

    // 黑名单来源标注（id -> "（手动）"/"（默认）"/"（自动）"/"（自动·永久）"）：进入页面时算一次，
    // 避免在列表渲染循环里逐项查表。非黑名单字段反查不到目标，标注为空。
    // 注意：候选项里含"从未拉黑"的任务，所以"手动"只标注**确实在黑名单里**的（进入页面时的选中集），
    // 否则会把未拉黑的候选项全标成手动。
    val blackListMarks: Map<String, String> = remember(modelCode, field.code, selectedIds) {
        val target = MessageUtil.autoBlackListTarget(field.code) ?: return@remember emptyMap()
        options.mapNotNull { opt ->
            when (MessageUtil.blackListOrigin(target[0], field.code, opt.id)) {
                MessageUtil.ORIGIN_AUTO_PERMANENT -> opt.id to "（自动·永久）"
                MessageUtil.ORIGIN_AUTO -> opt.id to "（自动）"
                MessageUtil.ORIGIN_PRESET -> opt.id to "（默认）"
                else -> if (opt.id in selectedIds) opt.id to "（手动）" else null
            }
        }.toMap()
    }

    // 诊断日志只写一次：放在 Composable 主体会导致每次重组都做 O(n) 的 value.toString() 并入队写盘。
    LaunchedEffect(Unit) {
        Log.i("SelectionEdit", "Entry: field=${liveField.code}, type=${liveField.type}, value=${liveField.value}, selectedIds=$selectedIds")
    }

    var sel by remember { mutableStateOf(selectedIds) }
    var counts by remember {
        mutableStateOf(selectedIds.associateWith { initialCounts[it] ?: defaultCount })
    }
    // 勾选商品后弹出的场次选择框（10 点 / 20 点）；确认后写入权益库并刷新卡片上的场次文案
    var hourDialogTarget by remember { mutableStateOf<IdAndName?>(null) }
    var hoursVersion by remember { mutableStateOf(0) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    // 仅看已选：长列表里快速确认已勾选范围
    var onlySelected by rememberSaveable { mutableStateOf(false) }
    var dirty by remember { mutableStateOf(false) }
    // 会员商品沿用账号行的左滑交互：同一时间只展开一行，点击删除后再确认
    var revealedBenefitId by remember { mutableStateOf<String?>(null) }
    var pendingDelete by remember { mutableStateOf<IdAndName?>(null) }
    // 「兑换」是真花钱/积分的操作：同一商品 3 秒内只放行一次，避免手滑连点重复提交兑换
    val exchangeGuard = remember { mutableMapOf<String, Long>() }

    var category by rememberSaveable { mutableStateOf("全部") }
    // 兑换结果：宿主进程写状态文件，本页读盘后显示在商品卡片与「实时记录」面板上。
    // 轮询只在「刚点过兑换」与「面板展开」时开启，其余时候进页读一次即可。
    var exchangeStatus by remember {
        mutableStateOf<Map<String, MemberExchangeStatusStore.Status>>(emptyMap())
    }
    var exchangeRecords by remember { mutableStateOf<List<MemberExchangeStatusStore.Status>>(emptyList()) }
    var recordPanelExpanded by rememberSaveable { mutableStateOf(false) }
    var exchangePulse by remember { mutableStateOf(0) }
    // 刚提交兑换的商品：全部出终态后立即停止轮询，省掉成功/失败后仍空转读盘的开销
    var trackedExchangeIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    // 跨进程账本里的最近积分余额：用于「缺积分 / 积分不足」前置拦截与页头展示，
    // 值为 -1 表示还没有读到余额，此时对应拦截自动退化为不判断，不误拦
    var pointBalance by remember { mutableStateOf(-1) }
    LaunchedEffect(userId, exchangePulse, recordPanelExpanded) {
        if (!isMemberBenefitList) return@LaunchedEffect
        val rounds = when {
            // 刚点过兑换：宿主另一进程在跑 RPC，1 秒一次把结果追回来
            exchangePulse > 0 -> 12
            // 面板展开：跟随宿主的兑换输出
            recordPanelExpanded -> 60
            else -> 1
        }
        for (index in 0 until rounds) {
            if (index > 0) delay(if (exchangePulse > 0) 1_000L else 2_000L)
            // 状态文件在跨进程共享目录：读盘必须切到 IO 线程，否则会卡住列表滚动
            val snapshot = withContext(Dispatchers.IO) {
                MemberExchangeStatusStore.reload(userId ?: "")
                val ledger = MemberPointLedger.read(userId ?: "")
                val balance = if (ledger.has("pointBalance")) ledger.optInt("pointBalance", -1) else -1
                Triple(
                    MemberExchangeStatusStore.latestMap(),
                    MemberExchangeStatusStore.recent(BENEFIT_RECORD_LIMIT),
                    balance
                )
            }
            pointBalance = if (snapshot.third >= 0) snapshot.third else pointBalance
            // 跨天残留的昨日状态不参与卡片按钮/拦截逻辑，否则昨天成功的商品今天仍显示「已兑换」
            val today = MemberExchangeStatusStore.dayKey(System.currentTimeMillis())
            val todayStatus = snapshot.first.filterValues { it.day == today }
            // 本地刚置的「提交中」在宿主写回之前先留着，超过 1 分钟没有回音就不再显示
            val merged = LinkedHashMap(todayStatus)
            val now = System.currentTimeMillis()
            exchangeStatus.forEach { (id, local) ->
                if (!merged.containsKey(id) && now - local.at < 60_000L) {
                    merged[id] = local
                }
            }
            exchangeStatus = merged
            exchangeRecords = snapshot.second
            if (exchangePulse > 0 && trackedExchangeIds.isNotEmpty()
                && SelectionPagePolicy.allTrackedSettled(
                    merged.mapValues { it.value.state }, trackedExchangeIds
                )
            ) {
                trackedExchangeIds = emptySet()
                break
            }
        }
    }
    // 顶部筛选：10 点 / 20 点带当前商品数（按整库实时算，勾选场次后随之刷新）；
    // 「纯积分」为不收现金的商品，「积分加钱」为积分+现金，「有货」为今天还没有兑完/抢光结论的商品。
    val benefitFilters = remember(options, hoursVersion) {
        var ten = 0
        var twenty = 0
        options.forEach { opt ->
            val hours = MemberGrabRules.parseHours(benefitHoursRaw(opt.id))
            if (hours.contains(10)) ten++
            if (hours.contains(20)) twenty++
        }
        listOf(
            "10点" to "10点($ten)",
            "20点" to "20点($twenty)",
            "纯积分" to "纯积分",
            "积分加钱" to "积分加钱",
            "有货" to "有货",
            "全部" to "全部"
        )
    }
    fun benefitPointsOf(id: String): Int =
        MemberBenefitIdMap.getPoint(id).trim().toBigDecimalOrNull()?.signum() ?: 0
    fun matchesBenefitFilter(id: String): Boolean = when (category) {
        "10点" -> MemberGrabRules.parseHours(benefitHoursRaw(id)).contains(10)
        "20点" -> MemberGrabRules.parseHours(benefitHoursRaw(id)).contains(20)
        // 价格两条只在按计价筛选时解析：其余筛选（含全部）少一次明细取值
        "纯积分" -> benefitPointsOf(id) > 0 && !MemberGrabRules.isPositiveAmount(MemberBenefitIdMap.getYuan(id))
        "积分加钱" -> benefitPointsOf(id) > 0 && MemberGrabRules.isPositiveAmount(MemberBenefitIdMap.getYuan(id))
        "有货" -> MemberExchangeStatusStore.looksAvailable(exchangeStatus[id])
        else -> true
    }
    val filteredOptions = remember(
        options, searchQuery, onlySelected, sel, category, exchangeStatus, hoursVersion
    ) {
        val keyword = searchQuery.trim()
        options.filter { opt ->
            if (isMemberBenefitList && category != "全部" && !matchesBenefitFilter(opt.id)) {
                return@filter false
            }
            if (onlySelected && opt.id !in sel) return@filter false
            if (keyword.isEmpty()) return@filter true
            SelectionPagePolicy.matchesSearch(
                keyword,
                opt.name,
                opt.id,
                MemberBenefitIdMap.getRealName(opt.id)
            )
        }
    }

    // 选中项自动置顶
    val sortedOptions = remember(filteredOptions, sel) {
        filteredOptions.sortedByDescending { it.id in sel }
    }

    val lazyListState = androidx.compose.foundation.lazy.rememberLazyListState()

    /**
     * 全选当前可见项。
     *
     * <p>权益两页的可见列表就是整个权益库，但只有带开抢整点的限量商品才属于秒杀范围：
     * 全量勾选会让任务把普通商品也逐个尝试兑换（真花积分/余额），因此这两页只勾限量商品。
     */
    fun selectAllVisible() {
        val candidates = if (isMemberBenefitList) {
            filteredOptions.filter {
                MemberGrabRules.parseHours(benefitHoursRaw(it.id)).isNotEmpty()
            }
        } else {
            filteredOptions
        }
        val added = candidates.map { it.id }.filter { it !in sel }
        sel = sel + added
        var nextCounts = counts
        added.forEach { id ->
            if (id !in nextCounts) nextCounts = nextCounts + (id to (initialCounts[id] ?: defaultCount))
        }
        counts = nextCounts
        dirty = true
        if (isMemberBenefitList) {
            // 说明「为什么没全勾上」，否则用户会以为全选失效
            ToastUtil.show(activity, "已勾选 ${added.size} 个限量商品（仅含开抢整点）")
        }
    }

    fun applyAndSave(): Boolean {
        // 始终以 ConfigV2.INSTANCE 中的字段为准，避免传入引用与单例不一致导致写入丢失。
        val configField = ConfigV2.INSTANCE.getModelFields(modelCode)?.get(field.code) ?: field
        when (configField.type) {
            "SELECT" -> configField.setObjectValue(sel)
            "SELECT_ONE" -> configField.setObjectValue(sel.firstOrNull())
            "SELECT_AND_COUNT" -> {
                val csmf = configField as? SelectAndCountModelField
                csmf?.clear()
                sel.forEach { id -> csmf?.add(id, counts[id] ?: 1) }
            }
            "SELECT_AND_COUNT_ONE" -> {
                val csmf = configField as? SelectAndCountOneModelField
                csmf?.clear()
                // 未选中任何项时不要再写空字符串 key
                val picked = sel.firstOrNull()?.takeIf { SelectionPagePolicy.shouldWriteSingleKey(it) }
                if (picked != null) csmf?.add(picked, counts[picked] ?: 1)
            }
        }
        // userId 为空表示「默认」配置，同样需要落盘；之前这里直接返回 false，
        // 从「默认」进入编辑名单时改动全部丢失并提示「保存失败」。
        val saved = ConfigV2.save(userId, true)
        Log.i("SelectionEdit", "applyAndSave: field=${field.code}, saved=$saved, value=${configField.value}")
        if (saved) {
            // 本页的保存是"退出时隐式落盘"，成功不弹气泡（失败才提示）
            dirty = false
            val command = SelectionPagePolicy.hostCommand(userId)
            if (command != null) {
                // 全局页没有对应账号：改发 reloadConfig，让宿主重载当前账号并重新叠加全局层
                val sent = HostBridge.send(
                    activity,
                    command,
                    SelectionPagePolicy.hostTargetUserId(userId),
                    null,
                    false
                )
                if (!HostDeliveryPolicy.isDelivered(sent)) {
                    ToastUtil.show(activity, HostDeliveryPolicy.unpairedHint())
                }
            }
        } else {
            ToastUtil.show(activity, "保存失败")
        }
        return saved
    }

    fun deleteMemberBenefit(target: IdAndName) {
        try {
            // 名称与兑换详情分别存储，remove 会一起清理；保存失败则重新读盘恢复页面数据源
            MemberBenefitIdMap.load(userId ?: "")
            MemberBenefitIdMap.remove(target.id)
            if (!MemberBenefitIdMap.save(userId)) {
                MemberBenefitIdMap.load(userId ?: "")
                ToastUtil.show(activity, "删除失败，请检查存储权限")
                return
            }
            removedBenefitIds = removedBenefitIds + target.id
            manualOptions = manualOptions.filterNot { it.id == target.id }
            sel = sel - target.id
            counts = counts - target.id
            // 同一个商品可能同时被「权益列表」和「额外兑换」勾选，另一项也要同步取消
            val otherCode = if (field.code == "memberPointExchangeBenefitList") {
                "memberPointExchangeExtraList"
            } else {
                "memberPointExchangeBenefitList"
            }
            val otherField = ConfigV2.INSTANCE.getModelFields(modelCode)?.get(otherCode)
            val otherSelected = otherField?.value as? Set<*>
            if (otherField != null && otherSelected != null && otherSelected.any { it?.toString() == target.id }) {
                val updated = otherSelected.mapNotNull { it?.toString() }
                    .filterNot { it == target.id }
                    .toCollection(java.util.LinkedHashSet())
                otherField.setObjectValue(updated)
            }
            dirty = true
            if (applyAndSave()) {
                ToastUtil.show(activity, "已删除商品，并取消两个列表中的勾选")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(t)
            ToastUtil.show(activity, "删除失败")
        }
    }

    // 退出前统一先保存：顶部返回按钮与系统返回键（手势/物理键）共用同一逻辑。
    androidx.compose.runtime.SideEffect {
        activity.saveHandler = { if (dirty) applyAndSave() }
    }

    /** 搜索弹窗点「确定」：按名称匹配权益库并勾选；库里没有就请宿主按名称向服务端代查。 */
    fun addBenefitByName(rawName: String, chosenId: String?) {
        val name = rawName.trim()
        if (name.isEmpty()) {
            ToastUtil.show(activity, "请填写商品名称")
            return
        }
        MemberBenefitIdMap.load(userId ?: "")
        // 展示名可能带「（150积分 · 10点）」后缀，所以除了全名还要按「去后缀」与原始名称匹配
        val resolvedId = chosenId ?: options.firstOrNull { it.name == name }?.id
            ?: options.firstOrNull { (MemberBenefitIdMap.getRealName(it.id) ?: it.name) == name }?.id
            ?: options.firstOrNull { it.name.substringBefore("（").trim() == name }?.id
            ?: MemberBenefitIdMap.getBenefitId(name)
            ?: MemberBenefitIdMap.searchBenefitByKeyword(name)
            ?: options.firstOrNull { it.name.contains(name, ignoreCase = true) }?.id
            ?: ""
        when {
            resolvedId.isEmpty() -> {
                HostBridge.send(activity, "memberExchange", null, "search", name, false)
                ToastUtil.show(activity, "权益库暂无「$name」，已请服务端查询，请稍后重新进入本页再添加")
            }
            options.any { it.id == resolvedId } -> {
                removedBenefitIds = removedBenefitIds - resolvedId
                sel = sel + resolvedId
                dirty = true
                // 与卡片直接勾选保持一致：按名称搜索添加的商品同样要弹场次框，
                // 否则从搜索入口加进来的商品永远拿不到 10/20 点，只能按服务端整点开抢
                // 用 firstOrNull 兜底：候选列表可能在重组间异步刷新，first 会抛 NoSuchElementException
                hourDialogTarget = options.firstOrNull { it.id == resolvedId }
                    ?: MemberBenefit(resolvedId, name).also { manualOptions = manualOptions + it }
            }
            else -> {
                // 库里有这个 ID 但候选列表里没有（极少见）：补进候选再勾选
                MemberBenefitIdMap.add(resolvedId, name)
                MemberBenefitIdMap.save(userId)
                removedBenefitIds = removedBenefitIds - resolvedId
                val added = MemberBenefit(resolvedId, name)
                manualOptions = manualOptions + added
                sel = sel + resolvedId
                dirty = true
                hourDialogTarget = added
            }
        }
    }

    // 搜索默认收起，只在右上角留图标；展开后顶栏整体换成「返回 + 搜索框」，与日志页一致
    var searchExpanded by rememberSaveable { mutableStateOf(false) }
    // 会员权益两个列表用弹窗搜索（与 Xu 版一致），其它列表仍用顶栏内联搜索
    var searchDialogVisible by remember { mutableStateOf(false) }
    Scaffold(
        topBar = {
            if (searchExpanded) {
                SearchTopBar(
                    query = searchQuery,
                    onQueryChange = { searchQuery = it },
                    onCollapse = {
                        searchExpanded = false
                        searchQuery = ""
                    }
                )
            } else {
            LogTopBar(
                // 顶栏只显示简略名：「会员积分 | 权益列表」→「权益列表」，配置项里仍保留完整层级名
                title = field.name?.substringAfterLast("|")?.trim() ?: "",
                // 无改动时静默退出，不再提示"没有未保存的更改"
                onBack = { activity.saveAndFinish() },
                actions = {
                    if (!single) {
                        // 多选列表才有搜索意义：单选页保持原样，避免顶栏过挤
                        top.yukonga.miuix.kmp.basic.IconButton(onClick = {
                            // 权益两个页面：点搜索弹出「会员积分 | xxx(名称)」对话框
                            if (isMemberBenefitList) searchDialogVisible = true else searchExpanded = true
                        }) {
                            top.yukonga.miuix.kmp.basic.Icon(
                                imageVector = Icons.Filled.Search,
                                contentDescription = "展开搜索",
                                tint = MiuixTheme.colorScheme.onBackground
                            )
                        }
                        top.yukonga.miuix.kmp.basic.IconButton(onClick = { selectAllVisible() }) {
                            top.yukonga.miuix.kmp.basic.Icon(
                                imageVector = Icons.Filled.SelectAll,
                                contentDescription = "全选",
                                tint = MiuixTheme.colorScheme.onBackground
                            )
                        }
                        top.yukonga.miuix.kmp.basic.IconButton(onClick = {
                            var ns = sel
                            var nc = counts
                            filteredOptions.forEach { opt ->
                                if (opt.id in ns) {
                                    ns = ns - opt.id
                                } else {
                                    ns = ns + opt.id
                                    if (opt.id !in nc) nc = nc + (opt.id to (initialCounts[opt.id] ?: defaultCount))
                                }
                            }
                            sel = ns
                            counts = nc
                            dirty = true
                        }) {
                            top.yukonga.miuix.kmp.basic.Icon(
                                imageVector = Icons.Filled.FlipToBack,
                                contentDescription = "反选",
                                tint = MiuixTheme.colorScheme.onBackground
                            )
                        }
                        // 仅看已选：只显示当前勾选项，便于长列表核对与取消
                        top.yukonga.miuix.kmp.basic.IconButton(onClick = { onlySelected = !onlySelected }) {
                            top.yukonga.miuix.kmp.basic.Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = if (onlySelected) "显示全部" else "仅看已选",
                                tint = if (onlySelected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onBackground
                            )
                        }
                        // 权益库由支付宝进程拉取：刷新挪到顶栏图标，原位置留给「手动添加」卡片。
                        // 原「取消」叉与左上角返回功能重叠，已移除（返回即保存并退出）。
                        if (isMemberBenefitList) {
                            top.yukonga.miuix.kmp.basic.IconButton(onClick = {
                                HostBridge.send(activity, "memberExchange", null, "fetch", null, false)
                                refreshRequest++
                                ToastUtil.show(activity, "已请求刷新权益库，列表将自动更新")
                            }) {
                                top.yukonga.miuix.kmp.basic.Icon(
                                    imageVector = Icons.Filled.Refresh,
                                    contentDescription = "刷新权益库",
                                    tint = MiuixTheme.colorScheme.onBackground
                                )
                            }
                        }
                    }
                }
            )
            }
        },
        containerColor = glassPageContainerColor()
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            // 已选成本摘要：只统计已勾选项，避免每次重组遍历整库
            val selectedCost = remember(isMemberBenefitList, sel, options) {
                if (!isMemberBenefitList) {
                    ""
                } else {
                    var points = 0
                    var cash = 0.0
                    sel.forEach { id ->
                        points += benefitPointValue(id)
                        cash += (MemberBenefitIdMap.getYuan(id).trim().toDoubleOrNull() ?: 0.0)
                    }
                    SelectionPagePolicy.costSummary(points, cash)
                }
            }
            // 页头余额：直接读跨进程账本缓存，让用户在点兑换前就知道自己有多少积分
            val balanceText = if (!isMemberBenefitList) "" else SelectionPagePolicy.balanceSummary(pointBalance)
            // 已选 / 总数计数 + 当前积分 + 预计积分/现金 + 仅看已选但尚未勾选时的提示
            Row(
                Modifier.fillMaxWidth().padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = listOf(
                        SelectionPagePolicy.countSummary(sel.size, options.size),
                        balanceText,
                        selectedCost
                    ).filter { it.isNotEmpty() }.joinToString(" · "),
                    fontSize = 12.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.weight(1f)
                )
                if (onlySelected && sel.isEmpty()) {
                    Text(
                        text = SelectionPagePolicy.emptySelectedHint(),
                        fontSize = 12.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                }
            }
            // 合种列表的候选项来自宿主进程查到的合种数据（App 进程发不了这类 RPC），
            // 首次使用 / 新增合种时列表是空的，这里给一个主动刷新的入口。
            if (isCooperateList) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    top.yukonga.miuix.kmp.basic.Text(
                        "合种数据在支付宝进程查询，需刷新后才有条目",
                        fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        text = "刷新合种列表",
                        onClick = {
                            HostBridge.send(activity, "refreshCooperateList", userId, null, false)
                            ToastUtil.show(activity, "已请求刷新合种列表，请稍候重新进入本页")
                        }
                    )
                }
            }
            // 手动添加商品改名走右上角搜索弹窗（与 Xu 版一致），页面顶部不再放输入框
            if (isMemberBenefitList) {
                BenefitChips(benefitFilters, category) { category = it }
                LaunchedEffect(category, onlySelected) { lazyListState.scrollToItem(0) }
                // 权益卡片：左勾选 + 缩略图 + 名称/价格 + 右「兑换」，每行一张卡片
                LazyColumn(
                    state = lazyListState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false),
                    contentPadding = PaddingValues(top = 4.dp, bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(count = sortedOptions.size, key = { idx -> sortedOptions[idx].id }) { idx ->
                        val opt = sortedOptions[idx]
                        // hoursVersion 变化时重建卡片，让刚确认的 10/20 点立刻显示在价格行里
                        key(opt.id, hoursVersion) {
                        SwipeRevealRow(
                            rowKey = opt.id,
                            revealedKey = revealedBenefitId,
                            onRevealChange = { revealedBenefitId = it },
                            onDelete = { pendingDelete = opt }
                        ) {
                            BenefitCardRow(
                                option = opt,
                                status = exchangeStatus[opt.id],
                                pointBalance = pointBalance,
                                checked = sel.contains(opt.id),
                                onToggle = {
                                    if (sel.contains(opt.id)) {
                                        sel = sel - opt.id
                                    } else {
                                        // 勾选商品后先选场次：10 点 / 20 点可多选
                                        sel = sel + opt.id
                                        hourDialogTarget = opt
                                    }
                                    dirty = true
                                },
                                onExchange = {
                                    val displayName = MemberBenefitIdMap.getRealName(opt.id)
                                        ?: opt.name.substringBefore("（")
                                    val now = System.currentTimeMillis()
                                    val lastAt = exchangeGuard[opt.id] ?: 0L
                                    val effectiveHour = MemberGrabRules.effectiveHour(
                                        MemberBenefitIdMap.getChosenHours(opt.id),
                                        MemberBenefitIdMap.getGrabHour(opt.id)
                                    )
                                    val point = benefitPointValue(opt.id)
                                    val todayState = exchangeStatus[opt.id]?.state
                                    val todayMessage = exchangeStatus[opt.id]?.message ?: ""
                                    // 可预见的失败在点击前就地拦下，不再先弹「已提交」、后端再跳过
                                    val blockReason = SelectionPagePolicy.exchangeBlockReason(
                                        displayName,
                                        todayState,
                                        todayMessage,
                                        effectiveHour,
                                        Calendar.getInstance().get(Calendar.HOUR_OF_DAY),
                                        point,
                                        pointBalance,
                                        lastAt,
                                        now
                                    )
                                    if (blockReason.isNotEmpty()) {
                                        ToastUtil.show(activity, blockReason)
                                    } else if (!HostBridge.isPaired(activity)) {
                                        // 未配对时广播发不到宿主，先说明原因，避免用户以为点了没反应
                                        ToastUtil.show(activity, "尚未与支付宝配对：先打开支付宝让模块运行一次")
                                    } else {
                                        exchangeGuard[opt.id] = now
                                        val yuan = MemberBenefitIdMap.getYuan(opt.id)
                                        val mixed = MemberGrabRules.isPositiveAmount(yuan) ||
                                            "POINT_CASH_PAY".equals(MemberBenefitIdMap.getStrategyType(opt.id), true)
                                        ToastUtil.show(
                                            activity,
                                            if (mixed) SelectionPagePolicy.mixedPayNotice(point, yuan)
                                            else SelectionPagePolicy.exchangeSentToast(displayName)
                                        )
                                        // 兑换要在宿主进程发 RPC，这里只投递请求，结果回写到卡片与实时记录
                                        HostBridge.send(activity, "memberExchange", userId, "grab", opt.id, false)
                                        exchangeStatus = exchangeStatus + (opt.id to MemberExchangeStatusStore.Status(
                                            opt.id,
                                            displayName,
                                            MemberExchangeStatusStore.STATE_QUEUED,
                                            "正在提交兑换",
                                            "",
                                            MemberExchangeStatusStore.dayKey(now),
                                            now
                                        ))
                                        trackedExchangeIds = trackedExchangeIds + opt.id
                                        // 触发一轮短轮询：宿主写回结果后同 key 被覆盖
                                        exchangePulse++
                                    }
                                }
                            )
                        }
                        }
                    }
                    if (sortedOptions.isEmpty()) {
                        item {
                            Text(
                                if (onlySelected && sel.isEmpty()) SelectionPagePolicy.emptySelectedHint()
                                else if (options.isNotEmpty()) "当前筛选下暂无权益" else "暂无权益数据，请点右上角刷新",
                                fontSize = 13.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 24.dp)
                            )
                        }
                    }
                }
                // 实时记录：宿主进程的兑换结果落在状态文件里，展开时按秒级重读并逐条呈现
                BenefitExchangePanel(
                    expanded = recordPanelExpanded,
                    records = exchangeRecords,
                    onToggle = { recordPanelExpanded = !recordPanelExpanded }
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        // 先裁到圆角再画底；并且**不在这里加左右内边距**：
                        // 行的文字缩进由行自身的 insideMargin 提供，行顶满卡片宽度后
                        // 条目的按压效果才是通栏色带，否则会露出方框
                        .clip(GlassCardShape)
                        .background(liquidGlassCardBrush(), GlassCardShape)
                ) {
                    LazyColumn(
                        state = lazyListState,
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(vertical = 4.dp)
                    ) {
                        items(count = sortedOptions.size, key = { idx -> sortedOptions[idx].id }) { idx ->
                            val opt = sortedOptions[idx]
                            val isChecked = sel.contains(opt.id)
                            val preferenceRow: @Composable () -> Unit = {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (single) {
                                        RadioButtonPreference(
                                            title = opt.name + (blackListMarks[opt.id] ?: ""),
                                            selected = isChecked,
                                            onClick = {
                                                sel = setOf(opt.id)
                                                dirty = true
                                            }
                                        )
                                    } else {
                                        CheckboxPreference(
                                            title = opt.name + (blackListMarks[opt.id] ?: ""),
                                            checked = isChecked,
                                            onCheckedChange = { checked ->
                                                if (checked) {
                                                    sel = sel + opt.id
                                                    if (!counts.containsKey(opt.id)) {
                                                        counts = counts + (opt.id to (initialCounts[opt.id] ?: defaultCount))
                                                    }
                                                } else {
                                                    sel = sel - opt.id
                                                }
                                                dirty = true
                                            }
                                        )
                                    }
                                }
                            }
                            preferenceRow()
                            if (withCount && isChecked) {
                                key(opt.id) {
                                    var sliderValue by remember(opt.id) {
                                        mutableFloatStateOf((counts[opt.id] ?: defaultCount).toFloat())
                                    }
                                    SliderModePreference(
                                        title = if (isCooperateList) "数量（克）" else "数量",
                                        value = sliderValue,
                                        valueRange = run {
                                            val f = liveField as? SelectAndCountModelField
                                            (f?.valueRangeMin ?: 0f)..(f?.valueRangeMax ?: 100f)
                                        },
                                        valueText = if (isCooperateList) "${sliderValue.roundToInt()} 克" else sliderValue.roundToInt().toString(),
                                        onValueChange = { sliderValue = it },
                                        onValueChangeFinished = {
                                            val value = sliderValue.roundToInt()
                                            sliderValue = value.toFloat()
                                            counts = counts + (opt.id to value)
                                            dirty = true
                                        }
                                    )
                                }
                            }
                        }
                        if (sortedOptions.isNotEmpty()) {
                            item {
                                Spacer(Modifier.height(8.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    pendingDelete?.let { target ->
        ConfirmDialog(
            title = "删除商品",
            text = "将从权益库删除「${target.name}」，并取消权益列表和额外兑换中的对应勾选。",
            onConfirm = {
                pendingDelete = null
                revealedBenefitId = null
                deleteMemberBenefit(target)
            },
            onDismiss = { pendingDelete = null }
        )
    }

    hourDialogTarget?.let { target ->
        BenefitHourDialog(
            title = "选择场次",
            productName = MemberBenefitIdMap.getRealName(target.id) ?: target.name.substringBefore("（"),
            initial = remember(target.id) {
                val chosen = MemberBenefitIdMap.getChosenHours(target.id)
                val raw = if (chosen.isNullOrEmpty()) {
                    MemberBenefitIdMap.getGrabHour(target.id)
                } else {
                    chosen
                }
                MemberGrabRules.parseHours(raw).toSet()
            },
            onDismiss = { hourDialogTarget = null },
            onConfirm = { hours ->
                MemberBenefitIdMap.setChosenHours(target.id, hours.sorted().joinToString(","))
                MemberBenefitIdMap.saveChosenHours(userId ?: "")
                hourDialogTarget = null
                hoursVersion++
                ToastUtil.show(
                    activity,
                    if (hours.isEmpty()) {
                        "已勾选，未指定场次：按服务端开抢整点"
                    } else {
                        "已设置场次 " + hours.sorted().joinToString("/") { "$it 点" }
                    }
                )
            }
        )
    }

    if (searchDialogVisible) {
        MemberBenefitSearchDialog(
            // 与截图一致：「会员积分 | 额外兑换(名称)」
            title = "${liveField.name ?: "会员权益"}(名称)",
            options = options,
            onDismiss = { searchDialogVisible = false },
            onConfirm = { name, chosenId ->
                searchDialogVisible = false
                category = "全部"
                addBenefitByName(name, chosenId)
            }
        )
    }
}

/** 会员权益缩略图：UI 进程直接拉小图，内存缓存 + IO 线程解码，避免滚动时卡顿。 */
private object BenefitThumbLoader {
    private val cache = object : LruCache<String, Bitmap>(6 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val client by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .build()
    }

    fun cached(url: String): Bitmap? = cache.get(url)

    /** 同步下载并解码；调用方必须保证在 IO 线程执行（Compose 侧用 withContext(Dispatchers.IO)）。 */
    fun loadBlocking(url: String): Bitmap? {
        cache.get(url)?.let { return it }
        return try {
            val request = Request.Builder()
                .url(url)
                // 权益图走阿里 CDN，不带 UA 可能被拦
                .header(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android 12) AppleWebKit/537.36 (KHTML, like Gecko) " +
                        "Version/4.0 Chrome/89.0.4389.72 Mobile Safari/537.36 AlipayClient/12.12.12.8000"
                )
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return null
                }
                val bytes = response.body.bytes()
                val bitmap = decodeSampled(bytes, 160)
                if (bitmap != null) {
                    cache.put(url, bitmap)
                }
                bitmap
            }
        } catch (t: Throwable) {
            Log.printStackTrace(t)
            null
        }
    }

    /** 两段式解码：先读尺寸再按目标边长降采样，避免几 MB 的原图直接进内存。 */
    private fun decodeSampled(bytes: ByteArray, target: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= target && bounds.outHeight / (sample * 2) >= target) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }
}

/** 权益商品缩略图：加载完成前显示与主题同色的圆角占位块。 */
@Composable
private fun BenefitThumb(url: String?, modifier: Modifier = Modifier) {
    val finalUrl = remember(url) {
        when {
            url.isNullOrBlank() -> null
            url.startsWith("//") -> "https:$url"
            else -> url
        }
    }
    var bitmap by remember(finalUrl) {
        mutableStateOf(finalUrl?.let { BenefitThumbLoader.cached(it) })
    }
    LaunchedEffect(finalUrl) {
        val target = finalUrl ?: return@LaunchedEffect
        if (bitmap != null) {
            return@LaunchedEffect
        }
        val loaded = withContext(Dispatchers.IO) { BenefitThumbLoader.loadBlocking(target) }
        if (loaded != null) {
            bitmap = loaded
        }
    }
    Box(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.10f)),
        contentAlignment = Alignment.Center
    ) {
        // 位图包装只在真正换图时创建一次：每次重组都调 asImageBitmap 会制造无谓分配
        val image = remember(bitmap) { bitmap?.asImageBitmap() }
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

/** 权益商品实际参与的场次原文：用户勾选的 10/20 点优先，没选过才回落到服务端开抢整点。 */
private fun benefitHoursRaw(benefitId: String): String {
    val chosen = MemberBenefitIdMap.getChosenHours(benefitId)
    return if (chosen.isNullOrEmpty()) MemberBenefitIdMap.getGrabHour(benefitId) else chosen
}

/** 权益商品积分价（解析失败返回 0，避免非数字价格把前置判定带偏） */
private fun benefitPointValue(benefitId: String): Int =
    MemberBenefitIdMap.getPoint(benefitId).trim().toIntOrNull() ?: 0

/** 权益卡片的计价文案：「19999积分 + 1元 · 10点/20点」/「99积分」/「1元」。 */
private fun benefitPriceText(benefitId: String): String {
    val point = MemberBenefitIdMap.getPoint(benefitId)
    val yuan = MemberBenefitIdMap.getYuan(benefitId)
    val price = when {
        benefitCategory(point, yuan, MemberBenefitIdMap.getStrategyType(benefitId)) == "0元兑" ->
            if (point.toBigDecimalOrNull()?.signum() == 1) "${point}积分 · 0元兑" else "0元兑"
        point == "0" && yuan.toBigDecimalOrNull()?.signum() == 1 -> "${yuan}元"
        point.isNotEmpty() && yuan.isNotEmpty() -> "${point}积分 + ${yuan}元"
        point.isNotEmpty() -> "${point}积分"
        yuan.isNotEmpty() -> "${yuan}元"
        else -> ""
    }
    // 卡片不再显示带价格的展示名，场次要单独补回来，否则权益列表看不出哪些是 10/20 点秒杀
    val hours = MemberGrabRules.hoursText(benefitHoursRaw(benefitId))
    return when {
        price.isEmpty() && hours.isEmpty() -> ""
        hours.isEmpty() -> price
        price.isEmpty() -> hours
        else -> "$price · $hours"
    }
}

/**
 * 勾选商品后的场次弹框：10 点 / 20 点可多选。
 * <p>只影响该商品的秒杀场次，不改变全局「10 点 / 20 点」开关；都不勾时按服务端开抢整点。
 */
@Composable
private fun BenefitHourDialog(
    title: String,
    productName: String,
    initial: Set<Int>,
    onDismiss: () -> Unit,
    onConfirm: (Set<Int>) -> Unit
) {
    var ten by remember { mutableStateOf(10 in initial) }
    var twenty by remember { mutableStateOf(20 in initial) }
    Dialog(onDismissRequest = onDismiss) {
        GlassDialogCard(contentPadding = PaddingValues(18.dp)) {
            Text(
                text = title,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.onBackground
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = productName,
                fontSize = 13.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(10.dp))
            CheckboxPreference(
                title = "10 点",
                checked = ten,
                onCheckedChange = { ten = it }
            )
            CheckboxPreference(
                title = "20 点",
                checked = twenty,
                onCheckedChange = { twenty = it }
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "不勾选则按服务端开抢整点执行",
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
            )
            Spacer(Modifier.height(14.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically
            ) {
                GlassPillButton(text = "取消", onClick = onDismiss)
                GlassPillButton(
                    text = "确定",
                    onClick = {
                        val picked = linkedSetOf<Int>()
                        if (ten) picked.add(10)
                        if (twenty) picked.add(20)
                        onConfirm(picked)
                    },
                    emphasized = true
                )
            }
        }
    }
}

/** 勾选标记：未选中画灰色圆，选中画主题色实心圆 + 白勾，与截图一致。 */
@Composable
private fun BenefitCheckMark(checked: Boolean) {
    val scheme = MiuixTheme.colorScheme
    Box(
        modifier = Modifier
            .size(22.dp)
            .clip(RoundedCornerShape(50))
            .background(if (checked) scheme.primary else scheme.onSurface.copy(alpha = 0.18f)),
        contentAlignment = Alignment.Center
    ) {
        if (checked) {
            top.yukonga.miuix.kmp.basic.Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(14.dp)
            )
        }
    }
}

/**
 * 会员权益卡片行：左勾选 + 缩略图 + 名称（最多两行）/价格 + 右「兑换」。
 * 点整行切换勾选，点「兑换」立即向宿主请求兑换该商品。
 */
@Composable
private fun BenefitCardRow(
    option: IdAndName,
    status: MemberExchangeStatusStore.Status?,
    pointBalance: Int,
    checked: Boolean,
    onToggle: () -> Unit,
    onExchange: () -> Unit
) {
    val shape = RoundedCornerShape(20.dp)
    val scheme = MiuixTheme.colorScheme
    // 候选项的 name 可能仍是「名称（19999积分 + 1元 · 10点）」的展示名，兜底时要先去掉括号后缀，
    // 否则卡片上会同时出现名称里的价格和下面的价格行
    val rawName = MemberBenefitIdMap.getRealName(option.id)?.takeIf { it.isNotBlank() } ?: option.name
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(liquidGlassCardBrush(), shape)
            .border(1.dp, scheme.onSurface.copy(alpha = 0.08f), shape)
            .clickable(onClick = onToggle)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BenefitCheckMark(checked)
        Spacer(Modifier.width(10.dp))
        BenefitThumb(
            url = MemberBenefitIdMap.getPic(option.id),
            modifier = Modifier.size(48.dp)
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = rawName,
                fontSize = 15.sp,
                color = scheme.onSurface,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis
            )
            val price = benefitPriceText(option.id)
            if (price.isNotEmpty()) {
                Spacer(Modifier.height(2.dp))
                Text(text = price, fontSize = 12.sp, color = scheme.onSurfaceVariantSummary)
            }
            // 今日兑换结果直接写在卡片上：已兑换 / 失败原因 / 待付款 / 提交中，不用去翻会员日志
            val statusText = MemberExchangeStatusStore.describeToday(status)
            if (statusText.isNotEmpty()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = statusText,
                    fontSize = 11.sp,
                    color = when (status?.state) {
                        MemberExchangeStatusStore.STATE_SUCCESS -> scheme.primary
                        MemberExchangeStatusStore.STATE_FAILED -> scheme.error
                        else -> scheme.onSurfaceVariantSummary
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        val effectiveHour = MemberGrabRules.effectiveHour(
            MemberBenefitIdMap.getChosenHours(option.id),
            MemberBenefitIdMap.getGrabHour(option.id)
        )
        val nowHour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val point = benefitPointValue(option.id)
        val buttonText = SelectionPagePolicy.exchangeButtonText(
            status?.state, status?.message ?: "", effectiveHour, nowHour, point, pointBalance
        )
        val buttonEnabled = SelectionPagePolicy.isExchangeEnabled(
            status?.state, status?.message ?: "", effectiveHour, nowHour, point, pointBalance
        )
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(
                    if (buttonEnabled) scheme.primary.copy(alpha = 0.12f)
                    else scheme.onSurface.copy(alpha = 0.06f)
                )
                .clickable(onClick = onExchange)
                .padding(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Text(
                buttonText,
                fontSize = 13.sp,
                color = if (buttonEnabled) scheme.primary else scheme.onSurfaceVariantSummary,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

/**
 * 会员权益搜索弹窗（照 Xu 版）：标题「会员积分 | xxx(名称)」+ 单行输入 + 候选列表。
 * 输入实时过滤，点候选项把名称填进输入框，点「确定」按名称匹配勾选。
 */
@Composable
private fun MemberBenefitSearchDialog(
    title: String,
    options: List<IdAndName>,
    onDismiss: () -> Unit,
    onConfirm: (String, String?) -> Unit
) {
    var chosenId by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    Dialog(onDismissRequest = onDismiss) {
        val listShape = RoundedCornerShape(16.dp)
        // 与全局弹窗同款玻璃底色 + 描边；按钮也换成玻璃胶囊，不再有灰色块
        GlassDialogCard(contentPadding = PaddingValues(18.dp)) {
            Text(
                text = title,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.onBackground
            )
            Spacer(Modifier.height(12.dp))
            LiquidGlassSearchField(
                value = query,
                onValueChange = { query = it; chosenId = null },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(12.dp))
            val keyword = query.trim()
            val candidates = remember(keyword, options) {
                if (keyword.isEmpty()) {
                    emptyList()
                } else {
                    options.filter {
                        (MemberBenefitIdMap.getRealName(it.id) ?: it.name)
                            .contains(keyword, ignoreCase = true)
                    }
                }
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 240.dp)
                    .weight(1f, fill = false)
                    .clip(listShape)
                    .background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.035f))
                    .border(1.dp, MiuixTheme.colorScheme.onSurface.copy(alpha = 0.08f), listShape)
            ) {
                if (candidates.isEmpty()) {
                    // 与截图一致：无匹配时直接显示「无匹配权益：关键字」
                    Text(
                        text = if (keyword.isEmpty()) "输入商品名称以搜索权益库" else "无匹配权益：$keyword",
                        fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(12.dp)
                    )
                } else {
                    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(8.dp)) {
                        items(count = candidates.size, key = { candidates[it].id }) { idx ->
                            val opt = candidates[idx]
                            val name = MemberBenefitIdMap.getRealName(opt.id) ?: opt.name
                            // 候选里补一行价格，避免同名或近名商品只能靠点开才分得清
                            val price = benefitPriceText(opt.id)
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (chosenId == opt.id) MiuixTheme.colorScheme.primary.copy(alpha = 0.15f) else Color.Transparent)
                                    .clickable {
                                        // 点候选：把名称回填输入框，再点确定即选中
                                        chosenId = opt.id
                                        query = name
                                    }
                                    .padding(horizontal = 8.dp, vertical = 9.dp)
                            ) {
                                Text(
                                    text = name,
                                    fontSize = 14.sp,
                                    color = MiuixTheme.colorScheme.onBackground,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (price.isNotEmpty()) {
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = price,
                                        fontSize = 12.sp,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically
            ) {
                GlassPillButton(text = "取消", onClick = onDismiss)
                GlassPillButton(text = "确定", onClick = { onConfirm(query, chosenId) }, emphasized = true)
            }
        }
    }
}

/** 实时记录面板一次最多展示的条数（状态文件本身保留更多）。 */
private const val BENEFIT_RECORD_LIMIT = 40

/**
 * 权益页底部的「实时记录」面板：宿主进程每次兑换都会写一条状态，
 * 这里收起时只显示最近一条，展开后逐条列出最近 [BENEFIT_RECORD_LIMIT] 条（时间 / 商品 / 结果 / 单号后四位）。
 * 配色沿用页面自身的玻璃卡片，不引入控制台风格的深色块。
 */
@Composable
private fun BenefitExchangePanel(
    expanded: Boolean,
    records: List<MemberExchangeStatusStore.Status>,
    onToggle: () -> Unit
) {
    val scheme = MiuixTheme.colorScheme
    val shape = RoundedCornerShape(16.dp)
    val latest = records.firstOrNull()
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 4.dp)
            .clip(shape)
            .background(liquidGlassCardBrush(), shape)
            .border(1.dp, scheme.onSurface.copy(alpha = 0.08f), shape)
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onToggle),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 有一个小圆点表示记录通道的状态：空记录灰、已有结果用主题色
            Box(
                Modifier
                    .size(7.dp)
                    .clip(RoundedCornerShape(50))
                    .background(if (latest == null) scheme.onSurfaceVariantSummary else scheme.primary)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = if (expanded) {
                    "兑换记录 · 最近 ${records.size} 条"
                } else {
                    latest?.let { MemberExchangeStatusStore.describeRecord(it) } ?: "兑换记录：暂无结果"
                },
                fontSize = 12.sp,
                color = scheme.onSurfaceVariantSummary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = if (expanded) "收起" else "展开",
                fontSize = 12.sp,
                color = scheme.primary
            )
        }
        if (expanded) {
            Spacer(Modifier.height(6.dp))
            if (records.isEmpty()) {
                Text(
                    text = "暂无兑换记录：点商品右侧「兑换」后，宿主进程的结果会实时出现在这里",
                    fontSize = 12.sp,
                    color = scheme.onSurfaceVariantSummary
                )
            } else {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 168.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(scheme.onSurface.copy(alpha = 0.04f))
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    records.forEach { record ->
                        Text(
                            text = MemberExchangeStatusStore.describeRecord(record),
                            fontSize = 11.sp,
                            color = when (record.state) {
                                MemberExchangeStatusStore.STATE_SUCCESS -> scheme.primary
                                MemberExchangeStatusStore.STATE_FAILED -> scheme.error
                                else -> scheme.onSurfaceVariantSummary
                            },
                            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BenefitChips(labels: List<Pair<String, String>>, active: String, select: (String) -> Unit) {
    val scheme = MiuixTheme.colorScheme
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(10.dp, 5.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        labels.forEach { (key, label) ->
            val selected = key == active
            Text(label, fontSize = 14.sp, color = if (selected) scheme.onPrimary else scheme.onSurface,
                modifier = Modifier.clip(RoundedCornerShape(50))
                    .background(if (selected) scheme.primary else scheme.onSurface.copy(alpha = .08f))
                    .clickable { select(key) }.padding(14.dp, 9.dp))
        }
    }
}
