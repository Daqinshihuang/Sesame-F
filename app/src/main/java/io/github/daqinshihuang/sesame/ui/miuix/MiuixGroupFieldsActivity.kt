package io.github.daqinshihuang.sesame.ui.miuix

import android.content.Intent
import io.github.daqinshihuang.sesame.ui.HostBridge
import io.github.daqinshihuang.sesame.ui.SecKillWake
import android.os.Bundle
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.daqinshihuang.sesame.data.ConfigPreload
import io.github.daqinshihuang.sesame.data.ConfigV2
import io.github.daqinshihuang.sesame.data.AccountSwitchConfig
import io.github.daqinshihuang.sesame.data.Model
import io.github.daqinshihuang.sesame.data.ModelConfig
import io.github.daqinshihuang.sesame.data.ModelField
import io.github.daqinshihuang.sesame.data.ModelGroup
import io.github.daqinshihuang.sesame.data.modelFieldExt.ChoiceModelField
import io.github.daqinshihuang.sesame.data.modelFieldExt.EmptyModelField
import io.github.daqinshihuang.sesame.data.modelFieldExt.IntegerModelField
import io.github.daqinshihuang.sesame.data.modelFieldExt.SelectAndCountModelField
import io.github.daqinshihuang.sesame.data.modelFieldExt.SelectAndCountOneModelField
import io.github.daqinshihuang.sesame.data.modelFieldExt.SelectModelField
import io.github.daqinshihuang.sesame.data.modelFieldExt.SelectOneModelField
import io.github.daqinshihuang.sesame.util.Log
import io.github.daqinshihuang.sesame.util.StringUtil
import io.github.daqinshihuang.sesame.util.ToastUtil
import io.github.daqinshihuang.sesame.ui.settings.BackgroundSaveRunner
import io.github.daqinshihuang.sesame.ui.settings.ConfigLoadPolicy
import io.github.daqinshihuang.sesame.ui.settings.ExecutePrecheckPolicy
import io.github.daqinshihuang.sesame.ui.settings.SettingActionGate
import io.github.daqinshihuang.sesame.ui.settings.SettingExitPolicy
import io.github.daqinshihuang.sesame.ui.settings.SettingSavePolicy
import io.github.daqinshihuang.sesame.ui.settings.UiTaskGuardPolicy
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.CheckboxPreference
import top.yukonga.miuix.kmp.preference.RadioButtonPreference
import top.yukonga.miuix.kmp.preference.SliderPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToInt

/** 配置字段页（三级）：某分组下的全部配置字段，Intent 传入 userId 与 groupCode */
class MiuixGroupFieldsActivity : MiuixBaseActivity() {

    companion object {
        const val EXTRA_USER_ID = "userId"
        const val EXTRA_GROUP_CODE = "groupCode"

        /** 预填搜索词：从二级页搜索结果跳进来时带上，进入即过滤到该字段 */
        const val EXTRA_SEARCH_QUERY = "searchQuery"

        /** 需要定位并自动展开的字段编码（二级页搜索结果跳转） */
        const val EXTRA_FOCUS_FIELD = "focusField"
    }

    private var userId: String? = null
    internal var groupCode: String? = null
    private var initialQuery: String? = null
    private var focusField: String? = null

