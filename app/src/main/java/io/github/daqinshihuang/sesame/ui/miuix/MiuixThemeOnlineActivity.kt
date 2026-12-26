package io.github.daqinshihuang.sesame.ui.miuix

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.daqinshihuang.sesame.ui.settings.ThemeOnlinePolicy
import kotlinx.coroutines.NonCancellable
import io.github.daqinshihuang.sesame.ui.theme.LocalHostThemeStyle
import io.github.daqinshihuang.sesame.ui.theme.PreparedThemeImport
import io.github.daqinshihuang.sesame.ui.theme.ThemeActionButton
import io.github.daqinshihuang.sesame.ui.theme.ThemePackage
import io.github.daqinshihuang.sesame.ui.theme.ThemePrefs
import io.github.daqinshihuang.sesame.ui.theme.ThemeStore
import io.github.daqinshihuang.sesame.ui.theme.online.ParsedInputLink
import io.github.daqinshihuang.sesame.ui.theme.online.SubscriptionKind
import io.github.daqinshihuang.sesame.ui.theme.online.SubscriptionSource
import io.github.daqinshihuang.sesame.ui.theme.online.ThemeOnlineCancelHandle
import io.github.daqinshihuang.sesame.ui.theme.online.ThemeOnlineCancelledException
import io.github.daqinshihuang.sesame.ui.theme.online.ThemeOnlineEntry
import io.github.daqinshihuang.sesame.ui.theme.online.ThemeOnlineNetwork
import io.github.daqinshihuang.sesame.ui.theme.online.ThemeOnlinePrefs
import io.github.daqinshihuang.sesame.ui.theme.online.ThemeOnlineRepository
import io.github.daqinshihuang.sesame.ui.theme.online.formatSize
import io.github.daqinshihuang.sesame.util.ToastUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 设置 → 外观 → 主题 → 在线主题：
 * 官方示例与已订阅仓库 / 直链 / 纯文本链接聚合展示，按需读取预览并实时渲染，点击安装才下载完整主题包。
 */
class MiuixThemeOnlineActivity : MiuixBaseActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setAppContent { ThemeOnlineRoot() }
    }
}

