package io.github.daqinshihuang.sesame.ui.miuix

import io.github.daqinshihuang.sesame.util.Log
import io.github.daqinshihuang.sesame.ui.settings.SettingsFunctionPolicy
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.daqinshihuang.sesame.data.AppConfig
import io.github.daqinshihuang.sesame.ui.HostBridge
import io.github.daqinshihuang.sesame.ui.settings.CloudBackupPolicy
import io.github.daqinshihuang.sesame.ui.settings.FullBackupPolicy
import io.github.daqinshihuang.sesame.util.CloudBackupManager
import io.github.daqinshihuang.sesame.util.CloudBackupScheduler
import io.github.daqinshihuang.sesame.util.ToastUtil
import io.github.daqinshihuang.sesame.util.WebDavClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.window.Dialog
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.CheckboxPreference
import top.yukonga.miuix.kmp.preference.RadioButtonPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 设置-功能-云端备份。
 * <p>把任务配置、黑名单列表、WebDAV 设置、能量统计与每日统计快照打包上传到用户自己的 WebDAV（坚果云 / AList / 自建均可）。
 * 定时与任务结束后的自动触发由 [CloudBackupScheduler] 与宿主广播负责，本页负责配置、手动备份与从云端按分类还原。
 */
class MiuixCloudBackupActivity : MiuixBaseActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setAppContent {
            CloudBackupRoot(this)
        }
    }
}

@Composable
private fun CloudBackupRoot(activity: MiuixCloudBackupActivity) {
    var screen by remember { mutableStateOf("main") }
    if (screen == "restore") {
        CloudBackupRestoreScreen(activity, onBack = { screen = "main" })
    } else {
        CloudBackupScreen(activity, onOpenRestore = { screen = "restore" })
    }
}