    /** 后台加载完成标记：置 true 触发界面重组 */
    internal var configLoaded by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        userId = intent.getStringExtra(EXTRA_USER_ID)
        groupCode = intent.getStringExtra(EXTRA_GROUP_CODE)
        initialQuery = intent.getStringExtra(EXTRA_SEARCH_QUERY)
        focusField = intent.getStringExtra(EXTRA_FOCUS_FIELD)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                saveAndFinish()
            }
        })
        setAppContent {
            if (!configLoaded) {
                top.yukonga.miuix.kmp.basic.Text(ConfigLoadPolicy.loadingText())
                return@setAppContent
            }
            groupCode?.let { code ->
                val group = ModelGroup.entries.find { it.name == code }
                if (group != null) {
                    GroupFieldsContent(activity = this, userId = userId, groupCode = code, group = group,
                            initialQuery = initialQuery, focusField = focusField)
                } else {
                    top.yukonga.miuix.kmp.basic.Text("分组不存在: $code", color = MiuixTheme.colorScheme.error)
                }
            } ?: run {
                top.yukonga.miuix.kmp.basic.Text("缺少参数", color = MiuixTheme.colorScheme.error)
            }
        }
        // 直接从通知/进程重建进入本页时配置还没加载，字段集合是空的（表现为点开黑屏）。
        // 模型构建 + IdMap + 整份配置的读取放后台线程，完成后回 UI 触发重组。
        Thread({
            runCatching {
                Model.ensureInitAllModel()
                ConfigPreload.prepare(userId)
                ConfigV2.load(userId)
            }.onFailure { Log.printStackTrace(it) }
            runOnUiThread {
                if (!UiTaskGuardPolicy.shouldDeliverUi(taskAlive, isFinishing, isDestroyed)) return@runOnUiThread
                configLoaded = true
            }
        }, "Sesame-ConfigLoad").start()
    }

    override fun onPause() {
        // F 的每个大类是独立 Activity：进入选择子页、切到别的大类或退到后台时先静默落盘，
        // 对应上游标签页切换时的 saveQuietly，缩小异常退出导致配置丢失的窗口。
        // 整份配置的序列化、备份与写盘下沉到后台线程，避免页面切换时卡动画甚至 ANR。
        super.onPause()
        saveQuietly()
    }

    /** 后台任务回调的生命周期守卫：页面销毁后不再触发重组或补跑静默保存。 */
    @Volatile
    private var taskAlive = true

    override fun onDestroy() {
        taskAlive = false
        super.onDestroy()
    }

    /** 顶部返回按钮与系统返回统一入口：保存成功才退出，失败留在本页允许重试。 */
    fun saveAndFinish() {
        if (SettingActionGate.isBusy() || saveRunner.isRunning) {
            ToastUtil.show(this, SettingExitPolicy.busyMessage())
            return
        }
        if (SettingSavePolicy.canLeave(save())) finish()
    }

    /** 静默保存单飞协调器：同一时刻只跑一轮，期间的新请求合并成一次补跑 */
    private val saveRunner = BackgroundSaveRunner()

    /**
     * 统一落盘入口：本页字段变更只写内存，退出时写一次盘；有改动走 force=true，
     * 免掉 save() 内部的全量序列化比较。
     * <p>写盘失败必须出声，否则改动无声消失；返回值决定能否退出/执行。
     * <p>userId 为空表示「默认」配置：它同样是可编辑、可落盘的模板配置，
     * ConfigV2.save(null, ...) 会写进 config_v2.json。这里不再以「未获取到账号」拦截，
     * 否则用户从「默认」进入后改的设置会全部丢失。
     */
    fun save(): SettingSavePolicy.Result {
        val changed = ConfigV2.hasFieldChanges()
        // 全局字段（切号等）即时写进了公共配置文件，不走这条账号配置的落盘路径
        if (globalChanged) {
            globalChanged = false
            ToastUtil.show(this, "全局配置已保存")
        }
        if (!changed) {
            // onPause 已静默保存时字段基线已刷新，这里仍需补发一次宿主重载通知。
            if (restartPending) {
                restartPending = false
                sendRestartIfNeeded()
            }
            return SettingSavePolicy.Result.NO_CHANGES
        }
        if (!SettingActionGate.tryEnter(SettingActionGate.Action.SAVE)) {
            ToastUtil.show(this, SettingSavePolicy.busyText())
            return SettingSavePolicy.Result.BUSY
        }
        try {
            return if (ConfigV2.save(userId, true)) {
                restartPending = false
                // 整点秒杀的唤醒闹钟跟着配置走：页面移除后由配置保存这一处负责重排
                SecKillWake.rescheduleFromConfig(this)
                ToastUtil.show(this, SettingSavePolicy.successText())
                sendRestartIfNeeded()
                SettingSavePolicy.Result.SAVED
            } else {
                ToastUtil.show(this, SettingSavePolicy.failureText())
                SettingSavePolicy.Result.FAILED
            }
        } finally {
            SettingActionGate.exit(SettingActionGate.Action.SAVE)
        }
    }

    /** 静默保存成功、尚待正常退出时通知宿主重载 */
    @Volatile
    private var restartPending = false

    private fun saveQuietly() {
        if (!taskAlive) return
        // userId 为空时保存的是「默认」模板，与正常退出走同一条落盘路径
        if (!SettingSavePolicy.quietSaveAllowed(isFinishing, ConfigV2.hasFieldChanges())) return
        if (SettingActionGate.isBusy()) return
        // 已有后台保存在跑：runner 会登记一次补跑，等当前这轮结束后在 UI 线程补上
        if (!saveRunner.begin()) return
        val uid = userId
        val appContext = applicationContext
        Thread({
            var saved = false
            try {
                saved = ConfigV2.save(uid, true)
                if (!saved) Log.error("MiuixGroupFields", "静默保存失败，改动尚未落盘")
            } catch (t: Throwable) {
                Log.printStackTrace(t)
            }
            val needRerun = saveRunner.end()
            if (saved) {
                restartPending = true
                try {
                    // 闹钟重排可以在后台线程做（AlarmManager 线程安全）
                    SecKillWake.rescheduleFromConfig(appContext)
                } catch (t: Throwable) {
                    Log.printStackTrace(t)
                }
            }
            if (needRerun) {
                runOnUiThread { if (!isFinishing) saveQuietly() }
            }
        }, "Sesame-ConfigSave").start()
    }

    /** 本页是否改过全局字段（值已即时写进公共配置文件） */
    internal var globalChanged = false
        set(value) {
            field = value
        }

    private fun sendRestartIfNeeded() {
        if (StringUtil.isEmpty(userId)) return
        // 全局配置页没有对应账号：只让宿主重载当前账号配置（全局模式会重新叠加覆盖层）
        if (ConfigV2.isGlobalPage(userId)) {
            HostBridge.send(this, "reloadConfig", null, null, false)
            return
        }
        HostBridge.send(this, "restart", userId, null, false)
    }
}