@Composable
private fun ThemeOnlineRoot() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var page by remember { mutableStateOf("list") }
    var detailEntry by remember { mutableStateOf<ThemeOnlineEntry?>(null) }
    var official by remember { mutableStateOf<List<ThemeOnlineEntry>>(emptyList()) }
    var sources by remember { mutableStateOf<List<SubscriptionSource>>(emptyList()) }
    var subscriptions by remember { mutableStateOf<List<String>>(emptyList()) }
    var refreshing by remember { mutableStateOf(false) }
    var pendingRefresh by remember { mutableStateOf(false) }
    var refreshError by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var pendingOpenDirect by remember { mutableStateOf<String?>(null) }

    fun startRefresh(silent: Boolean = false) {
        if (refreshing) {
            pendingRefresh = true
            return
        }
        refreshing = true
        refreshError = null
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { ThemeOnlineRepository.refreshAll(context) }
            }
            refreshing = false
            result.onSuccess { snapshot ->
                official = snapshot.official
                sources = snapshot.sources
                subscriptions = ThemeOnlinePrefs(context).subscriptionUrls()
                pendingOpenDirect?.let { pendingUrl ->
                    val source = snapshot.sources.firstOrNull { it.url == pendingUrl }
                    if (source != null) {
                        pendingOpenDirect = null
                        if (source.ok && source.kind == SubscriptionKind.DIRECT) {
                            val entry = source.entries.firstOrNull()
                            if (entry != null) {
                                detailEntry = entry
                                page = "detail"
                            }
                        }
                    }
                }
                if (pendingRefresh) {
                    pendingRefresh = false
                    startRefresh(true)
                }
            }.onFailure { t ->
                pendingOpenDirect = null
                refreshError = t.message ?: "刷新失败"
                if (!silent) ToastUtil.show(context, refreshError)
                if (pendingRefresh) {
                    pendingRefresh = false
                    startRefresh(true)
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        val prefs = ThemeOnlinePrefs(context)
        val currentSubs = prefs.subscriptionUrls()
        subscriptions = currentSubs
        val snapshot = withContext(Dispatchers.IO) {
            ThemeOnlineNetwork.init(context)
            ThemeOnlineRepository.loadCache(context)
        }
        if (snapshot != null) {
            official = snapshot.official
            sources = snapshot.sources.filter { it.url in currentSubs }
        }
        val stale = snapshot == null ||
            snapshot.official.isEmpty() ||
            System.currentTimeMillis() - snapshot.savedAt > ThemeOnlineRepository.REFRESH_INTERVAL_MS
        if (stale) startRefresh(true)
    }

    fun addSubscription(raw: String): Boolean {
        val url = raw.trim()
        if (url.isEmpty()) {
            ToastUtil.show(context, "请输入链接")
            return false
        }
        if (!url.startsWith("https://", ignoreCase = true)) {
            ToastUtil.show(context, "仅支持 https 链接")
            return false
        }
        if (subscriptions.any { it.equals(url, ignoreCase = true) }) {
            ToastUtil.show(context, "该链接已在订阅列表中")
            return false
        }
        val parsed = ThemeOnlineRepository.parseInputLink(url)
        if (parsed == null) {
            ToastUtil.show(context, "不支持的链接，请使用 GitHub 仓库链接或 .sftheme 主题直链")
            return false
        }
        val newList = subscriptions + url
        subscriptions = newList
        ThemeOnlinePrefs(context).saveSubscriptionUrls(newList)
        if (parsed is ParsedInputLink.Direct) pendingOpenDirect = url
        ToastUtil.show(context, "已添加订阅，正在解析")
        startRefresh()
        return true
    }

    fun removeSubscription(url: String) {
        val newList = subscriptions.filterNot { it == url }
        subscriptions = newList
        sources = sources.filterNot { it.url == url }
        if (pendingOpenDirect == url) pendingOpenDirect = null
        ThemeOnlinePrefs(context).saveSubscriptionUrls(newList)
        val snapshot = ThemeOnlineRepository.CacheSnapshot(System.currentTimeMillis(), official, sources)
        scope.launch {
            // 离开页面不应丢掉刚删除订阅后的缓存快照，否则下次进入仍会看到已删来源
            withContext(Dispatchers.IO + NonCancellable) { ThemeOnlineRepository.saveCache(context, snapshot) }
        }
        ToastUtil.show(context, ThemeOnlinePolicy.removeDoneToast())
    }

    val dark = LocalHostThemeStyle.current?.dark ?: uiIsDark()
    val allEntries = remember(official, sources) {
        (official + sources.flatMap { it.entries }).distinctBy { it.fileUrl }
    }
    val trimmedQuery = query.trim()
    val filteredEntries = remember(allEntries, trimmedQuery) {
        if (trimmedQuery.isEmpty()) {
            allEntries
        } else {
            allEntries.filter { e ->
                e.themeTitle.contains(trimmedQuery, ignoreCase = true) ||
                    e.themeId.contains(trimmedQuery, ignoreCase = true) ||
                    e.fileName.contains(trimmedQuery, ignoreCase = true) ||
                    e.sourceLabel.contains(trimmedQuery, ignoreCase = true) ||
                    (e.repoPath?.contains(trimmedQuery, ignoreCase = true) == true) ||
                    e.author.contains(trimmedQuery, ignoreCase = true)
            }
        }
    }
    val failedSources = sources.count { !it.ok }

    BackHandler(enabled = page != "list") {
        if (page == "detail") detailEntry = null
        page = "list"
    }

    Scaffold(
        topBar = {
            when (page) {
                "subs" -> LogTopBar(title = "主题订阅", onBack = { page = "list" })
                "detail" -> LogTopBar(
                    title = detailEntry?.let { it.themeTitle.ifBlank { it.fileName.removeSuffix(".sftheme") } } ?: "主题预览",
                    onBack = {
                        detailEntry = null
                        page = "list"
                    }
                )
                else -> LogTopBar(
                    title = "在线主题",
                    onBack = { finishActivity(context) },
                    actions = {
                        TopBarAction(text = "刷新", onClick = { if (!refreshing) startRefresh() })
                        Spacer(Modifier.width(8.dp))
                        TopBarAction(text = "订阅", onClick = { page = "subs" })
                    }
                )
            }
        },
        containerColor = if (LocalHostThemeStyle.current != null) Color.Transparent else pageContainerColor()
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (page) {
                "subs" -> OnlineSubscriptionsPage(
                    subscriptions = subscriptions,
                    sources = sources,
                    refreshing = refreshing,
                    onAdd = { addSubscription(it) },
                    onRemove = { removeSubscription(it) },
                    onRetry = { startRefresh() }
                )

                "detail" -> {
                    val entry = detailEntry
                    if (entry != null) {
                        OnlineThemeDetailPage(entry = entry, dark = dark)
                    } else {
                        LaunchedEffect(Unit) { page = "list" }
                    }
                }

                else -> OnlineListPage(
                    dark = dark,
                    query = query,
                    onQueryChange = { query = it },
                    entries = filteredEntries,
                    refreshing = refreshing,
                    refreshError = refreshError,
                    failedSources = failedSources,
                    installedThemes = ThemePrefs.installedThemes,
                    onRetry = { startRefresh() },
                    onOpenSubscriptions = { page = "subs" },
                    onOpenEntry = { entry ->
                        detailEntry = entry
                        page = "detail"
                    }
                )
            }
        }
    }
}

