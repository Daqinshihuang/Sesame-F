package io.github.daqinshihuang.sesame.ui.miuix

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import io.github.daqinshihuang.sesame.BuildConfig
import io.github.daqinshihuang.sesame.update.AppUpdateManager
import io.github.daqinshihuang.sesame.update.UpdateInstaller
import io.github.daqinshihuang.sesame.update.UpdatePhase
import io.github.daqinshihuang.sesame.util.ToastUtil
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.util.Locale
import kotlin.math.roundToInt

/**
 * 应用内更新弹窗宿主：放在页面根组合里即可，弹窗显隐与状态全部由 [AppUpdateManager] 管理。
 * 首页与关于页共用这一个宿主，不重复实现更新交互；配色全部取自 MiuixTheme，深浅主题自动适配。
 */
@Composable
fun UpdateDialogHost(activity: ComponentActivity) {
    val visible by AppUpdateManager.dialogVisible
    if (!visible) return
    val state by AppUpdateManager.state
    var canInstall by remember { mutableStateOf(UpdateInstaller.canInstallPackages(activity)) }
    DisposableEffect(activity) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                canInstall = UpdateInstaller.canInstallPackages(activity)
            }
        }
        activity.lifecycle.addObserver(observer)
        onDispose { activity.lifecycle.removeObserver(observer) }
    }

    Dialog(onDismissRequest = { AppUpdateManager.dismissDialog() }) {
        val shape = RoundedCornerShape(24.dp)
        val scheme = MiuixTheme.colorScheme
        Box(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(scheme.surfaceContainer)
                .border(1.dp, scheme.onSurface.copy(alpha = 0.08f), shape)
                .padding(20.dp)
        ) {
            Column(Modifier.fillMaxWidth()) {
                val info = state.info
                when (state.phase) {
                    UpdatePhase.CHECKING, UpdatePhase.IDLE -> {
                        DialogHeader("检查更新", "正在检查 GitHub 最新版本…")
                        Spacer(Modifier.height(20.dp))
                        ActionButton(text = "关闭", modifier = Modifier.fillMaxWidth()) {
                            AppUpdateManager.dismissDialog()
                        }
                    }

                    UpdatePhase.UP_TO_DATE -> {
                        DialogHeader("检查更新", "当前已是最新版本（v${BuildConfig.VERSION_NAME}）。")
                        Spacer(Modifier.height(20.dp))
                        ActionButton(text = "确定", primary = true, modifier = Modifier.fillMaxWidth()) {
                            AppUpdateManager.dismissDialog()
                        }
                    }

                    UpdatePhase.AVAILABLE -> {
                        DialogHeader(
                            "发现新版本 ${info?.tag ?: info?.version ?: ""}",
                            buildString {
                                append("当前版本 v${BuildConfig.VERSION_NAME}")
                                val size = formatBytes(info?.apkSize ?: 0L)
                                if (size.isNotEmpty()) append(" · 安装包 $size")
                            }
                        )
                        Spacer(Modifier.height(14.dp))
                        val notes = formatReleaseNotes(info?.releaseNotes.orEmpty())
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(max = 200.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(scheme.onSurface.copy(alpha = 0.05f))
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            if (notes.isEmpty()) {
                                Text(
                                    text = "暂无更新说明",
                                    fontSize = 13.sp,
                                    color = scheme.onSurfaceVariantSummary
                                )
                            } else {
                                Column(Modifier.verticalScroll(rememberScrollState())) {
                                    Text(
                                        text = notes,
                                        fontSize = 13.sp,
                                        lineHeight = 20.sp,
                                        color = scheme.onSurface
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            DialogLink("浏览器下载") {
                                openUrl(activity, info?.apkUrl ?: info?.releasePageUrl)
                            }
                            DialogLink("忽略此版本") {
                                AppUpdateManager.ignoreCurrentVersion(activity)
                                hasUpdateState.value = false
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        DialogActionRow(
                            secondaryText = "稍后",
                            onSecondary = { AppUpdateManager.dismissDialog() },
                            primaryText = "立即更新",
                            onPrimary = { AppUpdateManager.startDownload(activity) }
                        )
                    }

                    UpdatePhase.DOWNLOADING -> {
                        val total = state.total
                        val fraction = if (total > 0L) {
                            (state.downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                        } else {
                            0f
                        }
                        DialogHeader(
                            "正在下载更新",
                            if (total > 0L) {
                                "v${info?.version.orEmpty()} · ${(fraction * 100).roundToInt()}%"
                            } else {
                                "v${info?.version.orEmpty()}"
                            }
                        )
                        Spacer(Modifier.height(14.dp))
                        ProgressBar(fraction)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = if (total > 0L) {
                                "${formatBytes(state.downloaded)} / ${formatBytes(total)}"
                            } else {
                                "已下载 ${formatBytes(state.downloaded)}"
                            },
                            fontSize = 12.sp,
                            color = scheme.onSurfaceVariantSummary
                        )
                        Spacer(Modifier.height(18.dp))
                        DialogActionRow(
                            secondaryText = "取消下载",
                            onSecondary = { AppUpdateManager.cancelDownload() },
                            primaryText = "隐藏",
                            onPrimary = { AppUpdateManager.dismissDialog() }
                        )
                    }

                    UpdatePhase.VERIFYING -> {
                        DialogHeader("正在校验安装包", "正在校验 SHA-256 与安装包信息，请稍候…")
                        Spacer(Modifier.height(20.dp))
                        ActionButton(text = "隐藏", modifier = Modifier.fillMaxWidth()) {
                            AppUpdateManager.dismissDialog()
                        }
                    }

                    UpdatePhase.READY -> {
                        DialogHeader(
                            "安装包已就绪",
                            buildString {
                                append("v${info?.version.orEmpty()} 已下载并通过校验。")
                                if (!canInstall) {
                                    append("\n需要允许本应用安装未知应用，点击「立即安装」后按提示开启。")
                                }
                            }
                        )
                        Spacer(Modifier.height(20.dp))
                        DialogActionRow(
                            secondaryText = "稍后",
                            onSecondary = { AppUpdateManager.dismissDialog() },
                            primaryText = "立即安装",
                            onPrimary = {
                                when (val result = AppUpdateManager.install(activity)) {
                                    is UpdateInstaller.Result.NeedsPermission -> {
                                        canInstall = false
                                        ToastUtil.show(activity, "请在系统设置中允许安装未知应用后返回重试")
                                    }
                                    is UpdateInstaller.Result.Failed -> ToastUtil.show(activity, result.message)
                                    is UpdateInstaller.Result.Started -> Unit
                                }
                            }
                        )
                    }

                    UpdatePhase.INSTALL_LAUNCHED -> {
                        DialogHeader(
                            "等待系统安装",
                            "已打开系统安装器，请按系统提示完成安装。\n安装完成后建议重启支付宝或设备，使新版本模块生效。"
                        )
                        Spacer(Modifier.height(20.dp))
                        ActionButton(text = "完成", primary = true, modifier = Modifier.fillMaxWidth()) {
                            AppUpdateManager.dismissDialog()
                        }
                    }

                    UpdatePhase.ERROR_CHECK -> {
                        DialogHeader("检查更新失败", state.message ?: "无法连接到 GitHub，请检查网络后重试。")
                        Spacer(Modifier.height(10.dp))
                        DialogLink("在浏览器打开 Releases 页面") {
                            openUrl(activity, GitHubReleasePage)
                        }
                        Spacer(Modifier.height(12.dp))
                        DialogActionRow(
                            secondaryText = "关闭",
                            onSecondary = { AppUpdateManager.dismissDialog() },
                            primaryText = "重试",
                            onPrimary = { AppUpdateManager.retryCheck(activity) }
                        )
                    }

                    UpdatePhase.ERROR_DOWNLOAD -> {
                        DialogHeader("更新未完成", state.message ?: "下载或校验安装包失败，请重试。")
                        Spacer(Modifier.height(10.dp))
                        DialogLink("改用浏览器下载安装包") {
                            openUrl(activity, info?.apkUrl ?: info?.releasePageUrl)
                        }
                        Spacer(Modifier.height(12.dp))
                        DialogActionRow(
                            secondaryText = "关闭",
                            onSecondary = { AppUpdateManager.dismissDialog() },
                            primaryText = "重试",
                            onPrimary = { AppUpdateManager.startDownload(activity) }
                        )
                    }
                }
            }
        }
    }
}

private const val GitHubReleasePage = "https://github.com/Daqinshihuang/Sesame-F/releases/latest"

@Composable
private fun DialogHeader(title: String, subtitle: String) {
    val scheme = MiuixTheme.colorScheme
    Text(
        text = title,
        fontSize = 20.sp,
        fontWeight = FontWeight.Bold,
        color = scheme.onBackground
    )
    if (subtitle.isNotBlank()) {
        Spacer(Modifier.height(6.dp))
        Text(
            text = subtitle,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            color = scheme.onSurfaceVariantSummary
        )
    }
}

@Composable
private fun DialogActionRow(
    secondaryText: String,
    onSecondary: () -> Unit,
    primaryText: String,
    onPrimary: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ActionButton(text = secondaryText, modifier = Modifier.weight(1f), onClick = onSecondary)
        ActionButton(text = primaryText, primary = true, modifier = Modifier.weight(1f), onClick = onPrimary)
    }
}

@Composable
private fun ActionButton(
    text: String,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    onClick: () -> Unit
) {
    val scheme = MiuixTheme.colorScheme
    Button(
        onClick = onClick,
        modifier = modifier.height(46.dp),
        colors = if (primary) ButtonDefaults.buttonColorsPrimary() else ButtonDefaults.buttonColors()
    ) {
        Text(
            text = text,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            color = if (primary) Color.White else scheme.onBackground
        )
    }
}

@Composable
private fun DialogLink(text: String, onClick: () -> Unit) {
    Text(
        text = text,
        fontSize = 13.sp,
        color = MiuixTheme.colorScheme.primary,
        modifier = Modifier
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp)
    )
}

@Composable
private fun ProgressBar(fraction: Float) {
    val scheme = MiuixTheme.colorScheme
    Box(
        Modifier
            .fillMaxWidth()
            .height(8.dp)
            .clip(RoundedCornerShape(50))
            .background(scheme.onSurface.copy(alpha = 0.12f))
    ) {
        if (fraction > 0f) {
            Box(
                Modifier
                    .fillMaxWidth(fraction)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(50))
                    .background(scheme.primary)
            )
        }
    }
}

private fun openUrl(context: Context, url: String?) {
    if (url.isNullOrBlank()) return
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (e: Exception) {
        ToastUtil.show(context, "无法打开链接")
    }
}

/** 更新说明来自 GitHub Release 的 Markdown 正文，界面只做轻量纯文本化，避免显示原始标记。 */
private fun formatReleaseNotes(raw: String): String {
    if (raw.isBlank()) return ""
    return raw.lines().joinToString("\n") { line ->
        line.trimEnd()
            .replace(Regex("^\\s*#{1,6}\\s*"), "")
            .replace(Regex("^\\s*>\\s?"), "")
            .replace("**", "")
            .replace(Regex("`([^`]*)`"), "$1")
            .replace(Regex("^\\s*[-*]\\s+"), "• ")
            .trim()
    }.trim()
}

private fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return ""
    if (bytes < 1024L) return "$bytes B"
    if (bytes < 1024L * 1024L) {
        return String.format(Locale.US, "%.1f KB", bytes / 1024.0)
    }
    return String.format(Locale.US, "%.1f MB", bytes / 1024.0 / 1024.0)
}
