package io.github.daqinshihuang.sesame.ui.miuix

import kotlinx.coroutines.Dispatchers
import io.github.daqinshihuang.sesame.ui.settings.SettingsFunctionPolicy
import io.github.daqinshihuang.sesame.ui.settings.SystemSettingsPolicy
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import io.github.daqinshihuang.sesame.BuildConfig
import io.github.daqinshihuang.sesame.data.AccountSwitchConfig
import io.github.daqinshihuang.sesame.ui.settings.NativeTabPolicy
import io.github.daqinshihuang.sesame.ui.HostBridge
import io.github.daqinshihuang.sesame.ui.theme.LocalHostThemeStyle
import io.github.daqinshihuang.sesame.ui.theme.ThemePrefs
import io.github.daqinshihuang.sesame.ui.theme.BackdropStyle
import io.github.daqinshihuang.sesame.ui.settings.MainSavePolicy
import io.github.daqinshihuang.sesame.ui.settings.IconVisibilityPolicy
import io.github.daqinshihuang.sesame.ui.settings.PermissionRefreshPolicy
import io.github.daqinshihuang.sesame.ui.settings.MainCallbackPolicy
import androidx.core.content.ContextCompat
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop as dockLayerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop as rememberDockLayerBackdrop
import io.github.daqinshihuang.sesame.ui.theme.layouts.CrystalColors
import io.github.daqinshihuang.sesame.ui.theme.layouts.DockSize
import io.github.daqinshihuang.sesame.ui.theme.layouts.LocalCrystal
import io.github.daqinshihuang.sesame.ui.theme.layouts.SesameLiquidDock
import io.github.daqinshihuang.sesame.R
import io.github.daqinshihuang.sesame.data.Agreement
import io.github.daqinshihuang.sesame.data.AppConfig
import io.github.daqinshihuang.sesame.data.ConfigV2
import io.github.daqinshihuang.sesame.data.RunType
import io.github.daqinshihuang.sesame.data.ViewAppInfo
import io.github.daqinshihuang.sesame.update.AppUpdateManager
import io.github.daqinshihuang.sesame.util.FileUtil
import io.github.daqinshihuang.sesame.util.GitHubApkVerifier
import io.github.daqinshihuang.sesame.util.LanguageUtil
import io.github.daqinshihuang.sesame.util.Log
import io.github.daqinshihuang.sesame.util.PermissionUtil
import io.github.daqinshihuang.sesame.util.Statistics
import io.github.daqinshihuang.sesame.util.Statistics.DataType
import io.github.daqinshihuang.sesame.util.Statistics.TimeType
import io.github.daqinshihuang.sesame.util.ToastUtil
import io.github.daqinshihuang.sesame.util.idMap.UserIdMap
import io.github.daqinshihuang.sesame.ui.settings.ConfigDeletePolicy
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.NavigationBar
import top.yukonga.miuix.kmp.basic.NavigationBarItem
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.RadioButtonPreference
import top.yukonga.miuix.kmp.preference.SliderPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt

/** GitHub 检测到新版更新：首页 banner 版本号后显示「有新版」；检测回调置位触发重组 */
internal val hasUpdateState = mutableStateOf(false)

/** 全 App 共享的滑块模式状态：普通 Java 字段无法触发 Compose 重组，切换必须走这里。 */
private val sliderModeState = mutableStateOf(AppConfig.INSTANCE.sliderMode ?: true)

/** null 表示仍在下载校验文件或计算本机 APK 哈希 */
internal val githubBuildState = mutableStateOf<GitHubApkVerifier.State?>(null)

class MiuixMainActivity : MiuixBaseActivity() {

    /** 主界面自己铺渐变（卡片采样层与底栏采样层分开），Base 不再重复绘制 */
    override val drawsOwnGlassAmbient: Boolean = true


    var runTypeText by mutableStateOf("")

    /** 可观察的激活状态：初始检测中，不能先渲染「已关闭」再等晚到的激活回包 */
    var uiRunType by mutableStateOf<RunType>(RunType.PACKAGE)
    var hasPermission by mutableStateOf(false)

    /** 宿主回包带来的真实框架信息；null 表示该部分无法可靠判断。 */
    var frameworkName by mutableStateOf("检测中")
    var frameworkInjection by mutableStateOf<String?>(null)
    var frameworkRoot by mutableStateOf<Boolean?>(null)

    /** 日志分类同时保存在 Activity 与本地 UI 状态中，分页切换和进程重建后都能恢复。 */
    var selectedLogTab by mutableStateOf(LogTab.RUNTIME)

    fun updateSelectedLogTab(tab: LogTab) {
        selectedLogTab = tab
        getSharedPreferences(UI_STATE_PREFS, MODE_PRIVATE).edit()
            .putString(KEY_SELECTED_LOG_TAB, tab.name)
            .apply()
    }

    private fun restoreSelectedLogTab() {
        val savedName = getSharedPreferences(UI_STATE_PREFS, MODE_PRIVATE)
            .getString(KEY_SELECTED_LOG_TAB, null)
        selectedLogTab = LogTab.entries.firstOrNull { it.name == savedName } ?: LogTab.RUNTIME
    }

    /** 是否已同意条款：界面与 onResume 共用同一份状态，避免两处判断不一致 */
    private var agreed by mutableStateOf(Agreement.isAccepted())

    private var statisticsLoginUid: String? = null
    /** 首页统计分页，由已配对的支付宝进程提供登录账号。 */
    var statisticsPages by mutableStateOf<List<StatisticsPage>>(emptyList())

    /** 统计版本号：load / 广播刷新后自增,首页 StatisticsTable 订阅它来触发重组 */
    var statisticsVersion by mutableStateOf(0)

    private val handler = Handler(Looper.getMainLooper())
    /** 页面存活标记：后台回调与延迟任务投递前必须校验，防止对已销毁页面产生副作用 */
    @Volatile private var taskAlive = true
    private var isClick = false
    // 标记是否已通过系统设置页请求过权限，用于 onResume 中检测用户是否已授权
    var hasRequestedPermission by mutableStateOf(false)

    /** onResume 时递增：设置页的权限摘要据此重新读取真实状态 */
    var permissionRefreshKey by mutableStateOf(0)


    /** 激活探测已重试次数,上限见 MAX_RUN_TYPE_PROBE_TIMES */
    private var runTypeProbeTimes = 0

    /** 上次因令牌无效而补配对的时间,防止伪造回包触发频繁配对 */
    private var lastTokenRepairAt = 0L

    /** 探测代际：忽略离开页面或重新进入前台后仍在途的旧框架查询 */
    private var runTypeProbeGeneration = 0

    private lateinit var titleRunner: Runnable

    init {
        titleRunner = Runnable {
            if (!MainCallbackPolicy.shouldDeliverUi(taskAlive, isFinishing, isDestroyed)) return@Runnable
            if (uiRunType == RunType.MODEL) {
                runTypeProbeTimes = 0
                return@Runnable
            }
            runTypeProbeTimes++
            if (runTypeProbeTimes >= MAX_RUN_TYPE_PROBE_TIMES) {
                // 连续探测均无激活证据才落定；框架一次 IPC 失败或宿主慢回包不会触发降级闪烁。
                Log.i("探活#" + MAX_RUN_TYPE_PROBE_TIMES + " 次未收到状态回包，判定未连接（支付宝可能没在运行）")
                ViewAppInfo.setRunTypeByCode(RunType.DISABLE.getCode())
                frameworkName = "未连接（先打开支付宝）"
                frameworkInjection = null
                frameworkRoot = null
                updateSubTitle(RunType.DISABLE)
                return@Runnable
            }
            sendQueryBroadcast()
            handler.postDelayed(titleRunner, 3000)
        }
    }

    companion object {
        private const val UI_STATE_PREFS = "sesame_f_ui_state"
        private const val KEY_SELECTED_LOG_TAB = "selected_log_tab"

        /** 最多探测次数:每次间隔 3 秒,共约 15 秒,覆盖 XposedService 冷启动绑定晚于 Activity 的情况 */
        private const val MAX_RUN_TYPE_PROBE_TIMES = 5

        /** 令牌无效时补配对的最小间隔,避免回包被伪造时频繁配对 */
        private const val TOKEN_REPAIR_INTERVAL_MS = 10_000L

        /** 补配对后延迟再查状态,给配对回包留出落盘时间 */
        private const val TOKEN_REPAIR_RETRY_DELAY_MS = 1_200L


        /**
         * 设备显示名:优先读 ro.product.marketname。
         * 小米/红米及多数模拟器的 ro.product.model 只是内部型号,多设备会重复。
         */
        fun getDeviceDisplayName(): String {
            try {
                val clazz = Class.forName("android.os.SystemProperties")
                val get = clazz.getMethod("get", String::class.java)
                val market = get.invoke(null, "ro.product.marketname") as? String
                if (!market.isNullOrBlank()) {
                    return market
                }
            } catch (e: Throwable) {
                // 取不到市场名就退回内部型号：显示会退化（小米/红米尤其明显），异常要留痕
                Log.debug("getDeviceDisplayName: " + e)
            }
            return Build.MODEL ?: Build.DEVICE ?: ""
        }
    }

    /** 「自定义版本号 → 获取最新版本号」宿主回包结果（ConfigTab 观察这些字段） */
    var latestVersionRefreshed by mutableStateOf(0)
    var latestVersionName: String = ""
    var latestVersionCode: Long = 0L
    var latestVersionPhase: String = ""
    var latestVersionStatus: String = ""
    var latestVersionError: String = ""

