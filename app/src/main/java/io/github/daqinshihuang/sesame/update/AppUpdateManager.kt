package io.github.daqinshihuang.sesame.update

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.mutableStateOf
import io.github.daqinshihuang.sesame.BuildConfig
import io.github.daqinshihuang.sesame.util.Log
import java.io.File

enum class UpdatePhase {
    IDLE,
    CHECKING,
    UP_TO_DATE,
    AVAILABLE,
    DOWNLOADING,
    VERIFYING,
    READY,
    INSTALL_LAUNCHED,
    ERROR_CHECK,
    ERROR_DOWNLOAD
}

data class UpdateState(
    val phase: UpdatePhase = UpdatePhase.IDLE,
    val info: UpdateInfo? = null,
    val downloaded: Long = 0L,
    val total: Long = 0L,
    val apkPath: String? = null,
    val message: String? = null,
    val ignoredVersion: String? = null
)

/**
 * 应用内更新状态机。
 *
 * 只通过 Compose state 暴露状态，所有状态变更都 post 到主线程；Activity 只需挂一个 UpdateDialogHost 和少量入口调用，
 * 逻辑全部集中在 update 包内，方便后续与主分支变化合并。
 */
object AppUpdateManager {

    val state = mutableStateOf(UpdateState())
    val dialogVisible = mutableStateOf(false)

    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var checkInFlight = false

    @Volatile
    private var manualRequested = false

    @Volatile
    private var downloading = false

    @Volatile
    private var downloadHandle: UpdateDownloadHandle? = null

    fun isAutoCheckEnabled(context: Context): Boolean =
        UpdatePreferences(context).autoCheckEnabled

    fun setAutoCheckEnabled(context: Context, enabled: Boolean) {
        UpdatePreferences(context).autoCheckEnabled = enabled
    }

    fun getUpdateChannel(context: Context): UpdateChannel {
        val stored = UpdatePreferences(context).updateChannel
        return UpdateChannel.entries.firstOrNull { it.storageValue == stored } ?: UpdateChannel.STABLE
    }

    fun setUpdateChannel(context: Context, channel: UpdateChannel) {
        UpdatePreferences(context).updateChannel = channel.storageValue
        mainHandler.post {
            val phase = state.value.phase
            if (phase != UpdatePhase.DOWNLOADING &&
                phase != UpdatePhase.VERIFYING &&
                phase != UpdatePhase.READY
            ) {
                state.value = UpdateState()
            }
        }
    }

    /** 启动时静默检查：每次启动检查一次（与原版一致），有新版且未被忽略时回调（主线程）。 */
    fun checkOnLaunch(context: Context, onUpdateFound: () -> Unit) {
        val app = context.applicationContext
        val prefs = UpdatePreferences(app)
        if (!prefs.autoCheckEnabled) return
        startCheck(app, manual = false, onUpdateFound = onUpdateFound)
    }

    /** 用户点击「有新版」或关于页「检查更新」。 */
    fun openDialog(context: Context) {
        val app = context.applicationContext
        dialogVisible.value = true
        val s = state.value
        val keepExisting = s.phase == UpdatePhase.AVAILABLE ||
            s.phase == UpdatePhase.DOWNLOADING ||
            s.phase == UpdatePhase.VERIFYING ||
            s.phase == UpdatePhase.READY ||
            s.phase == UpdatePhase.INSTALL_LAUNCHED ||
            s.phase == UpdatePhase.ERROR_DOWNLOAD
        if (!keepExisting) {
            startCheck(app, manual = true, onUpdateFound = null)
        }
    }

    fun retryCheck(context: Context) {
        startCheck(context.applicationContext, manual = true, onUpdateFound = null)
    }

    fun dismissDialog() {
        val s = state.value
        if (s.phase == UpdatePhase.INSTALL_LAUNCHED) {
            state.value = s.copy(phase = UpdatePhase.READY)
        }
        dialogVisible.value = false
    }

    fun ignoreCurrentVersion(context: Context) {
        val info = state.value.info ?: return
        UpdatePreferences(context).ignoredVersion = info.version
        dialogVisible.value = false
        state.value = UpdateState(phase = UpdatePhase.IDLE, ignoredVersion = info.version)
    }

