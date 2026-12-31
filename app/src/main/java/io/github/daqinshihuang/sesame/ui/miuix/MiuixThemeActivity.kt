package io.github.daqinshihuang.sesame.ui.miuix

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import io.github.daqinshihuang.sesame.R
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.daqinshihuang.sesame.ui.theme.LocalHostThemeStyle
import io.github.daqinshihuang.sesame.ui.theme.BINDING_GLASS_LEVEL
import io.github.daqinshihuang.sesame.ui.theme.BINDING_GLASS_REFRACTION
import io.github.daqinshihuang.sesame.ui.theme.BINDING_MONET
import io.github.daqinshihuang.sesame.ui.theme.BuiltInClassicTheme
import io.github.daqinshihuang.sesame.ui.theme.BuiltInThemes
import io.github.daqinshihuang.sesame.ui.theme.PreparedThemeImport
import io.github.daqinshihuang.sesame.ui.theme.THEME_FONT_PERCENT_MAX
import io.github.daqinshihuang.sesame.ui.theme.THEME_FONT_PERCENT_MIN
import io.github.daqinshihuang.sesame.ui.theme.THEME_UI_PERCENT_MAX
import io.github.daqinshihuang.sesame.ui.theme.THEME_UI_PERCENT_MIN
import io.github.daqinshihuang.sesame.ui.theme.ThemeBackgroundImage
import io.github.daqinshihuang.sesame.ui.theme.ThemePackage
import io.github.daqinshihuang.sesame.ui.theme.ThemePrefs
import io.github.daqinshihuang.sesame.ui.theme.THEME_ID_CLASSIC
import io.github.daqinshihuang.sesame.ui.theme.THEME_ID_LIQUID_GLASS
import io.github.daqinshihuang.sesame.ui.theme.ThemeSettingDefinition
import io.github.daqinshihuang.sesame.ui.theme.ThemeSettingType
import io.github.daqinshihuang.sesame.ui.theme.ThemeActionButton
import io.github.daqinshihuang.sesame.ui.theme.FONT_SETTINGS_STYLE_COMBINED
import io.github.daqinshihuang.sesame.ui.theme.ThemeDeclarativePage
import androidx.compose.ui.window.DialogProperties
import io.github.daqinshihuang.sesame.ui.theme.ThemeStore
import io.github.daqinshihuang.sesame.ui.theme.resolveThemePalette
import io.github.daqinshihuang.sesame.ui.settings.PercentInputPolicy
import io.github.daqinshihuang.sesame.ui.settings.LiquidGlassPolicy
import kotlinx.coroutines.NonCancellable
import io.github.daqinshihuang.sesame.ui.settings.ThemeFrameworkPolicy
import androidx.compose.runtime.DisposableEffect
import io.github.daqinshihuang.sesame.ui.settings.ThemeResetPolicy
import io.github.daqinshihuang.sesame.ui.settings.ThemePackagePolicy
import io.github.daqinshihuang.sesame.util.ToastUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponentColors
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.RadioButtonPreference
import top.yukonga.miuix.kmp.preference.SliderPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToInt

/**
 * 设置 → 外观 → 主题：管理全局主题包（内置经典/液态玻璃 + 导入主题）。
 *
 * 每个主题都把设置项存在自己里面：卡片上的「设置」进入该主题自己的设置页，
 * 字体大小与主题声明的设置项都按主题独立保存，切换主题时自动加载并生效。
 */
class MiuixThemeActivity : MiuixBaseActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setAppContent { ThemeSectionFontScale("settings") { ThemeScreen(this) } }
    }
}