    private val broadcastReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val action = intent.action
            if (action != null) {
                when (action) {
                    BuildConfig.APPLICATION_ID + ".updateversion" -> {
                        val token = intent.getStringExtra("token")
                        if (token == null || token != HostBridge.getToken(context)) {
                            Log.i("updateversion reply without valid token, ignored")
                            return
                        }
                        latestVersionName = intent.getStringExtra("newestVersion") ?: ""
                        latestVersionCode = intent.getLongExtra("newestVersionCode", 0L)
                        latestVersionStatus = intent.getStringExtra("resultStatus") ?: ""
                        latestVersionPhase = intent.getStringExtra("phase") ?: "all"
                        latestVersionError = when {
                            latestVersionName.isNotEmpty() -> ""
                            latestVersionStatus == "rate_limited" -> "查询太频繁，请稍等再试"
                            else -> "未获取到最新版本号"
                        }
                        latestVersionRefreshed = latestVersionRefreshed + 1
                    }
                    BuildConfig.APPLICATION_ID + ".status" -> {
                        // 回包必须带本机已配对的令牌：缺失或对不上就是别人伪造的探活，忽略
                        val token = intent.getStringExtra("token")
                        val localToken = HostBridge.getToken(context)
                        if (token == null || token != localToken) {
                            // 能收到这条定向回包，就说明模块确实注入在支付宝进程里了：
                            // 令牌对不上只影响“可信”，不该让首页一直停在未连接/检测中。
                            Log.i("探活#状态回包令牌不符（模块已注入，待重新配对）")
                            ViewAppInfo.setRunTypeByCode(RunType.MODEL.getCode())
                            runTypeProbeTimes = 0
                            handler.removeCallbacks(titleRunner)
                            frameworkName = "已注入（令牌待修复）"
                            frameworkInjection = null
                            frameworkRoot = null
                            updateSubTitle(RunType.MODEL)
                            // 补一次配对再查，否则会出现「模块已启用却一直显示已关闭」，只能靠重进界面恢复。
                            val now = SystemClock.elapsedRealtime()
                            if (now - lastTokenRepairAt > TOKEN_REPAIR_INTERVAL_MS) {
                                lastTokenRepairAt = now
                                if (localToken != null) {
                                    HostBridge.clearToken(context)
                                }
                                HostBridge.ensurePaired(context)
                                handler.postDelayed({
                                    // 已注入的判定要保留，但配对后仍再查一次，拿回真实框架信息
                                    sendQueryBroadcast()
                                }, TOKEN_REPAIR_RETRY_DELAY_MS)
                            }
                            return
                        }
                        val loginUid = intent.getStringExtra("statisticsLoginUid")
                        if (loginUid != statisticsLoginUid) {
                            statisticsLoginUid = loginUid
                            refreshStatistics()
                        }
                        HostBridge.onStorageStatus(context, intent.getBooleanExtra("needsConfigPush", false))
                        // 模块已被 LSPosed 启用并注入支付宝，标记为已激活
                        ViewAppInfo.setRunTypeByCode(RunType.MODEL.getCode())
                        runTypeProbeTimes = 0
                        handler.removeCallbacks(titleRunner)
                        updateSubTitle(RunType.MODEL)
                        if (intent.getBooleanExtra("frameworkInfoKnown", false)) {
                            frameworkName = intent.getStringExtra("frameworkName")
                                ?.takeIf { it.isNotBlank() } ?: "未知"
                            frameworkInjection = intent.getStringExtra("frameworkInjection")
                                ?.takeIf { it.isNotBlank() }
                            frameworkRoot = if (intent.getBooleanExtra("frameworkRootKnown", false)) {
                                intent.getBooleanExtra("frameworkRoot", false)
                            } else {
                                null
                            }
                        } else {
                            // App 已更新但支付宝仍运行旧宿主时，不沿用任何默认框架猜测。
                            frameworkName = "未知"
                            frameworkInjection = null
                            frameworkRoot = null
                        }
                        if (isClick) {
                            ToastUtil.show(context, "芝麻粒加载状态正常")
                            isClick = false
                        }
                    }
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        restoreSelectedLogTab()
        // runType 被模块置为 MODEL（onModuleLoaded）时立即刷新界面，无需手动加载配置
        ViewAppInfo.setRunTypeListener {
            runOnUiThread {
                if (!MainCallbackPolicy.shouldDeliverUi(taskAlive, isFinishing, isDestroyed)) return@runOnUiThread
                if (ViewAppInfo.getRunType() == RunType.MODEL) {
                    handler.removeCallbacks(titleRunner)
                }
                updateSubTitle(ViewAppInfo.getRunType())
            }
        }
        updateSubTitle(ViewAppInfo.getRunType())
        // GitHub 更新检测：发现新版时在首页横幅正中显示「有新版」
        AppUpdateManager.checkOnLaunch(this) {
            if (MainCallbackPolicy.shouldDeliverUi(taskAlive, isFinishing, isDestroyed)) hasUpdateState.value = true
        }
        GitHubApkVerifier.verifyAsync(this) { state ->
            runOnUiThread {
                if (MainCallbackPolicy.shouldDeliverUi(taskAlive, isFinishing, isDestroyed)) githubBuildState.value = state
            }
        }
        val intentFilter = IntentFilter()
        intentFilter.addAction(BuildConfig.APPLICATION_ID + ".status")
        intentFilter.addAction(BuildConfig.APPLICATION_ID + ".updateversion")
        // 状态广播来自注入宿主的模块进程 ⇒ EXPORTED；低版本由兼容层忽略该参数
        ContextCompat.registerReceiver(this, broadcastReceiver, intentFilter, ContextCompat.RECEIVER_EXPORTED)
        setAppContent {
            // 未同意协议只渲染门禁页：此阶段不碰宿主、不读统计，已同意的用户行为完全不变
            if (agreed) {
                MainScreen(this)
            } else {
                AgreementScreen(
                    onAgree = {
                        agreed = true
                        // onResume 在未同意时提前返回，这里补一次配对、激活探测与统计读取
                        HostBridge.ensurePaired(this)
                        probeRunType()
                        checkPermissionAndRefresh()
                    },
                    onExit = { finishAffinity() }
                )
            }
            UpdateDialogHost(this)
        }
    }

    override fun onResume() {
        super.onResume()
        // 界面与副作用共用同一份判断：同意状态若在运行期被改变，界面随之退回门禁页
        agreed = Agreement.isAccepted()
        // 未同意协议前不产生任何副作用：不配对宿主、不探测激活状态、不刷统计
        if (!agreed) {
            handler.removeCallbacks(titleRunner)
            return
        }
        // 回到前台补一次配对：首次启动时宿主多半没在跑，用户开完支付宝再回来就通了
        HostBridge.ensurePaired(this)
        probeRunType()
        checkPermissionAndRefresh()
        // 进程常驻时只走 onResume：这里按 30 分钟节流补一次更新检查，否则新版一直不提示
        AppUpdateManager.maybeCheckOnResume(this) {
            if (MainCallbackPolicy.shouldDeliverUi(taskAlive, isFinishing, isDestroyed)) hasUpdateState.value = true
        }
    }

    /** 回到前台重新确认；已确认激活时保持原状态，避免宿主尚未回包造成闪变。 */
    private fun probeRunType() {
        handler.removeCallbacks(titleRunner)
        val generation = ++runTypeProbeGeneration
        runTypeProbeTimes = 0
        if (uiRunType != RunType.MODEL) {
            frameworkName = "检测中"
            frameworkInjection = null
            frameworkRoot = null
            ViewAppInfo.setRunTypeByCode(RunType.PACKAGE.getCode())
            updateSubTitle(RunType.PACKAGE)
        }
        // ContentProvider/框架 IPC 可能阻塞，绝不能占用 Compose 主线程。
        Thread({
            val frameworkRunType = ViewAppInfo.checkRunType()
            runOnUiThread {
                if (!MainCallbackPolicy.shouldDeliverProbe(
                        generation, runTypeProbeGeneration, taskAlive, isFinishing, isDestroyed
                    )) return@runOnUiThread
                if (frameworkRunType == RunType.MODEL) {
                    ViewAppInfo.setRunTypeByCode(RunType.MODEL.getCode())
                    runTypeProbeTimes = 0
                    handler.removeCallbacks(titleRunner)
                    updateSubTitle(RunType.MODEL)
                }
            }
        }, "run-type-probe").start()
        sendQueryBroadcast()
        handler.postDelayed(titleRunner, 3000)
    }

    /**
     * 检查文件权限：已授权也要重读统计，否则从配置页或后台返回首页仍是旧值。
     */
    private fun checkPermissionAndRefresh() {
        hasRequestedPermission = false
        // 回到前台递增版本号，让设置页的文件权限 / 后台优化摘要重新读取真实状态
        permissionRefreshKey++
        val granted = try {
            PermissionUtil.checkFilePermissions(this)
        } catch (e: Exception) {
            false
        }
        hasPermission = granted
        if (granted) refreshStatistics()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 1) {
            val granted = grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED
            hasPermission = granted
            permissionRefreshKey++
            if (granted) refreshStatistics()
        }
    }

    /**
     * 重新加载统计并刷新首页。
     * <p>靠可观察的 statisticsVersion 触发重组:静态单例变化不会重组,首页会一直是 0。
     */
    fun refreshStatistics() {
        if (!hasPermission) return
        try {
            // 编辑配置也会改变界面进程的 UserIdMap，不能据此判断登录账号。
            val accounts = AccountSwitchConfig.getAccountSwitchAccounts()
            val accountOrder = accounts.mapIndexed { index, account -> account.uid to index }.toMap()
            val displayOrder = accounts.mapNotNull { account ->
                account.uid?.takeIf { account.displayNumber > 0 }?.let { it to account.displayNumber }
            }.toMap()
            val perAccount = FileUtil.listAccountStatisticsUids().map { uid ->
                StatisticsPage(uid, statisticsAccountLabel(uid), Statistics.readFrom(uid))
            }.sortedWith(
                compareBy<StatisticsPage>(
                    { displayOrder[it.userId] ?: Int.MAX_VALUE },
                    { accountOrder[it.userId] ?: Int.MAX_VALUE },
                    { it.userId?.let(UserIdMap::getAccountIndex) ?: Int.MAX_VALUE },
                    { it.userId.orEmpty() }
                )
            )
            val total = Statistics.aggregate(perAccount.map { it.statistics })
            val byUid = perAccount.associateBy { it.userId }
            val order = io.github.daqinshihuang.sesame.ui.home.HomeStatsPolicy.pageOrder(
                perAccount.mapNotNull { it.userId }, statisticsLoginUid
            )
            statisticsPages = order.map { uid ->
                if (uid == null) StatisticsPage(null, "全部账号合计", total)
                else byUid[uid] ?: StatisticsPage(uid, statisticsAccountLabel(uid), Statistics())
            }
            statisticsVersion++
        } catch (e: Exception) {
            Log.printStackTrace(e)
        }
    }

    /** 首页账号名：完整昵称优先，附固定账号序号，避免多个脱敏账号看起来完全一样。 */
    private fun statisticsAccountLabel(uid: String): String {
        val serial = "账号" + UserIdMap.getAccountIndex(uid)
        val name = UserIdMap.get(uid)?.showName?.trim().takeUnless { it.isNullOrEmpty() }
            ?: UserIdMap.getMaskName(uid)?.trim().orEmpty()
        val showNumber = getSharedPreferences("config_account_display", Context.MODE_PRIVATE)
            .getBoolean("show_number", true)
        if (!showNumber) return if (name.isEmpty() || name == serial) "未命名账号" else name
        return if (name.isEmpty() || name == serial) serial else "$name · $serial"
    }

    fun updateSubTitle(runType: RunType) {
        uiRunType = runType
        runTypeText = when (runType) {
            RunType.DISABLE -> ViewAppInfo.getAppTitle() + "【" + getString(R.string.disable) + "】"
            RunType.MODEL -> ViewAppInfo.getAppTitle() + "【" + getString(R.string.activated) + "】"
            RunType.PACKAGE -> ViewAppInfo.getAppTitle() + "【检测中】"
        }
    }

    fun sendStatus() {
        isClick = true
        HostBridge.send(this, "status", null, null, false)
    }

    /** 向支付宝进程查询本模块注入状态（不弹 Toast），由 titleRunner 周期性调用 */
    fun sendQueryBroadcast() {
        if (HostBridge.getToken(this) == null) {
            // 无令牌时 HostBridge.send 只会发起配对、不会真的查询；这里留痕，避免现场看不出是没配对
            Log.i("探活#本地无令牌，改为发起配对")
        }
        HostBridge.send(this, "status", null, null, false)
    }

    /**
     * 让注入进程整体重启（重新初始化并重挂 hook），用于必须重挂的开关如「最新接口」；
     * 只重载 AppConfig 的 broadcastReloadConfig() 不够。
     */
    fun broadcastRestart() {
        HostBridge.send(this, "restart", null, null, false)
    }

    /** 通知支付宝进程重载共享配置（日志开关等），使开关在注入进程中即时生效 */
    fun broadcastReloadConfig() {
        HostBridge.send(this, "reloadConfig", null, null, false)
    }

    fun openUrl(url: String) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            startActivity(intent)
        } catch (e: Exception) {
            ToastUtil.show(this, "无法打开链接")
        }
    }

    /** 打开通知设置：包名非法直接拒绝；直达失败退回应用详情页，两者都失败给出明确提示。 */
    fun openNotificationSettings(targetPackage: String): Boolean {
        if (!SystemSettingsPolicy.isValidPackage(targetPackage)) {
            ToastUtil.show(this, SystemSettingsPolicy.notificationInvalidText())
            return false
        }
        try {
            // 直达 Intent 不附 data，避免部分 ROM 因 data 与过滤器不匹配而找不到页面
            startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, targetPackage)
            })
            return true
        } catch (_: Throwable) {
        }
        try {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:$targetPackage")
            })
            return true
        } catch (_: Throwable) {
            ToastUtil.show(this, SystemSettingsPolicy.notificationOpenFailedText())
            return false
        }
    }

    fun toggleLanguage() {
        val appConfig = AppConfig.INSTANCE
        appConfig.languageSimplifiedChinese = !appConfig.languageSimplifiedChinese
        if (saveAppConfigOrToast(this)) {
            LanguageUtil.setLocal(this)
            recreate()
        }
    }

    /** 读取桌面图标隐藏状态：组件查询异常时保守按未隐藏处理，避免设置页直接崩掉。 */
    fun isIconHidden(): Boolean {
        val alias = ComponentName(this, "io.github.daqinshihuang.sesame.ui.MainActivityAlias")
        return try {
            packageManager.getComponentEnabledSetting(alias) == PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        } catch (_: Throwable) {
            false
        }
    }

    /** 按目标状态设置桌面图标可见性，并回读组件状态确认系统真的生效 */
    fun setIconHidden(hidden: Boolean): Boolean {
        val alias = ComponentName(this, "io.github.daqinshihuang.sesame.ui.MainActivityAlias")
        val newState = if (hidden) {
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        } else {
            PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
        }
        return try {
            packageManager.setComponentEnabledSetting(alias, newState, PackageManager.DONT_KILL_APP)
            IconVisibilityPolicy.verify(hidden, isIconHidden())
        } catch (t: Throwable) {
            false
        }
    }

    override fun onPause() {
        super.onPause()
        // 离开前台即停止状态轮询，避免后台无谓广播与泄漏
        handler.removeCallbacks(titleRunner)
        // 仅宿主已报告共享存储不可用时，后台推送有改动的配置
        try {
            io.github.daqinshihuang.sesame.ui.HostBridge.pushConfig(this)
        } catch (_: Throwable) {
        }
    }

    override fun onDestroy() {
        taskAlive = false
        super.onDestroy()
        handler.removeCallbacks(titleRunner)
        runTypeProbeGeneration++
        ViewAppInfo.setRunTypeListener(null)
        try {
            unregisterReceiver(broadcastReceiver)
        } catch (e: Exception) {
            // 未注册成功时注销会抛，属正常路径，留痕即可
            Log.debug("unregisterReceiver: " + e)
        }
    }
}

