package io.github.daqinshihuang.sesame.ui.miuix

import android.os.Bundle
import androidx.activity.OnBackPressedCallback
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.daqinshihuang.sesame.data.AccountSwitchConfig
import io.github.daqinshihuang.sesame.data.ModelGroup
import io.github.daqinshihuang.sesame.ui.settings.MainSavePolicy
import io.github.daqinshihuang.sesame.ui.settings.ScheduleTimesPolicy
import io.github.daqinshihuang.sesame.ui.settings.TaskSchedulePolicy
import io.github.daqinshihuang.sesame.util.ToastUtil
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.preference.CheckboxPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 账号定时任务页：按「账号 × 功能模块 × 时间点」配置独立定时。
 *
 * <p>到点后自动切到该账号执行选中的功能模块，执行完切回执行前的账号。
 *
 * <p>与「多账号切换」里的「切换账号定时执行」是两件事：
 * 那个是全局一份、到点后把所有账号依次跑一遍；这里每个账号单独指定跑什么、什么时刻跑。
 *
 * <p>与各账号设置里的「定时唤醒」「定时执行」也不是一回事：
 * 那两个存在各账号自己的配置里，只对当时登录的那个账号生效。
 */
class MiuixTaskScheduleActivity : MiuixBaseActivity() {

    // 编辑状态用 Compose 状态：Composable 读取才会订阅变化（普通 var 改了界面不刷新）
    var version by mutableStateOf(0)
    var editingUid by mutableStateOf<String?>(null)
    val checkedMap = mutableStateMapOf<String, Boolean>()
    val timesMap = mutableStateMapOf<String, String>()
    /** 正在保存编辑面板：防止「保存」与返回键重复提交 */
    var saving by mutableStateOf(false)
    /** 返回键触发的保存：等 IO 写完再退出，失败留在页面 */
    private var pendingFinish = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                saveAndFinish()
            }
        })
        setAppContent {
            TaskScheduleScreen(this)
        }
    }

    /** 顶部返回按钮与系统返回统一入口：保存成功才退出，失败留在页面重试（与其它页面一致）。 */
    fun saveAndFinish() {
        if (saving) return
        if (editingUid == null) {
            if (saveEditing()) finish()
            return
        }
        pendingFinish = true
        if (!saveEditing()) pendingFinish = false
    }

    /**
     * 校验并启动保存当前编辑面板的勾选与时间；没打开编辑面板时返回 true（无需保存）。
     * 校验在内存中完成，读写公共配置放到 IO 线程，避免在返回键 / 保存按钮回调里阻塞主线程；
     * 保存期间用 saving 挡住重复提交。保存成功收起面板；由返回键触发时写盘成功后再退出页面。
     */
    internal fun saveEditing(): Boolean {
        if (saving) return false
        val uid = editingUid ?: return true
        // 先校验勾选模块的时间：空/非法就拦下，避免底层静默丢弃后界面仍提示已保存
        for (group in ModelGroup.entries) {
            val code = group.getCode()
            if (checkedMap[code] == true) {
                val raw = timesMap[code] ?: ""
                ScheduleTimesPolicy.validate(raw)?.let { error ->
                    ToastUtil.show(this, "「${group.getName()}」$error")
                    return false
                }
            }
        }
        val added = ModelGroup.entries.mapNotNull { group ->
            val code = group.getCode()
            if (checkedMap[code] == true) {
                val times = ScheduleTimesPolicy.split(timesMap[code] ?: "")
                if (times.isEmpty()) null else AccountSwitchConfig.TaskSchedule(uid, code, times)
            } else null
        }
        saving = true
        lifecycleScope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching {
                    // 全部取消勾选也要写盘，清掉该账号原有规则；读取与写入同处 IO 线程
                    val rest = AccountSwitchConfig.getAccountTaskSchedules()
                        .filterNot { TaskSchedulePolicy.isSameAccount(it.uid, uid) }
                    val next = if (added.isEmpty()) rest else rest + added
                    AccountSwitchConfig.setAccountTaskSchedules(next)
                }.getOrDefault(false)
            }
            saving = false
            val finishAfter = pendingFinish
            pendingFinish = false
            if (saved) {
                version++
                editingUid = null
                ToastUtil.show(
                    this@MiuixTaskScheduleActivity,
                    if (added.isEmpty()) ScheduleTimesPolicy.clearedText()
                    else ScheduleTimesPolicy.savedText()
                )
                if (finishAfter) finish()
            } else {
                ToastUtil.show(
                    this@MiuixTaskScheduleActivity,
                    MainSavePolicy.failureToast(TaskSchedulePolicy.SAVE_FAILED_ITEM)
                )
            }
        }
        return true
    }
}