/**
 * 扁平化列表行：模型标题与字段都是 LazyColumn 的独立 item，虚拟化下沉到字段级。
 * <p>否则一个 ModelConfig 就是一个 item，Forest 组（77 字段）进视口要一次性组合、measure、layout。
 */
private sealed interface GroupFieldsRow {
    val key: String

    data class Header(override val key: String, val title: String, val modelCode: String) : GroupFieldsRow

    data class Field(
        override val key: String,
        val modelCode: String,
        val field: ModelField<*>,
        val first: Boolean,
        val last: Boolean
    ) : GroupFieldsRow
}

/** 一个分区：可选的小节标题（多模型分组才有）+ 该分区要显示的行 */
private data class FieldSection(
    val title: String?,
    val modelCode: String?,
    val fields: MutableList<GroupFieldsRow.Field>
)

/** 按字段编码规则拆卡，再统一过滤可见性、搜索命中和总开关折叠状态。 */
private fun partitionFieldSection(
    title: String?,
    modelCode: String,
    sourceRows: List<GroupFieldsRow.Field>,
    query: String,
    enableSnapshot: Map<String, Boolean>,
    group: ModelGroup
): List<FieldSection> {
    val rowsByCode = sourceRows.associateBy { it.field.code }
    val modelConfig = Model.getModelConfigMap()[modelCode]
    return layoutModelFields(
        modelCode = modelCode,
        modelName = title.orEmpty(),
        sourceFields = sourceRows.map { it.field },
        showModelTitle = title != null,
        keepAllModelTitles = group == ModelGroup.OTHER
    ).mapNotNull { layout ->
        val visibleRows = layout.fields.mapNotNull { rowsByCode[it.code] }.filter { row ->
            // 个别字段判定抛异常时按「可见」处理——宁可多显示一行，也不能整页空白。
            val visible = runCatching { row.field.isVisible(modelConfig) }.getOrDefault(true)
            when {
                !visible -> false
                query.isNotBlank() -> fieldMatchesSearch(query, row.field)
                else -> (enableSnapshot[row.modelCode] ?: true) || row.field.code == "enable"
            }
        }
        if (visibleRows.isEmpty()) null
        else FieldSection(layout.title, modelCode, visibleRows.toMutableList())
    }
}

