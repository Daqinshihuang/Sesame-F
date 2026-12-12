package io.github.daqinshihuang.sesame.ui.miuix

import android.content.Intent
import android.os.Bundle
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.daqinshihuang.sesame.data.AccountSwitchConfig
import io.github.daqinshihuang.sesame.dingtalk.DdAccountSwitchConfig
import io.github.daqinshihuang.sesame.dingtalk.DdConfigV2
import io.github.daqinshihuang.sesame.dingtalk.DdHostEntry
import io.github.daqinshihuang.sesame.util.ToastUtil
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SliderPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToInt

/**
 * 钉钉（贴贴）配置页：结构与支付宝账号配置一致，入口来自配置页「钉钉」卡片。
 * userId 为空表示「默认」配置，非空表示某个钉钉账号的独立配置。
 */
class MiuixDdSettingsActivity : MiuixBaseActivity() {

    companion object {
        const val EXTRA_USER_ID = "ddUserId"
    }

    private var userId: String? = null
    private var config: DdConfigV2? = null

    /** 保存失败时置为 true，驱动页面显示权限提示 */
    val saveFailed = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        userId = intent.getStringExtra(EXTRA_USER_ID)
        // 存储权限缺失时 load 可能抛异常：仍展示默认配置，让用户可以先配置再授权
        config = runCatching { DdConfigV2.load(userId) }.getOrNull()
            ?: runCatching { DdConfigV2() }.getOrNull()
        setAppContent { DdSettingsContent(this, config, userId) }
    }

    override fun onBackPressed() {
        save()
        super.onBackPressed()
    }

    fun saveAndFinish() {
        save()
        finish()
    }

    /** 供页面内即时提交（账号绑定、群配置等）使用，不关闭页面。 */
    fun persist() {
        save()
    }

    /** 静默落盘：仅跳转群页前使用，避免每次进入都弹提示。 */
    fun persistSilent() {
        save(showToast = false)
    }

    fun save(showToast: Boolean = true): Boolean {
        val target = config ?: return false
        val ok = runCatching { target.save(userId) }.getOrDefault(false)
        // 与 GR 一致：保存后通知钉钉进程重载配置，否则要等进程重启才生效
        if (ok) {
            saveFailed.value = false
            runCatching {
                sendBroadcast(
                    Intent(DdHostEntry.ACTION_RELOAD).setPackage(DdHostEntry.PACKAGE_NAME)
                )
            }
        } else {
            saveFailed.value = true
        }
        if (showToast) {
            ToastUtil.show(this, if (ok) "保存成功！" else "保存失败，改动未落盘")
        }
        return ok
    }
}

/** 一个分组：标题 + 该组字段编码（顺序即展示顺序） */
private data class DdFieldGroup(val label: String, val codes: List<String>)

/** 与 GR 钉钉设置页的左侧分组保持一致：基础/互贴/浇水/提醒/运行/保活 */
private fun ddGroups(): List<DdFieldGroup> = listOf(
    DdFieldGroup(
        "基础",
        listOf(DdConfigV2.F_ENABLED, DdConfigV2.F_INTERVAL, DdConfigV2.F_EXEC_AT_TIMES)
    ),
    DdFieldGroup(
        "互贴",
        listOf(
            DdConfigV2.F_PER_USER_LIMIT, DdConfigV2.F_DAILY_MSG_LIMIT,
            DdConfigV2.F_DAILY_USER_LIMIT, DdConfigV2.F_MAX_SCAN, DdConfigV2.F_EMOTION_ANY_DAY
        )
    ),
    DdFieldGroup("浇水", listOf(DdConfigV2.F_WATERING_ENABLED)),
    DdFieldGroup("提醒", DdConfigV2.REMIND_FIELD_CODES.toList()),
    DdFieldGroup(
        "运行",
        listOf(
            DdConfigV2.F_MIN_INTERVAL, DdConfigV2.F_MAX_INTERVAL, DdConfigV2.F_RETRY,
            DdConfigV2.F_MESSAGE_KEEP_DAYS, DdConfigV2.F_LOG_KEEP_DAYS,
            DdConfigV2.F_CAPTURE, DdConfigV2.F_RUNTIME_LOG
        )
    )
)