    fun startDownload(context: Context) {
        val info = state.value.info ?: return
        synchronized(this) {
            if (downloading) return
            downloading = true
        }
        val app = context.applicationContext
        val prefs = UpdatePreferences(app)
        val handle = UpdateDownloadHandle()
        downloadHandle = handle
        val ignoredVersion = state.value.ignoredVersion
        state.value = UpdateState(
            phase = UpdatePhase.DOWNLOADING,
            info = info,
            downloaded = 0L,
            total = info.apkSize,
            ignoredVersion = ignoredVersion
        )
        Thread({
            var downloadedFile: File? = null
            try {
                val file = UpdateDownloader.download(
                    context = app,
                    info = info,
                    preferredSource = prefs.lastSource,
                    handle = handle,
                    onProgress = { downloaded, total ->
                        mainHandler.post {
                            if (downloadHandle === handle && state.value.phase == UpdatePhase.DOWNLOADING) {
                                val s = state.value
                                state.value = s.copy(
                                    downloaded = downloaded,
                                    total = if (total > 0L) total else s.total
                                )
                            }
                        }
                    },
                    onVerifying = {
                        mainHandler.post {
                            if (downloadHandle === handle) {
                                val s = state.value
                                state.value = s.copy(
                                    phase = UpdatePhase.VERIFYING,
                                    downloaded = s.total.coerceAtLeast(s.downloaded),
                                    total = s.total.coerceAtLeast(s.downloaded)
                                )
                            }
                        }
                    },
                    onSourceSucceeded = { prefs.lastSource = it }
                )
                downloadedFile = file
                UpdateVerifier.verifyDownloadedApk(app, file, info)
                mainHandler.post {
                    if (downloadHandle === handle) {
                        downloading = false
                        downloadHandle = null
                        val size = file.length()
                        state.value = UpdateState(
                            phase = UpdatePhase.READY,
                            info = info,
                            downloaded = size,
                            total = size,
                            apkPath = file.absolutePath,
                            ignoredVersion = ignoredVersion
                        )
                    }
                }
            } catch (_: DownloadCancelledException) {
                mainHandler.post {
                    if (downloadHandle === handle) {
                        downloading = false
                        downloadHandle = null
                        state.value = UpdateState(
                            phase = UpdatePhase.AVAILABLE,
                            info = info,
                            ignoredVersion = ignoredVersion
                        )
                    }
                }
            } catch (t: Throwable) {
                Log.error("AppUpdate", "下载或校验安装包失败: ${t.message}")
                downloadedFile?.delete()
                mainHandler.post {
                    if (downloadHandle === handle) {
                        downloading = false
                        downloadHandle = null
                        state.value = UpdateState(
                            phase = UpdatePhase.ERROR_DOWNLOAD,
                            info = info,
                            message = t.message ?: "下载失败",
                            ignoredVersion = ignoredVersion
                        )
                    }
                }
            }
        }, "app-update-download").start()
    }

    fun cancelDownload() {
        val handle = downloadHandle
        if (handle != null) {
            handle.cancel()
        } else if (state.value.phase == UpdatePhase.DOWNLOADING) {
            state.value = state.value.copy(phase = UpdatePhase.AVAILABLE)
        }
    }

    /** 交给系统安装器；返回结果供界面提示（未授权时会自动跳到授权页）。 */
    fun install(activity: Activity): UpdateInstaller.Result {
        val s = state.value
        val path = s.apkPath
        if (s.phase != UpdatePhase.READY || path.isNullOrBlank()) {
            return UpdateInstaller.Result.Failed("安装包尚未准备好，请先下载")
        }
        val result = UpdateInstaller.install(activity, File(path))
        when (result) {
            is UpdateInstaller.Result.Started -> {
                state.value = s.copy(phase = UpdatePhase.INSTALL_LAUNCHED)
            }
            is UpdateInstaller.Result.NeedsPermission -> {
                UpdateInstaller.openInstallPermissionSettings(activity)
            }
            is UpdateInstaller.Result.Failed -> {
                // 保持 READY，用户可重试
            }
        }
        return result
    }

    private fun startCheck(app: Context, manual: Boolean, onUpdateFound: (() -> Unit)?) {
        synchronized(this) {
            if (checkInFlight) {
                if (manual) {
                    manualRequested = true
                    mainHandler.post {
                        val phase = state.value.phase
                        if (phase != UpdatePhase.DOWNLOADING &&
                            phase != UpdatePhase.VERIFYING &&
                            phase != UpdatePhase.READY
                        ) {
                            state.value = UpdateState(phase = UpdatePhase.CHECKING)
                        }
                    }
                }
                return
            }
            checkInFlight = true
            manualRequested = manual
        }
        val prefs = UpdatePreferences(app)
        if (manual) {
            state.value = UpdateState(phase = UpdatePhase.CHECKING)
        }
        Thread({
            val result = try {
                val includePrerelease = prefs.updateChannel == UpdateChannel.BETA.storageValue
                UpdateChecker.check(
                    BuildConfig.VERSION_NAME,
                    prefs.lastSource,
                    includePrerelease
                )
            } catch (t: Throwable) {
                UpdateCheckResult.Failed("检查更新失败：${t.message ?: "未知错误"}")
            }
            val isManual = manualRequested
            val ignoredVersion = prefs.ignoredVersion
            mainHandler.post {
                checkInFlight = false
                manualRequested = false
                when (result) {
                    is UpdateCheckResult.Found -> {
                        val ignored = result.info.version == ignoredVersion
                        if (isManual) {
                            state.value = UpdateState(
                                phase = UpdatePhase.AVAILABLE,
                                info = result.info,
                                ignoredVersion = ignoredVersion
                            )
                            onUpdateFound?.invoke()
                        } else if (!ignored) {
                            state.value = UpdateState(
                                phase = UpdatePhase.AVAILABLE,
                                info = result.info,
                                ignoredVersion = ignoredVersion
                            )
                            onUpdateFound?.invoke()
                        }
                    }
                    UpdateCheckResult.UpToDate -> {
                        if (isManual) {
                            state.value = UpdateState(
                                phase = UpdatePhase.UP_TO_DATE,
                                ignoredVersion = ignoredVersion
                            )
                        }
                    }
                    is UpdateCheckResult.Failed -> {
                        if (isManual) {
                            state.value = UpdateState(
                                phase = UpdatePhase.ERROR_CHECK,
                                message = result.message,
                                ignoredVersion = ignoredVersion
                            )
                        }
                    }
                }
            }
        }, "app-update-check").start()
    }
}
