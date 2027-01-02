package io.github.daqinshihuang.sesame.ui.miuix

import android.content.Context
import android.content.Intent
import android.app.TimePickerDialog
import io.github.daqinshihuang.sesame.ui.HostBridge
import android.os.Bundle
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import io.github.daqinshihuang.sesame.data.AccountSwitchConfig
import io.github.daqinshihuang.sesame.data.ConfigPreload
import io.github.daqinshihuang.sesame.data.ConfigV2
import io.github.daqinshihuang.sesame.data.config.ConfigSearchIndex
import io.github.daqinshihuang.sesame.ui.settings.SettingSearchPolicy
import io.github.daqinshihuang.sesame.ui.settings.SettingTimeCodec
import io.github.daqinshihuang.sesame.ui.settings.TimeSlotPolicy
import io.github.daqinshihuang.sesame.data.GlobalConfigField
import io.github.daqinshihuang.sesame.data.ViewAppInfo
import io.github.daqinshihuang.sesame.data.Model
import io.github.daqinshihuang.sesame.data.ModelField
import io.github.daqinshihuang.sesame.data.ModelGroup
import io.github.daqinshihuang.sesame.data.modelFieldExt.ChoiceModelField
import io.github.daqinshihuang.sesame.data.modelFieldExt.EmptyModelField
import io.github.daqinshihuang.sesame.data.modelFieldExt.IntegerModelField
import io.github.daqinshihuang.sesame.data.modelFieldExt.RiskThrottleModelField
import io.github.daqinshihuang.sesame.data.modelFieldExt.SelectAndCountModelField
import io.github.daqinshihuang.sesame.data.modelFieldExt.SelectAndCountOneModelField
import io.github.daqinshihuang.sesame.data.modelFieldExt.SelectModelField
import io.github.daqinshihuang.sesame.data.modelFieldExt.SelectOneModelField
import io.github.daqinshihuang.sesame.entity.IdAndName
import io.github.daqinshihuang.sesame.entity.KVNode
import io.github.daqinshihuang.sesame.entity.UserEntity
import io.github.daqinshihuang.sesame.util.FileUtil
import io.github.daqinshihuang.sesame.util.JsonUtil
import io.github.daqinshihuang.sesame.util.Log
import io.github.daqinshihuang.sesame.util.StringUtil
import io.github.daqinshihuang.sesame.util.ToastUtil
import io.github.daqinshihuang.sesame.util.idMap.UserIdMap
import io.github.daqinshihuang.sesame.ui.settings.ConfigDeletePolicy
import io.github.daqinshihuang.sesame.ui.settings.AccountOrderPolicy
import io.github.daqinshihuang.sesame.ui.settings.AccountSwitchPolicy
import io.github.daqinshihuang.sesame.ui.settings.ConfigLoadPolicy
import io.github.daqinshihuang.sesame.ui.settings.GlobalModeSwitchPolicy
import io.github.daqinshihuang.sesame.ui.settings.HostDeliveryPolicy
import io.github.daqinshihuang.sesame.ui.settings.ImportExportPolicy
import io.github.daqinshihuang.sesame.ui.settings.ImportSummaryPolicy
import io.github.daqinshihuang.sesame.ui.settings.SettingActionGate
import io.github.daqinshihuang.sesame.ui.settings.SettingExitPolicy
import io.github.daqinshihuang.sesame.ui.settings.SettingExportNaming
import io.github.daqinshihuang.sesame.ui.settings.SettingImportPolicy
import io.github.daqinshihuang.sesame.ui.settings.UiTaskGuardPolicy
import io.github.daqinshihuang.sesame.ui.settings.SettingMetrics
import io.github.daqinshihuang.sesame.ui.settings.SettingSavePolicy
import io.github.daqinshihuang.sesame.ui.settings.FieldActionPolicy
import io.github.daqinshihuang.sesame.ui.settings.IntegerFieldPolicy
import io.github.daqinshihuang.sesame.ui.settings.ReadTextPolicy
import io.github.daqinshihuang.sesame.ui.settings.NativeTabPolicy
import io.github.daqinshihuang.sesame.ui.settings.SearchResultPolicy
import io.github.daqinshihuang.sesame.ui.settings.TimeFieldPolicy
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.Calendar
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.TextFieldDefaults
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.CheckboxPreference
import top.yukonga.miuix.kmp.preference.RadioButtonPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

class MiuixSettingsActivity : MiuixBaseActivity() {

    companion object {
        const val EXTRA_USER_ID = "userId"
    }

    private var userId: String? = null