@Composable
private fun DdSettingsContent(
    activity: MiuixDdSettingsActivity,
    config: DdConfigV2?,
    userId: String?
) {
    var refreshKey by remember { mutableIntStateOf(0) }
    Scaffold(
        topBar = {
            LogTopBar(
                title = if (userId.isNullOrEmpty()) "钉钉配置 · 默认" else "钉钉配置 · $userId",
                onBack = { activity.saveAndFinish() }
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
                    text = "请先在模块首页授予「所有文件访问权限」，否则无法读写钉钉配置目录。",
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
                )
                return@Column
            }

            // 权限提示：保存失败时告知用户需要授权
            val showPermissionTip by activity.saveFailed
            if (showPermissionTip) {
                SmallTitle(text = "提示")
                CardColumn {
                    Text(
                        text = "当前未授予「所有文件访问权限」，配置修改可能无法保存。请在模块首页完成授权。",
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.fillMaxWidth().padding(16.dp)
                    )
                }
                Spacer(Modifier.height(8.dp))
            }

            ddGroups().forEach { group ->
                SmallTitle(text = group.label)
                CardColumn {
                    group.codes.forEach { code ->
                        config.get(code)?.let { field ->
                            if (code == DdConfigV2.F_ENABLED) {
                                var enabled by remember { mutableStateOf(config.enabledValue()) }
                                BooleanSwitch(
                                    title = "启用钉钉",
                                    checked = enabled,
                                    summary = "拨动后立即保存；开启后立即执行一轮"
                                ) { checked ->
                                    val previous = config.enabledValue()
                                    field.setObjectValue(checked)
                                    if (activity.save(showToast = false)) {
                                        enabled = checked
                                        ToastUtil.show(activity, if (checked) "钉钉已启用" else "钉钉已关闭")
                                        if (checked) {
                                            runCatching {
                                                activity.sendBroadcast(
                                                    Intent(DdHostEntry.ACTION_RUN).setPackage(DdHostEntry.PACKAGE_NAME)
                                                )
                                            }
                                        }
                                    } else {
                                        // 写盘失败时同时回退字段与开关，避免界面显示已开、重进却仍关闭
                                        field.setObjectValue(previous)
                                        ToastUtil.show(activity, "保存失败，请检查「所有文件访问权限」")
                                    }
                                }
                            } else {
                                FieldItem(
                                    field = field,
                                    onFieldChanged = { refreshKey++ },
                                    refreshKey = refreshKey
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }

            // 群管理：按群设置启用、盲贴、合种每日浇水（数据来自 DdGroupCache 跨进程缓存）
            SmallTitle(text = "群管理")
            CardColumn {
                ArrowPreference(
                    title = "钉钉群",
                    summary = "按群设置启用、盲贴能量与每日浇水",
                    onClick = {
                        // 群页会重新 DdConfigV2.load(userId) 覆盖单例，先把本页改动落盘
                        activity.persistSilent()
                        activity.startActivity(
                            Intent(activity, MiuixDdGroupsActivity::class.java).apply {
                                putExtra(MiuixDdGroupsActivity.EXTRA_USER_ID, userId)
                            }
                        )
                    }
                )
            }
            Spacer(Modifier.height(16.dp))

            // 账号绑定：钉钉账号 ↔ 支付宝账号，用于贴贴到账对账与切号联动
            SmallTitle(text = "账号绑定")
            CardColumn {
                var bindExpanded by remember { mutableStateOf(false) }
                val boundUid = config.boundAccountUid()
                ArrowPreference(
                    title = "绑定支付宝账号",
                    summary = if (boundUid > 0L) "已绑定 UID $boundUid" else "未绑定",
                    onClick = { bindExpanded = !bindExpanded }
                )
                if (bindExpanded) {
                    val accounts = remember { runCatching { AccountSwitchConfig.read().accountSwitchAccounts }.getOrDefault(emptyList()) }
                    if (accounts.isEmpty()) {
                        ArrowPreference(title = "暂无支付宝账号", summary = "先在支付宝侧登录并让模块同步账号列表")
                    } else {
                        accounts.forEach { account ->
                            val uid = account.uid?.toLongOrNull() ?: 0L
                            ArrowPreference(
                                title = account.displayName ?: "UID $uid",
                                summary = if (uid == boundUid && uid > 0L) "当前绑定" else "UID $uid",
                                onClick = {
                                    config.bindAccount(uid, "", "")
                                    activity.persist()
                                    bindExpanded = false
                                }
                            )
                        }
                        ArrowPreference(
                            title = "解除绑定",
                            onClick = {
                                config.bindAccount(0L, "", "")
                                activity.persist()
                                bindExpanded = false
                            }
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))

            // 保活：Alipay 侧存在钉钉公共配置文件（DdCommon* 字段），钉钉侧存在账号切换配置
            SmallTitle(text = "保活")
            CardColumn {
                listOf(DdConfigV2.F_KEEP_ALIVE_ALIPAY, DdConfigV2.F_KEEP_ALIVE_INTERVAL).forEach { code ->
                    config.get(code)?.let { field ->
                        FieldItem(
                            field = field,
                            onFieldChanged = { refreshKey++ },
                            refreshKey = refreshKey
                        )
                    }
                }
                var keepAlive by remember { mutableStateOf(AccountSwitchConfig.isKeepAliveRimetEnabled()) }
                BooleanSwitch("保活钉钉", keepAlive, summary = "钉钉未运行时尝试拉起") {
                    AccountSwitchConfig.setKeepAliveRimetEnabled(it)
                    keepAlive = it
                }
                var keepAliveInterval by remember {
                    mutableFloatStateOf(AccountSwitchConfig.getKeepAliveIntervalMinutes().toFloat())
                }
                SliderPreference(
                    title = "支付宝侧保活检测间隔",
                    summary = "支付宝按此间隔检查并尝试拉起钉钉",
                    value = keepAliveInterval,
                    valueRange = 1f..(24 * 60).toFloat(),
                    valueText = "${keepAliveInterval.roundToInt()} 分钟",
                    onValueChange = { keepAliveInterval = it },
                    onValueChangeFinished = {
                        val minutes = keepAliveInterval.roundToInt()
                        keepAliveInterval = minutes.toFloat()
                        if (!AccountSwitchConfig.setKeepAliveIntervalMinutes(minutes)) {
                            ToastUtil.show(activity, "保活间隔保存失败")
                        }
                    }
                )
            }
            Spacer(Modifier.height(16.dp))

            // 钉钉切号：总开关 + 参与切号账号的勾选（switchEnabled 持久化在 DdAccountSwitchConfig）
            SmallTitle(text = "钉钉切号")
            CardColumn {
                var switchEnabled by remember { mutableStateOf(DdAccountSwitchConfig.read().isAccountSwitchEnabled) }
                BooleanSwitch("自动切号", switchEnabled, summary = "开启后按勾选顺序轮换钉钉账号") {
                    val snapshot = DdAccountSwitchConfig.read()
                    snapshot.isAccountSwitchEnabled = it
                    DdAccountSwitchConfig.saveSnapshot(snapshot)
                    switchEnabled = it
                }
                val switchAccounts = remember { DdAccountSwitchConfig.getAccountSwitchAccounts() }
                if (switchAccounts.isEmpty()) {
                    Text(
                        text = "暂无钉钉账号，钉钉进程同步切号页后自动显示",
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.fillMaxWidth().padding(16.dp)
                    )
                } else {
                    switchAccounts.forEach { account ->
                        var checked by remember(account.uid) { mutableStateOf(account.isSwitchEnabled) }
                        BooleanSwitch(account.displayLabel(), checked, summary = "勾选后参与自动切号") {
                            val snapshot = DdAccountSwitchConfig.read()
                            snapshot.accountSwitchAccounts.forEach { a ->
                                if (a.uid == account.uid) a.setSwitchEnabled(it)
                            }
                            DdAccountSwitchConfig.saveSnapshot(snapshot)
                            checked = it
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