@Composable
fun ThemeScreen(activity: MiuixThemeActivity) {
    val context = activity
    val scope = rememberCoroutineScope()
    LaunchedEffect(context) { ThemePrefs.ensureLoaded(context) }

    val activeId = ThemePrefs.themeId
    val installedThemes = ThemePrefs.installedThemes
    val dark = LocalHostThemeStyle.current?.dark ?: glassContentDark(MiuixTheme.colorScheme.surface.luminance() < 0.35f)

    var settingsThemeId by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var pendingImport by remember { mutableStateOf<PreparedThemeImport?>(null) }
    var pendingDelete by remember { mutableStateOf<ThemePackage?>(null) }
    var pendingExport by remember { mutableStateOf<ThemePackage?>(null) }
    var zoomTheme by remember { mutableStateOf<ThemePackage?>(null) }

    // 页面销毁时放弃还没确认覆盖的导入：否则 .tmp- 目录要等到下次列主题且超过 1 小时才会被清理
    DisposableEffect(Unit) {
        onDispose { pendingImport?.let { ThemeStore.discardImport(it) } }
    }

    fun select(prefId: String) {
        if (!ThemeFrameworkPolicy.canStartAction(busy, pendingImport != null)) return
        if (ThemePrefs.themeId == prefId) return
        val targetName = ThemePrefs.installedThemes.firstOrNull { it.prefId == prefId }?.name
            ?: BuiltInThemes.firstOrNull { it.prefId == prefId }?.name
            ?: prefId
        if (ThemePrefs.setThemeId(context, prefId)) {
            ToastUtil.show(context, ThemeFrameworkPolicy.switchSuccessText(ThemePrefs.activeTheme.name))
        } else {
            ToastUtil.show(context, ThemeFrameworkPolicy.switchFailedText(targetName))
        }
    }

    fun commitPrepared(prepared: PreparedThemeImport) {
        if (busy) {
            ThemeStore.discardImport(prepared)
            return
        }
        busy = true
        scope.launch {
            // 提交一旦开始就不能因页面销毁被取消：文件已落盘但状态没刷新会留下「装好了却没生效」的中间态
            withContext(NonCancellable) {
                val result = withContext(Dispatchers.IO) {
                    runCatching { ThemeStore.commitImport(context, prepared) }
                }
                result.onSuccess { pkg ->
                    ThemePrefs.refreshInstalled(context)
                    val switched = ThemePrefs.setThemeId(context, pkg.prefId)
                    busy = false
                    ToastUtil.show(
                        context,
                        if (switched) ThemeFrameworkPolicy.importDoneText(pkg.name)
                        else ThemeFrameworkPolicy.switchFailedText(pkg.name)
                    )
                }.onFailure { t ->
                    busy = false
                    ToastUtil.show(context, t.message ?: ThemeFrameworkPolicy.importFailedFallbackText())
                }
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        if (!ThemeFrameworkPolicy.canStartAction(busy, pendingImport != null)) {
            ToastUtil.show(context, ThemeFrameworkPolicy.busyText())
            return@rememberLauncherForActivityResult
        }
        busy = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { ThemeStore.prepareImport(context, uri) }
            }
            busy = false
            result.onSuccess { prepared ->
                if (prepared.replacesExisting) {
                    pendingImport = prepared
                } else {
                    commitPrepared(prepared)
                }
            }.onFailure { t ->
                ToastUtil.show(context, ThemePackagePolicy.importFailedText(t.message))
            }
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        val pkg = pendingExport
        pendingExport = null
        if (uri == null || pkg == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        ThemeStore.exportInstalled(context, pkg.id, out)
                    } ?: false
                }
            }
            busy = false
            result.onSuccess { ok ->
                ToastUtil.show(
                    context,
                    if (ok) ThemePackagePolicy.exportDoneText(pkg.name)
                    else ThemePackagePolicy.exportFailedText("")
                )
            }.onFailure { t ->
                ToastUtil.show(context, ThemePackagePolicy.exportFailedText(t.message))
            }
        }
    }

    fun deleteTheme(pkg: ThemePackage) {
        if (busy) return
        val wasActive = ThemePrefs.themeId == pkg.prefId
        busy = true
        scope.launch {
            withContext(NonCancellable) {
                val result = withContext(Dispatchers.IO) {
                    runCatching { ThemeStore.deleteInstalled(context, pkg.id) }
                }
                busy = false
                result.onSuccess { deleted ->
                    if (deleted) ThemePrefs.onThemeDeleted(context, pkg.prefId)
                    else ThemePrefs.refreshInstalled(context)
                    ToastUtil.show(
                        context,
                        if (deleted) ThemeFrameworkPolicy.deleteDoneText(pkg.name, wasActive)
                        else ThemeFrameworkPolicy.deleteMissingText()
                    )
                }.onFailure { t ->
                    ToastUtil.show(context, t.message ?: ThemeFrameworkPolicy.deleteFailedText())
                }
            }
        }
    }

    val settingsTheme = settingsThemeId?.let { id ->
        BuiltInThemes.firstOrNull { it.prefId == id }
            ?: installedThemes.firstOrNull { it.prefId == id }
    }

    if (settingsTheme != null) {
        BackHandler { settingsThemeId = null }
        ThemeSettingsScreen(
            theme = settingsTheme,
            onBack = { settingsThemeId = null }
        )
        return
    }

    Scaffold(
        topBar = { LogTopBar(title = "主题", onBack = { activity.finish() }) },
        containerColor = glassPageContainerColor()
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(top = 8.dp, bottom = 28.dp)
        ) {
            SmallTitle(text = "内置主题")
            BuiltInThemes.forEachIndexed { index, theme ->
                if (index > 0) Spacer(Modifier.height(10.dp))
                ThemeOptionCard(
                    title = theme.name,
                    subtitle = "内置 · ${theme.version}",
                    description = theme.description,
                    selected = activeId == theme.prefId,
                    onClick = { select(theme.prefId) },
                    actions = {
                        ThemeActionButton(
                            text = "设置",
                            onClick = { settingsThemeId = theme.prefId }
                        )
                    },
                    onPreviewClick = { zoomTheme = theme }
                ) {
                    ThemePreviewBox(theme = theme, dark = dark, onClick = { zoomTheme = theme })
                }
            }

            Spacer(Modifier.height(16.dp))
            SmallTitle(text = "主题包")
            CardColumn {
                ArrowPreference(
                    title = if (busy) "正在处理…" else "导入主题包",
                    summary = "选择 .sftheme（zip）文件；同 id 主题会先确认再覆盖；已安装主题可在卡片上导出备份",
                    onClick = {
                        if (ThemeFrameworkPolicy.canStartAction(busy, pendingImport != null)) {
                            importLauncher.launch(arrayOf("*/*"))
                        } else {
                            ToastUtil.show(context, ThemeFrameworkPolicy.busyText())
                        }
                    }
                )
                ArrowPreference(
                    title = "在线主题",
                    summary = "官方示例与已订阅仓库 / 链接；实时预览后按需下载安装",
                    onClick = {
                        if (ThemeFrameworkPolicy.canStartAction(busy, pendingImport != null)) {
                            try {
                                context.startActivity(Intent(context, MiuixThemeOnlineActivity::class.java))
                            } catch (t: Throwable) {
                                ToastUtil.show(context, ThemeFrameworkPolicy.openOnlineFailedText())
                            }
                        } else {
                            ToastUtil.show(context, ThemeFrameworkPolicy.busyText())
                        }
                    }
                )
            }

            Spacer(Modifier.height(16.dp))
            SmallTitle(text = "第三方主题")
            if (installedThemes.isEmpty()) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(MiuixTheme.colorScheme.surfaceContainer)
                        .padding(16.dp)
                ) {
                    Text(
                        text = "还没有第三方主题包。点上方「导入主题包」选择 .sftheme 文件，或进入「在线主题」安装已订阅的仓库 / 直链主题。",
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        fontSize = 13.sp
                    )
                }
            } else {
                installedThemes.forEachIndexed { index, pkg ->
                    if (index > 0) Spacer(Modifier.height(10.dp))
                    ThemeOptionCard(
                        title = pkg.name,
                        subtitle = listOf(pkg.author, "v${pkg.version}").filter { it.isNotBlank() }.joinToString(" · "),
                        description = pkg.description,
                        selected = activeId == pkg.prefId,
                        onClick = { select(pkg.prefId) },
                        actions = {
                            ThemeActionButton(text = "设置", onClick = { settingsThemeId = pkg.prefId })
                            ThemeActionButton(text = "导出", onClick = {
                                if (ThemeFrameworkPolicy.canStartAction(busy, pendingImport != null)) {
                                    pendingExport = pkg
                                    try {
                                        exportLauncher.launch(
                                            ThemePackagePolicy.exportFileName(pkg.id, pkg.version)
                                        )
                                    } catch (t: Throwable) {
                                        pendingExport = null
                                        ToastUtil.show(
                                            context,
                                            ThemePackagePolicy.exportFailedText("无法打开文件选择器")
                                        )
                                    }
                                } else {
                                    ToastUtil.show(context, ThemeFrameworkPolicy.busyText())
                                }
                            })
                            ThemeActionButton(text = "删除", onClick = { if (!busy) pendingDelete = pkg })
                        },
                        onPreviewClick = { zoomTheme = pkg }
                    ) {
                        ThemePreviewBox(theme = pkg, dark = dark, onClick = { zoomTheme = pkg })
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            Text(
                text = "每个主题的设置都在自己的「设置」里：字体大小以及它自己声明的设置项；各主题独立保存，互不影响。主题包只提供数据，不执行代码，保存在应用私有目录，不占 APK 体积。",
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }
    }

    pendingImport?.let { prepared ->
        val oldTheme = installedThemes.firstOrNull { it.id == prepared.theme.id }
        val oldLabel = oldTheme?.let { "v${it.version}「${it.name}」" } ?: "id 为「${prepared.theme.id}」的主题"
        val newLabel = "v${prepared.theme.version}「${prepared.theme.name}」"
        ConfirmDialog(
            title = "覆盖已有主题",
            text = ThemePackagePolicy.overwriteDialogText(oldLabel, newLabel, prepared.theme.updateSummary),
            onConfirm = {
                pendingImport = null
                commitPrepared(prepared)
            },
            onDismiss = {
                pendingImport = null
                ThemeStore.discardImport(prepared)
            }
        )
    }

    pendingDelete?.let { pkg ->
        ConfirmDialog(
            title = "删除主题",
            text = ThemePackagePolicy.deleteDialogText(pkg.name),
            onConfirm = {
                pendingDelete = null
                deleteTheme(pkg)
            },
            onDismiss = { pendingDelete = null }
        )
    }

    zoomTheme?.let { theme ->
        ThemePreviewDialog(theme = theme, dark = dark, onDismiss = { zoomTheme = null })
    }
}

/** 点击主题缩略图后的放大预览弹窗（只查看，不应用主题） */
@Composable
private fun ThemePreviewDialog(theme: ThemePackage, dark: Boolean, onDismiss: () -> Unit) {
    if (supportsLiveThemePreview(theme)) {
        androidx.compose.ui.window.Dialog(
            onDismissRequest = onDismiss,
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                ThemeLivePreview(theme = theme, dark = dark, modifier = Modifier.fillMaxSize())
                // 点击任意处关闭，不显示提示与关闭按钮
                Box(Modifier.matchParentSize().clickable(onClick = onDismiss))
            }
        }
        return
    }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(LocalHostThemeStyle.current?.palette?.surface ?: MiuixTheme.colorScheme.surface)
                .clickable(onClick = onDismiss)
                .padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(9f / 20f)
                    .clip(RoundedCornerShape(14.dp))
            ) {
                ThemePreviewBox(theme = theme, dark = dark, onClick = onDismiss)
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = theme.name,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = MiuixTheme.colorScheme.onBackground
            )
        }
    }
}

