package io.github.aw1y2z.sesame.ui.miuix

import android.os.Bundle
import androidx.activity.compose.setContent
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.aw1y2z.sesame.data.AccountSwitchConfig
import io.github.aw1y2z.sesame.data.ModelGroup
import io.github.aw1y2z.sesame.util.ToastUtil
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setAppContent {
            TaskScheduleScreen(this)
        }
    }
}

@Composable
fun TaskScheduleScreen(activity: MiuixTaskScheduleActivity) {
    val context = LocalContext.current
    // 规则与账号列表都存在公共配置文件里，不是 Compose 状态：
    // 改完之后摘要不会自己刷新，用版本号触发重算
    var version by remember { mutableStateOf(0) }
    var refreshing by remember { mutableStateOf(false) }
    // 正在编辑的账号 uid：为 null 表示没有打开编辑面板
    var editingUid by remember { mutableStateOf<String?>(null) }

    val accounts = remember(version) { AccountSwitchConfig.getAccountSwitchAccounts() }
    val schedules = remember(version) { AccountSwitchConfig.getAccountTaskSchedules() }

    /*
     * 刷新账号列表：宿主进程读支付宝账号要走反射，只能在宿主进程里做。
     */
    LaunchedEffect(refreshing) {
        if (!refreshing) {
            return@LaunchedEffect
        }
        val result = AccountListSync.refresh(context)
        refreshing = false
        version++
        ToastUtil.show(context, result.tip())
    }

    Scaffold(
        topBar = {
            LogTopBar(
                title = "账号定时任务",
                onBack = { activity.finish() }
            )
        },
        containerColor = MiuixTheme.colorScheme.surface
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
            if (accounts.isEmpty()) {
                SmallTitle(text = "暂无账号")
                Text(
                    text = "启动模块后会自动读取支付宝已登录账号；也可先在支付宝登录多个账号再回到本页，或点上方「刷新账号列表」。",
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
                                        text = (ModelGroup.getName(rule.groupCode) ?: rule.groupCode)
                                                + "：" + rule.times.joinToString(","),
                                        style = MiuixTheme.textStyles.headline1,
                                        color = MiuixTheme.colorScheme.onBackground,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(text = "删除", onClick = {
                                        val rest = schedules.filterNot {
                                            it.uid == uid && it.groupCode == rule.groupCode
                                        }
                                        if (AccountSwitchConfig.setAccountTaskSchedules(rest)) {
                                            version++
                                            ToastUtil.show(context, "已删除")
                                        } else {
                                            ToastUtil.show(context, "保存失败，请检查存储权限")
                                        }
                                    })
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
                                editingUid = if (editingUid == uid) null else uid
                            }
                        )
                    }
                    if (editingUid == uid) {
                        ScheduleEditor(
                            context = context,
                            accountName = account.displayName,
                            initialRules = rules,
                            onCancel = { editingUid = null },
                            onSave = { timesByModule ->
                                // 保存：先去掉该账号已有的规则，再按模块各写一条（各自的时间点）
                                val rest = schedules.filterNot { it.uid == uid }
                                val added = timesByModule.map { (groupCode, times) ->
                                    AccountSwitchConfig.TaskSchedule(uid, groupCode, times)
                                }
                                if (AccountSwitchConfig.setAccountTaskSchedules(rest + added)) {
                                    version++
                                    editingUid = null
                                    ToastUtil.show(context, "已保存")
                                } else {
                                    ToastUtil.show(context, "保存失败，请检查存储权限")
                                }
                            }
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
 * 勾选模块后在其下方填时间；多个时间点用逗号分隔（07:30,20:00）。
 */
@Composable
private fun ScheduleEditor(
    context: android.content.Context,
    accountName: String,
    initialRules: List<AccountSwitchConfig.TaskSchedule>,
    onCancel: () -> Unit,
    onSave: (Map<String, List<String>>) -> Unit
) {
    // 模块 code → 是否选中 / 时间文本
    val checkedMap = remember { mutableStateMapOf<String, Boolean>() }
    val timesMap = remember { mutableStateMapOf<String, String>() }
    ModelGroup.entries.forEach { group ->
        val code = group.getCode()
        if (!checkedMap.containsKey(code)) {
            val rule = initialRules.firstOrNull { it.groupCode == code }
            checkedMap[code] = rule != null
            timesMap[code] = rule?.times?.joinToString(",") ?: ""
        }
    }

    SmallTitle(text = "$accountName 的功能模块（各设各的时间）")
    CardColumn {
        ModelGroup.entries.forEach { group ->
            val code = group.getCode()
            Column {
                CheckboxPreference(
                    title = group.getName(),
                    checked = checkedMap[code] == true,
                    onCheckedChange = { checked ->
                        checkedMap[code] = checked
                    }
                )
                if (checkedMap[code] == true) {
                    TextField(
                        value = timesMap[code] ?: "",
                        onValueChange = { timesMap[code] = it },
                        label = "执行时间，如 0730；多个用逗号分隔",
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 24.dp, end = 16.dp, bottom = 12.dp)
                    )
                }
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
        TextButton(text = "保存", onClick = {
            val timesByModule = mutableMapOf<String, List<String>>()
            ModelGroup.entries.forEach { group ->
                val code = group.getCode()
                if (checkedMap[code] == true) {
                    val times = (timesMap[code] ?: "")
                        .split(",")
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                    if (times.isEmpty()) {
                        ToastUtil.show(context, "「${group.getName()}」请填写执行时间")
                        return@TextButton
                    }
                    timesByModule[code] = times
                }
            }
            if (timesByModule.isEmpty()) {
                ToastUtil.show(context, "请至少勾选一个功能模块")
                return@TextButton
            }
            onSave(timesByModule)
        })
    }
}