private fun finishActivity(context: android.content.Context) {
    (context as? android.app.Activity)?.finish()
}

@Composable
private fun OnlineListPage(
    dark: Boolean,
    query: String,
    onQueryChange: (String) -> Unit,
    entries: List<ThemeOnlineEntry>,
    refreshing: Boolean,
    refreshError: String?,
    failedSources: Int,
    installedThemes: List<ThemePackage>,
    onRetry: () -> Unit,
    onOpenSubscriptions: () -> Unit,
    onOpenEntry: (ThemeOnlineEntry) -> Unit
) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(top = 8.dp, bottom = 28.dp)
    ) {
        TextField(
            value = query,
            onValueChange = onQueryChange,
            label = "搜索主题名 / 来源",
            singleLine = true,
            colors = liquidTextFieldColors(),
            modifier = Modifier.fillMaxWidth()
        )
        if (refreshing) {
            Spacer(Modifier.height(8.dp))
            Text(
                "正在刷新在线主题…",
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
            )
        }
        if (refreshError != null) {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = refreshError,
                    fontSize = 12.sp,
                    color = MiuixTheme.colorScheme.error,
                    modifier = Modifier.weight(1f)
                )
                TextButton(text = "重试", onClick = onRetry)
            }
        }
        if (failedSources > 0) {
            Spacer(Modifier.height(8.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFFFFC107).copy(alpha = 0.16f))
                    .clickable(onClick = onOpenSubscriptions)
                    .padding(12.dp)
            ) {
                Text(
                    text = "${failedSources} 个订阅源解析失败 · 去订阅页处理",
                    fontSize = 12.sp,
                    color = MiuixTheme.colorScheme.onBackground
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        if (entries.isEmpty()) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(cardSurfaceColor())
                    .padding(16.dp)
            ) {
                val text = when {
                    refreshing && query.isBlank() -> "正在加载在线主题…"
                    query.isNotBlank() -> "没有匹配「$query」的主题"
                    else -> "暂无在线主题。可进入「订阅」添加 GitHub 仓库、.sftheme 直链或纯文本链接。"
                }
                Text(text = text, fontSize = 13.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            }
        } else {
            entries.forEachIndexed { index, entry ->
                if (index > 0) Spacer(Modifier.height(10.dp))
                val installed = installedThemes.firstOrNull { it.id == entry.themeId && entry.themeId.isNotBlank() }
                OnlineThemeCard(
                    entry = entry,
                    dark = dark,
                    installed = installed,
                    onClick = { onOpenEntry(entry) }
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = "在线主题包仅包含数据，不执行代码；安装前会按主题包规则校验。点击主题可实时预览，点击安装时才下载完整主题包。",
            fontSize = 12.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
    }
}

@Composable
private fun OnlineThemeCard(
    entry: ThemeOnlineEntry,
    dark: Boolean,
    installed: ThemePackage?,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(18.dp)
    val cardBg = LocalHostThemeStyle.current?.palette?.cardTop ?: cardSurfaceColor()
    val kyantGlass = currentGlassBackend() == GlassRenderBackend.KYANT
    Column(
        Modifier
            .fillMaxWidth()
            .then(if (kyantGlass) Modifier.kyantGlassCard(shape) else Modifier.clip(shape).background(cardBg, shape))
            .border(
                1.dp,
                if (kyantGlass) Color.White.copy(alpha = 0.35f) else MiuixTheme.colorScheme.onSurface.copy(alpha = 0.10f),
                shape
            )
            .clickable(role = Role.Button, onClick = onClick)
            .padding(12.dp)
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Box(
                Modifier
                    .width(74.dp)
                    .height(132.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(cardSurfaceColor())
            ) {
                val pkg = remember(entry.themeJson, entry.parseError) {
                    ThemeOnlineRepository.themePackageForEntry(entry)
                }
                if (pkg != null && supportsLiveThemePreview(pkg)) {
                    ThemeLivePreviewThumbnail(theme = pkg, dark = dark, modifier = Modifier.fillMaxSize())
                } else {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = if (entry.parseError != null) "无法预览" else "加载中",
                            fontSize = 10.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                        )
                    }
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = entry.themeTitle.ifBlank { entry.fileName.removeSuffix(".sftheme") },
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MiuixTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(6.dp))
                    SourceTag(entry.sourceLabel)
                }
                val subtitle = entry.subtitle()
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
                if (entry.parseError != null) {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = entry.parseError,
                        fontSize = 11.sp,
                        color = MiuixTheme.colorScheme.error,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                } else if (entry.description.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = entry.description,
                        fontSize = 12.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (installed != null) {
                    Spacer(Modifier.height(4.dp))
                    val text = if (installed.version != entry.version && entry.version.isNotBlank()) {
                        "已安装 v${installed.version} · 可更新到 v${entry.version}"
                    } else {
                        "已安装 v${installed.version}"
                    }
                    Text(text = text, fontSize = 11.sp, color = MiuixTheme.colorScheme.primary)
                }
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ThemeActionButton(text = "预览 / 安装", onClick = onClick)
                }
            }
        }
    }
}