    /** 后台加载完成标记：置 true 触发界面重组（主线程先出加载态，避免进页面卡顿） */
    internal var configLoaded by mutableStateOf(false)
    internal var accountHeader: Pair<String, String>? = null
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        userId = intent.getStringExtra(EXTRA_USER_ID)
        // 系统返回键与顶栏返回统一走 saveAndFinish：保存失败不退出，避免改动无声丢失
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                saveAndFinish()
            }
        })
        setAppContent {
            SettingsContent(this, userId)
        }
        // 模型构建 + 约 47 个 IdMap 加载 + 整份 ConfigV2 读取/比较放后台线程；模型已初始化时直接复用
        Thread({
            var ok = true
            try {
                Model.ensureInitAllModel()
                ConfigPreload.prepare(userId)
                val uid = userId
                if (!uid.isNullOrBlank() && !ConfigV2.isGlobalPage(uid)) {
                    val self = UserIdMap.peekSelf(uid)
                    val saved = io.github.daqinshihuang.sesame.data.AccountSwitchConfig
                        .getAccountSwitchAccounts().firstOrNull { it.uid == uid }
                    accountHeader = NativeTabPolicy.displayLabel(self?.nickName, saved?.name, uid) to
                        NativeTabPolicy.maskedLogin(saved?.loginId, self?.account)
                }
            } catch (t: Throwable) {
                ok = false
                Log.printStackTrace(t)
            }
            runOnUiThread {
                if (!UiTaskGuardPolicy.shouldDeliverUi(taskAlive, isFinishing, isDestroyed)) return@runOnUiThread
                configLoaded = true
                if (!ok) ToastUtil.show(this, ConfigLoadPolicy.loadFailedText())
            }
        }, "Sesame-ConfigLoad").start()
    }

    override fun onPause() {
        super.onPause()
        // 旋转、切后台、被系统回收时也先静默落盘（正常退出走 saveAndFinish，不会重复保存）
        saveQuietly()
    }

    /** 后台任务回调的生命周期守卫：页面销毁后不再投递 Toast / 重组 / launcher，但仍须释放全局动作门。 */
    @Volatile
    internal var taskAlive = true

    override fun onDestroy() {
        taskAlive = false
        super.onDestroy()
    }

    /** 静默保存：不弹提示，不通知宿主（宿主通知统一在 saveAndFinish 的成功分支里发） */
    private fun saveQuietly() {
        // 后台加载没完成时内存里没有本页改动，此时写盘会和加载线程抢同一份配置
        if (!configLoaded) return
        if (!SettingSavePolicy.quietSaveAllowed(isFinishing, ConfigV2.hasFieldChanges())) return
        if (SettingActionGate.isBusy()) return
        try {
            if (!ConfigV2.save(userId, true)) {
                Log.error("MiuixSettings", "静默保存失败，改动尚未落盘")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(t)
        }
    }

    /** 顶部返回按钮与系统返回统一入口：保存成功才退出，失败留在本页允许重试。 */
    fun saveAndFinish() {
        if (SettingActionGate.isBusy()) {
            ToastUtil.show(this, SettingExitPolicy.busyMessage())
            return
        }
        if (SettingSavePolicy.canLeave(save())) finish()
    }

    /**
     * 统一落盘入口（二级/三级/四级同款）：无改动直接短路，有改动走 force=true，
     * 免掉 save() 内部的全量序列化比较。
     * <p>写盘失败必须出声，否则改动无声消失；返回值决定能否退出/执行。
     */
    fun save(): SettingSavePolicy.Result {
        if (!ConfigV2.hasFieldChanges()) return SettingSavePolicy.Result.NO_CHANGES
        if (!SettingActionGate.tryEnter(SettingActionGate.Action.SAVE)) {
            ToastUtil.show(this, SettingSavePolicy.busyText())
            return SettingSavePolicy.Result.BUSY
        }
        try {
            return if (ConfigV2.save(userId, true)) {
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

    internal fun sendRestartIfNeeded(): Boolean {
        if (StringUtil.isEmpty(userId)) {
            return false
        }
        // 全局配置页没有对应账号：只让宿主重载当前账号配置（全局模式会重新叠加覆盖层）
        val sent = if (ConfigV2.isGlobalPage(userId)) {
            HostBridge.send(this, "reloadConfig", null, null, false)
        } else {
            HostBridge.send(this, "restart", userId, null, false)
        }
        if (!HostDeliveryPolicy.isDelivered(sent)) {
            ToastUtil.show(this, HostDeliveryPolicy.unpairedHint())
        }
        return sent
    }

    /** 打开搜索命中：选择型进四级编辑页，其余进三级页并把字段名当搜索词带过去 */
    internal fun openFieldHit(hit: FieldHit) {
        if (hit.field.type in SELECTION_FIELD_TYPES) {
            startActivity(
                Intent(this, MiuixSelectionEditActivity::class.java).apply {
                    putExtra(MiuixSelectionEditActivity.EXTRA_USER_ID, userId)
                    putExtra(MiuixSelectionEditActivity.EXTRA_GROUP_CODE, hit.groupCode)
                    putExtra(MiuixSelectionEditActivity.EXTRA_FIELD_CODE, hit.field.code)
                    putExtra(MiuixSelectionEditActivity.EXTRA_MODEL_CODE, hit.modelCode)
                }
            )
        } else {
            startActivity(
                Intent(this, MiuixGroupFieldsActivity::class.java).apply {
                    putExtra(MiuixGroupFieldsActivity.EXTRA_USER_ID, userId)
                    putExtra(MiuixGroupFieldsActivity.EXTRA_GROUP_CODE, hit.groupCode)
                    putExtra(MiuixGroupFieldsActivity.EXTRA_SEARCH_QUERY, hit.field.name ?: hit.field.code)
                    // 三级页据此滚动定位并自动展开目标字段
                    putExtra(MiuixGroupFieldsActivity.EXTRA_FOCUS_FIELD, hit.field.code)
                }
            )
        }
    }
}

private val TIME_WINDOW_CODES = setOf("accountSwitchLockWindow", "allowRunTime", "runTimeWindow")
/** 导出序号 key 按天一个，保留最近若干个历史日期即可，避免 SharedPreferences 无限增长 */
private const val EXPORT_SEQUENCE_RETENTION = 5

private fun showTimeRangePicker(
    context: Context,
    start: String,
    end: String,
    onPicked: (String) -> Unit
) {
    showTimePicker(context, start) { pickedStart ->
        showTimePicker(context, end) { pickedEnd ->
            onPicked("$pickedStart-$pickedEnd")
        }
    }
}

private fun showTimePicker(context: Context, initial: String, onPicked: (String) -> Unit) {
    val now = Calendar.getInstance()
    val fallback = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
    if (initial.isNotEmpty() && !SettingTimeCodec.isValid(initial)) {
        SettingMetrics.onTimeFallback()
    }
    val parsed = SettingTimeCodec.parseMinutes(initial, fallback)
    TimePickerDialog(context, { _, pickedHour, pickedMinute ->
        onPicked(SettingTimeCodec.format(pickedHour * 60 + pickedMinute))
    }, parsed / 60, parsed % 60, true).show()
}

@Composable
private fun TimeListEditor(
    times: List<String>,
    onChange: (List<String>) -> Unit
) {
    val context = LocalContext.current
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        times.forEachIndexed { index, time ->
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = TimeFieldPolicy.formatTime(time),
                    modifier = Modifier.weight(1f),
                    color = MiuixTheme.colorScheme.onBackground
                )
                TextButton(text = "修改", onClick = {
                    // 时间段连续打开起止两个时间盘，单个时间点仍只打开一次。
                    if (TimeFieldPolicy.looksLikeTimeRange(time)) {
                        val separator = time.indexOf('-')
                        showTimeRangePicker(
                            context, time.substring(0, separator), time.substring(separator + 1)
                        ) { picked ->
                            val updated = TimeFieldPolicy.replaceAt(times, index, picked)
                            if (updated !== times) onChange(updated)
                        }
                    } else {
                        showTimePicker(context, time) { picked ->
                            val updated = TimeFieldPolicy.replaceAt(times, index, picked)
                            if (updated !== times) onChange(updated)
                        }
                    }
                })
                TextButton(text = "删除", onClick = {
                    onChange(TimeSlotPolicy.removeAt(times, index))
                })
            }
        }
        TextButton(text = "添加时间", onClick = {
            showTimePicker(context, times.lastOrNull().orEmpty()) { picked ->
                val updated = TimeSlotPolicy.add(times, picked, TimeSlotPolicy.MAX_SLOTS)
                if (updated !== times) {
                    onChange(updated)
                } else if (picked in times) {
                    ToastUtil.show(context, "该时间已存在")
                } else {
                    SettingMetrics.onTimeSlotRejected()
                    ToastUtil.show(context, "最多添加 ${TimeSlotPolicy.MAX_SLOTS} 个时间点")
                }
            }
        })
    }
}

@Composable
private fun TimeWindowEditor(
    context: Context,
    start: String,
    end: String,
    onChange: (String, String) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        TextButton(text = "开始时间：${start.ifBlank { "请选择" }}", onClick = {
            showTimePicker(context, start) { picked -> onChange(picked, end) }
        })
        TextButton(text = "结束时间：${end.ifBlank { "请选择" }}", onClick = {
            showTimePicker(context, end) { picked -> onChange(start, picked) }
        })
    }
}