@Composable
fun MainScreen(activity: MiuixMainActivity) {
    val context = LocalContext.current
    var selectedTab by remember { mutableIntStateOf(0) }
    // 与切号顺序页一致：拖动账号时锁住外层滚动，避免滚动容器抢走纵向手势
    var configDragging by remember { mutableStateOf(false) }

    LaunchedEffect(context) { LiquidGlass.ensureLoaded(context) }
    val activeTheme = ThemePrefs.activeTheme
    val homeOnlyOverride = ThemePrefs.replaceHomeOnly
    val layout = io.github.daqinshihuang.sesame.ui.theme.layouts.resolveNativeLayout(activeTheme)
    if (layout != null && (!homeOnlyOverride || selectedTab == 0)) {
        io.github.daqinshihuang.sesame.ui.theme.layouts.NativeThemeScreen(activity, layout, selectedTab) {
            selectedTab = it
        }
        return
    }
    val declarativeTheme = activeTheme.takeIf { it.isDeclarative && (!homeOnlyOverride || selectedTab == 0) }
    val tabPageId = when (selectedTab) {
        0 -> "home"
        1 -> "logs"
        2 -> "config"
        3 -> "settings"
        else -> ""
    }
    val customPage = declarativeTheme?.pages?.get(tabPageId)
    val hideBottomNav = declarativeTheme != null && tabPageId in declarativeTheme.navHideOn
    val floatingNav = LiquidGlass.floatingNavEnabled
    // 底栏沉浸后内容会延伸到系统导航栏下方，滚动区域末尾补上导航栏高度，避免最后一行被按键永久遮住
    val navBarInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val pageBackground = MiuixTheme.colorScheme.surface
    val pageAccent = MiuixTheme.colorScheme.primary
    // 内置主题选了壁纸时，每个 tab 都铺光带，玻璃卡片与底栏在任何页面都有东西可透
    val backdropActive = LocalActiveBackdrop.current != BackdropStyle.NONE
    // 第三方 LiquidBottomTabs 使用 Kyant 采样真实滚动内容；底栏是内容层的兄弟节点，不会录进快照。
    val dockContentBackdrop = rememberDockLayerBackdrop()
    // 卡片不能消费自己所在的 LayerBackdrop（自采样会被官方跳过）；
    // 页面本身是纯色底，用独立采样层提供同样的真实模糊/折射采样源。
    val cardBackdrop = rememberLayerBackdrop(backgroundColor = pageBackground)
    // 卡片采样层与是否悬浮底栏无关；否则关闭底栏后卡片只剩纯色采样，看起来就是白卡。
    val useGlassBackdrop = LiquidGlass.effectiveLevel != GlassLevel.OFF && LiquidGlass.realGlassSupported
    // 第三方底栏在 Android 12 也能用系统模糊，按第三方逻辑单独判断是否录制内容。
    val dockGlassActive = LiquidGlass.effectiveLevel != GlassLevel.OFF && LiquidGlass.backdropSampling

    Scaffold(
        bottomBar = {
            // 关闭「悬浮底栏」时回退到库自带的贴底导航栏；声明式主题可指定某些页面隐藏底栏
            if (!floatingNav && !hideBottomNav) {
                NavigationBar {
                    val icons = listOf(
                        Icons.Filled.Home to "首页",
                        Icons.Filled.Description to "日志",
                        Icons.Filled.Tune to "配置",
                        Icons.Filled.Settings to "设置"
                    )
                    icons.forEachIndexed { index, (icon, label) ->
                        NavigationBarItem(
                            selected = selectedTab == index,
                            onClick = {
                                selectedTab = index
                                if (index == 0) activity.refreshStatistics()
                            },
                            icon = icon,
                            label = label
                        )
                    }
                }
            }
        },
        containerColor = if (customPage != null) Color.Transparent else pageBackground,
        // 底部不再预留系统导航栏的高度：内容与页面底色一直铺到屏幕底部，
        // 三键导航栏透明悬浮在内容之上，滚动时内容从按键下方穿过。
        contentWindowInsets = WindowInsets.safeDrawing.only(
            WindowInsetsSides.Top + WindowInsetsSides.Horizontal
        )
    ) { padding ->
        if (customPage != null && declarativeTheme != null) {
            // 声明式 UI 主题页面：由主题包 JSON 描述的组件树渲染，与上游 Miuix 页面/配色解耦
            Box(Modifier.fillMaxSize()) {
                ThemeSectionFontScale(tabPageId) {
                    ThemeDeclarativePageHost(
                        activity = activity,
                        theme = declarativeTheme,
                        page = customPage,
                        onOpenTab = { tab ->
                            selectedTab = tab
                            if (tab == 0) activity.refreshStatistics()
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }
                if (declarativeTheme != null && (tabPageId == "settings" || hideBottomNav)) {
                    ThemeManagerEscapeChip(
                        theme = declarativeTheme,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .statusBarsPadding()
                            .padding(top = 8.dp, end = 12.dp)
                    )
                }
                // 声明式主题页面上方同样保留悬浮底栏（除非该页面被 nav.hideOn 隐藏）
                if (floatingNav && !hideBottomNav) {
                    FloatingGlassNavBar(
                        backdrop = null,
                        items = listOf(
                            GlassNavItem(Icons.Filled.Home, "首页"),
                            GlassNavItem(Icons.Filled.Description, "日志"),
                            GlassNavItem(Icons.Filled.Tune, "配置"),
                            GlassNavItem(Icons.Filled.Settings, "设置")
                        ),
                        selectedIndex = selectedTab,
                        onSelect = { tab ->
                            selectedTab = tab
                            if (tab == 0) activity.refreshStatistics()
                        },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(horizontal = 16.dp)
                            .padding(bottom = 12.dp + navBarInset)
                    )
                }
            }
        } else {
        CompositionLocalProvider(LocalLiquidGlassBackdrop provides cardBackdrop) {
            BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
                val dockSize = DockSize(maxWidth, maxHeight, floatingNav, LocalDensity.current.fontScale)
                if (useGlassBackdrop) {
                    // 卡片采样层与可见页面使用同一张壁纸，不能只给采样层铺底色。
                    if (backdropActive || selectedTab == 0) {
                        GlassAmbientBackground(
                            dark = glassContentDark(pageBackground.luminance() < 0.35f),
                            accent = pageAccent,
                            modifier = Modifier.fillMaxSize().layerBackdrop(cardBackdrop)
                        )
                    } else {
                        Box(Modifier.fillMaxSize().layerBackdrop(cardBackdrop).background(pageBackground))
                    }
                }
                Box(
                    Modifier
                        .fillMaxSize()
                        .then(
                            if (dockGlassActive) {
                                Modifier.dockLayerBackdrop(dockContentBackdrop)
                            } else if (backdropActive) {
                                Modifier
                            } else {
                                Modifier.background(pageBackground)
                            }
                        )
                ) {
                    if (backdropActive || ((useGlassBackdrop || dockGlassActive) && selectedTab == 0)) {
                        GlassAmbientBackground(
                            dark = glassContentDark(pageBackground.luminance() < 0.35f),
                            accent = pageAccent,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    // 日志页进过一次就常驻：切回来直接是上次的列表，不会再出现「加载中」空窗；
                    // 隐藏时靠 active=false 停掉每秒的增量读取，不占后台开销。
                    var logEverOpened by remember { mutableStateOf(selectedTab == 1) }
                    LaunchedEffect(selectedTab) { if (selectedTab == 1) logEverOpened = true }
                    if (logEverOpened) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .graphicsLayer { alpha = if (selectedTab == 1) 1f else 0f }
                        ) {
                            // 日志 tab 全屏嵌入日志查看页（横向分类条 + 日志列表），
                            // 自管理滚动，不套外层 verticalScroll；embedded 模式不再重复预留状态栏
                            ThemeSectionFontScale("logs") {
                                LogScreen(
                                    activity, LogType.RUNTIME, embedded = true, active = selectedTab == 1,
                                    bottomInset = (if (floatingNav) 88.dp else 12.dp) + navBarInset
                                )
                            }
                        }
                    }
                    if (selectedTab != 1) {
                        Column(
                            Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState(), enabled = !configDragging)
                                .padding(horizontal = 16.dp, vertical = 12.dp)
                                // 悬浮底栏时留出高度，最后一项不会被永久遮住；
                                // 滚动过程中内容从底栏下方穿过，形成玻璃透视区
                                .padding(bottom = (if (floatingNav) 88.dp else 12.dp) + navBarInset)
                        ) {
                            ThemeSectionFontScale(when (selectedTab) { 0 -> "home"; 2 -> "config"; else -> "settings" }) {
                                when (selectedTab) {
                                    0 -> HomeTab(activity)
                                    2 -> ConfigTab(activity) { configDragging = it }
                                    3 -> SettingsTab(activity)
                                }
                            }
                        }
                    }
                }

                if (floatingNav && !hideBottomNav) {
                    // 与第三方主题完全同款 LiquidBottomTabs：选中圆滴、图标样式、磨砂与折射均由同一组件负责。
                    CompositionLocalProvider(
                        LocalCrystal provides CrystalColors(
                            dark = glassContentDark(pageBackground.luminance() < 0.35f),
                            primary = glassAmbientAccent(pageAccent)
                        )
                    ) {
                        SesameLiquidDock(
                            backdrop = dockContentBackdrop,
                            size = dockSize,
                            selectedIndex = selectedTab,
                            onSelect = { tab ->
                                selectedTab = tab
                                // 切回首页时刷新数据统计，避免停留在旧值
                                if (tab == 0) activity.refreshStatistics()
                            },
                            // 只关闭内置页选中胶囊的色散，消除上下缘黄蓝亮线；第三方主题保持原效果。
                            capsuleChromaticAberration = false,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(horizontal = dockSize.margin)
                                .widthIn(max = dockSize.maxWidth)
                                // 内容已铺到屏幕底部，这里上移一个系统导航栏高度，避免和悬浮的三键按键重叠
                                .padding(bottom = 12.dp + navBarInset)
                        )
                    }
                }
            }
        }
        }
    }
}

@Composable
fun HomeTab(activity: MiuixMainActivity) {
    val context = LocalContext.current
    // 订阅 Compose state：onServiceBind / 状态广播到达时会自动重组刷新首页状态
    val activated = activity.uiRunType == RunType.MODEL
    val version = ViewAppInfo.getAppVersion()

    // 标题与加载状态合并成一张主页横幅；示意图只表达排版，正文仍按统一边线对齐。
    val scheme = MiuixTheme.colorScheme
    val darkCard = LocalHostThemeStyle.current?.dark
        ?: glassContentDark(scheme.surface.luminance() < 0.35f)
    val statusText = if (darkCard) Color(0xFFA5D6A7) else Color(0xFF2E7D32)
    val statusIcon = if (darkCard) Color(0xFF81C784) else Color(0xFF2E7D32)
    GlassCardColumn(
        modifier = Modifier.fillMaxWidth(),
        // 首页试点：叠加底栏胶囊同款浅亮玻璃面，卡片才有「玻璃浮在背景上」的凸面感
        specular = true
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            // 标题与状态分居两端；「有新版」放在正中间，检测到更新才出现。
            Box(Modifier.fillMaxWidth()) {
                Text(
                    text = "芝麻粒-F",
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    color = statusText,
                    modifier = Modifier.align(Alignment.CenterStart)
                )
                Text(
                    text = when (activity.uiRunType) {
                        RunType.MODEL -> "已激活"
                        RunType.PACKAGE -> "检测中"
                        RunType.DISABLE -> "已关闭"
                    },
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    color = statusText,
                    modifier = Modifier.align(Alignment.CenterEnd)
                )
                if (hasUpdateState.value) {
                    Text(
                        text = "🔔 有新版",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = statusText,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .background(
                                statusText.copy(alpha = if (darkCard) 0.20f else 0.12f),
                                RoundedCornerShape(percent = 50)
                            )
                            .clickable {
                                AppUpdateManager.openDialog(context)
                            }
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 版本和 API 共用同一左边线，不随右侧图标有无而偏移。
                Column {
                    Text(
                        text = "$version (${io.github.daqinshihuang.sesame.BuildConfig.VERSION_CODE})",
                        style = MiuixTheme.textStyles.body2,
                        color = statusText
                    )
                    Text(
                        text = "API 102",
                        style = MiuixTheme.textStyles.body2,
                        color = statusText
                    )
                }
                if (activated) {
                    Image(
                        imageVector = Icons.Filled.CheckCircle,
                        contentDescription = null,
                        modifier = Modifier.size(48.dp),
                        alignment = Alignment.Center,
                        colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(statusIcon)
                    )
                }
            }
        }
    }
    Spacer(Modifier.height(16.dp))

    SmallTitle(text = "运行环境")
    CardColumn(specular = true) {
        // 不再放「模块状态」「版本」两行：顶部绿色 banner 已经显示激活状态与版本，重复
        StatusRow("SDK API", Build.VERSION.SDK_INT.toString())
        StatusRow("设备", MiuixMainActivity.getDeviceDisplayName())
        StatusRow("系统架构", Build.SUPPORTED_ABIS?.firstOrNull() ?: "")
        val injection = activity.frameworkInjection
        val frameworkDisplay = if (injection.isNullOrBlank() || activity.frameworkName.contains(injection)) {
            activity.frameworkName
        } else {
            "${activity.frameworkName} $injection"
        }
        StatusRow(
            when (activity.frameworkRoot) {
                true -> "root"
                false -> "免root"
                null -> "框架"
            },
            frameworkDisplay
        )
        val buildState = githubBuildState.value
        StatusRow(
            "GitHub 构建校验",
            when (buildState) {
                GitHubApkVerifier.State.MATCH -> "通过"
                GitHubApkVerifier.State.MISMATCH -> "不通过"
                GitHubApkVerifier.State.UNKNOWN -> "未知"
                null -> "检测中"
            },
            if (buildState == GitHubApkVerifier.State.MISMATCH) Color(0xFFD32F2F) else null
        )
    }
    Spacer(Modifier.height(16.dp))

    SmallTitle(text = "数据统计")
    CardColumn(specular = true) {
        StatisticsTable(activity)
    }
    Spacer(Modifier.height(16.dp))
}

@Composable
fun StatusRow(label: String, value: String, valueColor: Color? = null) {
    // 左右补 16dp，对齐设置页的行（SwitchPreference/ArrowPreference 自带 insideMargin 的左右留白）；
    // 上下**故意**保持 8dp：首页运行环境行距拉到 16dp 会让首屏显示不全
    // 字号字重取 miuix 行样式 token（标题 headline1、摘要 body2），与配置/设置页的 preference 行一致
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MiuixTheme.textStyles.headline1,
            color = MiuixTheme.colorScheme.onBackground
        )
        Text(
            text = value,
            style = MiuixTheme.textStyles.body2,
            color = valueColor ?: MiuixTheme.colorScheme.primary
        )
    }
}

