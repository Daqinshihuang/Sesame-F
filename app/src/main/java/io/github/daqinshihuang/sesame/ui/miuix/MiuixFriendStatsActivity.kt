package io.github.daqinshihuang.sesame.ui.miuix

import io.github.daqinshihuang.sesame.ui.settings.SettingsFunctionPolicy
import androidx.compose.runtime.DisposableEffect
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.lifecycle.lifecycleScope
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.daqinshihuang.sesame.entity.FriendWatch
import io.github.daqinshihuang.sesame.ui.HostBridge
import io.github.daqinshihuang.sesame.ui.settings.FriendJumpPolicy
import io.github.daqinshihuang.sesame.util.FileUtil
import io.github.daqinshihuang.sesame.util.Log
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 待打开好友标记文件名，与宿主侧 ApplicationHook.PENDING_PROFILE_FILE 保持一致 */
private const val PENDING_PROFILE_FILE = "pending_profile.txt"

/** 宿主包名 */
private const val HOST_PACKAGE = "com.eg.android.AlipayGphone"

/** 好友统计二级页:展示单向好友列表及其互动记录,与其它二级页面统一风格(LogTopBar)。 */
class MiuixFriendStatsActivity : MiuixBaseActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setAppContent {
            FriendStatsScreen(this)
        }
    }

    /**
     * 打开好友主页：写待打开标记 + 拉起支付宝，跳转必须由支付宝进程发起。
     * <p>只能用 launcher intent 拉起，且不能改成从后台直接启动页面：前者保证会话是「自身入口」，
     * 否则 appSchemeCheck 拦掉后续深链；后者系统会补一个透明中转页。
     * <p>宿主在 onResume 与 onWindowFocusChanged(true) 两处消费标记：后台被拉起走前者，
     * 小窗/分屏下本来就是 resumed、只能靠后者。
     */
    fun openFriendProfile(userId: String) {
        if (!FriendJumpPolicy.isUserIdValid(userId)) {
            Toast.makeText(this, FriendJumpPolicy.emptyUserIdText(), Toast.LENGTH_SHORT).show()
            return
        }
        val marker = File(FileUtil.MAIN_DIRECTORY_FILE, PENDING_PROFILE_FILE)
        lifecycleScope.launch {
            // 先落标记：宿主一 resume / 拿到窗口焦点就读它跳转；写盘失败必须出声且不再拉起宿主，
            // 否则宿主 resume 时读不到标记，用户只看到「点了没反应」。
            val written = withContext(Dispatchers.IO) {
                try {
                    FileUtil.write2File(
                        FriendJumpPolicy.pendingProfileContent(userId, System.currentTimeMillis()),
                        marker
                    )
                } catch (t: Throwable) {
                    Log.printStackTrace(t)
                    false
                }
            }
            if (!written) {
                Toast.makeText(this@MiuixFriendStatsActivity, FriendJumpPolicy.profileWriteFailedText(), Toast.LENGTH_SHORT).show()
                return@launch
            }
            // 再拉起：只有「自身入口」状态，宿主进程内的深链才不会被 appSchemeCheck 拦掉
            val intent = packageManager.getLaunchIntentForPackage(HOST_PACKAGE)
            if (intent == null) {
                Toast.makeText(this@MiuixFriendStatsActivity, FriendJumpPolicy.profileNoHostText(), Toast.LENGTH_SHORT).show()
                return@launch
            }
            try {
                intent.addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK
                        or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
                )
                startActivity(intent)
            } catch (t: Throwable) {
                Log.printStackTrace(t)
                Toast.makeText(this@MiuixFriendStatsActivity, FriendJumpPolicy.profileLaunchFailedText(), Toast.LENGTH_SHORT).show()
            }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun FriendStatsScreen(activity: MiuixFriendStatsActivity) {
    // 好友表可能有几百条：读盘 + 逐条解析不能压在组合期的主线程上，否则首帧要等整份解析完
    // 才出来（好友多时白屏 1s+）。null 表示还没读完，列表区据此显示"加载中"。
    var friends by remember { mutableStateOf<List<FriendWatch>?>(null) }
    var query by remember { mutableStateOf("") }
    var sortKey by remember { mutableStateOf(FriendSort.WEEK) }
    // 默认降序：收得多的人排前面才是常用视角
    var ascending by remember { mutableStateOf(false) }
    // 长按好友弹出的操作菜单；deleteTarget 非空时叠一层删除确认
    var menuTarget by remember { mutableStateOf<FriendWatch?>(null) }
    var deleteTarget by remember { mutableStateOf<FriendWatch?>(null) }
    LaunchedEffect(Unit) {
        friends = withContext(Dispatchers.IO) {
            try {
                FriendWatch.getList()
            } catch (e: Throwable) {
                // getList() 内部只兜了解析异常，读盘异常会穿透到这里；
                // 不接住就会永远停在「加载中…」，比报错更难察觉
                Log.printStackTrace(e)
                emptyList()
            }
        }
    }

    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    val filtered = remember(friends, query) {
        val key = SettingsFunctionPolicy.normalizeQuery(query)
        friends?.let { all ->
            if (key.isEmpty()) all else all.filter { it.name.contains(key, ignoreCase = true) }
        }
    }

    // 数据层已只统计通讯录好友，这里的按名字过滤只是兜底：
    // 万一还有历史遗留的无名记录，点开是空白页，不显示更合适。
    val shown = remember(filtered, sortKey, ascending) {
        filtered
            ?.filter { it.name.isNotBlank() }
            ?.let { list ->
                val byValue = when (sortKey) {
                    FriendSort.DAY -> if (ascending) compareBy<FriendWatch> { it.dayGet }
                    else compareByDescending { it.dayGet }
                    FriendSort.WEEK -> if (ascending) compareBy<FriendWatch> { it.weekGet }
                    else compareByDescending { it.weekGet }
                    FriendSort.ALL -> if (ascending) compareBy<FriendWatch> { it.allGet }
                    else compareByDescending { it.allGet }
                    // 总能量 -1 表示榜单里还没取到，排序时统一压到最后（升序更明显）
                    FriendSort.ENERGY -> if (ascending)
                        compareBy<FriendWatch> { if (it.totalEnergy < 0) Int.MAX_VALUE else it.totalEnergy }
                    else compareByDescending { if (it.totalEnergy < 0) Int.MIN_VALUE else it.totalEnergy }
                }
                // 数值相同时按名字排，避免每次重组顺序抖动
                list.sortedWith(byValue.thenBy { it.name })
            }
    }

    // 搜索默认收起，只在右上角留图标；展开后顶栏整体换成「返回 + 搜索框」，与日志页一致
    var searchExpanded by remember { mutableStateOf(false) }
    Scaffold(
        topBar = {
            if (searchExpanded) {
                SearchTopBar(
                    query = query,
                    onQueryChange = { query = it },
                    onCollapse = { searchExpanded = false }
                )
            } else {
                LogTopBar(
                    title = "好友统计",
                    onBack = { activity.finish() },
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
        Column(Modifier.fillMaxSize().padding(padding)) {
            // ── 排序 ────────────────────────────────────────────────
            // 再点一次当前字段切升/降序；换字段时回到降序（默认想看收得多的）
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // requestScrollToItem 只是登记，下一次测量时才生效，因此能和排序状态在同一帧落地：
                // 若放到 LaunchedEffect 里滚，会先按新顺序在旧滚动位置画一帧再跳回顶部，那一帧错位就是看到的闪
                SortChip("日收", sortKey == FriendSort.DAY, ascending) {
                    listState.requestScrollToItem(0)
                    if (sortKey == FriendSort.DAY) {
                        ascending = !ascending
                    } else {
                        sortKey = FriendSort.DAY
                        ascending = false
                    }
                }
                SortChip("周收", sortKey == FriendSort.WEEK, ascending) {
                    listState.requestScrollToItem(0)
                    if (sortKey == FriendSort.WEEK) {
                        ascending = !ascending
                    } else {
                        sortKey = FriendSort.WEEK
                        ascending = false
                    }
                }
                SortChip("总收", sortKey == FriendSort.ALL, ascending) {
                    listState.requestScrollToItem(0)
                    if (sortKey == FriendSort.ALL) {
                        ascending = !ascending
                    } else {
                        sortKey = FriendSort.ALL
                        ascending = false
                    }
                }
                SortChip("总能量", sortKey == FriendSort.ENERGY, ascending) {
                    listState.requestScrollToItem(0)
                    if (sortKey == FriendSort.ENERGY) {
                        ascending = !ascending
                    } else {
                        sortKey = FriendSort.ENERGY
                        ascending = false
                    }
                }
            }

            if (shown == null || shown.isEmpty()) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = when {
                            shown == null -> "加载中…"
                            SettingsFunctionPolicy.normalizeQuery(query).isNotEmpty() -> "(无匹配好友)"
                            // 统计是收能量流程写出来的，与「好友清理」开关无关：
                            // 空白只代表该账号还没跑过森林，写清楚免得以为功能没生效
                            else -> "还没有该账号的好友统计\n运行一轮蚂蚁森林后自动生成（与好友清理开关无关）"
                        },
                        fontSize = 14.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 8.dp)
                ) {
                    items(items = shown, key = { it.id }) { fw ->
                        FriendRow(
                            fw = fw,
                            onClick = { activity.openFriendProfile(fw.id) },
                            onLongClick = { menuTarget = fw }
                        )
                    }
                }
            }

            // ── 长按菜单 ─────────────────────────────────────────────
            // AlertDialog 不是 Compose 组件：直接写在组合里 show()，每次重组都会再建一个；
            // 点外部/返回键只是关掉窗口、状态还是非空，于是点排序、切排序等任意重组都会让它重新弹出。
            // 用 remember 绑定当前目标只建一次，并在关闭（含点外部、返回键）时清状态。
            menuTarget?.let { target ->
                val dialog = remember(target) {
                    AlertDialog.Builder(activity)
                        .setTitle(target.name)
                        .setItems(arrayOf("进入好友森林", "进入好友资料", "复制好友ID", "删除好友")) { _, which ->
                            when (which) {
                                0 -> openFriendForest(activity, target.id)
                                1 -> activity.openFriendProfile(target.id)
                                2 -> {
                                    val cm = activity.getSystemService(Context.CLIPBOARD_SERVICE)
                                            as? ClipboardManager
                                    if (cm != null) {
                                        cm.setPrimaryClip(ClipData.newPlainText("friendId", target.id))
                                        Toast.makeText(activity, SettingsFunctionPolicy.clipboardCopiedText(), Toast.LENGTH_SHORT).show()
                                    } else {
                                        Toast.makeText(activity, SettingsFunctionPolicy.clipboardCopyFailedText(), Toast.LENGTH_SHORT).show()
                                    }
                                }
                                3 -> deleteTarget = target
                            }
                            menuTarget = null
                        }
                        .setNegativeButton("取消") { _, _ -> menuTarget = null }
                        .create()
                }
                DisposableEffect(dialog) {
                    onDispose { if (dialog.isShowing) dialog.dismiss() }
                }
                LaunchedEffect(dialog) {
                    dialog.setOnDismissListener { menuTarget = null }
                    if (!dialog.isShowing) {
                        dialog.show()
                    }
                }
            }

            // 删除好友要二次确认：走的是支付宝通讯录同一条删除路径，不可撤销
            deleteTarget?.let { target ->
                val dialog = remember(target) {
                    AlertDialog.Builder(activity)
                    .setTitle("删除好友")
                    .setMessage("确认删除「${target.name}」？删除后该好友会从支付宝通讯录移除，且不可恢复。")
                    .setPositiveButton("删除") { _, _ ->
                        val sent = HostBridge.send(activity, "deleteFriend", target.id, null, false)
                        Toast.makeText(
                            activity,
                            if (sent) SettingsFunctionPolicy.friendDeleteSentText(target.name)
                            else SettingsFunctionPolicy.friendDeleteFailedText(),
                            Toast.LENGTH_SHORT
                        ).show()
                        deleteTarget = null
                        // 宿主删完会清理本地统计，送达后延时重读一次；页面已退出则不改写状态
                        if (sent) {
                            scope.launch {
                                kotlinx.coroutines.delay(SettingsFunctionPolicy.FRIEND_DELETE_REFRESH_DELAY_MS)
                                if (!SettingsFunctionPolicy.isActivityAlive(activity.isFinishing, activity.isDestroyed)) {
                                    return@launch
                                }
                                val reloaded = withContext(Dispatchers.IO) {
                                    try {
                                        FriendWatch.getList()
                                    } catch (e: Throwable) {
                                        Log.printStackTrace(e)
                                        null
                                    }
                                }
                                if (reloaded != null) {
                                    friends = reloaded
                                } else {
                                    Toast.makeText(activity, SettingsFunctionPolicy.friendListReloadFailedText(), Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    }
                    .setNegativeButton("取消") { _, _ -> deleteTarget = null }
                    .create()
                }
                DisposableEffect(dialog) {
                    onDispose { if (dialog.isShowing) dialog.dismiss() }
                }
                LaunchedEffect(dialog) {
                    dialog.setOnDismissListener { deleteTarget = null }
                    if (!dialog.isShowing) {
                        dialog.show()
                    }
                }
            }
        }
    }
}

/**
 * 进入好友森林：支付宝森林 H5 好友主页。
 * <p>走 saId=10000007 + qrcode 的写法，让支付宝以 H5 容器直接打开指定好友的森林，
 * 不需要宿主进程配合，也不会额外弹中转页。
 */
private fun openFriendForest(activity: MiuixFriendStatsActivity, userId: String): Boolean {
    if (!FriendJumpPolicy.isUserIdValid(userId)) {
        Toast.makeText(activity, FriendJumpPolicy.emptyUserIdText(), Toast.LENGTH_SHORT).show()
        return false
    }
    return try {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(FriendJumpPolicy.forestDeepLink(userId)))
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        activity.startActivity(intent)
        true
    } catch (t: Throwable) {
        Log.printStackTrace(t)
        Toast.makeText(activity, FriendJumpPolicy.forestOpenFailedText(), Toast.LENGTH_SHORT).show()
        false
    }
}

/** 好友统计的排序字段。 */
private enum class FriendSort {
    DAY, WEEK, ALL, ENERGY
}

/** 排序芯片：箭头只在选中时出现，避免未选中的 chip 看起来已排好序 */
@Composable
private fun SortChip(label: String, selected: Boolean, ascending: Boolean, onClick: () -> Unit) {
    val fg = if (selected) MiuixTheme.colorScheme.primary
    else MiuixTheme.colorScheme.onSurfaceVariantSummary
    val chipContent: @Composable RowScope.() -> Unit = {
        Text(text = label, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = fg)
        if (selected) {
            Text(text = if (ascending) "↑" else "↓", fontSize = 12.sp, color = fg)
        }
    }
    if (selected) {
        // 选中态统一走独立液玻胶囊，与底栏液滴、日志分类一致。
        GlassCapsule(
            modifier = Modifier.height(30.dp).clickable { onClick() },
            contentPadding = PaddingValues(horizontal = 12.dp),
            content = chipContent
        )
    } else {
        Row(
            Modifier
                .height(30.dp)
                .clip(RoundedCornerShape(15.dp))
                .background(MiuixTheme.colorScheme.surfaceContainer)
                .clickable { onClick() }
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            content = chipContent
        )
    }
}

/** 好友行：点一下打开该好友的支付宝主页，长按弹出操作菜单。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FriendRow(fw: FriendWatch, onClick: () -> Unit, onLongClick: () -> Unit) {
    // 列表行也走统一玻璃卡片；不画投影，避免 LazyColumn 按项裁剪后留下暗色残边
    GlassCardColumn(showShadow = false) {
        Row(
            Modifier
                .fillMaxWidth()
                .combinedClickable(onClick = onClick, onLongClick = onLongClick)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.fillMaxWidth()) {
                Text(
                    text = fw.name,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = MiuixTheme.colorScheme.onBackground
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "开始统计: ${fw.startTime}",
                    fontSize = 12.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "日收: ${fw.dayGet} g   周收: ${fw.weekGet} g   总收: ${fw.allGet} g"
                            + if (fw.totalEnergy >= 0) "   总能量: ${fw.totalEnergy} g" else "",
                    fontSize = 12.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
            }
        }
    }
}