/** 导出文件名：用户名v版本号.MMdd[-当日递增序号]-[用户ID]-config_v2.json */
private fun configExportFileName(context: Context, userId: String?): String {
    val user = userId?.let { uid ->
        UserIdMap.get(uid) ?: try {
            val body = FileUtil.readFromFile(FileUtil.getSelfIdFile(uid))
            if (body.isEmpty()) null
            else JsonUtil.parseObject(body, UserEntity.UserDto::class.java)?.toEntity()
        } catch (t: Throwable) {
            Log.printStackTrace(t)
            null
        }
    }
    val rawName = user?.showName?.takeIf { it.isNotBlank() }
        ?: user?.account?.takeIf { it.isNotBlank() }
        ?: "默认"
    val date = SimpleDateFormat("MMdd", Locale.ROOT).format(Date())
    // 同一天导出多项配置时，从第二份起在日期后添加 -1、-2…，避免重名且保留时间顺序。
    val prefs = context.getSharedPreferences("config_export_names", Context.MODE_PRIVATE)
    val sequenceKey = "sequence_$date"
    val sequence = prefs.getInt(sequenceKey, 0)
    val editor = prefs.edit().putInt(sequenceKey, sequence + 1)
    // 每天一个 key 只增不减：顺手清掉保留窗口之外的历史序号 key
    SettingExportNaming.staleSequenceKeys(prefs.all.keys, sequenceKey, EXPORT_SEQUENCE_RETENTION)
        .forEach { editor.remove(it) }
    editor.apply()
    return SettingExportNaming.fileName(rawName, ViewAppInfo.getAppVersion(), date, sequence, userId ?: "默认")
}