/** 首页「数据统计」的一块：标签 + 该账号的数据；userId 为空表示全部账号合计 */
data class StatisticsPage(val userId: String?, val label: String, val statistics: Statistics)

@Composable
fun StatisticsTable(activity: MiuixMainActivity) {
    // 订阅 statisticsVersion：load / 广播刷新后自增,触发本表重组读取最新数据
    activity.statisticsVersion
    val pages = activity.statisticsPages
    if (pages.isEmpty()) {
        return
    }
    // 左右滑动切换账号，默认停在当前登录账号。
    // 循环滑动：页数取超大值、真实下标取模，滑到最后一页继续滑就回到第一页（两个方向都能一直滑）。
    // 起始页对齐到 0，并放在中间，使左右两侧都有足够页可滑。
    val initialPage = remember(pages.size) {
        val base = Int.MAX_VALUE / 2
        base - base % pages.size
    }
    val pagerState = rememberPagerState(initialPage = initialPage, pageCount = { Int.MAX_VALUE })
    // 登录账号变化时归位，同账号刷新数值保留手动翻页。
    LaunchedEffect(pages.map { it.userId }) {
        pagerState.scrollToPage(initialPage)
    }
    val current = pagerState.currentPage % pages.size
    Column(
        Modifier
            .fillMaxWidth()
            // 左右补 16dp：卡片( CardColumn )自带的 16dp 之外，再补上行内边距，
            // 让表格文字与「模块状态」那些行的标签左边界对齐（都是 48dp），否则整块会贴着卡片边缘更靠左
            // 上下补 16dp：卡片本身不带内边距（各部分自备留白），不补的话表头会贴住卡片上边缘
            .padding(horizontal = 16.dp, vertical = 16.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = pages[current].label,
                style = MiuixTheme.textStyles.headline1,
                color = MiuixTheme.colorScheme.primary
            )
            Spacer(Modifier.weight(1f))
            if (pages.size > 1) {
                // 明示这一块可以左右滑动，否则用户不知道还有别的账号
                Text(
                    text = "${current + 1}/${pages.size}  左右滑动",
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
            }
        }
        HorizontalPager(state = pagerState, modifier = Modifier.fillMaxWidth()) { page ->
            StatisticsGrid(pages[page % pages.size].statistics)
        }
    }
}

/** 单个账号（或合计）的统计表：行=项目、列=今日/本月/今年 */
@Composable
private fun StatisticsGrid(statistics: Statistics) {
    val rows: List<Pair<String, (TimeType) -> Int>> = listOf(
        "收" to { t -> statistics.dataOf(t, DataType.COLLECTED) },
        "帮" to { t -> statistics.dataOf(t, DataType.HELPED) },
        "浇" to { t -> statistics.dataOf(t, DataType.WATERED) },
        "被水" to { t -> statistics.dataOf(t, DataType.WATEREDCOUNT) },
        "浇水" to { t -> statistics.dataOf(t, DataType.WATERINGCOUNT) }
    )
    val columns = listOf(TimeType.DAY, TimeType.MONTH, TimeType.YEAR)
    val headers = listOf("今日", "本月", "今年")

    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth()) {
            Box(Modifier.weight(1f))
            headers.forEach { header ->
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    // 列标题：与行内说明同级（body2），不再用硬编码 13sp
                    Text(
                        text = header,
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.primary,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
        rows.forEach { (label, valueOf) ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.weight(1f)) {
                    // 行标签用 headline1：与「模块状态」等 preference 行的标题同级
                    Text(text = label, style = MiuixTheme.textStyles.headline1, color = MiuixTheme.colorScheme.onBackground)
                }
                columns.forEach { timeType ->
                    val value = valueOf(timeType)
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        // 数值用 body2：与 preference 行的摘要/值同级（原来硬编码 15sp，夹在 14sp/17sp 之间最显割裂）
                        Text(text = value.toString(), style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onBackground)
                    }
                }
            }
        }
    }
}

@Composable
fun LogRecordSettings(
    onReloadConfig: () -> Unit,
    onOpenLog: (LogType) -> Unit
) {
    val context = LocalContext.current
    val clearLogAsync = rememberLogClearer()
    CardColumn {
        ModuleLogSwitch(LogType.TOTAL, "所有模块的结果汇总", onReloadConfig, onOpenLog, clearLogAsync)
        var forest by remember { mutableStateOf(AppConfig.INSTANCE.enableForestLog ?: true) }
        LogSwitchRow("森林记录", forest, onClick = { onOpenLog(LogType.FOREST) }) {
            forest = it
            AppConfig.INSTANCE.enableForestLog = it
            saveAppConfigOrToast(context)
            onReloadConfig()
            if (!it) clearLogAsync("forest")
        }
        ModuleLogSwitch(LogType.MODULE_FRIEND, null, onReloadConfig, onOpenLog, clearLogAsync)
        var farm by remember { mutableStateOf(AppConfig.INSTANCE.enableFarmLog ?: true) }
        LogSwitchRow("庄园记录", farm, onClick = { onOpenLog(LogType.FARM) }) {
            farm = it
            AppConfig.INSTANCE.enableFarmLog = it
            saveAppConfigOrToast(context)
            onReloadConfig()
            if (!it) clearLogAsync("farm")
        }
        var goldenBeans by remember { mutableStateOf(AppConfig.INSTANCE.enableGoldenBeansLog ?: true) }
        LogSwitchRow("金豆记录", goldenBeans, onClick = { onOpenLog(LogType.GOLDENBEANS) }) {
            goldenBeans = it
            AppConfig.INSTANCE.enableGoldenBeansLog = it
            saveAppConfigOrToast(context)
            onReloadConfig()
            if (!it) clearLogAsync("goldenbeans")
        }
        var other by remember { mutableStateOf(AppConfig.INSTANCE.enableOtherLog ?: true) }
        LogSwitchRow("其他记录", other, onClick = { onOpenLog(LogType.OTHER) }) {
            other = it
            AppConfig.INSTANCE.enableOtherLog = it
            saveAppConfigOrToast(context)
            onReloadConfig()
            if (!it) clearLogAsync("other")
        }
        var info by remember { mutableStateOf(AppConfig.INSTANCE.enableInfoLog ?: true) }
        LogSwitchRow("信息记录", info, onClick = { onOpenLog(LogType.INFO) }) {
            info = it
            AppConfig.INSTANCE.enableInfoLog = it
            saveAppConfigOrToast(context)
            onReloadConfig()
            if (!it) clearLogAsync("info")
        }
        var debug by remember { mutableStateOf(AppConfig.INSTANCE.enableDebugLog ?: false) }
        LogSwitchRow(
            "抓包记录", debug,
            onClick = { onOpenLog(LogType.DEBUG) },
            // 同时是 /debugHandler 的门禁：开了等于允许 PC 端打任意 RPC
            summary = "同时允许 PC 调试"
        ) {
            debug = it
            AppConfig.INSTANCE.enableDebugLog = it
            saveAppConfigOrToast(context)
            if (it) {
                // 副本由宿主写入，未配对时只能等它下次加载
                if (!HostBridge.isPaired(context)) {
                    ToastUtil.show(context, "已开启，打开支付宝后生效")
                }
            } else {
                // 关闭即撤销副本：宿主那条 reloadConfig 在未配对、宿主未运行或频控命中时都不生效
                HostBridge.revokeMirrorToken(context)
            }
            onReloadConfig()
            // 关闭时**不清空** debug 日志：抓到的包是排查证据，要清空请到日志页点「删除」
        }
        var error by remember { mutableStateOf(AppConfig.INSTANCE.enableViewErrorLog ?: true) }
        LogSwitchRow("异常日志", error, onClick = { onOpenLog(LogType.ERROR) }) {
            error = it
            AppConfig.INSTANCE.enableViewErrorLog = it
            saveAppConfigOrToast(context)
            onReloadConfig()
            if (!it) clearLogAsync("error")
        }
        var runtime by remember { mutableStateOf(AppConfig.INSTANCE.enableViewRuntimeLog ?: true) }
        LogSwitchRow("运行日志", runtime, onClick = { onOpenLog(LogType.RUNTIME) }) {
            runtime = it
            AppConfig.INSTANCE.enableViewRuntimeLog = it
            saveAppConfigOrToast(context)
            onReloadConfig()
            if (!it) clearLogAsync("runtime")
        }
    }
}

@Composable
private fun ModuleLogSwitch(
    logType: LogType,
    summary: String?,
    onReloadConfig: () -> Unit,
    onOpenLog: (LogType) -> Unit,
    clearLogAsync: (String) -> Unit
) {
    val context = LocalContext.current
    val code = if (logType == LogType.TOTAL) "TOTAL" else logType.name.removePrefix("MODULE_")
    var enabled by remember(logType) { mutableStateOf(AppConfig.INSTANCE.isModuleLogEnabled(code)) }
    LogSwitchRow(logType.displayName, enabled, summary = summary, onClick = { onOpenLog(logType) }) {
        enabled = it
        AppConfig.INSTANCE.setModuleLogEnabled(code, it)
        saveAppConfigOrToast(context)
        onReloadConfig()
        if (!it) clearLogAsync(logType.prefix)
    }
}

/** 日志留存：保留天数与窗口显示条数，放在设置页「功能」卡片下方。 */
@Composable
fun LogRetentionSettings(onReloadConfig: () -> Unit) {
    val context = LocalContext.current
    SmallTitle(text = "留存")
    CardColumn {
        var keepDays by remember {
            mutableFloatStateOf((AppConfig.INSTANCE.logKeepDays ?: 3).coerceIn(1, 30).toFloat())
        }
        SliderModePreference(
            title = "保留天数",
            summary = "超过 ${keepDays.roundToInt()} 天的日志会自动清理",
            value = keepDays,
            valueRange = 1f..30f,
            onValueChange = { keepDays = it },
            onValueChangeFinished = {
                val value = SystemSettingsPolicy.clampKeepDays(keepDays.roundToInt())
                keepDays = value.toFloat()
                val previous = AppConfig.INSTANCE.logKeepDays ?: SystemSettingsPolicy.DEFAULT_LOG_KEEP_DAYS
                if (SystemSettingsPolicy.shouldPersist(previous, value)) {
                    AppConfig.INSTANCE.logKeepDays = value
                    if (saveAppConfigOrToast(context)) {
                        onReloadConfig()
                    } else {
                        AppConfig.INSTANCE.logKeepDays = previous
                        keepDays = SystemSettingsPolicy.clampKeepDays(previous).toFloat()
                    }
                }
            }
        )
        var maxEntries by remember {
            mutableFloatStateOf((AppConfig.INSTANCE.logMaxEntries ?: 500).coerceIn(50, 10000).toFloat())
        }
        SliderModePreference(
            title = "显示条数",
            summary = "更改后重新打开日志生效",
            value = maxEntries,
            valueRange = 50f..10000f,
            onValueChange = { maxEntries = it },
            onValueChangeFinished = {
                val value = SystemSettingsPolicy.clampMaxEntries(maxEntries.roundToInt())
                maxEntries = value.toFloat()
                val previous = AppConfig.INSTANCE.logMaxEntries ?: SystemSettingsPolicy.DEFAULT_LOG_MAX_ENTRIES
                if (SystemSettingsPolicy.shouldPersist(previous, value)) {
                    AppConfig.INSTANCE.logMaxEntries = value
                    if (saveAppConfigOrToast(context)) {
                        onReloadConfig()
                    } else {
                        AppConfig.INSTANCE.logMaxEntries = previous
                        maxEntries = SystemSettingsPolicy.clampMaxEntries(previous).toFloat()
                    }
                }
            }
        )

        var blacklistReset by remember {
            mutableStateOf(AppConfig.INSTANCE.blacklistResetEnabled ?: false)
        }
        SwitchPreference(
            title = "黑名单重置",
            summary = "自动取消勾选所有黑名单（按时间00:00时执行）",
            checked = blacklistReset,
            onCheckedChange = { enabled ->
                val previous = AppConfig.INSTANCE.blacklistResetEnabled ?: false
                val previousNext = AppConfig.INSTANCE.blacklistResetNextAt ?: 0L
                AppConfig.INSTANCE.blacklistResetEnabled = enabled
                if (enabled) {
                    AppConfig.INSTANCE.scheduleBlacklistResetFromNow()
                }
                if (saveAppConfigOrToast(context)) {
                    blacklistReset = enabled
                    onReloadConfig()
                } else {
                    // 保存失败回滚开关与调度时间，界面与磁盘保持一致
                    AppConfig.INSTANCE.blacklistResetEnabled = previous
                    AppConfig.INSTANCE.blacklistResetNextAt = previousNext
                }
            }
        )
        if (blacklistReset) {
            var resetDays by remember {
                mutableFloatStateOf(SettingsFunctionPolicy.clampDays(AppConfig.INSTANCE.blacklistResetDays ?: 1).toFloat())
            }
            SliderModePreference(
                title = "黑名单周期",
                summary = "到达所选周期后的 00:00 执行",
                value = resetDays,
                valueRange = 1f..30f,
                onValueChange = { resetDays = it },
                onValueChangeFinished = {
                    val value = SettingsFunctionPolicy.clampDays(resetDays.roundToInt())
                    resetDays = value.toFloat()
                    val previous = AppConfig.INSTANCE.blacklistResetDays ?: SystemSettingsPolicy.DEFAULT_RESET_DAYS
                    if (SystemSettingsPolicy.shouldPersist(previous, value)) {
                        val previousNext = AppConfig.INSTANCE.blacklistResetNextAt ?: 0L
                        AppConfig.INSTANCE.blacklistResetDays = value
                        AppConfig.INSTANCE.scheduleBlacklistResetFromNow()
                        if (saveAppConfigOrToast(context)) {
                            onReloadConfig()
                        } else {
                            AppConfig.INSTANCE.blacklistResetDays = previous
                            AppConfig.INSTANCE.blacklistResetNextAt = previousNext
                            resetDays = SettingsFunctionPolicy.clampDays(previous).toFloat()
                        }
                    }
                }
            )
        }
    }
    Spacer(Modifier.height(16.dp))
}