/** 分组内的小节标题比页面级 SmallTitle 更紧凑，避免标题把两张卡撑得很开。 */
@Composable
private fun CompactSectionTitle(text: String) {
    Text(
        text = text,
        fontSize = 13.sp,
        fontWeight = FontWeight.Medium,
        // 标题直接压在壁纸上：用与页面级 SmallTitle 同源的 onBackgroundVariant，
        // 深色壁纸下自动变浅、浅色壁纸下自动变深，不再跟着「摘要色」一起发灰。
        color = MiuixTheme.colorScheme.onBackgroundVariant,
        modifier = Modifier.fillMaxWidth().padding(start = 28.dp, end = 28.dp, bottom = 4.dp)
    )
}

@Composable
fun GroupFieldsContent(activity: MiuixGroupFieldsActivity, userId: String?, groupCode: String, group: ModelGroup,
                       initialQuery: String? = null, focusField: String? = null) {
    // 从搜索结果跳进来时滚动到目标字段所在分区
    val listState = rememberLazyListState()
    // 父字段开关/选项变化后，依赖其显示的子字段需重新计算可见性，
    // 用 depVersion 作为 remember 键触发扁平行列表重建。
    var depVersion by remember { mutableStateOf(0) }
    // 骨架屏评估用：量一次「进入森林模块页 → 首帧」的耗时，只记一条日志，不参与布局
    if (group == ModelGroup.FOREST) {
        val enterAt = remember(group) { android.os.SystemClock.elapsedRealtime() }
        LaunchedEffect(group) {
            withFrameNanos { }
            Log.i("森林模块页首屏字段构建 ${android.os.SystemClock.elapsedRealtime() - enterAt}ms")
        }
    }
    // 各模块总开关的实时状态：开关一拨就更新，驱动下方设置项即时展开/收起，
    // 不依赖重新读盘，也不需要退出本页再进来
    val enableStates = remember(group) {
        androidx.compose.runtime.mutableStateMapOf<String, Boolean>().apply {
            Model.getGroupModelConfig(group).values.forEach { mc ->
                put(mc.getCode(), mc.getModelField("enable")?.value as? Boolean ?: true)
            }
        }
    }
    // 固定一份实例：每次重组都换新 lambda 会让子项无法跳过重组
    val bumpDependency: () -> Unit = remember { { depVersion++ } }
    // 只有「被其他字段依赖」的父字段变动才可能改变可见性。其余字段（如普通文本框）
    // 每次输入都重建整份扁平行，77 字段的组里就表现为「输入框打一个字就消失」。
    val dependencyCodes = remember(group) {
        val codes = Model.getGroupModelConfig(group).values
            .flatMap { it.fields.values }
            .mapNotNull { it.dependsOn?.takeIf { code -> code.isNotEmpty() } }
            .toMutableSet()
        // 模型总开关也参与折叠：关闭后其余设置项自动收起，避免每个模块铺开几十行
        codes.add("enable")
        codes.toSet()
    }
    // 字段对象由 ConfigV2 单例持有，引用稳定；仅当分组或依赖版本变化时才重建。
    val rows = remember(group, depVersion) {
        val list = ArrayList<GroupFieldsRow>()
        val modelConfigs = Model.getGroupModelConfig(group).values.filter { it.fields.isNotEmpty() }
        // 分组独立后单模型组的小节标题与顶栏组名重复；多模型组才需要标题区分
        val showHeader = modelConfigs.size > 1
        modelConfigs.forEach { mc ->
            val fields = mc.fields.values.toList()
            if (showHeader) {
                list.add(
                    GroupFieldsRow.Header(
                        key = "header:${mc.getCode()}",
                        title = mc.name ?: "",
                        modelCode = mc.getCode()
                    )
                )
            }
            // 这里保留完整字段：卡片边界需要连被依赖关系隐藏的首尾字段一起定位，
            // 可见性、搜索与总开关折叠统一在生成卡片时过滤。
            fields.forEachIndexed { index, field ->
                list.add(
                    GroupFieldsRow.Field(
                        key = "field:${mc.getCode()}:${field.code}",
                        modelCode = mc.getCode(),
                        field = field,
                        first = index == 0,
                        last = index == fields.lastIndex
                    )
                )
            }
        }
        list
    }

    /**
     * 执行当前分组：本进程没有 libxposed 类（一碰就 NoClassDefFoundError），也不能压主线程，
     * 交给宿主进程跑；BASE 由注入侧解释为「执行全部任务」。
     *
     * 账号配置页（userId 非空）要的是「跑这个账号的模块」：宿主会先切到该账号、
     * 跑完再切回执行前的账号。「默认」配置没有对应账号，仍走原来的 execute。
     */
    val onExecute = remember {
        {
            when (ExecutePrecheckPolicy.decide(ConfigV2.hasFieldChanges(), SettingActionGate.isBusy())) {
                ExecutePrecheckPolicy.Decision.BLOCK_BUSY ->
                    ToastUtil.show(activity, SettingExitPolicy.busyMessage())
                ExecutePrecheckPolicy.Decision.SAVE_FIRST -> {
                    // 宿主读的是磁盘配置：先落盘再执行，保存失败则取消本次执行
                    if (SettingSavePolicy.canLeave(activity.save())) {
                        if (userId.isNullOrEmpty()) {
                            HostBridge.send(activity, "execute", null, group.getCode(), false)
                            ToastUtil.show(activity, "已发送执行请求：${group.getName()}")
                        } else {
                            HostBridge.send(activity, "switchExecute", userId, group.getCode(), false)
                            ToastUtil.show(activity, "已提交执行请求：${group.getName()}（将切换到该账号执行）")
                        }
                    } else {
                        ToastUtil.show(activity, ExecutePrecheckPolicy.saveBlockedMessage())
                    }
                }
                else -> {
                    if (userId.isNullOrEmpty()) {
                        HostBridge.send(activity, "execute", null, group.getCode(), false)
                        ToastUtil.show(activity, "已发送执行请求：${group.getName()}")
                    } else {
                        HostBridge.send(activity, "switchExecute", userId, group.getCode(), false)
                        ToastUtil.show(activity, "已提交执行请求：${group.getName()}（将切换到该账号执行）")
                    }
                }
            }
            Unit
        }
    }

    // 搜索框：与四级页一致，按字段名/编码/描述过滤，并隐藏无匹配的分区
    // 带 initialQuery 进来时（二级页搜索结果跳转）直接以它为初始值，进页面即过滤并展开
    var searchQuery by rememberSaveable { mutableStateOf(initialQuery ?: "") }
    var searchExpanded by rememberSaveable { mutableStateOf(!initialQuery.isNullOrEmpty()) }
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
                    title = group.getName(),
                    onBack = { activity.saveAndFinish() },
                    onExecute = onExecute,
                    actions = {
                        // 单模型分组没有小节标题，入口仍放顶栏；多模型分组的模块入口在各小节标题行
                        val pageUrl = alipayPageForGroup(group)
                            ?: Model.getGroupModelConfig(group).values.singleOrNull()
                                ?.let { alipayPageForModel(it.getCode()) }
                        pageUrl?.let { url ->
                            top.yukonga.miuix.kmp.basic.IconButton(
                                onClick = { openAlipayPage(activity, url) }
                            ) {
                                top.yukonga.miuix.kmp.basic.Icon(
                                    imageVector = OpenInAppIcon,
                                    contentDescription = "打开支付宝" + group.getName(),
                                    tint = MiuixTheme.colorScheme.onBackground
                                )
                            }
                        }
                        top.yukonga.miuix.kmp.basic.IconButton(onClick = { searchExpanded = true }) {
                            top.yukonga.miuix.kmp.basic.Icon(
                                imageVector = Icons.Filled.Search,
                                contentDescription = "展开搜索",
                                tint = MiuixTheme.colorScheme.onBackground
                            )
                        }
                    }
                )
            }
        },
        containerColor = glassPageContainerColor()
    ) { padding ->
        // 按分区（Header）归组：一个分组 = 一张 CardColumn（四角 16dp 圆角、行无缝），
        // 与一级页「一张卡里排多行」完全一致；行作为 Card 的子项，背景/裁剪/按压观感都由它负责。
        // 注意：必须在这里算（@Composable 上下文），不能放进 LazyColumn 的 content lambda
        // 实时开关快照：作为 remember 的键，开关一拨就重建分区，设置项立刻展开或收起
        val enableSnapshot = enableStates.toMap()
        val sections = remember(rows, searchQuery, enableSnapshot, depVersion) {
                val query = searchQuery.trim()
                val list = ArrayList<FieldSection>()
                var title: String? = null
                var sectionModel: String? = null
                var fields = ArrayList<GroupFieldsRow.Field>()

                fun flushSection() {
                    if (fields.isEmpty()) return
                    // 单模型分组没有 Header 行，模型编码从首条字段取，不能因此丢掉整页。
                    val modelCode = sectionModel ?: fields.first().modelCode
                    list.addAll(partitionFieldSection(title, modelCode, fields, query, enableSnapshot, group))
                }

                rows.forEach { row ->
                    when (row) {
                        is GroupFieldsRow.Header -> {
                            flushSection()
                            title = row.title
                            sectionModel = row.modelCode
                            fields = ArrayList()
                        }
                        is GroupFieldsRow.Field -> fields.add(row)
                    }
                }
                flushSection()
                // 极端长的模型仍按 16 行兜底分块，避免单个 LazyColumn item 超过可渲染尺寸。
                // 用户指定的卡片范围均小于这个上限，不会被二次拆散。
                val chunked = ArrayList<FieldSection>()
                list.forEach { section ->
                    section.fields.chunked(16).forEachIndexed { index, fieldsChunk ->
                        chunked.add(
                            FieldSection(
                                title = if (index == 0) section.title else null,
                                modelCode = if (index == 0) section.modelCode else null,
                                fields = fieldsChunk.toMutableList()
                            )
                        )
                    }
                }
            chunked
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (focusField != null) {
                LaunchedEffect(sections, focusField) {
                    val index = sections.indexOfFirst { section ->
                        section.fields.any { it.field.code == focusField }
                    }
                    if (index >= 0) listState.animateScrollToItem(index)
                }
            }
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                state = listState,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(vertical = 8.dp)
            ) {
                if (rows.isEmpty()) {
                    // 配置没读到（多为进程重建后直接进本页）时整页只有背景，看起来就是黑屏；
                    // 明确给一句提示，比空页面好排查
                    item {
                        SmallTitle(text = "配置尚未加载，请返回后重新进入本页")
                    }
                }
                if (searchQuery.isNotBlank() && sections.isEmpty()) {
                    item {
                        SmallTitle(text = "无匹配字段")
                    }
                }
                items(sections.size) { index ->
                    val section = sections[index]
                    section.title?.let { title ->
                        val pageUrl = alipayPageForSection(
                            section.modelCode,
                            section.fields.firstOrNull()?.field?.code
                        )
                        if (pageUrl == null) {
                            CompactSectionTitle(text = title)
                        } else {
                            Box(Modifier.fillMaxWidth()) {
                                CompactSectionTitle(text = title)
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.CenterEnd)
                                        // 与紧凑标题的右缘对齐
                                        .padding(end = 28.dp)
                                        .size(26.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { openAlipayPage(activity, pageUrl) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    top.yukonga.miuix.kmp.basic.Icon(
                                        imageVector = OpenInAppIcon,
                                        contentDescription = "打开支付宝$title",
                                        tint = MiuixTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                    // 卡片按 LazyColumn 的分项裁剪，投影画到项外会被裁掉只剩暗边，因此不画投影
                    CardColumn(showShadow = false) {
                        section.fields.forEach { fieldRow ->
                            key(fieldRow.key) {
                                GroupFieldRow(
                                    activity = activity,
                                    userId = userId,
                                    groupCode = groupCode,
                                    row = fieldRow,
                                    onDependencyChanged = if (dependencyCodes.contains(fieldRow.field.code)
                                        || (fieldRow.modelCode == "AntMember" && fieldRow.field.code in memberTaskSwitchCodes)
                                    ) bumpDependency else null,
                                    initialExpanded = fieldRow.field.code == focusField,
                                    onEnableChanged = if (fieldRow.field.code == "enable") {
                                        { value: Boolean -> enableStates[fieldRow.modelCode] = value }
                                    } else {
                                        null
                                    },
                                    refreshKey = depVersion
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 三级页搜索：字段名/编码/描述含关键字（忽略大小写），与四级页按 name/id 过滤的语义一致 */
internal fun fieldMatchesSearch(query: String, field: ModelField<*>): Boolean {
    return field.name?.contains(query, ignoreCase = true) == true
        || field.code.contains(query, ignoreCase = true)
        || field.description?.contains(query, ignoreCase = true) == true
}

/** 账号顺序行的摘要：显示账号个数与前两个账号名 */
internal fun accountOrderSummary(): String {
    // 用 readFresh 绕开 1 秒读缓存：从账号顺序页保存完返回时，磁盘内容可能刚变
    val accounts = AccountSwitchConfig.readFresh().accountSwitchAccounts
    if (accounts.isEmpty()) {
        return "暂无账号"
    }
    val names = accounts.take(2).map { it.displayName }
    val head = names.joinToString("、")
    return if (accounts.size > 2) "$head 等 ${accounts.size} 个账号" else head
}

/** 单个字段行：圆角只在一组首尾外露，视觉上仍是一张连续卡片，但每行可被独立复用/回收 */
@Composable
private fun GroupFieldRow(
    activity: MiuixGroupFieldsActivity,
    userId: String?,
    groupCode: String,
    row: GroupFieldsRow.Field,
    onDependencyChanged: (() -> Unit)?,
    initialExpanded: Boolean = false,
    onEnableChanged: ((Boolean) -> Unit)? = null,
    refreshKey: Int = 0
) {
    // 不再自己画背景：行的容器由外层 CardColumn（= 库的 Card）统一负责，
    // 与一级页一样是「一张卡里排多行」，行的左右缩进交给行自身的 insideMargin
    Column(
        modifier = Modifier.fillMaxWidth()
    ) {
        val field = row.field
        if (row.modelCode == "AntOrchard" && field.code == "orchardAgriSupport") {
            AgriSupportSwitch(field = field, onFieldChanged = onDependencyChanged)
            return@Column
        }
        // 会员任务新旧两侧互斥：打开一侧立即关掉另一侧，避免同一轮两边各跑一遍
        if (row.modelCode == "AntMember" && field.code in memberTaskSwitchCodes) {
            MemberTaskSwitch(
                field = field,
                modelCode = row.modelCode,
                refreshKey = refreshKey,
                onFieldChanged = onDependencyChanged
            )
            return@Column
        }
        when (field.type) {
            "ACCOUNT_LIST" -> {
                // 账号顺序有专门的编辑页（上下移动 + 保存），不在通用字段渲染里处理
                ArrowPreference(
                    title = field.name ?: "",
                    summary = accountOrderSummary(),
                    onClick = {
                        activity.startActivity(Intent(activity, MiuixAccountOrderActivity::class.java))
                    }
                )
            }
            "SELECT", "SELECT_ONE", "SELECT_AND_COUNT", "SELECT_AND_COUNT_ONE" -> {
                ArrowPreference(
                    title = field.name ?: "",
                    summary = field.description,
                    onClick = {
                        activity.startActivity(
                            Intent(activity, MiuixSelectionEditActivity::class.java).apply {
                                putExtra(MiuixGroupFieldsActivity.EXTRA_USER_ID, userId)
                                putExtra(MiuixGroupFieldsActivity.EXTRA_GROUP_CODE, groupCode)
                                putExtra(MiuixSelectionEditActivity.EXTRA_FIELD_CODE, field.code)
                                putExtra(MiuixSelectionEditActivity.EXTRA_MODEL_CODE, row.modelCode)
                            }
                        )
                    }
                )
            }
            else -> {
                // 只写内存，落盘统一在 saveAndFinish() / onBackPressed() 完成
                FieldItem(
                    field = field,
                    // 开关拨动后先把最新值同步给页面状态，下方设置项立刻展开/收起
                    onFieldChanged = {
                        onDependencyChanged?.invoke()
                        onEnableChanged?.invoke(field.value as? Boolean ?: true)
                    },
                    onGlobalChanged = { activity.globalChanged = true },
                    initialExpanded = initialExpanded
                )
            }
        }
    }
}

/** 助农三个历史开关在界面合并为一个；任一旧键曾开启时，合并开关也显示开启。 */
@Composable
private fun AgriSupportSwitch(field: ModelField<*>, onFieldChanged: (() -> Unit)?) {
    val linkedFields = remember(field) {
        val config = Model.getModelConfigMap()["AntOrchard"]
        listOf("orchardAgriSupport", "supportAgriDraw", "supportAgriScratch")
            .mapNotNull { config?.getModelField(it) }
    }
    var checked by remember(field) {
        mutableStateOf(linkedFields.any { it.value as? Boolean == true })
    }
    SwitchPreference(
        title = field.name ?: "助农行动(助农刮刮乐)",
        summary = field.description,
        checked = checked,
        onCheckedChange = { value ->
            checked = value
            linkedFields.forEach { it.setObjectValue(value) }
            onFieldChanged?.invoke()
        }
    )
}

/** 参与新旧互斥的三个会员任务开关：自动切换 + 新版 + 旧版。 */
private val memberTaskSwitchCodes = setOf("memberTaskAutoSwitch", "AntMemberTask", "AntMemberAdTask")

/**
 * 会员任务新旧两侧开关互斥。
 * <p>「会员任务丨新旧切换」打开时，打开新版会立即关掉旧版，打开旧版亦然；
 * 打开自动切换时若两侧都开着，先关掉旧版，保证同一时间只跑一侧。
 */
@Composable
private fun MemberTaskSwitch(
    field: ModelField<*>,
    modelCode: String,
    refreshKey: Int,
    onFieldChanged: (() -> Unit)?
) {
    val context = LocalContext.current
    var checked by remember(field.code, refreshKey) {
        mutableStateOf(field.value as? Boolean ?: false)
    }
    SwitchPreference(
        title = field.name ?: "",
        summary = field.description,
        checked = checked,
        onCheckedChange = { value ->
            checked = value
            field.setObjectValue(value)
            val config = Model.getModelConfigMap()[modelCode]
            val autoOn = config?.getModelField("memberTaskAutoSwitch")?.value as? Boolean == true
            if (value && field.code == "memberTaskAutoSwitch") {
                val newOn = config?.getModelField("AntMemberTask")?.value as? Boolean == true
                val legacyOn = config?.getModelField("AntMemberAdTask")?.value as? Boolean == true
                if (newOn && legacyOn) {
                    config?.getModelField("AntMemberAdTask")?.setObjectValue(false)
                    ToastUtil.show(context, "新旧互斥：已关闭旧版会员任务")
                }
            } else if (value && autoOn) {
                val otherCode = if (field.code == "AntMemberTask") "AntMemberAdTask" else "AntMemberTask"
                config?.getModelField(otherCode)?.setObjectValue(false)
                ToastUtil.show(context, "新旧互斥：已关闭另一侧会员任务")
            }
            onFieldChanged?.invoke()
        }
    )
}