@Composable
fun CloudBackupScreen(activity: MiuixCloudBackupActivity, onOpenRestore: () -> Unit = {}) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var enabled by remember { mutableStateOf(AppConfig.INSTANCE.cloudBackupEnabled ?: false) }
    // 本地整包恢复确认框：全量备份/恢复入口统一收到云端备份页，设置-系统不再重复提供
    var showFullRestore by remember { mutableStateOf(false) }
    var fullBusy by remember { mutableStateOf(false) }
    var afterTask by remember { mutableStateOf(AppConfig.INSTANCE.cloudBackupAfterTask ?: true) }
    var scheduledEnabled by remember { mutableStateOf(AppConfig.INSTANCE.cloudBackupScheduledEnabled ?: true) }
    var url by remember { mutableStateOf(AppConfig.INSTANCE.cloudBackupUrl ?: "") }
    var username by remember { mutableStateOf(AppConfig.INSTANCE.cloudBackupUsername ?: "") }
    var password by remember { mutableStateOf(AppConfig.INSTANCE.cloudBackupPassword ?: "") }
    var remoteDir by remember { mutableStateOf(AppConfig.INSTANCE.cloudBackupRemoteDir ?: "sesame-backup") }
    var dailyTime by remember { mutableStateOf(AppConfig.INSTANCE.cloudBackupDailyTime ?: "23:30") }
    var deviceName by remember { mutableStateOf(AppConfig.INSTANCE.cloudBackupDeviceName ?: "") }
    var keepCountText by remember {
        val keep = AppConfig.INSTANCE.cloudBackupKeepCount ?: 0
        mutableStateOf(if (keep > 0) keep.toString() else "")
    }
    var globalConfig by remember { mutableStateOf(AppConfig.INSTANCE.cloudBackupGlobalConfig ?: true) }
    var accountConfig by remember { mutableStateOf(AppConfig.INSTANCE.cloudBackupAccountConfig ?: true) }
    var accountSelection by remember {
        mutableStateOf(AppConfig.INSTANCE.cloudBackupAccountSelection ?: emptyMap())
    }
    var blacklist by remember { mutableStateOf(AppConfig.INSTANCE.cloudBackupBlacklist ?: true) }
    var webdavSettings by remember { mutableStateOf(AppConfig.INSTANCE.cloudBackupWebdavSettings ?: false) }
    var statistics by remember { mutableStateOf(AppConfig.INSTANCE.cloudBackupStatistics ?: true) }
    var trend by remember { mutableStateOf(AppConfig.INSTANCE.cloudBackupTrend ?: true) }
    var busy by remember { mutableStateOf(false) }
    var lastResult by remember { mutableStateOf(lastResultText()) }
    // 账号列表要逐个读各账号 self.json，放到 IO 线程加载，避免首帧在主线程扫目录
    var accounts by remember { mutableStateOf<List<CloudBackupManager.AccountInfo>>(emptyList()) }
    LaunchedEffect(Unit) {
        try {
            accounts = withContext(Dispatchers.IO) { CloudBackupManager.listLocalAccounts() }
        } catch (t: Throwable) {
            Log.printStackTrace(t)
            ToastUtil.show(context.applicationContext, SettingsFunctionPolicy.accountsLoadFailedText())
        }
    }

    fun currentDraft() = CloudBackupDraft(
        url = url.trim(),
        username = username.trim(),
        password = password,
        remoteDir = remoteDir.trim(),
        dailyTime = dailyTime.trim(),
        deviceName = deviceName.trim(),
        keepCount = keepCountText.trim()
    )
    // 最近一次成功写入 AppConfig 的输入值；返回时与当前输入比较判断是否有未保存修改
    var savedDraft by remember { mutableStateOf(currentDraft()) }
    var showUnsavedDialog by remember { mutableStateOf(false) }

    /** 把界面上的值写回 appConfig.json 并重排定时，不做输入校验 */
    fun writeConfig(): Boolean {
        val config = AppConfig.INSTANCE
        config.cloudBackupEnabled = enabled
        config.cloudBackupAfterTask = afterTask
        config.cloudBackupScheduledEnabled = scheduledEnabled
        config.cloudBackupUrl = url.trim()
        config.cloudBackupUsername = username.trim()
        config.cloudBackupPassword = password
        config.cloudBackupRemoteDir = remoteDir.trim()
        config.cloudBackupDailyTime = dailyTime.trim()
        config.cloudBackupDeviceName = deviceName.trim()
        config.cloudBackupKeepCount = CloudBackupPolicy.parseKeepCount(keepCountText)
        config.cloudBackupGlobalConfig = globalConfig
        config.cloudBackupAccountConfig = accountConfig
        config.cloudBackupAccountSelection = accountSelection
        config.cloudBackupBlacklist = blacklist
        config.cloudBackupWebdavSettings = webdavSettings
        config.cloudBackupStatistics = statistics
        config.cloudBackupTrend = trend
        // 兼容旧版本读取的粗粒度字段：任一任务配置分类开启即视为开启
        config.cloudBackupTaskConfig = globalConfig || accountConfig || blacklist
        val saved = AppConfig.save()
        if (!saved) {
            ToastUtil.show(context, CloudBackupPolicy.saveFailedToast())
            return false
        }
        CloudBackupScheduler.reschedule(context)
        // 宿主也要拿到新开关，任务结束时才会触发备份
        HostBridge.send(context, "reloadConfig", null, null, false)
        savedDraft = currentDraft()
        return saved
    }

    /** 写盘前校验地址、时间与保留数量；校验不过返回 false，不写盘 */
    fun persist(): Boolean {
        val trimmedUrl = url.trim()
        val urlError = CloudBackupPolicy.validateUrl(trimmedUrl)
        if (urlError != null) {
            ToastUtil.show(context, urlError)
            return false
        }
        CloudBackupPolicy.remoteDirError(remoteDir)?.let {
            ToastUtil.show(context, it)
            return false
        }
        val timeText = dailyTime.trim()
        val normalized = CloudBackupScheduler.normalizeDailyTimeText(timeText)
        val timeError = CloudBackupPolicy.timeError(enabled, scheduledEnabled, normalized)
        if (timeError != null) {
            ToastUtil.show(context, timeError)
            return false
        }
        if (normalized != null) {
            dailyTime = normalized
        }
        val keepText = keepCountText.trim()
        val keepError = CloudBackupPolicy.keepCountError(keepText)
        if (keepError != null) {
            ToastUtil.show(context, keepError)
            return false
        }
        // 写盘失败时返回 false，避免后续备份/还原/测试在配置未落盘的情况下继续执行
        return writeConfig()
    }

    fun runBackup() {
        if (busy || fullBusy) return
        if (!persist()) {
            return
        }
        if (url.trim().isEmpty()) {
            ToastUtil.show(context, CloudBackupPolicy.noUrlToast())
            return
        }
        busy = true
        scope.launch {
            val result = withContext(Dispatchers.IO) { CloudBackupManager.backupNow(context) }
            busy = false
            lastResult = lastResultText()
            ToastUtil.show(context, result.message)
        }
    }

    fun openRestore() {
        if (busy || fullBusy) return
        if (!persist()) {
            return
        }
        if (url.trim().isEmpty()) {
            ToastUtil.show(context, CloudBackupPolicy.noUrlToast())
            return
        }
        onOpenRestore()
    }

    fun testConnection() {
        if (busy || fullBusy) return
        if (!persist()) {
            return
        }
        if (url.trim().isEmpty()) {
            ToastUtil.show(context, CloudBackupPolicy.noUrlToast())
            return
        }
        busy = true
        scope.launch {
            val error = withContext(Dispatchers.IO) {
                try {
                    val client = WebDavClient(url.trim(), username.trim(), password)
                    client.verify()
                    client.ensureDirectory(remoteDir.trim())
                    null
                } catch (t: Throwable) {
                    t.message ?: t.javaClass.simpleName
                }
            }
            busy = false
            ToastUtil.show(context, CloudBackupPolicy.connectionToast(error))
        }
    }

    /** 返回时若有未保存的输入修改先确认是否保存 */
    fun requestExit() {
        if (showUnsavedDialog) return
        if (currentDraft() != savedDraft) {
            showUnsavedDialog = true
        } else {
            activity.finish()
        }
    }

    BackHandler(enabled = !showUnsavedDialog) { requestExit() }

    if (showUnsavedDialog) {
        ConfirmDialog(
            title = CloudBackupPolicy.unsavedTitle(),
            text = CloudBackupPolicy.unsavedText(),
            onConfirm = {
                showUnsavedDialog = false
                if (persist()) {
                    activity.finish()
                }
            },
            onDismiss = { showUnsavedDialog = false },
            confirmText = CloudBackupPolicy.unsavedSave(),
            secondaryText = CloudBackupPolicy.unsavedDiscard(),
            onSecondary = {
                showUnsavedDialog = false
                activity.finish()
            }
        )
    }

    Scaffold(
        topBar = { LogTopBar(title = "云端备份", onBack = { requestExit() }) },
        containerColor = glassPageContainerColor()
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(top = 8.dp)
        ) {
            SmallTitle(text = "云端备份")
            CardColumn {
                BooleanSwitch(
                    "启用云端备份（总开关）", enabled,
                    "开启后可按设定时间自动备份，任务结束后也可自动备份；关闭后仍可手动备份与还原"
                ) {
                    enabled = it
                    writeConfig()
                }
                BooleanSwitch(
                    "自动备份（任务完成后）", afterTask,
                    "整轮任务结束且 90 秒内无新任务时触发；同一天覆盖同一个文件",
                    enabled = enabled
                ) {
                    afterTask = it
                    writeConfig()
                }
                BooleanSwitch(
                    "定时备份", scheduledEnabled,
                    "按下方时间自动上传；关闭后不再定时备份",
                    enabled = enabled
                ) {
                    scheduledEnabled = it
                    writeConfig()
                }
                Column(
                    Modifier
                        .padding(16.dp)
                        .alpha(if (enabled && scheduledEnabled) 1f else 0.45f)
                ) {
                    TextField(
                        value = dailyTime,
                        onValueChange = { dailyTime = it },
                        label = "定时备份时间（多选逗号隔开）",
                        singleLine = true,
                        enabled = enabled && scheduledEnabled,
                        colors = liquidTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "如 8:30,12:30,23:30，多个时间用逗号隔开",
                        fontSize = 12.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                }
            }
            Spacer(Modifier.height(12.dp))

            SmallTitle(text = "WebDAV")
            CardColumn {
                Column(
                    Modifier
                        .padding(16.dp)
                ) {
                    TextField(
                        value = url,
                        onValueChange = { url = it },
                        label = "服务器地址（如 https://dav.jianguoyun.com/dav/）",
                        singleLine = true,
                        colors = liquidTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(10.dp))
                    TextField(
                        value = username,
                        onValueChange = { username = it },
                        label = "用户名",
                        singleLine = true,
                        colors = liquidTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(10.dp))
                    TextField(
                        value = password,
                        onValueChange = { password = it },
                        label = "密码（坚果云请使用应用密码）",
                        singleLine = true,
                        colors = liquidTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(10.dp))
                    TextField(
                        value = remoteDir,
                        onValueChange = { remoteDir = it },
                        label = "远端目录（留空表示根目录）",
                        singleLine = true,
                        colors = liquidTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(10.dp))
                    TextField(
                        value = deviceName,
                        onValueChange = { deviceName = it },
                        label = "设备名（备注，可选，默认留空）",
                        singleLine = true,
                        colors = liquidTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(10.dp))
                    TextField(
                        value = keepCountText,
                        onValueChange = { keepCountText = it },
                        label = "保留备份数量（留空/0 = 不限制）",
                        singleLine = true,
                        colors = liquidTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "设备名会写入备份文件名与备份信息；保留数量只清理当前设备分组，空设备名也是独立分组。账号密码保存在 appConfig.json，默认不随备份包上传。",
                        fontSize = 12.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                }
            }
            Spacer(Modifier.height(12.dp))

            SmallTitle(text = "备份内容")
            CardColumn {
                BooleanSwitch(
                    "全局配置", globalConfig,
                    "appConfig、全局配置覆盖层、公共配置与账号序号"
                ) {
                    globalConfig = it
                    writeConfig()
                }
                BooleanSwitch(
                    "账号配置", accountConfig,
                    "默认模板与各账号 config_v2（不含黑名单列表）"
                ) {
                    accountConfig = it
                    writeConfig()
                }
                if (accounts.isNotEmpty()) {
                    accounts.forEach { account ->
                        CheckboxPreference(
                            title = "${account.label}（${account.uid}）",
                            checked = accountSelection[account.uid] != false,
                            enabled = accountConfig,
                            onCheckedChange = { checked ->
                                accountSelection = accountSelection + (account.uid to checked)
                                writeConfig()
                            }
                        )
                    }
                }
                BooleanSwitch(
                    "黑名单列表", blacklist,
                    "各账号配置中的「黑名单列表」勾选项"
                ) {
                    blacklist = it
                    writeConfig()
                }
                BooleanSwitch(
                    "WebDAV 设置", webdavSettings,
                    "地址、账号、密码、远端目录、设备名、保留数量与备份设置；⚠️ 密码将明文随包上传"
                ) {
                    webdavSettings = it
                    writeConfig()
                }
                BooleanSwitch(
                    "能量统计", statistics,
                    "各账号 statistics.json"
                ) {
                    statistics = it
                    writeConfig()
                }
                BooleanSwitch(
                    "趋势历史", trend,
                    "每日统计快照 history/<日期>.json"
                ) {
                    trend = it
                    writeConfig()
                }
            }
            Spacer(Modifier.height(12.dp))

            SmallTitle(text = "操作")
            CardColumn {
                ArrowPreference(
                    title = if (busy) "正在处理…" else "立即备份",
                    summary = "手动上传一次当前勾选内容的备份，文件名带时分秒",
                    enabled = !busy && !fullBusy,
                    onClick = { if (!busy && !fullBusy) runBackup() }
                )
                ArrowPreference(
                    title = "从云端还原",
                    summary = "列出远端备份，按分类与账号勾选还原；还原前自动备份本机配置",
                    enabled = !busy && !fullBusy,
                    onClick = { if (!busy && !fullBusy) openRestore() }
                )
                ArrowPreference(
                    title = "测试连接",
                    summary = "校验地址、账号密码与远端目录是否可用",
                    enabled = !busy && !fullBusy,
                    onClick = { if (!busy && !fullBusy) testConnection() }
                )
                ArrowPreference(
                    title = "保存配置",
                    summary = "保存地址、账号、时间与备份内容，并重排定时",
                    enabled = !busy && !fullBusy,
                    onClick = {
                        if (!busy && !fullBusy && persist()) {
                            ToastUtil.show(context, CloudBackupPolicy.savedText())
                        }
                    }
                )
            }
            Spacer(Modifier.height(12.dp))

            SmallTitle(text = "本地整包")
            CardColumn {
                ArrowPreference(
                    title = "全量备份",
                    summary = "全部账号配置与设置打包到 Download 目录，卸载重装后可整包找回",
                    onClick = onClick@{
                        if (!fullBusy) {
                            if (busy) return@onClick
                            fullBusy = true
                            scope.launch {
                                // 打包整份配置目录并压缩写盘，放 IO 线程避免阻塞界面
                                val zip = withContext(Dispatchers.IO) {
                                    io.github.daqinshihuang.sesame.ui.FullBackup.backup(context)
                                }
                                fullBusy = false
                                ToastUtil.show(
                                    context,
                                    CloudBackupPolicy.fullBackupToast(zip?.name)
                                )
                            }
                        }
                    }
                )
                ArrowPreference(
                    title = "全量恢复",
                    summary = "用最近一次整包备份覆盖当前配置，随后自动重载",
                    onClick = { showFullRestore = true }
                )
            }
            if (showFullRestore) {
                ConfirmDialog(
                    title = "全量恢复",
                    text = "将用最近一次全量备份覆盖当前全部账号配置与设置，恢复后需要重载模块。确认继续？",
                    onConfirm = onConfirm@{
                        showFullRestore = false
                        if (!fullBusy) {
                            if (busy) return@onConfirm
                            fullBusy = true
                            scope.launch {
                                // 找最新备份、解压覆盖写盘与宿主推送全部下沉 IO，并校验推送结果
                                val outcome = withContext(Dispatchers.IO) {
                                    val zip = io.github.daqinshihuang.sesame.ui.FullBackup.latestBackup(context)
                                        ?: return@withContext FullBackupPolicy.noBackupText()
                                    val n = io.github.daqinshihuang.sesame.ui.FullBackup.restore(context, zip)
                                    if (n <= 0) return@withContext FullBackupPolicy.restoreFailedText()
                                    val pushed = try {
                                        HostBridge.pushConfigNow(context.applicationContext, null, true)
                                    } catch (_: Throwable) {
                                        false
                                    }
                                    FullBackupPolicy.restoreOutcome(n, pushed)
                                }
                                fullBusy = false
                                ToastUtil.show(context, outcome)
                            }
                        }
                    },
                    onDismiss = { showFullRestore = false }
                )
            }
            Spacer(Modifier.height(12.dp))

            SmallTitle(text = "最近备份")
            CardColumn {
                Column(Modifier.padding(16.dp)) {
                    Text(
                        text = lastResult,
                        color = MiuixTheme.colorScheme.onBackground
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun CloudBackupRestoreScreen(activity: MiuixCloudBackupActivity, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var reloadKey by remember { mutableStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var backups by remember { mutableStateOf<List<CloudBackupManager.RemoteBackup>>(emptyList()) }
    var selectedName by remember { mutableStateOf<String?>(null) }
    var inspecting by remember { mutableStateOf(false) }
    var previewError by remember { mutableStateOf<String?>(null) }
    var preview by remember { mutableStateOf<CloudBackupManager.BackupPreview?>(null) }
    var busy by remember { mutableStateOf(false) }
    var showConfirm by remember { mutableStateOf(false) }

    var selGlobal by remember { mutableStateOf(false) }
    var selAccount by remember { mutableStateOf(false) }
    var selBlacklist by remember { mutableStateOf(false) }
    var selWebdav by remember { mutableStateOf(false) }
    var selStatistics by remember { mutableStateOf(false) }
    var selTrend by remember { mutableStateOf(false) }
    var accountSelections by remember { mutableStateOf<Map<String, Boolean>>(emptyMap()) }
    var accountMappings by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var mappingPickerSource by remember { mutableStateOf<String?>(null) }
    var deleteTarget by remember { mutableStateOf<CloudBackupManager.RemoteBackup?>(null) }
    var localAccounts by remember { mutableStateOf<List<CloudBackupManager.AccountInfo>>(emptyList()) }

    LaunchedEffect(reloadKey) {
        loading = true
        error = null
        selectedName = null
        preview = null
        try {
            backups = withContext(Dispatchers.IO) { CloudBackupManager.listRemoteBackups(context) }
        } catch (t: Throwable) {
            backups = emptyList()
            error = t.message ?: t.javaClass.simpleName
        } finally {
            loading = false
        }
    }

    LaunchedEffect(selectedName) {
        val name = selectedName
        if (name == null) {
            preview = null
            previewError = null
            return@LaunchedEffect
        }
        inspecting = true
        previewError = null
        preview = null
        try {
            val (p, locals) = withContext(Dispatchers.IO) {
                CloudBackupManager.inspectRemoteBackup(context, name) to CloudBackupManager.listLocalAccounts()
            }
            localAccounts = locals
            preview = p
            val prefs = context.getSharedPreferences(RESTORE_PREFS, Context.MODE_PRIVATE)
            val hasSaved = prefs.getBoolean(KEY_RESTORE_HAS_SAVED, false)
            fun catChecked(category: String, defaultChecked: Boolean): Boolean {
                if (!p.categories.contains(category)) return false
                return if (hasSaved) prefs.getBoolean(KEY_CAT_PREFIX + category, defaultChecked) else defaultChecked
            }
            selGlobal = catChecked(CloudBackupManager.CAT_GLOBAL, true)
            selAccount = catChecked(CloudBackupManager.CAT_ACCOUNT, true)
            selBlacklist = catChecked(CloudBackupManager.CAT_BLACKLIST, true)
            // WebDAV 设置包含密码，没有保存记录时默认不勾选，避免误覆盖本机连接
            selWebdav = catChecked(CloudBackupManager.CAT_WEBDAV, false)
            selStatistics = catChecked(CloudBackupManager.CAT_STATISTICS, true)
            selTrend = catChecked(CloudBackupManager.CAT_TREND, true)
            val accountUids = orderedAccountUids(p)
            accountSelections = accountUids.associateWith { uid ->
                if (hasSaved && prefs.contains(KEY_ACC_SELECTED_PREFIX + uid)) {
                    prefs.getBoolean(KEY_ACC_SELECTED_PREFIX + uid, true)
                } else {
                    true
                }
            }
            // 云端仅 1 个账号且本机也只有 1 个账号时，默认用远端覆盖本机账号，省去每次手动选号
            val singleLocalUid = if (accountUids.size == 1 && locals.size == 1) locals[0].uid else null
            accountMappings = accountUids.associateWith { uid ->
                val savedTarget = if (hasSaved) prefs.getString(KEY_ACC_TARGET_PREFIX + uid, null) else null
                val savedValid = savedTarget != null
                        && (savedTarget == uid || locals.any { it.uid == savedTarget })
                when {
                    savedValid -> savedTarget!!
                    singleLocalUid != null && singleLocalUid != uid -> singleLocalUid
                    else -> uid
                }
            }
        } catch (t: Throwable) {
            previewError = t.message ?: t.javaClass.simpleName
        } finally {
            inspecting = false
        }
    }

    fun buildOptions(): CloudBackupManager.RestoreOptions? {
        val p = preview ?: return null
        val options = CloudBackupManager.RestoreOptions()
        options.globalConfig = selGlobal && p.categories.contains(CloudBackupManager.CAT_GLOBAL)
        options.accountConfig = selAccount && p.categories.contains(CloudBackupManager.CAT_ACCOUNT)
        val selectedUids = orderedAccountUids(p).filter { accountSelections[it] != false }.toSet()
        options.accountTargetMap = selectedUids.associateWith { accountMappings[it] ?: it }
        options.accountConfigUids = p.accountConfigUids.filter { it in selectedUids }.toSet()
        options.blacklist = selBlacklist && p.categories.contains(CloudBackupManager.CAT_BLACKLIST)
        options.blacklistUids = p.blacklistUids.filter { it in selectedUids }.toSet()
        options.hasDefaultBlacklistSelection = p.hasDefaultBlacklist && options.blacklist
        options.webdavSettings = selWebdav && p.categories.contains(CloudBackupManager.CAT_WEBDAV)
        options.statistics = selStatistics && p.categories.contains(CloudBackupManager.CAT_STATISTICS)
        options.statisticsUids = p.statisticsUids.filter { it in selectedUids }.toSet()
        options.trend = selTrend && p.categories.contains(CloudBackupManager.CAT_TREND)
        return options
    }

    fun selectionSummary(options: CloudBackupManager.RestoreOptions): List<String> {
        val p = preview ?: return emptyList()
        val items = ArrayList<String>()
        fun mappedNames(uids: Set<String>): String {
            val names = uids.map { sourceUid ->
                val targetUid = accountMappings[sourceUid] ?: sourceUid
                val sourceLabel = p.accounts[sourceUid] ?: sourceUid
                if (targetUid != sourceUid) {
                    val targetLabel = localAccounts.firstOrNull { it.uid == targetUid }?.label ?: targetUid
                    "$sourceLabel→$targetLabel"
                } else {
                    sourceLabel
                }
            }
            return if (names.size <= 3) names.joinToString("、") else "${names.size} 个账号"
        }
        if (options.globalConfig) items.add("全局配置")
        if (options.accountConfig) {
            val parts = ArrayList<String>()
            if (options.accountConfigUids.isNotEmpty()) parts.add(mappedNames(options.accountConfigUids))
            if (p.hasDefaultAccountConfig) parts.add("默认模板")
            items.add(if (parts.isEmpty()) "账号配置" else "账号配置（${parts.joinToString("、")}）")
        }
        if (options.blacklist) {
            val parts = ArrayList<String>()
            if (options.blacklistUids.isNotEmpty()) parts.add(mappedNames(options.blacklistUids))
            if (p.hasDefaultBlacklist) parts.add("默认模板")
            items.add(if (parts.isEmpty()) "黑名单列表" else "黑名单列表（${parts.joinToString("、")}）")
        }
        if (options.webdavSettings) items.add("WebDAV 设置")
        if (options.statistics) {
            items.add(if (options.statisticsUids.isEmpty()) "能量统计"
            else "能量统计（${mappedNames(options.statisticsUids)}）")
        }
        if (options.trend) items.add("趋势历史")
        return items
    }

    fun hasSelection(options: CloudBackupManager.RestoreOptions): Boolean {
        return options.globalConfig || options.webdavSettings || options.trend
                || (options.accountConfig && options.accountConfigUids.isNotEmpty())
                || (options.accountConfig && (preview?.hasDefaultAccountConfig == true))
                || (options.blacklist && (options.blacklistUids.isNotEmpty() || options.hasDefaultBlacklistSelection))
                || (options.statistics && options.statisticsUids.isNotEmpty())
    }

    Scaffold(
        topBar = { LogTopBar(title = "从云端还原", onBack = onBack) },
        containerColor = glassPageContainerColor()
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(top = 8.dp)
        ) {
            SmallTitle(text = "选择备份")
            CardColumn {
                if (loading) {
                    Column(Modifier.padding(16.dp)) {
                        Text("正在读取云端备份…", color = MiuixTheme.colorScheme.onBackground)
                    }
                } else if (error != null) {
                    Column(Modifier.padding(16.dp)) {
                        Text("读取失败：${error}", color = MiuixTheme.colorScheme.error)
                    }
                    ArrowPreference(
                        title = "重试",
                        summary = "重新读取远端备份列表",
                        enabled = !busy,
                        onClick = { reloadKey++ }
                    )
                } else if (backups.isEmpty()) {
                    Column(Modifier.padding(16.dp)) {
                        Text("远端目录没有备份文件", color = MiuixTheme.colorScheme.onBackground)
                    }
                    ArrowPreference(
                        title = "刷新",
                        enabled = !busy,
                        onClick = { reloadKey++ }
                    )
                } else {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                        Text(
                            text = "长按备份可确认删除",
                            fontSize = 12.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                        )
                    }
                    backups.forEach { backup ->
                        BackupListItem(
                            backup = backup,
                            selected = selectedName == backup.name,
                            enabled = !busy,
                            onClick = { if (!busy && !showConfirm) selectedName = backup.name },
                            onLongClick = { if (!busy && !showConfirm) deleteTarget = backup }
                        )
                    }
                    ArrowPreference(
                        title = "刷新列表",
                        enabled = !busy && !inspecting,
                        onClick = { reloadKey++ }
                    )
                }
            }
            Spacer(Modifier.height(12.dp))

            if (selectedName != null) {
                SmallTitle(text = "还原内容")
                CardColumn {
                    if (inspecting) {
                        Column(Modifier.padding(16.dp)) {
                            Text("正在读取备份内容…", color = MiuixTheme.colorScheme.onBackground)
                        }
                    } else if (previewError != null) {
                        Column(Modifier.padding(16.dp)) {
                            Text("解析失败：$previewError", color = MiuixTheme.colorScheme.error)
                        }
                    } else {
                        val p = preview
                        if (p != null) {
                            if (p.categories.contains(CloudBackupManager.CAT_GLOBAL)) {
                                CheckboxPreference(
                                    title = "全局配置",
                                    summary = "appConfig、全局配置覆盖层、公共配置与账号序号",
                                    checked = selGlobal,
                                    enabled = !busy,
                                    onCheckedChange = { selGlobal = it }
                                )
                            }
                            if (p.categories.contains(CloudBackupManager.CAT_ACCOUNT)) {
                                CheckboxPreference(
                                    title = "账号配置",
                                    summary = buildString {
                                        if (p.hasDefaultAccountConfig) append("含默认模板")
                                        if (p.accountConfigUids.isNotEmpty()) {
                                            if (isNotEmpty()) append(" · ")
                                            append("${p.accountConfigUids.size} 个账号")
                                        }
                                    }.ifEmpty { null },
                                    checked = selAccount,
                                    enabled = !busy,
                                    onCheckedChange = { selAccount = it }
                                )
                            }
                            if (p.categories.contains(CloudBackupManager.CAT_BLACKLIST)) {
                                CheckboxPreference(
                                    title = "黑名单列表",
                                    summary = buildString {
                                        if (p.hasDefaultBlacklist) append("含默认模板")
                                        if (p.blacklistUids.isNotEmpty()) {
                                            if (isNotEmpty()) append(" · ")
                                            append("${p.blacklistUids.size} 个账号")
                                        }
                                    }.ifEmpty { "各账号配置中的「黑名单列表」勾选项" },
                                    checked = selBlacklist,
                                    enabled = !busy,
                                    onCheckedChange = { selBlacklist = it }
                                )
                            }
                            if (p.categories.contains(CloudBackupManager.CAT_WEBDAV)) {
                                CheckboxPreference(
                                    title = "WebDAV 设置",
                                    summary = "勾选后将覆盖本机地址、账号、密码、远端目录、设备名与备份设置",
                                    checked = selWebdav,
                                    enabled = !busy,
                                    onCheckedChange = { selWebdav = it }
                                )
                            }
                            if (p.categories.contains(CloudBackupManager.CAT_STATISTICS)) {
                                CheckboxPreference(
                                    title = "能量统计",
                                    summary = if (p.statisticsUids.isNotEmpty()) "${p.statisticsUids.size} 个账号" else null,
                                    checked = selStatistics,
                                    enabled = !busy,
                                    onCheckedChange = { selStatistics = it }
                                )
                            }
                            if (p.categories.contains(CloudBackupManager.CAT_TREND)) {
                                CheckboxPreference(
                                    title = "趋势历史",
                                    summary = "写回 history/<账号>/<日期>.json",
                                    checked = selTrend,
                                    enabled = !busy,
                                    onCheckedChange = { selTrend = it }
                                )
                            }
                        }
                    }
                }
                val previewAccounts = preview
                if (previewAccounts != null && !inspecting && previewError == null) {
                    val uids = orderedAccountUids(previewAccounts)
                    if (uids.isNotEmpty()) {
                        SmallTitle(text = "还原账号")
                        CardColumn {
                            uids.forEach { sourceUid ->
                                val sourceLabel = previewAccounts.accounts[sourceUid] ?: sourceUid
                                val targetUid = accountMappings[sourceUid] ?: sourceUid
                                val selected = accountSelections[sourceUid] != false
                                CheckboxPreference(
                                    title = "$sourceLabel（$sourceUid）",
                                    checked = selected,
                                    enabled = !busy,
                                    onCheckedChange = { checked ->
                                        accountSelections = accountSelections + (sourceUid to checked)
                                    }
                                )
                                val canPickTarget = localAccounts.size > 1
                                        || localAccounts.none { it.uid == sourceUid }
                                if (selected && canPickTarget) {
                                    val targetLabel = localAccounts.firstOrNull { it.uid == targetUid }?.label
                                            ?: previewAccounts.accounts[sourceUid] ?: sourceUid
                                    val targetDesc = if (targetUid == sourceUid) {
                                        if (localAccounts.any { it.uid == targetUid }) {
                                            "本机同账号：$targetLabel（$targetUid）"
                                        } else {
                                            "按备份原账号创建：$targetLabel（$targetUid）"
                                        }
                                    } else {
                                        "替换本机账号：$targetLabel（$targetUid）"
                                    }
                                    ArrowPreference(
                                        title = "还原到",
                                        summary = targetDesc,
                                        enabled = !busy,
                                        onClick = { if (!busy) mappingPickerSource = sourceUid }
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                    }
                }

                val options = buildOptions()
                val hasAny = options != null && hasSelection(options)
                CardColumn {
                    ArrowPreference(
                        title = if (busy) "正在还原…" else "还原选中内容",
                        summary = "将覆盖本机所选分类，还原前自动备份本机当前配置",
                        enabled = !busy && !inspecting && hasAny,
                        onClick = { if (!busy && !inspecting && hasAny) showConfirm = true }
                    )
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    if (showConfirm) {
        val options = buildOptions()
        val items = if (options != null) selectionSummary(options) else emptyList()
        ConfirmDialog(
            title = "确认还原",
            text = "将还原以下内容：\n" + items.joinToString("、") +
                    "\n\n将覆盖本机对应配置，还原前会自动备份本机当前配置。建议在任务未运行时操作。",
            confirmText = "确认还原",
            onConfirm = {
                showConfirm = false
                val name = selectedName
                val p = preview
                val opts = buildOptions()
                if (name == null || p == null || opts == null) {
                    return@ConfirmDialog
                }
                // 还原成功后记住本次实际生效的分类勾选、账号勾选与「还原到」映射
                val restoreCategories = p.categories.toSet()
                val catSelections = mapOf(
                    CloudBackupManager.CAT_GLOBAL to selGlobal,
                    CloudBackupManager.CAT_ACCOUNT to selAccount,
                    CloudBackupManager.CAT_BLACKLIST to selBlacklist,
                    CloudBackupManager.CAT_WEBDAV to selWebdav,
                    CloudBackupManager.CAT_STATISTICS to selStatistics,
                    CloudBackupManager.CAT_TREND to selTrend
                )
                val restoreUids = orderedAccountUids(p)
                val selectionState = restoreUids.associateWith { accountSelections[it] != false }
                val mappingState = restoreUids.associateWith { accountMappings[it] ?: it }
                busy = true
                scope.launch {
                    val result = withContext(Dispatchers.IO) {
                        val restored = CloudBackupManager.restoreRemote(context, name, opts)
                        if (restored.success) {
                            saveRestorePrefs(
                                context, restoreCategories, catSelections, selectionState, mappingState
                            )
                        }
                        restored
                    }
                    // 通知宿主重载放后台线程：宿主未运行时 awaitPair 可能等 10 秒，不能卡住还原按钮
                    if (result.success) {
                        val appContext = context.applicationContext
                        Thread({
                            val pushed = try {
                                HostBridge.pushConfigNow(appContext, null, true)
                            } catch (_: Throwable) {
                                false
                            }
                            // 用 applicationContext 提示，页面返回后也能反馈推送失败；后台线程不能直接弹 Toast
                            if (!pushed) {
                                Handler(Looper.getMainLooper()).post {
                                    ToastUtil.show(appContext, FullBackupPolicy.remoteRestorePushFailedText())
                                }
                            }
                        }, "Sesame-CloudRestorePush").start()
                    }
                    busy = false
                    ToastUtil.show(context, result.message)
                    if (result.success && !result.partial) {
                        onBack()
                    }
                }
            },
            onDismiss = { showConfirm = false }
        )
    }

    val pickerSource = mappingPickerSource
    val pickerPreview = preview
    if (pickerSource != null && pickerPreview != null) {
        Dialog(onDismissRequest = { mappingPickerSource = null }) {
            GlassDialogCard(contentPadding = PaddingValues(18.dp)) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("选择还原到的本机账号", color = MiuixTheme.colorScheme.onBackground)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "备份账号：${pickerPreview.accounts[pickerSource] ?: pickerSource}（$pickerSource）",
                        fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                    Spacer(Modifier.height(8.dp))
                    val currentTarget = accountMappings[pickerSource] ?: pickerSource
                    if (localAccounts.none { it.uid == pickerSource }) {
                        RadioButtonPreference(
                            title = "按备份原账号还原",
                            summary = "写入账号 $pickerSource",
                            selected = currentTarget == pickerSource,
                            enabled = !busy,
                            onClick = {
                                accountMappings = accountMappings + (pickerSource to pickerSource)
                                mappingPickerSource = null
                            }
                        )
                    }
                    localAccounts.forEach { local ->
                        RadioButtonPreference(
                            title = "${local.label}（${local.uid}）",
                            summary = if (local.uid == pickerSource) "本机同账号" else "将覆盖此账号的配置",
                            selected = currentTarget == local.uid,
                            enabled = !busy,
                            onClick = {
                                accountMappings = accountMappings + (pickerSource to local.uid)
                                mappingPickerSource = null
                            }
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        GlassPillButton(text = "取消", onClick = { mappingPickerSource = null })
                    }
                }
            }
        }
    }

    val toDelete = deleteTarget
    if (toDelete != null) {
        ConfirmDialog(
            title = "删除云端备份",
            text = "确认删除云端备份？\n${toDelete.name}\n删除后无法恢复。",
            confirmText = "确认删除",
            onConfirm = onConfirm@{
                deleteTarget = null
                if (busy || showConfirm) return@onConfirm
                busy = true
                scope.launch {
                    val result = withContext(Dispatchers.IO) {
                        CloudBackupManager.deleteRemoteBackup(context, toDelete.name)
                    }
                    busy = false
                    ToastUtil.show(context, result.message)
                    if (result.success) {
                        if (selectedName == toDelete.name) {
                            selectedName = null
                        }
                        reloadKey++
                    }
                }
            },
            onDismiss = { deleteTarget = null }
        )
    }
}

@Composable
private fun BackupListItem(
    backup: CloudBackupManager.RemoteBackup,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val deviceLabel = backup.deviceName.ifBlank { "未备注" }
    val timeLabel = formatBackupTime(backup)
    val sizeLabel = formatBackupSize(backup.size)
    val summary = buildString {
        if (timeLabel.isNotEmpty()) append(timeLabel)
        if (sizeLabel.isNotEmpty()) {
            if (isNotEmpty()) append(" · ")
            append(sizeLabel)
        }
        if (isNotEmpty()) append(" · ")
        append(deviceLabel)
        append(if (backup.manual) " · 手动" else " · 自动")
    }
    Row(
        Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.45f)
            .pointerInput(backup.name, enabled) {
                detectTapGestures(
                    onTap = { if (enabled) onClick() },
                    onLongPress = { if (enabled) onLongClick() }
                )
            }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val ringColor = if (selected) MiuixTheme.colorScheme.primary
        else MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.5f)
        Box(
            Modifier
                .width(20.dp)
                .height(20.dp)
                .border(2.dp, ringColor, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            if (selected) {
                Box(
                    Modifier
                        .width(10.dp)
                        .height(10.dp)
                        .background(MiuixTheme.colorScheme.primary, CircleShape)
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(backup.name, color = MiuixTheme.colorScheme.onBackground, fontSize = 15.sp)
            Spacer(Modifier.height(2.dp))
            Text(summary, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 13.sp)
        }
    }
}

/** 还原内容里涉及的全部账号（账号配置 / 黑名单 / 能量统计的并集，顺序稳定去重） */
private fun orderedAccountUids(preview: CloudBackupManager.BackupPreview): List<String> {
    val uids = LinkedHashSet<String>()
    uids.addAll(preview.accountConfigUids)
    uids.addAll(preview.blacklistUids)
    uids.addAll(preview.statisticsUids)
    return uids.toList()
}

private fun formatBackupTime(backup: CloudBackupManager.RemoteBackup): String {
    if (backup.lastModified <= 0L) {
        return ""
    }
    return SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(backup.lastModified))
}

private fun formatBackupSize(bytes: Long): String {
    if (bytes <= 0L) {
        return ""
    }
    if (bytes < 1024) {
        return "$bytes B"
    }
    if (bytes < 1024 * 1024) {
        return String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0)
    }
    return String.format(Locale.ROOT, "%.1f MB", bytes / 1024.0 / 1024.0)
}

/** 云端备份页文本输入快照：用于判断是否有未保存修改 */
private data class CloudBackupDraft(
    val url: String,
    val username: String,
    val password: String,
    val remoteDir: String,
    val dailyTime: String,
    val deviceName: String,
    val keepCount: String
)

/** 云端还原页本机界面偏好（仅本机保存，不进 AppConfig 与备份包） */
private const val RESTORE_PREFS = "sesame_cloud_restore_state"
private const val KEY_RESTORE_HAS_SAVED = "has_saved"
private const val KEY_CAT_PREFIX = "cat:"
private const val KEY_ACC_SELECTED_PREFIX = "account_selected:"
private const val KEY_ACC_TARGET_PREFIX = "account_target:"

/** 还原成功后保存本次实际生效的分类勾选、账号勾选与「还原到」映射 */
private fun saveRestorePrefs(
    context: Context,
    categories: Set<String>,
    catSelections: Map<String, Boolean>,
    accountSelections: Map<String, Boolean>,
    accountMappings: Map<String, String>
) {
    val editor = context.getSharedPreferences(RESTORE_PREFS, Context.MODE_PRIVATE).edit()
    editor.putBoolean(KEY_RESTORE_HAS_SAVED, true)
    for ((category, checked) in catSelections) {
        if (categories.contains(category)) {
            editor.putBoolean(KEY_CAT_PREFIX + category, checked)
        }
    }
    for ((uid, selected) in accountSelections) {
        editor.putBoolean(KEY_ACC_SELECTED_PREFIX + uid, selected)
        val target = accountMappings[uid]
        if (target != null) {
            editor.putString(KEY_ACC_TARGET_PREFIX + uid, target)
        }
    }
    editor.apply()
}

/** 最近一次备份结果：时间 + 成功/失败 + 描述；没有记录时给出提示文案 */
private fun lastResultText(): String {
    val config = AppConfig.INSTANCE
    val at = config.cloudBackupLastAt ?: 0L
    val message = config.cloudBackupLastMessage ?: ""
    if (!CloudBackupPolicy.hasRecord(at, message)) {
        return CloudBackupPolicy.emptyRecordText()
    }
    val time = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(at))
    return CloudBackupPolicy.formatRecord(time, message)
}