/**
 * 独立「日志开关」页：设置-功能-日志开关进入。
 * 与日志页共享同一份配置，改完立即广播宿主重载。
 */
class MiuixLogSettingsActivity : MiuixBaseActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val host = this
        setAppContent {
            Scaffold(
                topBar = { LogTopBar(title = "日志开关", onBack = { finish() }) },
                containerColor = glassPageContainerColor()
            ) { padding ->
                Column(
                    Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .verticalScroll(rememberScrollState())
                        .padding(top = 8.dp)
                ) {
                    LogRecordSettings(
                        onReloadConfig = { HostBridge.send(host, "reloadConfig", null, null, false) },
                        onOpenLog = { type ->
                            host.startActivity(
                                Intent(host, MiuixLogViewerActivity::class.java)
                                    .putExtra(LogType.EXTRA_LOG_TYPE, type.name)
                            )
                        }
                    )
                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }
}

/** 关闭日志开关时的清理由 IO 线程完成，异常留痕并提示，避免在主线程删日志文件。 */
@Composable
private fun rememberLogClearer(): (String) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    return { name ->
        scope.launch(Dispatchers.IO) {
            try {
                FileUtil.clearLog(name)
            } catch (t: Throwable) {
                Log.printStackTrace(t)
                ToastUtil.show(context.applicationContext, SettingsFunctionPolicy.logClearFailedText(name))
            }
        }
    }
}

/** 日志条目行：点按整行进详情，右侧开关控制是否记录；用库的 SwitchPreference 保证字体与设置页一致。
 * <p>insideMargin 覆写为 8dp（库默认 16dp）贴合原行距；它没有 onClick，外层再套一层可点区域。
 */
@Composable
fun LogSwitchRow(
    title: String,
    checked: Boolean,
    onClick: () -> Unit,
    summary: String? = null,
    onCheckedChange: (Boolean) -> Unit
) {
    Box(Modifier.fillMaxWidth()) {
        SwitchPreference(
            title = title,
            summary = summary,
            checked = checked,
            onCheckedChange = onCheckedChange,
            // 覆写库默认的 16dp 上下内边距，尽量贴近日志页原来的行距（左右仍是 16dp，与设置页一致）
            insideMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
        )
        // 库的 preference 行自带 clickable/ripple，会把触摸吞掉（实测套在外层的 clickable 收不到事件），
        // 所以压在它**上层**盖一层透明可点区域：只盖标题侧，右侧给开关留出 72dp，
        // 这样"点标题进日志、点开关只切开关"
        Box(
            Modifier
                .matchParentSize()
                .padding(end = 72.dp)
                .clickable(onClick = onClick)
                // 这层盖在库的 SwitchPreference 之上，miuix 0.9.4 的 semantics 合并会把下层的行标题吞掉
                // （无障碍树里读不到「森林记录」等标题），这里把标题补回语义
                .semantics { contentDescription = title }
        )
    }
}

/** 打开日志查看器(显示指定日志类型的全部条目) */
fun openLog(activity: MiuixMainActivity, logType: LogType) {
    try {
        activity.startActivity(
            Intent(activity, MiuixLogViewerActivity::class.java)
                .putExtra(LogType.EXTRA_LOG_TYPE, logType.name)
        )
    } catch (t: Throwable) {
        Log.printStackTrace(t)
    }
}

/**
 * 可左滑露出「删除」的账号行。
 * <p>miuix 0.9.4 没有滑动组件，这里用 Animatable + detectHorizontalDragGestures 自绘：
 * 内容整体左移、露出底层的删除区；同一时间只允许一行展开（由外部 revealedKey 控制）。
 * <p>行里的 ArrowPreference 自带 clickable，只消费点按、不消费移动，所以父级仍能拿到拖动事件。
 */
@Composable
internal fun SwipeRevealRow(
    rowKey: String,
    revealedKey: String?,
    onRevealChange: (String?) -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val actionWidth = 88.dp
    val actionWidthPx = with(LocalDensity.current) { actionWidth.toPx() }
    val offsetX = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val revealed = revealedKey == rowKey

    LaunchedEffect(revealed) {
        offsetX.animateTo(if (revealed) -actionWidthPx else 0f, tween(180))
    }

    Box(
        modifier
            .fillMaxWidth()
            .clipToBounds()
    ) {
        // 底层：删除操作区。只有开始左滑后才组合出来——miuix 的 preference 行本身不画背景，
        // 常驻的话会从卡片底色里透出来，看起来像「没滑动就展开」
        if (offsetX.value < -0.5f) {
            Row(
                Modifier.matchParentSize(),
                horizontalArrangement = Arrangement.End
            ) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .width(actionWidth)
                        .background(Color(0xFFD93A3A))
                        .clickable {
                            onRevealChange(null)
                            onDelete()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text("删除", color = Color.White)
                }
            }
        }
        // 上层：行内容，跟着手指平移
        Box(
            Modifier
                .offset { IntOffset(offsetX.value.roundToInt(), 0) }
                .pointerInput(rowKey) {
                    detectHorizontalDragGestures(
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            scope.launch {
                                offsetX.snapTo((offsetX.value + dragAmount).coerceIn(-actionWidthPx, 0f))
                            }
                        },
                        onDragEnd = {
                            val shouldReveal = offsetX.value <= -actionWidthPx / 2f
                            onRevealChange(if (shouldReveal) rowKey else null)
                            scope.launch {
                                offsetX.animateTo(if (shouldReveal) -actionWidthPx else 0f, tween(180))
                            }
                        },
                        onDragCancel = {
                            val shouldReveal = offsetX.value <= -actionWidthPx / 2f
                            onRevealChange(if (shouldReveal) rowKey else null)
                            scope.launch {
                                offsetX.animateTo(if (shouldReveal) -actionWidthPx else 0f, tween(180))
                            }
                        }
                    )
                }
        ) {
            content()
        }
    }
}

internal class AccountDisplaySettings(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("config_account_display", Context.MODE_PRIVATE)
    var showNumber by mutableStateOf(prefs.getBoolean("show_number", true))
        private set
    private var roles by mutableStateOf(AccountRoles(
        prefs.getString("primary_uid", null),
        if (prefs.contains("show_roles")) prefs.getBoolean("show_roles", false) else null
    ))
    val primaryUid get() = roles.primaryUid
    val showRoles get() = roles.enabled
    val visiblePrimaryUid get() = roles.visiblePrimaryUid

    fun changeRoleVisibility(show: Boolean) {
        roles = roles.copy(visible = show)
        prefs.edit().putBoolean("show_roles", show).apply()
    }
    var editing by mutableStateOf(false)

    fun changeNumberVisibility(show: Boolean) {
        showNumber = show
        prefs.edit().putBoolean("show_number", show).apply()
    }

    fun choosePrimary(uid: String?) {
        roles = roles.copy(primaryUid = uid, visible = showRoles)
        prefs.edit().putString("primary_uid", uid).putBoolean("show_roles", showRoles).apply()
    }
}

@Composable
internal fun AccountDisplayDialog(
    settings: AccountDisplaySettings,
    items: List<Triple<String?, String, String?>>,
    onDisplayChanged: () -> Unit = {}
) {
    Dialog(onDismissRequest = { settings.editing = false }) {
        GlassDialogCard(contentPadding = PaddingValues(vertical = 10.dp)) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("账号设置", modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    fontWeight = FontWeight.Bold, color = MiuixTheme.colorScheme.onBackground)
                SwitchPreference(title = "显示账号编号", checked = settings.showNumber,
                    onCheckedChange = { show -> settings.changeNumberVisibility(show); onDisplayChanged() })
                SwitchPreference(
                    title = "显示主号和小号",
                    summary = "关闭后隐藏配置页和日志中的标记，保留主号选择",
                    checked = settings.showRoles,
                    onCheckedChange = settings::changeRoleVisibility
                )
                if (settings.showRoles) {
                    val hint = if (items.none { it.first != null }) "同步支付宝账号后即可选择主号"
                        else "请选择一个主号，其余账号将标为小号"
                    Text(hint, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 13.sp)
                    items.forEach { (uid, title, summary) ->
                        if (uid != null) RadioButtonPreference(
                            title = title, summary = summary, selected = uid == settings.primaryUid,
                            onClick = { settings.choosePrimary(uid); onDisplayChanged() })
                    }
                }
                Text("完成", color = MiuixTheme.colorScheme.primary, fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.End).clickable { settings.editing = false }
                        .padding(horizontal = 22.dp, vertical = 14.dp))
            }
        }
    }
}

/** 两种配置页共用同一份展示数据，打开和删除配置仍以 UID 为准。 */
internal fun configAccountRows(): List<Triple<String?, String, String?>> {
    val rows = ArrayList<Triple<String?, String, String?>>()
    try {
        val accounts = AccountSwitchConfig.getAccountSwitchAccounts().withIndex().associateBy { it.value.uid }
        val dirs = FileUtil.CONFIG_DIRECTORY_FILE.listFiles().orEmpty().filter { it.isDirectory }
        val ordered = dirs.sortedWith(compareBy(
            { accounts[it.name]?.value?.displayNumber?.takeIf { n -> n > 0 } ?: Int.MAX_VALUE },
            { accounts[it.name]?.index ?: Int.MAX_VALUE },
            { it.name }
        ))
        val usedNumbers = accounts.values.mapNotNull { it.value.displayNumber.takeIf { n -> n > 0 } }.toMutableSet()
        var nextNumber = 1
        ordered.forEach { dir ->
            val uid = dir.name
            val self = UserIdMap.peekSelf(uid)
            val saved = accounts[uid]
            val number = saved?.value?.displayNumber?.takeIf { it > 0 }
                ?: run {
                    while (nextNumber in usedNumbers) nextNumber++
                    usedNumbers.add(nextNumber)
                    nextNumber++
                }
            val title = NativeTabPolicy.displayLabel(self?.nickName, saved?.value?.name, uid)
            val summary = NativeTabPolicy.accountSummary(number, saved?.value?.loginId, self?.account)
            rows.add(Triple(uid, title, summary))
        }
    } catch (e: Exception) {
        Log.printStackTrace(e)
    }
    rows.add(0, Triple(null, "默认", if (rows.isEmpty()) NativeTabPolicy.emptyAccountsHint() else null))
    return rows
}