/** 主题设置里的开关项：一行一个，改动即时落盘 */
@Composable
private fun ThemeBooleanSettingRow(theme: ThemePackage, def: ThemeSettingDefinition) {
    val context = LocalContext.current
    val checked = ThemePrefs.settingValueFor(theme, def.key) == "true"
    val summary = if (def.binding == BINDING_MONET && !LiquidGlass.monetSupported) {
        "当前系统低于 Android 12，不支持动态取色"
    } else {
        def.summary
    }
    BooleanSwitch(
        title = def.title,
        checked = checked,
        summary = summary.ifBlank { null }
    ) { checkedValue ->
        ThemePrefs.setSettingFor(context, theme, def.key, checkedValue.toString())
    }
}

/** 主题设置里的选择项：摘要带当前选项与降级提示 */
@Composable
private fun ThemeChoiceSettingRow(
    theme: ThemePackage,
    def: ThemeSettingDefinition,
    isActive: Boolean,
    onClick: () -> Unit
) {
    val current = ThemePrefs.settingValueFor(theme, def.key)
    val option = def.options.firstOrNull { it.value == current } ?: def.options.firstOrNull()
    val baseSummary = if (option != null) {
        listOf(option.label, option.summary).filter { it.isNotBlank() }.joinToString("：")
    } else {
        def.summary
    }
    val summary = when {
        def.binding == BINDING_GLASS_LEVEL && isActive &&
            LiquidGlass.level == GlassLevel.ENHANCED && LiquidGlass.effectiveLevel != LiquidGlass.level ->
            LiquidGlassPolicy.fallbackHint(LiquidGlass.supported, LiquidGlass.backdropSampling)
        def.binding == BINDING_GLASS_REFRACTION && isActive && !LiquidGlass.supported ->
            "当前设备不支持背景模糊，玻璃强度已降级不生效"
        else -> baseSummary
    }
    ArrowPreference(
        title = def.title,
        summary = summary.ifBlank { def.summary },
        onClick = onClick
    )
}

