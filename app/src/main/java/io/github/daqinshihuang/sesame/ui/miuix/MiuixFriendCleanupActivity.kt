package io.github.daqinshihuang.sesame.ui.miuix

import android.content.Intent
import android.os.Bundle
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.daqinshihuang.sesame.entity.FriendCleanupPending
import io.github.daqinshihuang.sesame.entity.FriendWatch
import io.github.daqinshihuang.sesame.model.task.friend.FriendCleanupModel
import androidx.lifecycle.lifecycleScope
import io.github.daqinshihuang.sesame.ui.settings.FriendCleanupPolicy
import io.github.daqinshihuang.sesame.util.ToastUtil
import io.github.daqinshihuang.sesame.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 「仅预演」生成的待删除好友名单。 */
class MiuixFriendCleanupActivity : MiuixBaseActivity() {

    var userId: String? = null
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        userId = intent.getStringExtra("userId")
        setAppContent { FriendCleanupScreen(this) }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FriendCleanupScreen(activity: MiuixFriendCleanupActivity) {
    var pending by remember { mutableStateOf<List<FriendCleanupPending>?>(null) }
    var hint by remember { mutableStateOf("") }
    var loadFailed by remember { mutableStateOf(false) }
    var menuTarget by remember { mutableStateOf<FriendCleanupPending?>(null) }
    var query by remember { mutableStateOf("") }
    var searchExpanded by remember { mutableStateOf(false) }
    var statistics by remember { mutableStateOf<List<FriendWatch>>(emptyList()) }
    val locale = LocalLocale.current.platformLocale
    LaunchedEffect(Unit) {
        val uid = activity.userId.orEmpty()
        val (list, diagnostic, failed) = withContext(Dispatchers.IO) {
            var loaded: List<FriendCleanupPending> = emptyList()
            var failed = false
            try {
                loaded = FriendCleanupPending.readList(uid)
            } catch (e: Throwable) {
                failed = true
                Log.printStackTrace(e)
            }
            val reason = if (!failed && loaded.isEmpty()) {
                try {
                    FriendCleanupModel.diagnoseEmpty(uid)
                } catch (e: Throwable) {
                    Log.printStackTrace(e)
                    ""
                }
            } else {
                ""
            }
            Triple(loaded, reason, failed)
        }
        pending = list
        hint = diagnostic
        loadFailed = failed
        statistics = withContext(Dispatchers.IO) {
            try { FriendWatch.getList() } catch (e: Throwable) {
                Log.printStackTrace(e)
                emptyList()
            }
        }
    }

    val statById = remember(statistics) { statistics.associateBy { it.id } }
    val shownPending = remember(pending, query) {
        pending?.filter {
            query.isBlank() || it.name.contains(query, ignoreCase = true) ||
                    it.displayName.contains(query, ignoreCase = true) ||
                    it.reasons.contains(query, ignoreCase = true)
        }
    }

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
                    title = FriendCleanupPolicy.title(),
                    onBack = { activity.finish() },
                    actions = {
                        top.yukonga.miuix.kmp.basic.IconButton(onClick = { searchExpanded = true }) {
                            top.yukonga.miuix.kmp.basic.Icon(
                                imageVector = Icons.Filled.Search,
                                contentDescription = "搜索待删好友",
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
            if (shownPending == null || shownPending!!.isEmpty()) {
                Box(
                    Modifier.fillMaxSize().padding(16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (pending != null && query.isNotBlank()) "(无匹配好友)"
                        else FriendCleanupPolicy.emptyHint(pending == null, loadFailed, hint),
                        fontSize = 14.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(vertical = 8.dp)
                ) {
                    items(items = shownPending!!, key = { it.userId }) { item ->
                        val stat = statById[item.userId]
                        GlassCardColumn(showShadow = false) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .combinedClickable(
                                        onClick = {},
                                        onLongClick = { menuTarget = item }
                                    )
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.fillMaxWidth()) {
                                    Text(
                                        text = item.name.ifBlank { item.displayName },
                                        fontSize = 17.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = MiuixTheme.colorScheme.onBackground
                                    )
                                    Spacer(Modifier.height(5.dp))
                                    Text(
                                        text = "删除原因: ${item.reasons.ifBlank { "达到清理条件" }}",
                                        fontSize = 13.sp,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                    )
                                    Spacer(Modifier.height(3.dp))
                                    Text(
                                        text = if (stat != null) {
                                            "日收: ${stat.dayGet} g   周收: ${stat.weekGet} g   总收: ${stat.allGet} g" +
                                                    if (stat.totalEnergy >= 0) "   总能量: ${stat.totalEnergy} g" else ""
                                        } else {
                                            "周收: ${item.weekGet} g" +
                                                    if (item.totalEnergy >= 0) "   总能量: ${item.totalEnergy} g" else ""
                                        },
                                        fontSize = 13.sp,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                    )
                                    if (item.time > 0) {
                                        Spacer(Modifier.height(3.dp))
                                        Text(
                                            text = FriendCleanupPolicy.previewTimeText(item.time, locale),
                                            fontSize = 12.sp,
                                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                menuTarget?.let { target ->
                    if (activity.isFinishing || activity.isDestroyed) {
                        menuTarget = null
                    } else {
                        android.app.AlertDialog.Builder(activity)
                            .setTitle(target.name)
                            .setItems(
                                arrayOf(
                                    FriendCleanupPolicy.addWhiteListText(),
                                    FriendCleanupPolicy.gotoStatsText()
                                )
                            ) { _, which ->
                                menuTarget = null
                                if (activity.isFinishing || activity.isDestroyed) return@setItems
                                if (which == 0) {
                                    activity.lifecycleScope.launch {
                                        val uid = activity.userId.orEmpty()
                                        // 白名单写配置、待删除名单改写与重读都在 IO 线程完成，逐项校验结果
                                        val (ok, list, message) = withContext(Dispatchers.IO) {
                                            if (!FriendCleanupModel.addWhiteList(uid, target.userId)) {
                                                Triple(false, null, FriendCleanupPolicy.whiteListFailedText())
                                            } else if (!FriendCleanupPending.remove(uid, target.userId)) {
                                                Triple(false, null, FriendCleanupPolicy.pendingRemoveFailedText())
                                            } else {
                                                try {
                                                    Triple(
                                                        true,
                                                        FriendCleanupPending.readList(uid),
                                                        FriendCleanupPolicy.whiteListDoneText()
                                                    )
                                                } catch (e: Throwable) {
                                                    Log.printStackTrace(e)
                                                    Triple(false, null, FriendCleanupPolicy.reloadFailedText())
                                                }
                                            }
                                        }
                                        if (ok) {
                                            loadFailed = false
                                            pending = list
                                        }
                                        ToastUtil.show(activity, message)
                                    }
                                } else {
                                    activity.startActivity(
                                        Intent(activity, MiuixFriendStatsActivity::class.java)
                                            .putExtra("focusUserId", target.userId)
                                    )
                                }
                            }
                            .setNegativeButton(FriendCleanupPolicy.cancelText()) { _, _ -> menuTarget = null }
                            .show()
                    }
                }
            }
        }
    }
}