@Composable
fun ConfigTab(activity: MiuixMainActivity, onAccountDragChange: (Boolean) -> Unit) {
    val context = LocalContext.current
    DisposableEffect(Unit) {
        onDispose { onAccountDragChange(false) }
    }
    // 删除账号后自增，触发重新扫描账号目录
    var refreshKey by remember { mutableIntStateOf(0) }
    val display = remember(context) { AccountDisplaySettings(context) }
    // 账号行顺序可在本页长按拖动调整：rows 可变，拖动时就地重排，松手后落盘
    var rows by remember(refreshKey, activity.permissionRefreshKey) { mutableStateOf(configAccountRows()) }
    val primary = rows.firstOrNull { it.first != null && it.first == display.visiblePrimaryUid }
    val items = rows.map { (uid, title, summary) ->
        Triple(uid, title, if (uid == null || summary == null) summary else
            NativeTabPolicy.displaySummary(summary, display.showNumber, uid, primary?.first))
    }
    if (display.editing) AccountDisplayDialog(display, items) { activity.refreshStatistics() }

    // 长按拖动排序状态：跨过半行就与相邻账号交换（「默认」不是账号，固定在首位不参与）
    var draggingUid by remember { mutableStateOf<String?>(null) }
    var dragDelta by remember { mutableFloatStateOf(0f) }
    var draggingMoved by remember { mutableStateOf(false) }
    // 与切号顺序页一致使用固定行高，避免不同摘要高度让拖动阈值不断变化
    val accountRowHeight = 76.dp
    val accountRowHeightPx = with(LocalDensity.current) { accountRowHeight.toPx() }

    /** 松手后只更新展示编号；切号列表的 UID 顺序保持不变，首页统计按编号同步。 */
    fun persistAccountOrder() {
        val displayedUids = rows.mapNotNull { it.first }
        val existing = AccountSwitchConfig.getAccountSwitchAccounts()
        val merged = AccountSwitchConfig.applyDisplayOrder(existing, displayedUids)
        val saved = AccountSwitchConfig.setAccountSwitchAccounts(merged)
        if (saved) {
            activity.refreshStatistics()
        } else {
            ToastUtil.show(context, "账号排序保存失败，请检查存储权限")
        }
        // 成败都按磁盘重扫一次：成功取到新编号，失败回到原顺序
        refreshKey++
    }

    /** 松手和手势被取消都保留最后一次有效顺序，避免切页后回退。 */
    fun finishAccountDrag() {
        onAccountDragChange(false)
        draggingUid = null
        dragDelta = 0f
        if (draggingMoved) {
            draggingMoved = false
            persistAccountOrder()
        }
    }

    // 删除确认：只有点了左滑露出的「删除」才弹，避免误触不可恢复操作
    var pendingDelete by remember { mutableStateOf<Triple<String, String, String?>?>(null) }
    // 同一时间只允许展开一行
    var revealedUid by remember { mutableStateOf<String?>(null) }

    Text(
        text = "配置",
        fontSize = 32.sp,
        fontWeight = FontWeight.Bold,
        color = MiuixTheme.colorScheme.onBackground,
        modifier = Modifier.padding(top = 8.dp, bottom = 12.dp)
    )

    SmallTitle(text = "支付宝")
    CardColumn {
        ArrowPreference(
            title = "账号设置",
            summary = (if (display.showNumber) "显示编号" else "隐藏编号") +
                when {
                    !display.showRoles -> " · 隐藏主号和小号"
                    primary == null -> " · 待选择主号"
                    else -> " · 主号：${primary.second}"
                },
            onClick = { display.editing = true }
        )
        // 全局配置：只存「在这里改过」的字段，账号开启「使用全局配置」后按「账号为底 + 全局覆盖」生效
        ArrowPreference(
            title = "全局配置",
            summary = "所有模块共用一份，账号切到全局模式时生效",
            onClick = {
                context.startActivity(
                    Intent(context, MiuixSettingsActivity::class.java)
                        .putExtra("userId", ConfigV2.GLOBAL_USER_ID)
                )
            }
        )
        // 「默认」与账号设置、全局配置同卡；真实账号单独一卡，避免账号一多就拉成一整张长卡。
        items.firstOrNull { it.first == null }?.let { row ->
            val (_, title, summary) = row
            ArrowPreference(
                title = title,
                summary = summary,
                onClick = { context.startActivity(Intent(context, MiuixSettingsActivity::class.java)) }
            )
        }
    }
    if (items.any { it.first != null }) {
        Spacer(Modifier.height(12.dp))
        CardColumn {
            items.filter { it.first != null }.forEach { row ->
                val userId = requireNotNull(row.first)
                val title = row.second
                val summary = row.third
                val openSettings = {
                    val intent = Intent(context, MiuixSettingsActivity::class.java)
                    intent.putExtra("userId", userId)
                    context.startActivity(intent)
                }
                // key 必须同时包住 pointerInput 与整行：换位只移动这个 UID 的组合，不重启手势
                key(userId) {
                val isDragging = draggingUid == userId
                val dragModifier = Modifier.pointerInput(userId, items.size) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = {
                            onAccountDragChange(true)
                            draggingUid = userId
                            dragDelta = 0f
                            draggingMoved = false
                        },
                        onDrag = { change, amount ->
                            change.consume()
                            dragDelta += amount.y
                            val from = rows.indexOfFirst { it.first == userId }
                            val rowHeight = accountRowHeightPx
                            // 第 0 行是「默认」，账号只能在其下方互换
                            if (from <= 0 || rowHeight <= 0f) {
                                return@detectDragGesturesAfterLongPress
                            }
                            if (dragDelta > rowHeight / 2f && from < rows.lastIndex) {
                                rows = rows.toMutableList().also { it.add(from + 1, it.removeAt(from)) }
                                dragDelta -= rowHeight
                                draggingMoved = true
                            } else if (dragDelta < -rowHeight / 2f && from > 1) {
                                rows = rows.toMutableList().also { it.add(from - 1, it.removeAt(from)) }
                                dragDelta += rowHeight
                                draggingMoved = true
                            }
                        },
                        onDragEnd = { finishAccountDrag() },
                        onDragCancel = { finishAccountDrag() }
                    )
                }
                SwipeRevealRow(
                        rowKey = userId,
                        revealedKey = revealedUid,
                        onRevealChange = { revealedUid = it },
                        onDelete = {
                            revealedUid = null
                            // 宿主运行中它的注入进程会持续写账号目录，删完立刻被重建，所以直接拒绝
                            if (FileUtil.isHostRunning()) {
                                ToastUtil.show(context, "支付宝正在运行，请先在系统里强制停止支付宝，再删除账号")
                            } else {
                                pendingDelete = Triple(userId, title, summary)
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(accountRowHeight)
                            .zIndex(if (isDragging) 1f else 0f)
                            .graphicsLayer {
                                translationY = if (isDragging) dragDelta else 0f
                            }
                            .background(if (isDragging) MiuixTheme.colorScheme.surface else Color.Transparent)
                            .then(dragModifier)
                    ) {
                        ArrowPreference(title = title, summary = summary, onClick = openSettings)
                    }
                }
            }
        }
    }
    Spacer(Modifier.height(16.dp))

    pendingDelete?.let { target ->
        val deleteLabel = if (target.third.isNullOrBlank()) target.second else "${target.second}（${target.third}）"
        ConfirmDialog(
            title = "删除账号",
            text = "将删除 $deleteLabel 的配置、状态与备份，无法恢复。该账号下次登录时会重新出现，并从默认配置开始。",
            onConfirm = {
                pendingDelete = null
                revealedUid = null
                val uid = target.first
                // 删除账号时连带清理只认 uid 的附属记录，避免下次登录自动套用旧全局模式 / 旧切号顺序 / 旧定时任务
                if (ConfigDeletePolicy.shouldClearGlobalMode(uid)) {
                    AppConfig.setGlobalConfigMode(uid, false)
                }
                val accounts = AccountSwitchConfig.getAccountSwitchAccounts()
                val remainingAccounts = accounts.filterNot { it.uid == uid }
                if (remainingAccounts.size != accounts.size) {
                    AccountSwitchConfig.setAccountSwitchAccounts(remainingAccounts)
                }
                val schedules = AccountSwitchConfig.getAccountTaskSchedules()
                val remainingSchedules = schedules.filterNot { it.uid == uid }
                if (remainingSchedules.size != schedules.size) {
                    AccountSwitchConfig.setAccountTaskSchedules(remainingSchedules)
                }
                val deleted = FileUtil.deleteAccount(uid)
                if (deleted && display.primaryUid == uid) display.choosePrimary(null)
                // 只有当前加载的就是这个账号时才卸载，避免把别的账号配置一起卸掉
                if (ConfigDeletePolicy.shouldUnload(ConfigV2.getCurrentUserId(), uid)) {
                    ConfigV2.unload()
                }
                refreshKey++
                ToastUtil.show(context, if (deleted) "已删除账号 ${target.second}" else "删除失败，请检查存储权限")
            },
            onDismiss = { pendingDelete = null }
        )
    }
    Spacer(Modifier.height(16.dp))

    // 功能：全局配置（不分账号），与上面的「按账号配置」并列放在配置页更合理
    SmallTitle(text = "功能")
    CardColumn {
        // 全局执行强度覆盖各账号、各模块自己的保护配置，入口放在多号切换上方
        ArrowPreference(
            title = "执行强度",
            summary = "全局调整熔断、风控、冷却、预算与重试（优先级最高）",
            onClick = { context.startActivity(Intent(context, MiuixPerformanceModeActivity::class.java)) }
        )
        // 多号切换相关配置都是全局的，集中在这一处设置，不再分散到每个账号的独立设置里
        ArrowPreference(
            title = "多号切换",
            summary = "自动切号、账号顺序、常态保持账号等（全局生效）",
            onClick = { context.startActivity(Intent(context, MiuixAccountSwitchActivity::class.java)) }
        )
        // 定时任务：按账号单独指定什么时刻跑哪些功能模块
        ArrowPreference(
            title = "定时任务",
            summary = "按账号设置功能模块的独立定时（全局生效）",
            onClick = { context.startActivity(Intent(context, MiuixTaskScheduleActivity::class.java)) }
        )
        // 滑块模式只影响模块 App 的数值输入方式；共享状态让所有已打开页面立即重组，无需重启。
        BooleanSwitch("滑块模式", sliderModeState.value, summary = "关闭后使用窗口输入数值") {
            AppConfig.INSTANCE.sliderMode = it
            saveAppConfigOrToast(context)
            sliderModeState.value = it
        }
        // 这几项原先是「按账号」存在账号配置里，现改为全局配置 AppConfig（模块级，不分账号）
        var newRpc by remember { mutableStateOf(AppConfig.INSTANCE.newRpc ?: true) }
        BooleanSwitch("最新接口", newRpc, summary = "最低支持 v10.3.96.8100") {
            AppConfig.INSTANCE.newRpc = it
            saveAppConfigOrToast(context)
            newRpc = it
            // 换接口要重挂 RPC bridge，必须让注入进程整体重启（只重载配置不够）
            activity.broadcastRestart()
        }
    }
    Spacer(Modifier.height(12.dp))
    CardColumn {
        var showToast by remember { mutableStateOf(AppConfig.INSTANCE.showToast ?: true) }
        BooleanSwitch("气泡提示", showToast) {
            AppConfig.INSTANCE.showToast = it
            saveAppConfigOrToast(context)
            showToast = it
            activity.broadcastReloadConfig()
        }
        val initialToastOffset = remember { AppConfig.INSTANCE.toastOffsetY ?: 0 }
        var toastOffsetY by remember { mutableFloatStateOf(initialToastOffset.toFloat()) }
        val toastOffsetRange = remember {
            minOf(-1000, initialToastOffset).toFloat()..maxOf(1000, initialToastOffset).toFloat()
        }
        SliderModePreference(
            title = "纵向偏移",
            summary = "正数向下，负数向上",
            value = toastOffsetY,
            valueRange = toastOffsetRange,
            valueText = "${toastOffsetY.roundToInt()} px",
            onValueChange = { toastOffsetY = it },
            onValueChangeFinished = {
                val value = toastOffsetY.roundToInt()
                toastOffsetY = value.toFloat()
                AppConfig.INSTANCE.toastOffsetY = value
                saveAppConfigOrToast(context)
                activity.broadcastReloadConfig()
            }
        )
        var enableOnGoing by remember { mutableStateOf(AppConfig.INSTANCE.enableOnGoing ?: false) }
        BooleanSwitch("开启状态栏禁删", enableOnGoing) {
            AppConfig.INSTANCE.enableOnGoing = it
            saveAppConfigOrToast(context)
            enableOnGoing = it
            activity.broadcastReloadConfig()
        }
        var closeCaptchaDialog by remember { mutableStateOf(AppConfig.INSTANCE.closeCaptchaDialog ?: true) }
        BooleanSwitch("屏蔽部分弹窗", closeCaptchaDialog) {
            AppConfig.INSTANCE.closeCaptchaDialog = it
            saveAppConfigOrToast(context)
            closeCaptchaDialog = it
            activity.broadcastReloadConfig()
        }
    }
    Spacer(Modifier.height(12.dp))
    CardColumn {

        // 隐藏支付宝底栏按钮（理财/视频/消息）：全局配置，与账号无关（移植自 Sesame-M）
        val hiddenTabs = AppConfig.INSTANCE.hideAlipayTabs ?: emptyList()
        var showTabDialog by remember { mutableStateOf(false) }
        ArrowPreference(
            title = "隐藏支付宝底栏按钮",
            summary = if (hiddenTabs.isEmpty()) "未隐藏（点击选择）"
            else "已隐藏：" + hiddenTabs.joinToString("、") { tabLabel(it) },
            onClick = { showTabDialog = true }
        )
        if (showTabDialog) {
            AlipayTabPickerDialog(
                initial = hiddenTabs,
                onConfirm = { picked ->
                    AppConfig.INSTANCE.hideAlipayTabs = picked
                    saveAppConfigOrToast(context)
                    activity.broadcastReloadConfig()
                    showTabDialog = false
                },
                onDismiss = { showTabDialog = false }
            )
        }

        // ===== 自定义支付宝版本号（全局，不分账号） =====
        // 把支付宝对外显示的 PackageInfo.versionName / versionCode 改成这里填的值（宿主侧 FakeVersionHook）。
        var fakeVerEnabled by remember { mutableStateOf(AppConfig.INSTANCE.fakeVersionEnabled == true) }
        BooleanSwitch("自定义版本号", fakeVerEnabled,
            summary = "把支付宝对外显示的版本改成下面填的值（如 12.12.68.8000 / 212670，需重启支付宝后用）") {
            AppConfig.INSTANCE.fakeVersionEnabled = it
            saveAppConfigOrToast(context)
            fakeVerEnabled = it
            activity.broadcastReloadConfig()
        }
        if (fakeVerEnabled) {
            var fakeVerName by remember { mutableStateOf(AppConfig.INSTANCE.fakeVersionName ?: "") }
            top.yukonga.miuix.kmp.basic.TextField(
                value = fakeVerName,
                onValueChange = { text ->
                    val filtered = text.filter { it.isDigit() || it == '.' }.take(24)
                    fakeVerName = filtered
                    AppConfig.INSTANCE.fakeVersionName = filtered
                    saveAppConfigOrToast(context)
                    // 不逐字发 reloadConfig：受控通道 reloadConfig 有 10 秒频控，逐字发只有第一下能过；
                    // 统一由下方 600ms 防抖 LaunchedEffect 发一次
                },
                label = "版本名 versionName（例：12.12.68.8000）",
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                colors = liquidTextFieldColors(),
                trailingIcon = {
                    if (fakeVerName.isNotEmpty()) {
                        Text(
                            "×",
                            fontSize = 18.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.padding(end = 12.dp).clickable {
                                fakeVerName = ""
                                AppConfig.INSTANCE.fakeVersionName = ""
                                saveAppConfigOrToast(context)
                            }
                        )
                    }
                }
            )
            var fakeVerCode by remember { mutableStateOf((AppConfig.INSTANCE.fakeVersionCode ?: 0L).let { if (it <= 0L) "" else it.toString() }) }
            top.yukonga.miuix.kmp.basic.TextField(
                value = fakeVerCode,
                onValueChange = { text ->
                    val filtered = text.filter { it.isDigit() }.take(12)
                    fakeVerCode = filtered
                    AppConfig.INSTANCE.fakeVersionCode = filtered.toLongOrNull() ?: 0L
                    saveAppConfigOrToast(context)
                },
                label = "版本码 versionCode（例：212670）",
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                colors = liquidTextFieldColors(),
                trailingIcon = {
                    if (fakeVerCode.isNotEmpty()) {
                        Text(
                            "×",
                            fontSize = 18.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.padding(end = 12.dp).clickable {
                                fakeVerCode = ""
                                AppConfig.INSTANCE.fakeVersionCode = 0L
                                saveAppConfigOrToast(context)
                            }
                        )
                    }
                }
            )
            // 输入防抖：值变化后 600ms 统一发一次 reloadConfig（避开 10 秒频控丢包）
            androidx.compose.runtime.LaunchedEffect(fakeVerName, fakeVerCode) {
                androidx.compose.runtime.withFrameNanos { }
                kotlinx.coroutines.delay(600)
                activity.broadcastReloadConfig()
            }
            // 「获取最新版本号」：让宿主调支付宝检查更新 RPC 取服务端最新版；回包走 updateversion 广播
            val refreshed = activity.latestVersionRefreshed
            var queryTip by remember { mutableStateOf("") }
            androidx.compose.runtime.LaunchedEffect(refreshed) {
                if (refreshed > 0) {
                    val v = activity.latestVersionName
                    val vc = activity.latestVersionCode
                    val phase = activity.latestVersionPhase
                    if (v.isNotEmpty()) {
                        if (fakeVerName != v) {
                            fakeVerName = v
                            AppConfig.INSTANCE.fakeVersionName = v
                        }
                        if (vc > 0L && fakeVerCode != vc.toString()) {
                            fakeVerCode = vc.toString()
                            AppConfig.INSTANCE.fakeVersionCode = vc
                        }
                        AppConfig.save()
                        activity.broadcastReloadConfig()
                        queryTip = if (vc > 0L) {
                            "已填入最新版本 $v / $vc"
                        } else if (phase == "vn") {
                            "已填入版本号 $v，正在读取版本码…"
                        } else {
                            "已填入最新版本号 $v（版本码未取到）"
                        }
                    } else {
                        queryTip = activity.latestVersionError.ifEmpty { "查询失败" }
                    }
                }
            }
            ArrowPreference(
                title = "获取最新版本号",
                summary = when {
                    queryTip.isNotEmpty() -> queryTip
                    else -> "需先在支付宝「关于 → 检测更新」手动点一次（只记地址、不下载），之后再点这里"
                },
                onClick = {
                    queryTip = "正在查询…"
                    HostBridge.send(context, "queryUpdateVersion", null, null, false)
                }
            )
        }
        var gameAutoCapture by remember { mutableStateOf(AppConfig.INSTANCE.gameAutoCapture ?: true) }
        var gameCaptureActive by remember { mutableStateOf(AppConfig.INSTANCE.gameCaptureActive ?: false) }
        BooleanSwitch(
            "开启抓包（含小程序数据）", gameAutoCapture,
            summary = "允许手动监控小程序/小游戏网络请求；不开放 PC 调试"
        ) {
            gameAutoCapture = it
            AppConfig.INSTANCE.gameAutoCapture = it
            if (!it) {
                gameCaptureActive = false
                AppConfig.INSTANCE.gameCaptureActive = false
            }
            saveAppConfigOrToast(context)
            activity.broadcastReloadConfig()
        }
        BooleanSwitch(
            "抓包重点监控（手动开始/停止）", gameCaptureActive,
            summary = if (gameAutoCapture) "开始后到支付宝操作目标小程序，报文写入「抓包」分类；停止后立即断记"
            else "请先开启上方的小程序抓包"
        ) {
            if (it && !gameAutoCapture) {
                ToastUtil.show(context, "请先开启小程序抓包")
                return@BooleanSwitch
            }
            gameCaptureActive = it
            AppConfig.INSTANCE.gameCaptureActive = it
            saveAppConfigOrToast(context)
            activity.broadcastReloadConfig()
            if (it && !HostBridge.isPaired(context)) {
                ToastUtil.show(context, "监控已开启，打开支付宝后生效")
            }
        }
    }
}