/** 某个主题自己的设置页：字体大小 + 该主题声明的设置项（按主题独立保存），按组拆成多张小卡 */
@Composable
private fun ThemeSettingsScreen(
    theme: ThemePackage,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val dark = LocalHostThemeStyle.current?.dark ?: glassContentDark(MiuixTheme.colorScheme.surface.luminance() < 0.35f)
    val isActive = ThemePrefs.activeTheme.prefId == theme.prefId
    val currentFontPercent = ThemePrefs.fontPercentFor(theme)
    val currentUiPercent = ThemePrefs.uiPercentFor(theme)
    val definitions = theme.effectiveSettings()
    LaunchedEffect(context) { LiquidGlass.ensureLoaded(context) }

    var pendingReset by remember { mutableStateOf(false) }
    var showFontDialog by remember { mutableStateOf(false) }
    var showFontPickerDialog by remember { mutableStateOf(false) }
    var fontDialogSection by remember { mutableStateOf<String?>(null) }
    var fontSlider by remember { mutableFloatStateOf(currentFontPercent.toFloat()) }
    var fontText by remember { mutableStateOf(currentFontPercent.toString()) }
    var showUiDialog by remember { mutableStateOf(false) }
    var uiSlider by remember { mutableFloatStateOf(currentUiPercent.toFloat()) }
    var uiText by remember { mutableStateOf(currentUiPercent.toString()) }
    // 玻璃不透明度 / 卡片圆角：全局外观参数，所有主题共用同一份
    var showGlassOpacityDialog by remember { mutableStateOf(false) }
    var glassOpacitySlider by remember { mutableFloatStateOf(LiquidGlass.glassOpacityPercent.toFloat()) }
    var glassOpacityText by remember { mutableStateOf(LiquidGlass.glassOpacityPercent.toString()) }
    var showCornerDialog by remember { mutableStateOf(false) }
    var cornerSlider by remember { mutableFloatStateOf(LiquidGlass.cardCornerDp.toFloat()) }
    var cornerText by remember { mutableStateOf(LiquidGlass.cardCornerDp.toString()) }
    var choiceDialog by remember { mutableStateOf<ThemeSettingDefinition?>(null) }

    fun openFontDialog(section: String? = null) {
        val current = ThemePrefs.fontPercentFor(theme, section)
        fontDialogSection = section
        fontText = current.toString()
        fontSlider = current.toFloat()
        showFontDialog = true
    }

    Scaffold(
        topBar = { LogTopBar(title = "${theme.name} · 设置", onBack = onBack) },
        containerColor = glassPageContainerColor()
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(top = 8.dp, bottom = 28.dp)
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.Top
            ) {
                Box(
                    Modifier
                        .width(62.dp)
                        .height(110.dp)
                        .clip(RoundedCornerShape(12.dp))
                ) {
                    ThemePreviewBox(theme = theme, dark = dark)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = theme.name,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MiuixTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = if (isActive) "当前使用中" else "未启用：以下设置会独立保存，切换到该主题后生效",
                        fontSize = 12.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                    if (theme.description.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = theme.description,
                            fontSize = 12.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            SmallTitle(text = "字体与缩放")
            CardColumn {
                if (theme.fontSettingsStyle == FONT_SETTINGS_STYLE_COMBINED) {
                    ArrowPreference(
                        title = "字体设置",
                        summary = "全局 ${currentFontPercent}% · 首页 ${ThemePrefs.fontPercentFor(theme, "home")}% · 日志 ${ThemePrefs.fontPercentFor(theme, "logs")}% · 配置 ${ThemePrefs.fontPercentFor(theme, "config")}% · 设置 ${ThemePrefs.fontPercentFor(theme, "settings")}%（点入按列表分别调整）",
                        onClick = { showFontPickerDialog = true }
                    )
                } else {
                    ArrowPreference(
                        title = "全局字体大小",
                        summary = "${currentFontPercent}%（缩放全部界面文字的基础比例，仅属于「${theme.name}」）",
                        onClick = { openFontDialog(null) }
                    )
                    listOf("home" to "首页字体", "logs" to "日志字体", "config" to "配置字体", "settings" to "设置字体").forEach { (sec, label) ->
                        val pct = ThemePrefs.fontPercentFor(theme, sec)
                        ArrowPreference(
                            title = label,
                            summary = "${pct}%（在全局字体基础上单独调整${label.removeSuffix("字体")}界面文字比例）",
                            onClick = { openFontDialog(sec) }
                        )
                    }
                }
                ArrowPreference(
                    title = "UI 比例",
                    summary = "${currentUiPercent}%（整体缩放卡片、图标、间距与文字，仅属于「${theme.name}」）",
                    onClick = {
                        val current = ThemePrefs.uiPercentFor(theme)
                        uiText = current.toString()
                        uiSlider = current.toFloat()
                        showUiDialog = true
                    }
                )
            }

            // 悬浮底栏、动态取色、背景色与玻璃强度同属外观，按主题声明顺序放在一张卡。
            val appearanceSettings = definitions.filter {
                it.type == ThemeSettingType.BOOLEAN || it.type == ThemeSettingType.CHOICE
            }
            if (appearanceSettings.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                SmallTitle(text = "外观与玻璃")
                CardColumn {
                    appearanceSettings.forEach { def ->
                        when (def.type) {
                            ThemeSettingType.BOOLEAN -> ThemeBooleanSettingRow(theme = theme, def = def)
                            ThemeSettingType.CHOICE -> ThemeChoiceSettingRow(
                                theme = theme,
                                def = def,
                                isActive = isActive,
                                onClick = { choiceDialog = def }
                            )
                            else -> Unit
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            SmallTitle(text = "玻璃与卡片")
            CardColumn {
                ArrowPreference(
                    title = "玻璃不透明度",
                    summary = "${LiquidGlass.glassOpacityPercent}%（0% 只留描边，100% 为默认观感；所有主题共用）",
                    onClick = {
                        glassOpacityText = LiquidGlass.glassOpacityPercent.toString()
                        glassOpacitySlider = LiquidGlass.glassOpacityPercent.toFloat()
                        showGlassOpacityDialog = true
                    }
                )
                ArrowPreference(
                    title = "卡片圆角",
                    summary = "${LiquidGlass.cardCornerDp} dp（0 为直角，50 最圆润；所有主题共用）",
                    onClick = {
                        cornerText = LiquidGlass.cardCornerDp.toString()
                        cornerSlider = LiquidGlass.cardCornerDp.toFloat()
                        showCornerDialog = true
                    }
                )
            }

            Spacer(Modifier.height(14.dp))
            SmallTitle(text = "重置")
            CardColumn {
                ArrowPreference(
                    title = "恢复默认设置",
                    titleColor = BasicComponentColors(
                        color = Color(0xFFD32F2F),
                        disabledColor = Color(0xFFD32F2F).copy(alpha = 0.38f)
                    ),
                    summary = "将「${theme.name}」的 UI 比例、字体大小与设置项恢复为主题默认值",
                    onClick = { pendingReset = true }
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = "以上设置只保存在「${theme.name}」自己的配置里，不会影响其它主题。",
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }
    }

    if (showFontPickerDialog) {
        DialogBox(onDismiss = { showFontPickerDialog = false }) {
            Text(
                text = "字体设置",
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                color = MiuixTheme.colorScheme.onBackground
            )
            val fontEntries = listOf(
                Triple("global", "全局字体", null),
                Triple("home", "首页字体", "home"),
                Triple("logs", "日志字体", "logs"),
                Triple("config", "配置字体", "config"),
                Triple("settings", "设置字体", "settings")
            )
            fontEntries.forEach { (_, label, section) ->
                val pct = if (section == null) currentFontPercent else ThemePrefs.fontPercentFor(theme, section)
                ArrowPreference(
                    title = label,
                    summary = "${pct}%（仅当前主题）",
                    onClick = {
                        showFontPickerDialog = false
                        openFontDialog(section)
                    }
                )
            }
        }
    }

    if (showUiDialog) {
        DialogBox(onDismiss = { showUiDialog = false }) {
            Text(
                text = "UI 比例",
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                color = MiuixTheme.colorScheme.onBackground
            )
            Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                SliderPreference(
                    title = "缩放比例",
                    summary = "整体缩放该主题的卡片、图标、间距与文字（仅当前主题）",
                    value = uiSlider,
                    valueRange = THEME_UI_PERCENT_MIN.toFloat()..THEME_UI_PERCENT_MAX.toFloat(),
                    valueText = "${uiSlider.roundToInt()}%",
                    onClick = {},
                    onValueChange = { value ->
                        val rounded = value.roundToInt().toFloat()
                        uiSlider = rounded
                        uiText = rounded.toInt().toString()
                    },
                    onValueChangeFinished = {}
                )
                Spacer(Modifier.height(10.dp))
                top.yukonga.miuix.kmp.basic.TextField(
                    value = uiText,
                    onValueChange = { input ->
                        val filtered = PercentInputPolicy.filter(input)
                        uiText = filtered
                        uiSlider = PercentInputPolicy.resolve(
                            filtered,
                            uiSlider.roundToInt(),
                            THEME_UI_PERCENT_MIN,
                            THEME_UI_PERCENT_MAX
                        ).toFloat()
                    },
                    label = "手动输入百分比（${THEME_UI_PERCENT_MIN}–${THEME_UI_PERCENT_MAX}）",
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                PercentInputPolicy.hint(uiText, THEME_UI_PERCENT_MIN, THEME_UI_PERCENT_MAX)?.let { hint ->
                    Text(
                        text = hint,
                        color = Color(0xFFD32F2F),
                        fontSize = 12.sp,
                        modifier = Modifier.padding(start = 4.dp, top = 4.dp)
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    ThemeActionButton(text = "取消", onClick = { showUiDialog = false })
                    Spacer(Modifier.width(8.dp))
                    ThemeActionButton(
                        text = "确定",
                        primary = true,
                        onClick = {
                            val raw = uiText
                            val applied = PercentInputPolicy.resolve(
                                raw,
                                uiSlider.roundToInt(),
                                THEME_UI_PERCENT_MIN,
                                THEME_UI_PERCENT_MAX
                            )
                            ThemePrefs.setUiPercentFor(context, theme, applied)
                            uiText = applied.toString()
                            uiSlider = applied.toFloat()
                            PercentInputPolicy.clampedToast(
                                raw,
                                applied,
                                THEME_UI_PERCENT_MIN,
                                THEME_UI_PERCENT_MAX
                            )?.let { ToastUtil.show(context, it) }
                            showUiDialog = false
                        }
                    )
                }
            }
        }
    }

    if (showGlassOpacityDialog) {
        DialogBox(onDismiss = { showGlassOpacityDialog = false }) {
            Text(
                text = "玻璃不透明度",
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                color = MiuixTheme.colorScheme.onBackground
            )
            Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                SliderPreference(
                    title = "不透明度",
                    summary = "控制卡片、大卡与底栏玻璃的填充浓度（全局生效）",
                    value = glassOpacitySlider,
                    valueRange = LiquidGlass.GLASS_OPACITY_MIN.toFloat()..LiquidGlass.GLASS_OPACITY_MAX.toFloat(),
                    valueText = "${glassOpacitySlider.roundToInt()}%",
                    onClick = {},
                    onValueChange = { value ->
                        val rounded = value.roundToInt().toFloat()
                        glassOpacitySlider = rounded
                        glassOpacityText = rounded.toInt().toString()
                    },
                    onValueChangeFinished = {}
                )
                Spacer(Modifier.height(10.dp))
                top.yukonga.miuix.kmp.basic.TextField(
                    value = glassOpacityText,
                    onValueChange = { input ->
                        val filtered = PercentInputPolicy.filter(input)
                        glassOpacityText = filtered
                        glassOpacitySlider = PercentInputPolicy.resolve(
                            filtered,
                            glassOpacitySlider.roundToInt(),
                            LiquidGlass.GLASS_OPACITY_MIN,
                            LiquidGlass.GLASS_OPACITY_MAX
                        ).toFloat()
                    },
                    label = "手动输入百分比（${LiquidGlass.GLASS_OPACITY_MIN}–${LiquidGlass.GLASS_OPACITY_MAX}）",
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                PercentInputPolicy.hint(
                    glassOpacityText,
                    LiquidGlass.GLASS_OPACITY_MIN,
                    LiquidGlass.GLASS_OPACITY_MAX
                )?.let { hint ->
                    Text(
                        text = hint,
                        color = Color(0xFFD32F2F),
                        fontSize = 12.sp,
                        modifier = Modifier.padding(start = 4.dp, top = 4.dp)
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    ThemeActionButton(text = "取消", onClick = { showGlassOpacityDialog = false })
                    Spacer(Modifier.width(8.dp))
                    ThemeActionButton(
                        text = "确定",
                        primary = true,
                        onClick = {
                            val raw = glassOpacityText
                            val applied = PercentInputPolicy.resolve(
                                raw,
                                glassOpacitySlider.roundToInt(),
                                LiquidGlass.GLASS_OPACITY_MIN,
                                LiquidGlass.GLASS_OPACITY_MAX
                            )
                            LiquidGlass.setGlassOpacityPercent(context, applied)
                            glassOpacityText = applied.toString()
                            glassOpacitySlider = applied.toFloat()
                            PercentInputPolicy.clampedToast(
                                raw,
                                applied,
                                LiquidGlass.GLASS_OPACITY_MIN,
                                LiquidGlass.GLASS_OPACITY_MAX
                            )?.let { ToastUtil.show(context, it) }
                            showGlassOpacityDialog = false
                        }
                    )
                }
            }
        }
    }

    if (showCornerDialog) {
        DialogBox(onDismiss = { showCornerDialog = false }) {
            Text(
                text = "卡片圆角",
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                color = MiuixTheme.colorScheme.onBackground
            )
            Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                SliderPreference(
                    title = "圆角大小",
                    summary = "控制卡片、大卡与弹窗的圆角半径（全局生效）",
                    value = cornerSlider,
                    valueRange = LiquidGlass.CARD_CORNER_MIN.toFloat()..LiquidGlass.CARD_CORNER_MAX.toFloat(),
                    valueText = "${cornerSlider.roundToInt()} dp",
                    onClick = {},
                    onValueChange = { value ->
                        val rounded = value.roundToInt().toFloat()
                        cornerSlider = rounded
                        cornerText = rounded.toInt().toString()
                    },
                    onValueChangeFinished = {}
                )
                Spacer(Modifier.height(10.dp))
                top.yukonga.miuix.kmp.basic.TextField(
                    value = cornerText,
                    onValueChange = { input ->
                        val filtered = PercentInputPolicy.filter(input)
                        cornerText = filtered
                        cornerSlider = PercentInputPolicy.resolve(
                            filtered,
                            cornerSlider.roundToInt(),
                            LiquidGlass.CARD_CORNER_MIN,
                            LiquidGlass.CARD_CORNER_MAX
                        ).toFloat()
                    },
                    label = "手动输入圆角（${LiquidGlass.CARD_CORNER_MIN}–${LiquidGlass.CARD_CORNER_MAX} dp）",
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                PercentInputPolicy.hint(
                    cornerText,
                    LiquidGlass.CARD_CORNER_MIN,
                    LiquidGlass.CARD_CORNER_MAX
                )?.let { hint ->
                    Text(
                        text = hint,
                        color = Color(0xFFD32F2F),
                        fontSize = 12.sp,
                        modifier = Modifier.padding(start = 4.dp, top = 4.dp)
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    ThemeActionButton(text = "取消", onClick = { showCornerDialog = false })
                    Spacer(Modifier.width(8.dp))
                    ThemeActionButton(
                        text = "确定",
                        primary = true,
                        onClick = {
                            val raw = cornerText
                            val applied = PercentInputPolicy.resolve(
                                raw,
                                cornerSlider.roundToInt(),
                                LiquidGlass.CARD_CORNER_MIN,
                                LiquidGlass.CARD_CORNER_MAX
                            )
                            LiquidGlass.setCardCornerDp(context, applied)
                            cornerText = applied.toString()
                            cornerSlider = applied.toFloat()
                            PercentInputPolicy.clampedToast(
                                raw,
                                applied,
                                LiquidGlass.CARD_CORNER_MIN,
                                LiquidGlass.CARD_CORNER_MAX
                            )?.let { ToastUtil.show(context, it) }
                            showCornerDialog = false
                        }
                    )
                }
            }
        }
    }

    if (showFontDialog) {
        DialogBox(onDismiss = { showFontDialog = false }) {
            Text(
                text = when (fontDialogSection) {
                    "home" -> "首页字体大小"
                    "logs" -> "日志字体大小"
                    "config" -> "配置字体大小"
                    "settings" -> "设置字体大小"
                    else -> "全局字体大小"
                },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                color = MiuixTheme.colorScheme.onBackground
            )
            Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                SliderPreference(
                    title = "缩放比例",
                    summary = if (fontDialogSection == null) "缩放全部界面文字的基础比例（仅当前主题）" else "在全局字体比例之上，单独缩放该界面文字（仅当前主题）",
                    value = fontSlider,
                    valueRange = THEME_FONT_PERCENT_MIN.toFloat()..THEME_FONT_PERCENT_MAX.toFloat(),
                    valueText = "${fontSlider.roundToInt()}%",
                    onClick = {},
                    onValueChange = { value ->
                        val rounded = value.roundToInt().toFloat()
                        fontSlider = rounded
                        fontText = rounded.toInt().toString()
                    },
                    onValueChangeFinished = {}
                )
                Spacer(Modifier.height(10.dp))
                top.yukonga.miuix.kmp.basic.TextField(
                    value = fontText,
                    onValueChange = { input ->
                        val filtered = PercentInputPolicy.filter(input)
                        fontText = filtered
                        fontSlider = PercentInputPolicy.resolve(
                            filtered,
                            fontSlider.roundToInt(),
                            THEME_FONT_PERCENT_MIN,
                            THEME_FONT_PERCENT_MAX
                        ).toFloat()
                    },
                    label = "手动输入百分比（${THEME_FONT_PERCENT_MIN}–${THEME_FONT_PERCENT_MAX}）",
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                PercentInputPolicy.hint(fontText, THEME_FONT_PERCENT_MIN, THEME_FONT_PERCENT_MAX)?.let { hint ->
                    Text(
                        text = hint,
                        color = Color(0xFFD32F2F),
                        fontSize = 12.sp,
                        modifier = Modifier.padding(start = 4.dp, top = 4.dp)
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    ThemeActionButton(text = "取消", onClick = { showFontDialog = false })
                    Spacer(Modifier.width(8.dp))
                    ThemeActionButton(
                        text = "确定",
                        primary = true,
                        onClick = {
                            val raw = fontText
                            val applied = PercentInputPolicy.resolve(
                                raw,
                                fontSlider.roundToInt(),
                                THEME_FONT_PERCENT_MIN,
                                THEME_FONT_PERCENT_MAX
                            )
                            ThemePrefs.setFontPercentFor(context, theme, applied, fontDialogSection)
                            fontText = applied.toString()
                            fontSlider = applied.toFloat()
                            PercentInputPolicy.clampedToast(
                                raw,
                                applied,
                                THEME_FONT_PERCENT_MIN,
                                THEME_FONT_PERCENT_MAX
                            )?.let { ToastUtil.show(context, it) }
                            showFontDialog = false
                        }
                    )
                }
            }
        }
    }

    choiceDialog?.let { def ->
        val current = ThemePrefs.settingValueFor(theme, def.key)
        DialogBox(onDismiss = { choiceDialog = null }) {
            Text(
                text = def.title,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                color = MiuixTheme.colorScheme.onBackground
            )
            def.options.forEach { option ->
                val capabilityHint = when (def.binding) {
                    BINDING_GLASS_LEVEL -> LiquidGlassPolicy.optionHint(
                        option.value,
                        LiquidGlass.supported,
                        LiquidGlass.backdropSampling
                    )
                    BINDING_GLASS_REFRACTION -> if (LiquidGlass.supported) "" else LiquidGlassPolicy.refractionUnsupportedText()
                    else -> ""
                }
                val optionSummary = listOf(option.summary, capabilityHint)
                    .filter { it.isNotBlank() }
                    .joinToString("；")
                RadioButtonPreference(
                    title = option.label,
                    summary = optionSummary.ifBlank { null },
                    selected = current == option.value,
                    onClick = {
                        ThemePrefs.setSettingFor(context, theme, def.key, option.value)
                        if (def.binding == BINDING_GLASS_LEVEL && ThemePrefs.activeTheme.prefId == theme.prefId) {
                            val expected = when (option.value) {
                                "standard" -> GlassLevel.STANDARD
                                "enhanced" -> GlassLevel.ENHANCED
                                else -> GlassLevel.OFF
                            }
                            if (LiquidGlass.level != expected) {
                                ToastUtil.show(context, LiquidGlassPolicy.saveFailedText())
                            } else {
                                ToastUtil.show(
                                    context,
                                    LiquidGlassPolicy.levelSwitchText(
                                        expected.name,
                                        LiquidGlass.supported,
                                        LiquidGlass.backdropSampling
                                    )
                                )
                            }
                        } else if (def.binding == BINDING_GLASS_REFRACTION && !LiquidGlass.supported) {
                            ToastUtil.show(context, LiquidGlassPolicy.refractionUnsupportedText())
                        }
                        choiceDialog = null
                    }
                )
            }
        }
    }

    if (pendingReset) {
        ConfirmDialog(
            title = ThemeResetPolicy.confirmTitle(),
            text = ThemeResetPolicy.confirmText(theme.name),
            confirmText = ThemeResetPolicy.confirmLabel(),
            onConfirm = {
                pendingReset = false
                ThemePrefs.resetThemeSettings(context, theme)
                ToastUtil.show(context, ThemeResetPolicy.doneText(theme.name))
            },
            onDismiss = { pendingReset = false }
        )
    }
}

/** 统一的弹窗卡片容器（与设置页其它弹窗风格一致） */
@Composable
private fun DialogBox(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        val dialogShape = RoundedCornerShape(16.dp)
        val dialogBg = LocalHostThemeStyle.current?.palette?.surface ?: MiuixTheme.colorScheme.surface
        Box(
            Modifier
                .fillMaxWidth()
                .background(dialogBg, dialogShape)
                .border(1.dp, MiuixTheme.colorScheme.onSurface.copy(alpha = 0.12f), dialogShape)
                .padding(vertical = 8.dp)
        ) {
            Column(Modifier.fillMaxWidth()) { content() }
        }
    }
}

@Composable
private fun ThemeOptionCard(
    title: String,
    subtitle: String,
    description: String,
    selected: Boolean,
    onClick: () -> Unit,
    actions: (@Composable () -> Unit)? = null,
    onPreviewClick: (() -> Unit)? = null,
    preview: @Composable () -> Unit
) {
    val shape = RoundedCornerShape(18.dp)
    val borderColor = if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface.copy(alpha = 0.10f)
    val cardBg = LocalHostThemeStyle.current?.palette?.cardTop ?: MiuixTheme.colorScheme.surface
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(cardBg, shape)
            .border(if (selected) 2.dp else 1.dp, borderColor, shape)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(12.dp)
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Box(
                Modifier
                    .width(74.dp)
                    .height(132.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(enabled = onPreviewClick != null, role = Role.Button) {
                        onPreviewClick?.invoke()
                    }
            ) {
                preview()
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = title,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MiuixTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (selected) {
                        Spacer(Modifier.width(6.dp))
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = "当前使用",
                            tint = MiuixTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                if (subtitle.isNotBlank()) {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = subtitle,
                        fontSize = 12.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (description.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = description,
                        fontSize = 12.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (actions != null) {
                    Spacer(Modifier.height(6.dp))
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        actions()
                    }
                }
            }
        }
    }
}

/** 主题缩略预览：统一实时渲染，所有主题共用示例数据；无 home 页面的主题回退静态占位 */
@Composable
private fun ThemePreviewBox(
    theme: ThemePackage,
    dark: Boolean,
    onClick: (() -> Unit)? = null
) {
    Box(Modifier.fillMaxSize()) {
        if (supportsLiveThemePreview(theme)) {
            ThemeLivePreviewThumbnail(theme = theme, dark = dark, modifier = Modifier.fillMaxSize())
        } else {
            ThemeTokenPreview(theme, dark)
        }
        // 覆盖预览内部的点击事件：列表页点击打开放大预览，设置页只做只读展示
        Box(
            Modifier
                .matchParentSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    role = Role.Button
                ) { onClick?.invoke() }
        )
    }
}

/** 内置主题真实界面缩略图 */
@Composable
private fun BuiltInPreviewImage(resId: Int) {
    Box(Modifier.fillMaxSize().background(Color(0xFFF3F5F8))) {
        Image(
            painter = painterResource(resId),
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Fit
        )
    }
}

/** 导入主题/自定义 token 的通用缩略预览 */
@Composable
private fun ThemeTokenPreview(theme: ThemePackage, dark: Boolean) {
    val palette = resolveThemePalette(theme.tokens, dark)
    val tokens = theme.tokens
    val bgPath = theme.backgroundFile(dark)?.absolutePath
    val corner = (tokens.cardRadiusDp / 2f).coerceIn(4f, 16f)
    Box(Modifier.fillMaxSize()) {
        if (bgPath != null) {
            ThemeBackgroundImage(
                filePath = bgPath,
                modifier = Modifier.fillMaxSize(),
                maxDimension = 384,
                fallbackColor = palette.background
            )
        } else {
            Box(Modifier.fillMaxSize().background(palette.background))
        }
        Column(Modifier.fillMaxSize().padding(7.dp)) {
            BasicText(
                text = "芝麻粒-F",
                style = TextStyle(
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (bgPath != null) palette.titleOnBackdrop else palette.textPrimary
                ),
                maxLines = 1
            )
            Spacer(Modifier.height(5.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(corner.dp))
                    .background(palette.surface)
                    .border(0.5.dp, palette.outline.copy(alpha = 0.35f), RoundedCornerShape(corner.dp))
                    .padding(6.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(7.dp).clip(RoundedCornerShape(2.dp)).background(palette.green))
                    Box(Modifier.height(3.dp).weight(1f).clip(RoundedCornerShape(2.dp)).background(palette.textPrimary.copy(alpha = 0.55f)))
                }
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    Box(Modifier.weight(1f).height(14.dp).clip(RoundedCornerShape(3.dp)).background(palette.blue.copy(alpha = 0.22f)))
                    Box(Modifier.weight(1f).height(14.dp).clip(RoundedCornerShape(3.dp)).background(palette.green.copy(alpha = 0.22f)))
                    Box(Modifier.weight(1f).height(14.dp).clip(RoundedCornerShape(3.dp)).background(palette.purple.copy(alpha = 0.22f)))
                }
            }
            Spacer(Modifier.height(5.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(
                    Modifier
                        .weight(1f)
                        .height(20.dp)
                        .clip(RoundedCornerShape(corner.coerceAtMost(8f).dp))
                        .background(palette.blue.copy(alpha = 0.16f))
                )
                Box(
                    Modifier
                        .weight(1f)
                        .height(20.dp)
                        .clip(RoundedCornerShape(corner.coerceAtMost(8f).dp))
                        .background(palette.surface)
                        .border(0.5.dp, palette.outline.copy(alpha = 0.3f), RoundedCornerShape(corner.coerceAtMost(8f).dp))
                )
            }
        }
    }
}