@Composable
fun TaskScheduleScreen(activity: MiuixTaskScheduleActivity) {
    val context = LocalContext.current
    // 规则与账号列表都存在公共配置文件里，不是 Compose 状态：
    // 改完之后摘要不会自己刷新，用版本号触发重算（状态在 Activity 层，返回键保存也要用）
    val version = activity.version
    var refreshing by remember { mutableStateOf(false) }
    val editingUid = activity.editingUid
    val scope = rememberCoroutineScope()

    // 账号与规则存在公共配置文件里，首次加载与刷新都放到 IO 线程，不在组合期读盘
    var accounts by remember { mutableStateOf(emptyList<AccountSwitchConfig.Account>()) }
    var schedules by remember { mutableStateOf(emptyList<AccountSwitchConfig.TaskSchedule>()) }
    var accountsLoaded by remember { mutableStateOf(false) }
    // 待确认删除的规则（账号 uid + 规则）与正在写盘的规则键（防重复点击）
    var pendingDelete by remember { mutableStateOf<Pair<String, AccountSwitchConfig.TaskSchedule>?>(null) }
    var deletingKey by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(version) {
        val (loadedAccounts, loadedSchedules) = withContext(Dispatchers.IO) {
            AccountSwitchConfig.getAccountSwitchAccounts() to AccountSwitchConfig.getAccountTaskSchedules()
        }
        accounts = loadedAccounts
        schedules = loadedSchedules
        accountsLoaded = true
    }

    /*
     * 刷新账号列表：宿主进程读支付宝账号要走反射，只能在宿主进程里做。
     */
    LaunchedEffect(refreshing) {
        if (!refreshing) {
            return@LaunchedEffect
        }
        val result = AccountListSync.refresh(context)
        refreshing = false
        activity.version++
        ToastUtil.show(context, result.tip())
    }

    // 删除单条规则先确认；确认后在 IO 线程读写公共配置，失败保留原规则并提示
    pendingDelete?.let { target ->
        val (targetUid, rule) = target
        val accountName = accounts.firstOrNull { it.uid == targetUid }?.displayName ?: targetUid
        val groupName = ModelGroup.getName(rule.groupCode) ?: rule.groupCode
        ConfirmDialog(
            title = TaskSchedulePolicy.deleteConfirmTitle(),
            text = TaskSchedulePolicy.deleteConfirmText(accountName, groupName, rule.times),
            onConfirm = {
                pendingDelete = null
                val key = TaskSchedulePolicy.targetKey(targetUid, rule.groupCode)
                if (deletingKey == null) {
                    deletingKey = key
                    scope.launch {
                        val saved = withContext(Dispatchers.IO) {
                            runCatching {
                                val rest = schedules.filterNot {
                                    TaskSchedulePolicy.isSameRule(it.uid, it.groupCode, targetUid, rule.groupCode)
                                }
                                AccountSwitchConfig.setAccountTaskSchedules(rest)
                            }.getOrDefault(false)
                        }
                        deletingKey = null
                        if (saved) {
                            activity.version++
                            ToastUtil.show(context, TaskSchedulePolicy.deleteDoneToast(groupName))
                        } else {
                            ToastUtil.show(
                                context,
                                MainSavePolicy.failureToast(TaskSchedulePolicy.SAVE_FAILED_ITEM)
                            )
                        }
                    }
                }
            },
            onDismiss = { pendingDelete = null },
            confirmText = TaskSchedulePolicy.deleteConfirmLabel(),
            secondaryText = TaskSchedulePolicy.deleteCancelLabel(),
            onSecondary = { pendingDelete = null }
        )
    }

    Scaffold(
        topBar = {
            LogTopBar(
                title = "定时任务",
                onBack = { activity.saveAndFinish() }
            )
        },
        containerColor = pageContainerColor()
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(
                    text = if (refreshing) "刷新中…" else "刷新账号列表",
                    enabled = !refreshing,
                    onClick = { refreshing = true }
                )
            }
            Text(
                text = "到点后自动切到对应账号执行选中的功能模块，执行完切回执行前的账号。",
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
            )
            Spacer(Modifier.height(8.dp))
            if (!accountsLoaded) {
                SmallTitle(text = TaskSchedulePolicy.LOADING_TEXT)
                Spacer(Modifier.height(12.dp))
            } else if (accounts.isEmpty()) {
                SmallTitle(text = TaskSchedulePolicy.EMPTY_TITLE)
                Text(
                    text = TaskSchedulePolicy.EMPTY_HINT,
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
                Spacer(Modifier.height(12.dp))
            } else {
                accounts.forEach { account ->
                    val uid = account.uid
                    // 该账号已配的规则
                    val rules = schedules.filter { it.uid == uid }
                    SmallTitle(text = account.displayName)
                    CardColumn {
                        if (rules.isEmpty()) {
                            Text(
                                text = "未设置定时任务",
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                            )
                        } else {
                            rules.forEach { rule ->
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = TaskSchedulePolicy.ruleLine(
                                            ModelGroup.getName(rule.groupCode) ?: rule.groupCode,
                                            ScheduleTimesPolicy.join(rule.times)
                                        ),
                                        style = MiuixTheme.textStyles.headline1,
                                        color = MiuixTheme.colorScheme.onBackground,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(
                                        text = "删除",
                                        enabled = deletingKey != TaskSchedulePolicy.targetKey(uid, rule.groupCode),
                                        onClick = { pendingDelete = uid to rule }
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(
                            text = if (editingUid == uid) "收起" else "添加定时",
                            onClick = {
                                if (editingUid == uid) {
                                    activity.editingUid = null
                                } else {
                                    // 打开面板前把该账号已有规则灌进编辑状态
                                    activity.checkedMap.clear()
                                    activity.timesMap.clear()
                                    ModelGroup.entries.forEach { group ->
                                        val code = group.getCode()
                                        val rule = rules.firstOrNull { it.groupCode == code }
                                        activity.checkedMap[code] = rule != null
                                        activity.timesMap[code] = rule?.times?.joinToString(",") ?: ""
                                    }
                                    activity.editingUid = uid
                                }
                            }
                        )
                    }
                    if (editingUid == uid) {
                        ScheduleEditor(
                            context = context,
                            accountName = account.displayName,
                            checkedMap = activity.checkedMap,
                            timesMap = activity.timesMap,
                            saving = activity.saving,
                            onCancel = { if (!activity.saving) activity.editingUid = null },
                            onSave = { activity.saveEditing() }
                        )
                        Spacer(Modifier.height(8.dp))
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

/**
 * 定时编辑面板：每个功能模块各自独立的时间点（森林 07:30、庄园 08:20 …）。
 * 勾选模块后，时间框跟在该模块名称后面同一行；多个时间点用逗号分隔（07:30,20:00）。
 */
@Composable
private fun ScheduleEditor(
    context: android.content.Context,
    accountName: String,
    checkedMap: MutableMap<String, Boolean>,
    timesMap: MutableMap<String, String>,
    saving: Boolean,
    onCancel: () -> Unit,
    onSave: () -> Unit
) {

    SmallTitle(text = "$accountName 的功能模块（各设各的时间）")
    CardColumn {
        ModelGroup.entries.forEach { group ->
            val code = group.getCode()
            // 用户新勾选时焦点落到时间框；打开面板回填的已勾选项不抢焦点
            val timeFocus = remember { FocusRequester() }
            var wasChecked by remember { mutableStateOf(checkedMap[code] == true) }
            LaunchedEffect(checkedMap[code]) {
                val nowChecked = checkedMap[code] == true
                if (TaskSchedulePolicy.shouldRequestFocus(wasChecked, nowChecked)) {
                    timeFocus.requestFocus()
                }
                wasChecked = nowChecked
            }
            // 名称与勾选框占左侧，勾选后时间框紧跟名称在同一行
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CheckboxPreference(
                    title = group.getName(),
                    checked = checkedMap[code] == true,
                    onCheckedChange = { checked ->
                        checkedMap[code] = checked
                    },
                    modifier = Modifier.weight(1f)
                )
                if (checkedMap[code] == true) {
                    TextField(
                        value = timesMap[code] ?: "",
                        onValueChange = { timesMap[code] = it },
                        label = "执行时间",
                        colors = liquidTextFieldColors(),
                        modifier = Modifier
                            .width(150.dp)
                            .padding(start = 8.dp)
                            .focusRequester(timeFocus)
                    )
                }
            }
            // 「基础」会把所有任务跑一遍，备注免得被当成普通配置项
            if (group == ModelGroup.BASE) {
                Text(
                    text = "「基础」勾选后会把所有任务跑一遍",
                    modifier = Modifier.padding(start = 24.dp, top = 2.dp),
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
            }
        }
    }
    Text(
        text = "时间支持 HH、HHmm、HHmmss。到点后切到该账号依次执行勾选模块，执行完切回。",
        style = MiuixTheme.textStyles.body2,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
    )
    Spacer(Modifier.height(12.dp))
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End
    ) {
        TextButton(text = "取消", onClick = onCancel)
        Spacer(Modifier.width(8.dp))
        TextButton(text = "保存", enabled = !saving, onClick = {
            // 每个勾选模块都必须填了合法时间才能保存（落盘前 Activity.saveEditing() 也会再校验一次）
            ModelGroup.entries.forEach { group ->
                val code = group.getCode()
                if (checkedMap[code] == true) {
                    ScheduleTimesPolicy.validate(timesMap[code] ?: "")?.let { error ->
                        ToastUtil.show(context, "「${group.getName()}」$error")
                        return@TextButton
                    }
                }
            }
            onSave()
        })
    }
}