/** 主界面设置项统一保存入口：写盘失败时提示，不再静默忽略返回值 */
private fun saveAppConfigOrToast(context: Context, item: String? = null): Boolean {
    val saved = AppConfig.save()
    if (!saved) ToastUtil.show(context, MainSavePolicy.failureToast(item))
    return saved
}

@Composable
fun SettingsTab(activity: MiuixMainActivity) {
    val context = LocalContext.current

    Box(Modifier.fillMaxWidth()) {
        Text(
            text = "设置",
            fontSize = 32.sp,
            fontWeight = FontWeight.Bold,
            color = MiuixTheme.colorScheme.onBackground,
            modifier = Modifier.padding(top = 8.dp, bottom = 12.dp)
        )
        // 重启入口放在设置页大标题右侧；右缘留 16dp，与下方 ArrowPreference 的箭头对齐
        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 16.dp)
                .size(30.dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable { AlipayRestart.restart(context) },
            contentAlignment = Alignment.Center
        ) {
            Image(
                imageVector = Icons.Filled.Refresh,
                contentDescription = "重启支付宝",
                modifier = Modifier.size(24.dp),
                colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(MiuixTheme.colorScheme.onBackground)
            )
        }
    }

    SmallTitle(text = "功能")
    CardColumn {
        ArrowPreference(
            title = "好友统计",
            onClick = {
                val started = SettingsFunctionPolicy.safeStart(Runnable {
                    context.startActivity(Intent(context, MiuixFriendStatsActivity::class.java))
                })
                if (!started) ToastUtil.show(context, SettingsFunctionPolicy.activityStartFailedText())
            }
        )
        ArrowPreference(
            title = "今日概览",
            onClick = {
                val started = SettingsFunctionPolicy.safeStart(Runnable {
                    context.startActivity(Intent(context, MiuixTodayActivity::class.java))
                })
                if (!started) ToastUtil.show(context, SettingsFunctionPolicy.activityStartFailedText())
            }
        )
        ArrowPreference(
            title = "扩展功能",
            onClick = {
                val started = SettingsFunctionPolicy.safeStart(Runnable {
                    context.startActivity(Intent(context, MiuixExtensionsActivity::class.java))
                })
                if (!started) ToastUtil.show(context, SettingsFunctionPolicy.activityStartFailedText())
            }
        )
        ArrowPreference(
            title = "日志开关",
            onClick = {
                val started = SettingsFunctionPolicy.safeStart(Runnable {
                    context.startActivity(Intent(context, MiuixLogSettingsActivity::class.java))
                })
                if (!started) ToastUtil.show(context, SettingsFunctionPolicy.activityStartFailedText())
            }
        )
        ArrowPreference(
            title = "云端备份",
            onClick = {
                val started = SettingsFunctionPolicy.safeStart(Runnable {
                    context.startActivity(Intent(context, MiuixCloudBackupActivity::class.java))
                })
                if (!started) ToastUtil.show(context, SettingsFunctionPolicy.activityStartFailedText())
            }
        )
    }
    Spacer(Modifier.height(16.dp))

    // 日志留存（原「日志设置」）紧跟在功能卡片下方
    LogRetentionSettings { activity.broadcastReloadConfig() }

    SmallTitle(text = "系统")
    CardColumn {
        ArrowPreference(
            title = "系统通知",
            summary = "管理芝麻粒-F 自身的通知权限",
            onClick = { activity.openNotificationSettings(activity.packageName) }
        )
        // 通知权限/渠道被关或宿主前台服务受限时，直接在摘要里写明原因，点击即可跳系统通知设置
        val noticeHealth = io.github.daqinshihuang.sesame.util.NotificationUtil.healthText() ?: ""
        ArrowPreference(
            title = "常驻通知",
            summary = noticeHealth.ifBlank { "管理支付宝通知；常驻与秒杀成功的铃声、震动均在这里设置" },
            onClick = { activity.openNotificationSettings("com.eg.android.AlipayGphone") }
        )
        // 本地治理拦截（预算/熔断/单轮上限）按模块×分类×原因聚合，回答「今天为什么没领」
        val governanceSummary = remember(activity.permissionRefreshKey) {
            io.github.daqinshihuang.sesame.util.GovernanceDiagnostics.summary(5)
        }
        ArrowPreference(
            title = "今日拦截统计",
            summary = governanceSummary.ifBlank { "暂无本地预算/熔断拦截" },
            onClick = { ToastUtil.show(context, governanceSummary.ifBlank { "今日暂无本地治理拦截" }) }
        )
        // 每日请求上限：无需开启「火力全开」（会同时关掉风控与接口冷却）即可安全放宽预算
        var budgetScale by remember {
            mutableStateOf(io.github.daqinshihuang.sesame.util.GovernancePolicy.budgetScalePercent())
        }
        ArrowPreference(
            title = "每日请求上限",
            summary = "当前 ${budgetScale}%（点击切换 100% / 150% / 200% / 300%，300% 后恢复默认）；"
                    + "风控与节拍仍保留",
            onClick = {
                val options = io.github.daqinshihuang.sesame.util.GovernancePolicy.BUDGET_SCALE_OPTIONS
                val prev = AppConfig.INSTANCE.governanceBudgetScale ?: 100
                val idx = options.indexOf(prev)
                val next = if (idx < 0 || idx >= options.size - 1) options[0] else options[idx + 1]
                AppConfig.INSTANCE.governanceBudgetScale = next
                if (saveAppConfigOrToast(context)) {
                    io.github.daqinshihuang.sesame.util.GovernancePolicy.setBudgetScalePercent(next)
                    budgetScale = next
                    ToastUtil.show(
                        context,
                        if (next == 100) "已恢复默认每日请求上限" else "每日请求上限已调整为 ${next}%"
                    )
                } else {
                    AppConfig.INSTANCE.governanceBudgetScale = prev
                }
            }
        )
        // 文件权限：常驻显示当前授权状态，未授权时点击直接跳到系统授权页；
        // 依赖 permissionRefreshKey，从系统设置页返回后（onResume）重新读取
        val hasFilePerm = remember(activity.permissionRefreshKey) {
            try {
                SystemSettingsPolicy.filePermissionGranted(PermissionUtil.checkFilePermissions(context))
            } catch (e: Exception) {
                // 读取异常时保守按未授权处理，避免陈旧缓存被当成已授权
                SystemSettingsPolicy.filePermissionGranted(null)
            }
        }
        ArrowPreference(
            title = "文件权限",
            summary = PermissionRefreshPolicy.fileSummary(hasFilePerm),
            onClick = {
                if (hasFilePerm) {
                    ToastUtil.show(context, PermissionRefreshPolicy.grantedToast())
                } else {
                    try {
                        if (PermissionUtil.checkOrRequestFilePermissions(activity)) {
                            // 系统里实际已授权但页面缓存还是旧值：立刻刷新摘要
                            activity.permissionRefreshKey++
                        } else {
                            activity.hasRequestedPermission = true
                        }
                    } catch (e: Exception) {
                        ToastUtil.show(context, PermissionRefreshPolicy.requestFailedToast())
                    }
                }
            }
        )
    }
    Spacer(Modifier.height(12.dp))
    CardColumn {
        // 全量备份/恢复已并入「云端备份」页的「本地整包」组，这里不再重复提供入口
        var iconHidden by remember { mutableStateOf(activity.isIconHidden()) }
        var pendingIconHidden by remember { mutableStateOf<Boolean?>(null) }
        BooleanSwitch("隐藏图标", iconHidden) { target ->
            if (IconVisibilityPolicy.isValidTarget(iconHidden, target)) pendingIconHidden = target
        }
        pendingIconHidden?.let { target ->
            ConfirmDialog(
                title = IconVisibilityPolicy.confirmTitle(target),
                text = IconVisibilityPolicy.confirmText(target),
                confirmText = if (target) "隐藏" else "恢复",
                onConfirm = {
                    pendingIconHidden = null
                    val ok = activity.setIconHidden(target)
                    iconHidden = activity.isIconHidden()
                    ToastUtil.show(context, if (ok) IconVisibilityPolicy.resultText(target) else IconVisibilityPolicy.failText())
                },
                onDismiss = { pendingIconHidden = null }
            )
        }
        var followSystem by remember { mutableStateOf(readUiFollowSystem(context)) }
        var darkMode by remember { mutableStateOf(readUiDarkMode(context)) }
        BooleanSwitch("深色模式", darkMode) {
            // 手动切换深色模式时退出「跟随系统」，否则开关看起来没有效果
            val saved = saveUiMode(context, darkMode = it, followSystem = false)
            if (!saved) ToastUtil.show(context, SystemSettingsPolicy.uiModeSaveFailedText())
            darkMode = it
            followSystem = false
            if (SettingsFunctionPolicy.isActivityAlive(activity.isFinishing, activity.isDestroyed)) {
                activity.window.decorView.post {
                    runCatching { activity.recreate() }
                }
            }
        }
        var logViewByRun by remember { mutableStateOf(AppConfig.INSTANCE.logViewByRun ?: false) }
        BooleanSwitch("日志查看切换", logViewByRun) {
            AppConfig.INSTANCE.logViewByRun = it
            if (saveAppConfigOrToast(context)) {
                logViewByRun = it
            } else {
                // 写盘失败回滚内存值，开关保持原状态，避免界面与磁盘不一致
                AppConfig.INSTANCE.logViewByRun = !it
            }
        }
        var logVerboseDetail by remember { mutableStateOf(AppConfig.INSTANCE.logVerboseDetail ?: true) }
        BooleanSwitch("日志详略切换", logVerboseDetail, summary = "打开为详细日志：术语后补一句白话说明；关闭为简略日志") {
            AppConfig.INSTANCE.logVerboseDetail = it
            if (saveAppConfigOrToast(context)) {
                logVerboseDetail = it
            } else {
                AppConfig.INSTANCE.logVerboseDetail = !it
            }
        }
        BooleanSwitch("跟随系统设置", followSystem) {
            val saved = saveUiMode(context, followSystem = it)
            if (!saved) ToastUtil.show(context, SystemSettingsPolicy.uiModeSaveFailedText())
            followSystem = it
            if (SettingsFunctionPolicy.isActivityAlive(activity.isFinishing, activity.isDestroyed)) {
                activity.window.decorView.post {
                    runCatching { activity.recreate() }
                }
            }
        }
        var keepWifiOnWake by remember { mutableStateOf(AppConfig.INSTANCE.keepWifiOnWake ?: true) }
        BooleanSwitch("定时唤醒时保持 WiFi 连接", keepWifiOnWake) {
            AppConfig.INSTANCE.keepWifiOnWake = it
            if (saveAppConfigOrToast(context)) {
                keepWifiOnWake = it
            } else {
                AppConfig.INSTANCE.keepWifiOnWake = !it
            }
        }
        var batteryPerm by remember { mutableStateOf(AppConfig.INSTANCE.batteryPerm ?: true) }
        BooleanSwitch("申请支付宝后台权限", batteryPerm) {
            AppConfig.INSTANCE.batteryPerm = it
            if (saveAppConfigOrToast(context)) {
                batteryPerm = it
            } else {
                AppConfig.INSTANCE.batteryPerm = !it
            }
        }
        if (batteryPerm) {
            val hasPerm = remember(activity.permissionRefreshKey) {
                try {
                    val pm = context.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
                    pm?.isIgnoringBatteryOptimizations("com.eg.android.AlipayGphone") == true
                } catch (e: Exception) {
                    false
                }
            }
            if (PermissionRefreshPolicy.shouldShowBatteryRequest(batteryPerm, hasPerm)) {
                ArrowPreference(
                    title = "立即申请权限",
                    summary = "有 root 时直接加入白名单，否则打开系统授权页",
                    onClick = {
                        val targetPackage = "com.eg.android.AlipayGphone"
                        if (!SystemSettingsPolicy.isValidPackage(targetPackage)) {
                            ToastUtil.show(context, SystemSettingsPolicy.batteryRequestFailedText())
                        } else {
                            // root 通道要等 su 授权与命令结束，不能压在 UI 线程；
                            // 拿到白名单就不再弹系统页，拿不到才退回原来的授权页
                            Thread({
                                val granted = io.github.daqinshihuang.sesame.util.DozeWhitelist
                                    .grantWithRoot(context, targetPackage)
                                Handler(Looper.getMainLooper()).post {
                                    if (granted) {
                                        activity.permissionRefreshKey++
                                        ToastUtil.show(context,
                                            io.github.daqinshihuang.sesame.ui.settings.DozeWhitelistPolicy
                                                .rootSuccessText())
                                    } else {
                                        try {
                                            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                                                flags = Intent.FLAG_ACTIVITY_NEW_TASK
                                                data = Uri.parse("package:" + targetPackage)
                                            }
                                            context.startActivity(intent)
                                        } catch (e: Exception) {
                                            ToastUtil.show(context, SystemSettingsPolicy.batteryRequestFailedText())
                                        }
                                    }
                                }
                            }, "Sesame-DozeWhitelist").start()
                        }
                    }
                )
            }
        }
        var wakeScreenOnNetworkFail by remember { mutableStateOf(AppConfig.INSTANCE.wakeScreenOnNetworkFail ?: false) }
        BooleanSwitch("网络失败时点亮屏幕", wakeScreenOnNetworkFail, "夜间深度睡眠下亮屏可打断深度休眠，给网络重连一个机会") {
            AppConfig.INSTANCE.wakeScreenOnNetworkFail = it
            if (saveAppConfigOrToast(context)) {
                wakeScreenOnNetworkFail = it
            } else {
                AppConfig.INSTANCE.wakeScreenOnNetworkFail = !it
            }
        }
        var keepAliveForeground by remember { mutableStateOf(AppConfig.INSTANCE.keepAliveForeground ?: false) }
        BooleanSwitch("进程常驻", keepAliveForeground, "留一条常驻通知；模块 App 活着时存活巡检与秒杀唤醒更可靠（默认关闭）") {
            AppConfig.INSTANCE.keepAliveForeground = it
            if (saveAppConfigOrToast(context)) {
                keepAliveForeground = it
                io.github.daqinshihuang.sesame.ui.KeepAliveService.apply(context)
            } else {
                AppConfig.INSTANCE.keepAliveForeground = !it
            }
        }
        var seckillAlarmClock by remember { mutableStateOf(AppConfig.INSTANCE.seckillAlarmClock ?: false) }
        BooleanSwitch("秒杀唤醒", seckillAlarmClock, "用系统闹钟强唤醒，深度休眠下更准；开启后状态栏会显示闹钟图标（默认关闭）") {
            AppConfig.INSTANCE.seckillAlarmClock = it
            if (saveAppConfigOrToast(context)) {
                seckillAlarmClock = it
                // 立即重排：开关改了不该等到下次进页面才生效
                io.github.daqinshihuang.sesame.ui.SecKillWake.rescheduleFromConfig(context)
            } else {
                AppConfig.INSTANCE.seckillAlarmClock = !it
            }
        }
        var jankTrace by remember { mutableStateOf(AppConfig.INSTANCE.jankTrace ?: false) }
        BooleanSwitch("卡顿归因", jankTrace, "排查用：记录宿主主线程 >200ms 掉帧与当时后台动作，平时保持关闭") {
            AppConfig.INSTANCE.jankTrace = it
            if (saveAppConfigOrToast(context)) {
                jankTrace = it
                // 归因开关要在宿主进程即时启停，不能等下次重启支付宝
                activity.broadcastReloadConfig()
            } else {
                AppConfig.INSTANCE.jankTrace = !it
            }
        }
    }
    Spacer(Modifier.height(16.dp))

    SmallTitle(text = "外观")
    CardColumn {
        // 动态取色、悬浮底栏与液态玻璃统一由主题设置页提供，这里只保留主题入口。
        ArrowPreference(
            title = "主题",
            summary = "${ThemePrefs.activeTheme.name} · 字体 ${ThemePrefs.fontPercent}% · UI 比例 ${ThemePrefs.uiPercentFor(ThemePrefs.activeTheme)}%",
            onClick = {
                val started = SettingsFunctionPolicy.safeStart(Runnable {
                    context.startActivity(Intent(context, MiuixThemeActivity::class.java))
                })
                if (!started) ToastUtil.show(context, SettingsFunctionPolicy.activityStartFailedText())
            }
        )
    }
    Spacer(Modifier.height(16.dp))

    SmallTitle(text = "关于")
    CardColumn {
        ArrowPreference(
            title = "关于应用",
            onClick = {
                val started = SettingsFunctionPolicy.safeStart(Runnable {
                    context.startActivity(Intent(context, MiuixAboutActivity::class.java))
                })
                if (!started) ToastUtil.show(context, SettingsFunctionPolicy.activityStartFailedText())
            }
        )
    }
    Spacer(Modifier.height(16.dp))
}