@Composable
fun SettingsContent(activity: MiuixSettingsActivity, userId: String?) {
    val context = LocalContext.current
    if (!activity.configLoaded) {
        // 配置还在后台加载：先出加载态，避免读到空模型时列表空白、点了没反应
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            SmallTitle(text = ConfigLoadPolicy.loadingText())
        }
        return
    }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var showExportDialog by remember { mutableStateOf(false) }
    var showImportDialog by remember { mutableStateOf(false) }
    var showRestoreDialog by remember { mutableStateOf(false) }
    // 导出前由弹窗决定是否带上任务黑名单；默认带上，保持与以前一致的行为
    var exportWithBlackList by remember { mutableStateOf(true) }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        if (ImportExportPolicy.shouldRollbackSequence(uri != null)) {
            // 用户取消系统选择器：归还刚才预占的当日序号，避免序号空跳
            val date = SimpleDateFormat("MMdd", Locale.ROOT).format(Date())
            val prefs = context.getSharedPreferences("config_export_names", Context.MODE_PRIVATE)
            val key = "sequence_$date"
            prefs.edit().putInt(key, ImportExportPolicy.rollbackSequence(prefs.getInt(key, 0))).apply()
        }
        if (uri != null) {
            if (!SettingActionGate.tryEnter(SettingActionGate.Action.EXPORT)) {
                ToastUtil.show(context, "正在处理，请稍候")
            } else {
                val file = ConfigPreload.getConfigFile(userId)
                val withBlackList = exportWithBlackList
                val appContext = context.applicationContext
                Thread({
                    var failed: Throwable? = null
                    try {
                        var text = file.readText()
                        if (!withBlackList) {
                            text = ConfigV2.withoutTaskBlackList(text)
                        }
                        val os = appContext.contentResolver.openOutputStream(uri)
                            ?: throw IllegalStateException("open output failed")
                        os.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                    } catch (t: Throwable) {
                        failed = t
                        Log.printStackTrace(t)
                    }
                    activity.runOnUiThread {
                        try {
                            if (!UiTaskGuardPolicy.shouldDeliverUi(
                                activity.taskAlive, activity.isFinishing, activity.isDestroyed
                            )) return@runOnUiThread
                            if (failed == null) {
                                SettingMetrics.onExportDone()
                                ToastUtil.show(
                                    appContext,
                                    if (withBlackList) "导出成功（含任务黑名单）" else "导出成功（不含任务黑名单）"
                                )
                            } else {
                                SettingMetrics.onExportFailed()
                                ToastUtil.show(appContext, UiTaskGuardPolicy.exportFailedText())
                            }
                        } finally {
                            SettingActionGate.exit(SettingActionGate.Action.EXPORT)
                        }
                    }
                }, "Sesame-Export").start()
            }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            if (!SettingActionGate.tryEnter(SettingActionGate.Action.IMPORT)) {
                ToastUtil.show(context, "正在处理，请稍候")
            } else {
                val file = ConfigPreload.getConfigFile(userId)
                val appContext = context.applicationContext
                val targetUserId = userId
                Thread({
                    var written = false
                    var importSummary = ""
                    try {
                        // 限长读取 + 顶层键快速预检都在后台线程完成，避免误选大文件在主线程读入/解析
                        val text = appContext.contentResolver.openInputStream(uri)?.use { input ->
                            SettingImportPolicy.readLimited(
                                input.reader(Charsets.UTF_8),
                                SettingImportPolicy.DEFAULT_MAX_CHARS
                            )
                        } ?: throw IllegalArgumentException("empty config")
                        val status = SettingImportPolicy.check(text)
                        if (status != SettingImportPolicy.Status.OK) {
                            throw IllegalArgumentException("invalid config: " + status)
                        }
                        val node = JsonUtil.toNode(text) as? com.fasterxml.jackson.databind.JsonNode
                        if (node?.has("modelFieldsMap") != true) throw IllegalArgumentException("not a config_v2 json")
                        // 字段级预检：统计模型与字段数量（modelFieldsMap 下每个模型节点直接是 字段编码→值）
                        val modelNodes = node.get("modelFieldsMap")
                        var modelCount = 0
                        var fieldCount = 0
                        modelNodes?.fields()?.forEach { (_, modelNode) ->
                            modelCount++
                            fieldCount += modelNode.size()
                        }
                        if (ImportSummaryPolicy.shouldReject(modelCount, fieldCount)) {
                            throw IllegalArgumentException(ImportSummaryPolicy.emptyRejectText())
                        }
                        importSummary = ImportSummaryPolicy.summary(modelCount, fieldCount)
                        // 覆盖前先备份现有配置：即时快照与每日滚动备份各自独立
                        FileUtil.backupConfigV2BeforeWrite(targetUserId ?: "")
                        FileUtil.backupConfigV2WithRolling(if (StringUtil.isEmpty(targetUserId)) "默认" else targetUserId!!)
                        if (!FileUtil.write2File(text, file)) throw IllegalStateException("write config failed")
                        written = true
                    } catch (t: Throwable) {
                        Log.printStackTrace(t)
                        SettingMetrics.onImportRejected()
                    }
                    activity.runOnUiThread {
                        if (!UiTaskGuardPolicy.shouldDeliverUi(
                            activity.taskAlive, activity.isFinishing, activity.isDestroyed
                        )) {
                            SettingActionGate.exit(SettingActionGate.Action.IMPORT)
                            return@runOnUiThread
                        }
                        if (!written) {
                            SettingActionGate.exit(SettingActionGate.Action.IMPORT)
                            ToastUtil.show(context, UiTaskGuardPolicy.importFailedText())
                        } else {
                            // 重建模型期间先切回加载态：界面不能继续读正在被销毁/重建的模型实例
                            activity.configLoaded = false
                            // 重载整份配置同样费时（模型重建 + IdMap + 全量比较），放到后台线程，完成后再回 UI
                            Thread({
                                var reloaded = true
                                try {
                                    Model.initAllModel()
                                    ConfigPreload.prepare(targetUserId)
                                } catch (t: Throwable) {
                                    reloaded = false
                                    Log.printStackTrace(t)
                                }
                                activity.runOnUiThread {
                                    activity.configLoaded = true
                                    if (!UiTaskGuardPolicy.shouldDeliverUi(
                                        activity.taskAlive, activity.isFinishing, activity.isDestroyed
                                    )) {
                                        SettingActionGate.exit(SettingActionGate.Action.IMPORT)
                                        return@runOnUiThread
                                    }
                                    if (!reloaded) {
                                        SettingActionGate.exit(SettingActionGate.Action.IMPORT)
                                        ToastUtil.show(context, UiTaskGuardPolicy.importReloadFailedText())
                                    } else {
                                        SettingMetrics.onImportAccepted()
                                        // 两个进程的可用主目录可能不同，先把整包推给宿主；宿主写入完成后会按本次
                                        // 导入请求重载并执行，不再要求用户回首页重进，也不会抢在落盘前读取旧配置。
                                        Thread({
                                            var pushed = false
                                            try {
                                                val execute = !StringUtil.isEmpty(targetUserId)
                                                pushed = HostBridge.pushConfigNow(appContext, targetUserId, execute)
                                            } catch (t: Throwable) {
                                                Log.printStackTrace(t)
                                            }
                                            val result = pushed
                                            activity.runOnUiThread {
                                                // 无论页面是否存活都要释放全局动作门，否则导入门会永久卡住
                                                val deliver = UiTaskGuardPolicy.shouldDeliverUi(
                                                    activity.taskAlive, activity.isFinishing, activity.isDestroyed
                                                )
                                                SettingActionGate.exit(SettingActionGate.Action.IMPORT)
                                                if (!deliver) return@runOnUiThread
                                                ToastUtil.show(
                                                    context,
                                                    if (result) ImportSummaryPolicy.acceptedText(importSummary)
                                                    else "配置已保存，但支付宝未响应；请确认支付宝正在运行后重新导入"
                                                )
                                            }
                                        }, "Sesame-ImportSync").start()
                                    }
                                }
                            }, "Sesame-ImportReload").start()
                        }
                    }
                }, "Sesame-Import").start()
            }
        }
    }

    // ============ 二级:分组目录 ============
    // 全局字段搜索：搜到任意分组下的配置项，直接跳到可编辑处，
    // 免去「进分组→进三级页→再搜一次」的来回切换（如清理各模块黑名单）
    var searchQuery by rememberSaveable { mutableStateOf("") }
    // 只看改过的字段：各模块默认值字段占大多数，搜出来一屏往往是没动过的项
    var onlyModified by rememberSaveable { mutableStateOf(false) }
    val query = SettingSearchPolicy.normalizeQuery(searchQuery)
    // 命中项连同归属一起攒好，用于结果行显示与跳转；超过上限只展示前 N 条并提示补充关键字
    val allHits = remember(query, onlyModified) {
        if (query.isEmpty()) emptyList()
        else buildFieldHits(query).filter {
            SearchResultPolicy.shouldInclude(it.field.isDefault(), onlyModified)
        }
    }
    // 命中可能上百条，一次性铺满 Column 会明显卡顿：只渲染前 60 条并提示缩小范围
    val hits = remember(allHits) { SettingSearchPolicy.limit(allHits, SettingSearchPolicy.MAX_RESULTS) }
    // 搜索默认收起，只在右上角留图标；展开后顶栏整体换成「返回 + 搜索框」，与日志页一致
    var searchExpanded by rememberSaveable { mutableStateOf(false) }
    Scaffold(
        topBar = {
            if (searchExpanded) {
                SearchTopBar(
                    query = searchQuery,
                    onQueryChange = { searchQuery = it },
                    // 这里是「分组目录」，收起搜索就该回到完整目录，不像列表页那样保留过滤
                    onCollapse = {
                        searchExpanded = false
                        searchQuery = ""
                    }
                )
            } else {
                LogTopBar(
                    title = activity.accountHeader?.first ?: when {
                        ConfigV2.isGlobalPage(userId) -> "全局配置"
                        userId.isNullOrBlank() -> "默认配置"
                        else -> "配置设置"
                    },
                    subtitle = activity.accountHeader?.second,
                    onBack = { activity.saveAndFinish() },
                    onImport = {
                        if (ImportExportPolicy.shouldWarnImport(ConfigV2.hasFieldChanges())) {
                            showImportDialog = true
                        } else {
                            importLauncher.launch("*/*")
                        }
                    },
                    onExport = { showExportDialog = true },
                    onClear = { showDeleteDialog = true },
                    actions = {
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
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            if (query.isNotEmpty()) {
                // ============ 搜索结果 ============
                BooleanSwitch(
                    SearchResultPolicy.onlyModifiedLabel(),
                    onlyModified,
                    summary = "过滤掉仍为默认值的字段"
                ) { onlyModified = it }
                if (hits.isEmpty()) {
                    SmallTitle(text = SearchResultPolicy.emptyHint())
                } else {
                    // summary 展示「分组 · 模型」，跨模块同名字段也能区分
                    CardColumn {
                        hits.forEach { hit ->
                            ArrowPreference(
                                title = SearchResultPolicy.title(hit.field.name, hit.field.code),
                                summary = SearchResultPolicy.summary(hit.groupName, hit.modelName),
                                onClick = { activity.openFieldHit(hit) }
                            )
                        }
                    }
                    if (allHits.size > hits.size) {
                        Spacer(Modifier.height(8.dp))
                        SmallTitle(text = SettingSearchPolicy.truncatedHint(allHits.size, hits.size))
                    }
                }
                Spacer(Modifier.height(12.dp))
            } else {
                // ============ 全局配置开关（仅真实账号）============
                if (!StringUtil.isEmpty(userId) && !ConfigV2.isGlobalPage(userId)) {
                    var globalMode by remember(userId) {
                        mutableStateOf(io.github.daqinshihuang.sesame.data.AppConfig.isGlobalConfigMode(userId))
                    }
                    CardColumn {
                        BooleanSwitch(
                            "全局配置",
                            globalMode,
                            summary = "开启后本账号以账号配置为底，叠加全局配置里改过的项目"
                        ) {
                            if (!SettingActionGate.tryEnter(SettingActionGate.Action.MODE_SWITCH)) {
                                ToastUtil.show(context, "正在处理，请稍候")
                            } else {
                                try {
                                    // 切换会重新 load 覆盖内存：页面有未保存改动时先落盘，失败则不切换
                                    val decision = GlobalModeSwitchPolicy.decide(ConfigV2.hasFieldChanges(), false)
                                    val pendingSaved = decision != GlobalModeSwitchPolicy.Decision.SAVE_FIRST ||
                                        ConfigV2.save(userId, true)
                                    if (!pendingSaved) {
                                        ToastUtil.show(context, GlobalModeSwitchPolicy.pendingSaveFailedText())
                                    } else {
                                        val modeSaved = io.github.daqinshihuang.sesame.data.AppConfig.setGlobalConfigMode(userId!!, it)
                                        if (!modeSaved) {
                                            // 写盘失败：开关回滚，避免界面显示已切换而重启后还原
                                            globalMode = !it
                                            ToastUtil.show(context, GlobalModeSwitchPolicy.switchFailedText())
                                        } else {
                                            globalMode = it
                                            // 重新加载：全局模式要叠加覆盖层，账号模式要恢复账号自己的值
                                            ConfigV2.load(userId)
                                            ConfigPreload.prepare(userId)
                                            activity.sendRestartIfNeeded()
                                            SettingMetrics.onModeSwitch()
                                            ToastUtil.show(context, GlobalModeSwitchPolicy.switchedText(it))
                                        }
                                    }
                                } finally {
                                    SettingActionGate.exit(SettingActionGate.Action.MODE_SWITCH)
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }
                // ============ 备份恢复入口 ============
                if (!ConfigV2.isGlobalPage(userId)) {
                    CardColumn {
                        ArrowPreference(
                            title = "备份恢复",
                            summary = "用最近一份滚动备份覆盖当前配置（当前配置会先备份）",
                            onClick = { showRestoreDialog = true }
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                }
                // ============ 配置分组目录：按用途拆卡，卡片间距与全局/备份卡保持一致 ============
                val groupCards = listOf(
                    listOf(ModelGroup.BASE, ModelGroup.FRIEND),
                    listOf(ModelGroup.FOREST, ModelGroup.PROTECT, ModelGroup.SPECIES, ModelGroup.OCEAN),
                    listOf(ModelGroup.FARM, ModelGroup.STALL, ModelGroup.ORCHARD, ModelGroup.GOLDENBEANS),
                    // 「经营」没有单独增加一张卡，与 AI 答、其他一起收在最后一组，入口不会丢失。
                    listOf(ModelGroup.SPORTS, ModelGroup.MEMBER, ModelGroup.ANSWER_AI, ModelGroup.GREEN_FINANCE, ModelGroup.OTHER)
                )
                groupCards.forEach { groups ->
                    val available = groups.filter { Model.getGroupModelConfig(it).isNotEmpty() }
                    if (available.isNotEmpty()) {
                        CardColumn {
                            available.forEach { g ->
                                ArrowPreference(
                                    title = g.getName(),
                                    onClick = {
                                        activity.startActivity(
                                            Intent(activity, MiuixGroupFieldsActivity::class.java).apply {
                                                putExtra(MiuixGroupFieldsActivity.EXTRA_USER_ID, userId)
                                                putExtra(MiuixGroupFieldsActivity.EXTRA_GROUP_CODE, g.name)
                                            }
                                        )
                                    }
                                )
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                    }
                }
            }

            // 导出：先落盘未保存改动，再在后台线程算文件名（UserIdMap 未命中会读 self.json），最后回主线程拉起选择器
            val launchExport: (Boolean) -> Unit = { withBlackList ->
                showExportDialog = false
                exportWithBlackList = withBlackList
                if (!ImportExportPolicy.shouldSaveBeforeExport(ConfigV2.hasFieldChanges()) ||
                    ConfigV2.save(userId, true)
                ) {
                    val appContext = context.applicationContext
                    Thread({
                        val name = try {
                            configExportFileName(appContext, userId)
                        } catch (t: Throwable) {
                            Log.printStackTrace(t)
                            activity.runOnUiThread {
                                if (UiTaskGuardPolicy.shouldDeliverUi(
                                    activity.taskAlive, activity.isFinishing, activity.isDestroyed
                                )) {
                                    ToastUtil.show(appContext, UiTaskGuardPolicy.exportFailedText())
                                }
                            }
                            null
                        }
                        if (name != null) {
                            activity.runOnUiThread {
                                if (UiTaskGuardPolicy.shouldDeliverUi(
                                    activity.taskAlive, activity.isFinishing, activity.isDestroyed
                                )) exportLauncher.launch(name)
                            }
                        }
                    }, "Sesame-ExportName").start()
                } else {
                    ToastUtil.show(context, SettingSavePolicy.failureText())
                }
            }

            if (showImportDialog) {
                ConfirmDialog(
                    title = "导入配置",
                    text = ImportExportPolicy.importWarnText(),
                    confirmText = "继续导入",
                    onConfirm = {
                        showImportDialog = false
                        importLauncher.launch("*/*")
                    },
                    onDismiss = { showImportDialog = false }
                )
            }

            if (showRestoreDialog) {
                ConfirmDialog(
                    title = "恢复最近备份",
                    text = "将用最近一份每日滚动备份覆盖当前配置，当前配置会先备份一份。恢复后本页会重新加载。",
                    confirmText = "恢复",
                    onConfirm = {
                        showRestoreDialog = false
                        // 恢复同样属于「覆盖配置」类动作，借用导入的门做互斥
                        if (!SettingActionGate.tryEnter(SettingActionGate.Action.IMPORT)) {
                            ToastUtil.show(context, "正在处理，请稍候")
                        } else {
                            try {
                                if (ConfigV2.restoreLatestBackup(userId)) {
                                    ConfigV2.load(userId)
                                    ConfigPreload.prepare(userId)
                                    activity.sendRestartIfNeeded()
                                    ToastUtil.show(context, "已恢复最近备份")
                                } else {
                                    ToastUtil.show(context, "没有可用备份")
                                }
                            } finally {
                                SettingActionGate.exit(SettingActionGate.Action.IMPORT)
                            }
                        }
                    },
                    onDismiss = { showRestoreDialog = false }
                )
            }

            if (showExportDialog) {
                ConfirmDialog(
                    title = "导出配置",
                    text = "任务黑名单记录的是「哪些任务不做」。导入到别的账号后会沿用同一份跳过名单，可能一导入就跳过大量任务；只想迁移开关与参数时选「不含黑名单」。",
                    confirmText = "含黑名单",
                    onConfirm = { launchExport(true) },
                    secondaryText = "不含黑名单",
                    onSecondary = { launchExport(false) },
                    onDismiss = { showExportDialog = false }
                )
            }

            if (showDeleteDialog) {
                val deleteName = ConfigDeletePolicy.displayName(
                    userId?.let { UserIdMap.getAccountLabel(it) }, userId
                )
                ConfirmDialog(
                    title = "删除配置",
                    text = ConfigDeletePolicy.confirmText(deleteName),
                    onConfirm = {
                        showDeleteDialog = false
                        if (!SettingActionGate.tryEnter(SettingActionGate.Action.DELETE)) {
                            ToastUtil.show(context, "正在处理，请稍候")
                        } else {
                            try {
                                // 删除前强制留一份滚动备份，删除后仍可从「从最近备份恢复」找回
                                if (ConfigDeletePolicy.shouldBackupBeforeDelete()) {
                                    FileUtil.backupConfigV2Force(if (StringUtil.isEmpty(userId)) "默认" else userId!!)
                                }
                                if (FileUtil.deleteFile(ConfigPreload.getConfigFile(userId))) {
                                    SettingMetrics.onDeleteDone()
                                    // 清掉该账号的全局模式标记，避免下次登录又按全局叠加
                                    if (ConfigDeletePolicy.shouldClearGlobalMode(userId)) {
                                        io.github.daqinshihuang.sesame.data.AppConfig.setGlobalConfigMode(userId!!, false)
                                    }
                                    if (ConfigDeletePolicy.shouldNotifyHost(true)) {
                                        activity.sendRestartIfNeeded()
                                    }
                                    if (ConfigDeletePolicy.shouldUnload(ConfigV2.getCurrentUserId(), userId)) {
                                        ConfigV2.unload()
                                    }
                                    ToastUtil.show(context, ConfigDeletePolicy.deletedText(deleteName))
                                    activity.finish()
                                } else {
                                    SettingMetrics.onDeleteFailed()
                                    ToastUtil.show(context, "配置删除失败")
                                }
                            } finally {
                                SettingActionGate.exit(SettingActionGate.Action.DELETE)
                            }
                        }
                    },
                    onDismiss = { showDeleteDialog = false }
                )
            }
        }
    }

}

/** 可在四级页编辑的字段类型（与三级页的分派保持一致） */
private val SELECTION_FIELD_TYPES = setOf("SELECT", "SELECT_ONE", "SELECT_AND_COUNT", "SELECT_AND_COUNT_ONE")

/** 一条搜索命中：字段本身 + 它所属的分组与模型（跳转与展示都需要） */
internal data class FieldHit(
    val groupCode: String,
    val groupName: String,
    val modelCode: String,
    val modelName: String,
    val field: ModelField<*>
)

/**
 * 在全部模块的可见字段里搜关键字。
 * <p>可见性沿用三级页判据（父字段未激活则不可见），保证搜到的字段点进去能看到。
 * <p>字段索引只构建一次：原先每次输入变化都要重新遍历全部分组/模型并逐个调用 isVisible 与
 * 三次 ignoreCase contains；现在把可见字段展平进 ConfigSearchIndex（name/code/description 预转小写），
 * 每次输入只做一次内存扫描，命中顺序与基线一致（分组 → 模型 → 字段）。
 */
@Volatile
private var fieldSearchIndex: ConfigSearchIndex<FieldHit>? = null

@Volatile
private var fieldSearchAnchor: Model? = null

/** 取当前模型实例对应的搜索索引；Model.initAllModel() 会重建全部字段实例，需按首个模型身份失效重建 */
private fun currentFieldSearchIndex(): ConfigSearchIndex<FieldHit> {
    val anchor = Model.getModelList().firstOrNull { it != null }
    val cached = fieldSearchIndex
    if (cached != null && anchor === fieldSearchAnchor) return cached
    synchronized(MiuixSettingsActivity::class.java) {
        val again = fieldSearchIndex
        if (again != null && anchor === fieldSearchAnchor) return again
        val index = buildFieldSearchIndex()
        fieldSearchAnchor = anchor
        fieldSearchIndex = index
        return index
    }
}

private fun buildFieldSearchIndex(): ConfigSearchIndex<FieldHit> {
    val index = ConfigSearchIndex<FieldHit>()
    ModelGroup.values().forEach { group ->
        Model.getGroupModelConfig(group).values.forEach { modelConfig ->
            val visible = modelConfig.fields.values.filter {
                it.isVisible(modelConfig) && !isMergedAgriLegacyField(modelConfig.getCode(), it.code)
            }
            visible.forEach { field ->
                index.add(
                    FieldHit(
                        groupCode = group.name,
                        modelCode = modelConfig.getCode(),
                        groupName = group.getName(),
                        modelName = modelConfig.name ?: "",
                        field = field
                    ),
                    field.name,
                    field.code,
                    field.description
                )
            }
        }
    }
    return index
}

private fun buildFieldHits(query: String): List<FieldHit> = currentFieldSearchIndex().search(query)

/**
 * 配置字段编辑项（原地展开编辑）。变更只调 setObjectValue() 写内存，落盘交给页面退出流程，
 * 否则每次拨开关、每次提交输入都要做一次全量序列化 + 写盘 + 备份检查。
 *
 * @param onGlobalChanged 全局字段（切号等）改动时的回调：这类字段的值已经即时写进公共配置文件，
 *   不走账号配置的落盘流程，页面需要单独提示"已保存"。
 * @param refreshKey 变化时强制重算摘要。字段值存在文件里而不是 Compose 状态里，
 *   改完之后摘要不会自己刷新，调用方把版本号传进来即可触发重算。
 */
@Composable
fun FieldItem(
    field: ModelField<*>,
    onFieldChanged: (() -> Unit)? = null,
    onGlobalChanged: (() -> Unit)? = null,
    refreshKey: Int = 0,
    initialExpanded: Boolean = false
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        FieldItemBody(field, onFieldChanged, onGlobalChanged, refreshKey, initialExpanded)
        // 字段说明统一在这里渲染；BOOLEAN 的说明由 SwitchPreference(summary) 承载，不重复
        val description = field.description
        if (field.type != "BOOLEAN" && !description.isNullOrBlank()) {
            Text(
                text = description,
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 6.dp)
            )
        }
        // 定时切号时间点落在切号锁定时段外时给明确提示：到点不会触发，避免看起来像静默失效
        if (field.code == "accountSwitchScheduleTimes") {
            val warning = remember(field.code, refreshKey) {
                val times = (field.value as? List<*>)?.mapNotNull { it?.toString() } ?: emptyList()
                AccountSwitchPolicy.scheduleOutsideWindowWarning(
                    AccountSwitchConfig.getAccountSwitchLockWindow(), times
                )
            }
            if (warning.isNotEmpty()) {
                Text(
                    text = warning,
                    style = MiuixTheme.textStyles.body2,
                    color = Color(0xFFD32F2F),
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 6.dp)
                )
            }
        }
    }
}

@Composable
private fun FieldItemBody(
    field: ModelField<*>,
    onFieldChanged: (() -> Unit)? = null,
    onGlobalChanged: (() -> Unit)? = null,
    refreshKey: Int = 0,
    initialExpanded: Boolean = false
) {
    // 以字段编码为 key：LazyColumn 回收行后不能把上一行的展开状态带过来
    var expanded by remember(field.code) { mutableStateOf(false) }
    // 从搜索结果跳进来时自动展开目标字段
    androidx.compose.runtime.LaunchedEffect(field.code, initialExpanded) {
        if (initialExpanded) expanded = true
    }
    // 全局字段（切号等）值存在公共配置文件里：改动即时落盘，不进账号配置
    val globalField = field as? GlobalConfigField
    val fieldContext = LocalContext.current
    // 全局字段改动：写公共文件 + 通知页面（账号配置的落盘流程看不到这类改动）
    fun applyGlobal(value: Any?) {
        val saved = globalField?.applyGlobalValue(value) ?: true
        if (!saved) {
            ToastUtil.show(fieldContext, AccountOrderPolicy.globalSaveFailedToast())
            return
        }
        onGlobalChanged?.invoke()
        onFieldChanged?.invoke()
    }
    when {
        field.type == "BOOLEAN" -> {
            // 以字段编码为 key：行被复用/重排时不要沿用上一个字段的勾选状态
            var checked by remember(field.code, refreshKey) { mutableStateOf(field.value as? Boolean ?: false) }
            SwitchPreference(
                title = field.name ?: "",
                summary = field.description,
                checked = checked,
                onCheckedChange = {
                    checked = it
                    if (globalField != null) applyGlobal(it) else field.setObjectValue(it)
                    onFieldChanged?.invoke()
                }
            )
        }

        field.type in listOf("INTEGER", "MULTIPLY_INTEGER") -> {
            val imf = field as? IntegerModelField
            val lowerLimit = imf?.minLimit
            val maxLimit = imf?.maxLimit
            val current = (field as? IntegerModelField.MultiplyIntegerModelField)?.getConfigValue()?.toInt()
                ?: (field.value as? Int ?: 0)
            // 稳定区间：缺上限时按当前持久值向上取整到千位，不随拖动漂移
            val range = IntegerFieldPolicy.range(lowerLimit, maxLimit, current)
            val rangeStart = range[0]
            val rangeEnd = range[1]
            val defaultValue = (field.getDefaultValue() as? Number)?.toInt()
            val modified = IntegerFieldPolicy.isModified(current, defaultValue)
            var sliderValue by remember(field.code, refreshKey) {
                mutableFloatStateOf(current.coerceIn(rangeStart, rangeEnd).toFloat())
            }
            SliderModePreference(
                title = field.name ?: "",
                summary = IntegerFieldPolicy.summary(
                    defaultValue,
                    modified,
                    if (lowerLimit != null && lowerLimit < 0) "-1 表示按最大额度" else null
                ),
                value = sliderValue,
                valueRange = rangeStart.toFloat()..rangeEnd.toFloat(),
                valueText = sliderValue.roundToInt().toString(),
                onValueChange = { sliderValue = it },
                onValueChangeFinished = {
                    val value = sliderValue.roundToInt().coerceIn(rangeStart, rangeEnd)
                    sliderValue = value.toFloat()
                    if (globalField != null) {
                        applyGlobal(value.toString())
                    } else {
                        field.setConfigValue(value.toString())
                        onFieldChanged?.invoke()
                    }
                }
            )
        }

        field.type in listOf("STRING", "TEXT") && field.code in TIME_WINDOW_CODES -> {
            val context = LocalContext.current
            val raw = field.configValue.orEmpty()
            val parts = raw.split('-').map { it.trim() }
            var start by remember(field.code, refreshKey) { mutableStateOf(parts.getOrNull(0).orEmpty()) }
            var end by remember(field.code, refreshKey) { mutableStateOf(parts.getOrNull(1).orEmpty()) }
            ArrowPreference(
                title = field.name ?: "",
                summary = TimeSlotPolicy.windowSummary(start, end, "未设置"),
                onClick = { expanded = !expanded }
            )
            if (expanded) {
                TimeWindowEditor(
                    context = context,
                    start = start,
                    end = end,
                    onChange = { newStart, newEnd ->
                        start = newStart
                        end = newEnd
                        val value = TimeSlotPolicy.windowValue(newStart, newEnd)
                        // 时间段需要起止两端才能写入配置。只选一端时保留 Compose 状态，
                        // 不触发页面刷新，否则空配置会把刚选中的时间清掉。
                        if (value.isNotEmpty()) {
                            if (globalField != null) applyGlobal(value) else field.setObjectValue(value)
                            onFieldChanged?.invoke()
                        }
                    }
                )
            }
        }

        field.type in listOf("STRING", "TEXT") -> {
            ArrowPreference(
                title = field.name ?: "",
                // 锁定时段留空代表「不限时段」，直接显示空串会让人以为是没读到配置
                summary = field.configValue?.takeIf { it.isNotBlank() }
                    ?: if (field.code == "accountSwitchLockWindow") "未设置（全天可切号）" else "",
                onClick = { expanded = !expanded }
            )
            if (expanded) {
                var text by remember(field.code, refreshKey) { mutableStateOf(field.configValue ?: "") }
                Column(modifier = Modifier.fillMaxWidth().padding(top = 4.dp).padding(horizontal = 16.dp)) {
                    TextField(
                        value = text,
                        onValueChange = {
                            text = it
                            if (globalField != null) {
                                applyGlobal(it)
                            } else {
                                field.setObjectValue(it)
                            }
                            onFieldChanged?.invoke()
                        },
                        label = "",
                        colors = liquidTextFieldColors(),
                    )
                }
            }
        }

        field.type == "READ_TEXT" || field.type == "URL_TEXT" -> {
            val context = LocalContext.current
            val value = field.configValue.orEmpty()
            val longText = ReadTextPolicy.isLong(value)
            var showFull by remember(field.code) { mutableStateOf(false) }
            ArrowPreference(
                title = field.name ?: "",
                summary = if (showFull) value else ReadTextPolicy.summary(value),
                onClick = {
                    // 点击复制；URL 同时尝试用浏览器打开
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                    clipboard?.setPrimaryClip(android.content.ClipData.newPlainText(field.name ?: field.code, value))
                    if (ReadTextPolicy.isUrl(field.type, value)) {
                        ToastUtil.show(context, ReadTextPolicy.openHint())
                        try {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, android.net.Uri.parse(ReadTextPolicy.normalizeUrl(value)))
                            )
                        } catch (t: Throwable) {
                            Log.printStackTrace(t)
                        }
                    } else {
                        ToastUtil.show(context, ReadTextPolicy.copyHint())
                    }
                }
            )
            if (longText) {
                TextButton(text = if (showFull) "收起" else "展开全文", onClick = { showFull = !showFull })
            }
        }

        field.type == "ACCOUNT_LIST" -> {
            // 账号顺序有专门的编辑页（上下移动 + 保存）
            val context = LocalContext.current
            ArrowPreference(
                title = field.name ?: "",
                summary = field.configValue,
                onClick = {
                    context.startActivity(Intent(context, MiuixAccountOrderActivity::class.java))
                }
            )
        }

        field.type in listOf("SELECT", "SELECT_ONE", "SELECT_AND_COUNT", "SELECT_AND_COUNT_ONE") -> {} // 由 GroupFieldsPage 处理
        field.type == "EMPTY" -> {
            val emf = field as? EmptyModelField
            val context = LocalContext.current
            // 与旧 View 路径一致：有操作先弹确认，没有操作给出提示（不再静默无反应）
            var confirmAction by remember(field.code) { mutableStateOf(false) }
            ArrowPreference(title = field.name ?: "", onClick = {
                if (FieldActionPolicy.hasAction(emf?.clickRunner != null)) {
                    confirmAction = true
                } else {
                    ToastUtil.show(context, FieldActionPolicy.noActionText())
                }
            })
            if (confirmAction) {
                ConfirmDialog(
                    title = FieldActionPolicy.confirmTitle(),
                    text = FieldActionPolicy.confirmText(),
                    onConfirm = {
                        confirmAction = false
                        emf?.clickRunner?.run()
                    },
                    onDismiss = { confirmAction = false }
                )
            }
        }

        field.type == "RISK_THROTTLE" -> {
            val rtf = field as? RiskThrottleModelField
            val context = LocalContext.current
            // 当前档位实时读取：调整后或外部（切号/宿主）调整后都刷新标题里的「当前 Lx」
            var level by remember(field.code, refreshKey) { mutableStateOf(rtf?.currentLevel ?: 0) }
            ArrowPreference(
                title = "${field.name}（当前 L$level）",
                summary = if (level > 0) {
                    (0 until level).joinToString("、") { "L$it" } + " 可调整"
                } else "当前满速，无需结束风控",
                onClick = { expanded = !expanded }
            )
            if (expanded) {
                Column(modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                    if (level <= 0) {
                        Text(
                            text = "当前未被降速，无需操作。",
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                        )
                    } else {
                        // 只允许往下降：当前 L3 列出 0/1/2，当前 L2 列出 0/1，点选即生效
                        (0 until level).forEach { target ->
                            RadioButtonPreference(
                                title = when (target) {
                                    0 -> "L0 恢复满速"
                                    1 -> "L1 轻度降速（间隔×1.5、批量3、重试1次）"
                                    else -> "L2 中度降速（间隔×2.5、批量2、不重试、跳过剩余好友）"
                                },
                                selected = false,
                                onClick = {
                                    val applied = rtf?.applyLevel(target) ?: target
                                    // 本进程改的是共享目录里的降档文件，宿主内存中的档位要经控制通道同步降，
                                    // 否则本轮收能量仍按旧档位执行
                                    val sent = HostBridge.send(
                                        context, "forestThrottle",
                                        rtf?.uid, null, target.toString(), false
                                    )
                                    level = rtf?.currentLevel ?: applied
                                    expanded = false
                                    ToastUtil.show(
                                        context,
                                        if (!HostDeliveryPolicy.isDelivered(sent)) HostDeliveryPolicy.restartNotSentHint()
                                        else if (applied <= target) "已调整为 L$applied"
                                        else "当前已是 L$applied，未做调整"
                                    )
                                }
                            )
                        }
                    }
                }
            }
        }

        field.type == "LIST" && TimeFieldPolicy.isTimeList(
            field.code,
            field.name,
            field.description,
            (field.value as? List<*>)?.mapNotNull { it?.toString()?.trim()?.takeIf(String::isNotEmpty) } ?: emptyList()
        ) -> {
            val context = LocalContext.current
            val initial = (field.value as? List<*>)?.mapNotNull { it?.toString()?.trim()?.takeIf(String::isNotEmpty) }
                ?: emptyList()
            var times by remember(field.code, refreshKey) { mutableStateOf(initial) }
            ArrowPreference(
                title = field.name ?: "",
                summary = TimeFieldPolicy.listSummary(times),
                onClick = { expanded = !expanded }
            )
            if (expanded) {
                TimeListEditor(
                    times = times,
                    onChange = { updated ->
                        times = updated
                        if (globalField != null) applyGlobal(updated) else field.setObjectValue(updated)
                        onFieldChanged?.invoke()
                    }
                )
            }
        }

        field.type == "LIST" -> {
            val list = (field.value as? List<*>)?.mapNotNull { it?.toString() } ?: emptyList()
            ArrowPreference(
                title = field.name ?: "",
                summary = list.joinToString(","),
                onClick = { expanded = !expanded }
            )
            if (expanded) {
                var text by remember(field.code, refreshKey) { mutableStateOf(list.joinToString("\n")) }
                Column(modifier = Modifier.fillMaxWidth().padding(top = 4.dp).padding(horizontal = 16.dp)) {
                    TextField(
                        value = text,
                        onValueChange = { input ->
                            text = input
                            val lines = input.lines().map { it.trim() }.filter { it.isNotEmpty() }
                            if (globalField != null) {
                                applyGlobal(lines)
                            } else {
                                field.setObjectValue(lines)
                            }
                            onFieldChanged?.invoke()
                        },
                        label = "",
                        singleLine = false,
                        maxLines = 8,
                        colors = liquidTextFieldColors(),
                    )
                }
            }
        }

        field.type == "CHOICE" -> {
            val cmf = field as? ChoiceModelField
            val choiceArray = cmf?.expandKey ?: emptyArray()
            val choiceDescriptions = cmf?.choiceDescriptionArray ?: emptyArray()
            val current = field.value as? Int ?: 0
            ArrowPreference(
                title = field.name ?: "",
                summary = choiceArray.getOrNull(current),
                onClick = { expanded = !expanded }
            )
            if (expanded) {
                var sel by remember(field.code, refreshKey) { mutableStateOf(current) }
                Column(modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                    choiceArray.forEachIndexed { index, opt ->
                        // 点选即生效（不再需要保存按钮）
                        RadioButtonPreference(
                            title = opt,
                            summary = choiceDescriptions.getOrNull(index),
                            selected = sel == index,
                            onClick = {
                                sel = index
                                if (globalField != null) {
                                    applyGlobal(index)
                                } else {
                                    field.setObjectValue(index)
                                }
                                onFieldChanged?.invoke()
                            }
                        )
                    }
                }
            }
        }

        else -> {
            Text(text = field.name ?: "", color = MiuixTheme.colorScheme.onBackground)
        }
    }
}