@Composable
private fun OnlineThemeDetailPage(
    entry: ThemeOnlineEntry,
    dark: Boolean
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    val basePackage = remember(entry.fileUrl, entry.themeJson, entry.parseError) {
        ThemeOnlineRepository.themePackageForEntry(entry)
    }
    var pkg by remember(entry.fileUrl) { mutableStateOf(basePackage) }
    var loadingAssets by remember(entry.fileUrl) { mutableStateOf(basePackage != null) }
    var downloading by remember { mutableStateOf(false) }
    var committing by remember { mutableStateOf(false) }
    var downloaded by remember { mutableLongStateOf(0L) }
    var total by remember { mutableLongStateOf(entry.size) }
    var downloadError by remember { mutableStateOf<String?>(null) }
    var pendingImport by remember { mutableStateOf<PreparedThemeImport?>(null) }
    var cancelHandle by remember { mutableStateOf<ThemeOnlineCancelHandle?>(null) }
    val installed = ThemePrefs.installedThemes.firstOrNull { it.id == entry.themeId && entry.themeId.isNotBlank() }

    LaunchedEffect(entry.fileUrl) {
        if (basePackage == null) {
            loadingAssets = false
            return@LaunchedEffect
        }
        loadingAssets = true
        val loaded = withContext(Dispatchers.IO) {
            runCatching { ThemeOnlineRepository.preparePreviewPackage(context, entry) }.getOrNull()
        }
        if (loaded != null) pkg = loaded
        loadingAssets = false
    }

    DisposableEffect(entry.fileUrl) {
        onDispose {
            cancelHandle?.cancel()
            pendingImport?.let { ThemeStore.discardImport(it) }
        }
    }

    fun commitPrepared(prepared: PreparedThemeImport) {
        if (committing) return
        committing = true
        downloading = false
        scope.launch {
            // 与主题页一致：提交开始后即使离开详情页也完成应用，避免包已写入但当前主题没刷新的中间态
            withContext(NonCancellable) {
                val result = withContext(Dispatchers.IO) {
                    runCatching { ThemeStore.commitImport(context, prepared) }
                }
                committing = false
                result.onSuccess { saved ->
                    ThemePrefs.refreshInstalled(context)
                    ThemePrefs.setThemeId(context, saved.prefId)
                    ToastUtil.show(context, ThemeOnlinePolicy.installedToast(saved.name))
                }.onFailure { t ->
                    ToastUtil.show(context, t.message ?: ThemeOnlinePolicy.commitErrorFallback())
                }
            }
        }
    }

    fun startInstall() {
        if (downloading || committing) return
        if (!entry.canInstall) {
            ToastUtil.show(context, entry.parseError ?: "主题包不可用")
            return
        }
        downloading = true
        downloaded = 0L
        total = entry.size
        downloadError = null
        val handle = ThemeOnlineCancelHandle()
        cancelHandle = handle
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val file = ThemeOnlineRepository.downloadPackage(
                        context = context,
                        entry = entry,
                        handle = handle,
                        onProgress = { done, all ->
                            mainHandler.post {
                                downloaded = done
                                if (all > 0L) total = all
                            }
                        }
                    )
                    prepareImportFromDownload(context, file)
                }
            }
            downloading = false
            cancelHandle = null
            result.onSuccess { prepared ->
                if (prepared.replacesExisting) {
                    pendingImport = prepared
                } else {
                    commitPrepared(prepared)
                }
            }.onFailure { t ->
                // 页面销毁导致协程取消时不再当作下载失败弹提示
                if (t is CancellationException) return@onFailure
                if (t is ThemeOnlineCancelledException) {
                    ToastUtil.show(context, ThemeOnlinePolicy.cancelledToast())
                } else {
                    downloadError = t.message ?: ThemeOnlinePolicy.installErrorFallback()
                    ToastUtil.show(context, downloadError)
                }
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(top = 8.dp, bottom = 28.dp)
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(9f / 20f)
                .clip(RoundedCornerShape(18.dp))
                .background(Color.Black)
        ) {
            val current = pkg
            if (current != null && supportsLiveThemePreview(current)) {
                ThemeLivePreview(theme = current, dark = dark, modifier = Modifier.fillMaxSize())
            } else {
                Column(
                    Modifier.fillMaxSize().padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = if (loadingAssets) "正在加载预览…" else (entry.parseError ?: "该主题暂不支持实时预览"),
                        color = Color.White,
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center
                    )
                }
            }
            if (loadingAssets) {
                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        .padding(10.dp)
                        .clip(RoundedCornerShape(percent = 50))
                        .background(Color.Black.copy(alpha = 0.45f))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text("正在加载预览资源…", color = Color.White, fontSize = 11.sp)
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = entry.themeTitle.ifBlank { entry.fileName.removeSuffix(".sftheme") },
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                color = MiuixTheme.colorScheme.onBackground,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            SourceTag(entry.sourceLabel)
        }
        Spacer(Modifier.height(4.dp))
        val metaLine = listOf(
            entry.author,
            if (entry.version.isNotBlank()) "v${entry.version}" else "",
            formatSize(entry.size)
        ).filter { it.isNotBlank() }.joinToString(" · ")
        if (metaLine.isNotBlank()) {
            Text(text = metaLine, fontSize = 12.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
        if (entry.description.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(text = entry.description, fontSize = 13.sp, color = MiuixTheme.colorScheme.onBackground)
        }
        Spacer(Modifier.height(8.dp))
        CardColumn {
            Column(Modifier.fillMaxWidth().padding(14.dp)) {
                val sourcePath = entry.repoPath?.takeIf { it.isNotBlank() } ?: entry.fileUrl
                Text(
                    text = "来源：$sourcePath",
                    fontSize = 12.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
                if (entry.minAppVersion != null) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "最低应用版本：v${entry.minAppVersion}",
                        fontSize = 12.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                }
                if (entry.parseError != null) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = entry.parseError,
                        fontSize = 12.sp,
                        color = MiuixTheme.colorScheme.error
                    )
                }
                if (installed != null) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "本机已安装 v${installed.version}",
                        fontSize = 12.sp,
                        color = MiuixTheme.colorScheme.primary
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        when {
            entry.parseError != null -> {
                Text(
                    text = "该主题暂不可安装：${entry.parseError}",
                    fontSize = 13.sp,
                    color = MiuixTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }
            downloading -> {
                CardColumn {
                    Column(Modifier.fillMaxWidth().padding(14.dp)) {
                        val fraction = if (total > 0L) (downloaded.toFloat() / total).coerceIn(0f, 1f) else 0f
                        Text(
                            text = if (total > 0L) {
                                "正在下载完整主题包… ${(fraction * 100).toInt()}%"
                            } else {
                                "正在下载完整主题包… ${formatSize(downloaded)}"
                            },
                            fontSize = 13.sp,
                            color = MiuixTheme.colorScheme.onBackground
                        )
                        Spacer(Modifier.height(8.dp))
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.12f))
                        ) {
                            Box(
                                Modifier
                                    .fillMaxWidth(fraction.coerceAtLeast(0.02f))
                                    .height(6.dp)
                                    .background(MiuixTheme.colorScheme.primary)
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            GlassPillButton(text = "取消下载", onClick = { cancelHandle?.cancel() })
                        }
                    }
                }
            }
            else -> {
                val buttonText = when {
                    committing -> "正在保存…"
                    installed != null && installed.version != entry.version && entry.version.isNotBlank() -> "更新并应用"
                    installed != null -> "重新安装并应用"
                    else -> "安装并应用"
                }
                GlassPillButton(
                    text = buttonText,
                    onClick = { startInstall() },
                    modifier = Modifier.fillMaxWidth(),
                    emphasized = true
                )
            }
        }
        if (downloadError != null) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = downloadError ?: "",
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }
        if (entry.fileUrl.isNotBlank()) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = "链接：${entry.fileUrl}",
                fontSize = 11.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = "提示：预览阶段只读取 theme.json 与预览资源；点击安装才会下载完整主题包，经本地校验后写入主题目录并自动应用。",
            fontSize = 12.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
    }

    pendingImport?.let { prepared ->
        val oldTheme = ThemePrefs.installedThemes.firstOrNull { it.id == prepared.theme.id }
        val oldLabel = oldTheme?.let { "v${it.version}「${it.name}」" } ?: "id 为「${prepared.theme.id}」的主题"
        val updateNote = prepared.theme.updateSummary?.takeIf { it.isNotBlank() } ?: "未提供更新说明"
        ConfirmDialog(
            title = "覆盖已有主题",
            text = "已存在 $oldLabel，继续安装会替换为 v${prepared.theme.version}「${prepared.theme.name}」。更新内容：$updateNote",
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
}

// 从下载的完整主题包准备导入；完整包只是中转，结束后（无论成功失败）删除，避免缓存目录累积
private fun prepareImportFromDownload(context: Context, file: File): PreparedThemeImport {
    return try {
        ThemeStore.prepareImport(context, file)
    } finally {
        file.delete()
    }
}

@Composable
private fun OnlineSubscriptionsPage(
    subscriptions: List<String>,
    sources: List<SubscriptionSource>,
    refreshing: Boolean,
    onAdd: (String) -> Boolean,
    onRemove: (String) -> Unit,
    onRetry: () -> Unit
) {
    var input by remember { mutableStateOf("") }
    var pendingRemove by remember { mutableStateOf<String?>(null) }
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(top = 8.dp, bottom = 28.dp)
    ) {
        SmallTitle(text = "添加订阅")
        CardColumn {
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                TextField(
                    value = input,
                    onValueChange = { input = it },
                    label = "粘贴仓库 / 主题包 / 纯文本直链",
                    singleLine = false,
                    maxLines = 3,
                    colors = liquidTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "仅支持 https",
                        fontSize = 12.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.weight(1f)
                    )
                    GlassPillButton(
                        text = "添加",
                        onClick = { if (onAdd(input)) input = "" },
                        emphasized = true
                    )
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        SmallTitle(text = "已订阅")
        if (subscriptions.isEmpty()) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(cardSurfaceColor())
                    .padding(16.dp)
            ) {
                Text(
                    text = "还没有订阅。可添加 GitHub 仓库链接、.sftheme 主题包直链，或每行一个链接的纯文本直链；订阅后主题会显示在「在线主题」中。",
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    fontSize = 13.sp
                )
            }
        } else {
            subscriptions.forEachIndexed { index, url ->
                if (index > 0) Spacer(Modifier.height(10.dp))
                val source = sources.firstOrNull { it.url == url }
                val info = remember(url) { ThemeOnlineRepository.describeInput(url) }
                val cardShape = RoundedCornerShape(18.dp)
                val cardBg = LocalHostThemeStyle.current?.palette?.cardTop ?: cardSurfaceColor()
                val kyantGlass = currentGlassBackend() == GlassRenderBackend.KYANT
                Column(
                    Modifier
                        .fillMaxWidth()
                        .then(if (kyantGlass) Modifier.kyantGlassCard(cardShape) else Modifier.clip(cardShape).background(cardBg, cardShape))
                        .border(
                            1.dp,
                            if (kyantGlass) Color.White.copy(alpha = 0.35f) else MiuixTheme.colorScheme.onSurface.copy(alpha = 0.10f),
                            cardShape
                        )
                        .padding(12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = source?.displayLabel ?: info.label,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MiuixTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(6.dp))
                        val kindText = when (source?.kind ?: info.kind) {
                            SubscriptionKind.REPO -> "仓库"
                            SubscriptionKind.DIRECT -> "主题包"
                            SubscriptionKind.TEXT -> "文本"
                            null -> "链接"
                        }
                        SourceTag(kindText)
                    }
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = url,
                        fontSize = 11.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(4.dp))
                    val statusText = when {
                        source == null && refreshing -> "正在解析…"
                        source == null -> "等待刷新解析"
                        else -> source.statusSummary()
                    }
                    Text(
                        text = statusText,
                        fontSize = 12.sp,
                        color = if (source != null && !source.ok) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                    ) {
                        ThemeActionButton(text = "重试", enabled = !refreshing, onClick = onRetry)
                        ThemeActionButton(text = "删除", onClick = { pendingRemove = url })
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = "仓库链接：https://github.com/用户名/仓库（可带 /tree/分支/子目录）；主题包直链需以 .sftheme 结尾；其它 https 链接按纯文本直链读取，按行解析其中的仓库与主题包链接（忽略空行与 # 注释）。",
            fontSize = 12.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
    }

    pendingRemove?.let { target ->
        ConfirmDialog(
            title = ThemeOnlinePolicy.removeTitle(),
            text = ThemeOnlinePolicy.removeText(target),
            confirmText = "删除",
            onConfirm = {
                pendingRemove = null
                onRemove(target)
            },
            onDismiss = { pendingRemove = null }
        )
    }
}

@Composable
private fun TopBarAction(text: String, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(percent = 50))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text(
            text = text,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = MiuixTheme.colorScheme.primary,
            maxLines = 1
        )
    }
}

@Composable
private fun SourceTag(label: String) {
    val text = if (label.length > 12) label.take(12) + "…" else label
    Box(
        Modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.12f))
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            text = text,
            fontSize = 10.sp,
            color = MiuixTheme.colorScheme.primary,
            maxLines = 1
        )
    }
}