/**
 * 全局数值输入控件：滑块模式开启时使用 SliderPreference，关闭时恢复旧版展开输入窗口。
 * 两种模式共用同一份配置值，输入合法整数后立即提交，切换模式不影响已保存配置。
 */
@Composable
fun SliderModePreference(
    title: String,
    summary: String? = null,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    valueText: String? = null,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit
) {
    var expanded by remember(title) { mutableStateOf(false) }
    var text by remember(title) { mutableStateOf(value.roundToInt().toString()) }
    val toggleInput = {
        text = value.roundToInt().toString()
        expanded = !expanded
    }
    if (sliderModeState.value) {
        SliderPreference(
            title = title,
            summary = summary,
            value = value,
            valueRange = valueRange,
            valueText = valueText,
            onClick = toggleInput,
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished
        )
    } else {
        val displaySummary = listOfNotNull(valueText, summary).joinToString(" · ")
        ArrowPreference(
            title = title,
            summary = displaySummary.ifBlank { "点击输入数值" },
            onClick = toggleInput
        )
    }
    if (expanded) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            top.yukonga.miuix.kmp.basic.TextField(
                value = text,
                onValueChange = { input ->
                    val allowNegative = valueRange.start < 0f
                    val filtered = input.filterIndexed { index, c ->
                        c.isDigit() || (c == '-' && index == 0 && allowNegative)
                    }
                    text = filtered
                    filtered.toIntOrNull()?.let { parsed ->
                        val value = parsed.coerceIn(
                            valueRange.start.roundToInt(),
                            valueRange.endInclusive.roundToInt()
                        )
                        onValueChange(value.toFloat())
                        onValueChangeFinished()
                    }
                },
                label = "",
                colors = liquidTextFieldColors(),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
fun BooleanSwitch(
    title: String,
    checked: Boolean,
    summary: String? = null,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit
) {
    SwitchPreference(
        title = title,
        summary = summary,
        checked = checked,
        enabled = enabled,
        onCheckedChange = onCheckedChange
    )
}

@Composable
fun CardColumn(
    modifier: Modifier = Modifier,
    showShadow: Boolean = true,
    /** 叠加底栏胶囊同款浅亮玻璃面；目前只在首页试点 */
    specular: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    // 统一走液态玻璃容器：玻璃开关在此读取一次，全 App 卡片同状态；
    // 关闭或设备不支持时，内部自动降级为普通半透明圆角卡片。
    GlassCardColumn(
        modifier = modifier,
        showShadow = showShadow,
        specular = specular,
        content = content
    )
}
