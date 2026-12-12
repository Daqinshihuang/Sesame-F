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
import io.github.daqinshihuang.sesame.model.task.friend.FriendCleanupModel
import io.github.daqinshihuang.sesame.util.ToastUtil
import io.github.daqinshihuang.sesame.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.text.SimpleDateFormat
import java.util.Date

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
    var menuTarget by remember { mutableStateOf<FriendCleanupPending?>(null) }
    val locale = LocalLocale.current.platformLocale
    LaunchedEffect(Unit) {
        pending = withContext(Dispatchers.IO) {
            try {
                FriendCleanupPending.getList(activity.userId.orEmpty())
            } catch (e: Throwable) {
                Log.printStackTrace(e)
                emptyList()
            }
        }
    }

    Scaffold(
        topBar = {
            LogTopBar(
                title = "待删除好友",
                onBack = { activity.finish() }
            )
        },
        containerColor = MiuixTheme.colorScheme.surface
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (pending == null || pending!!.isEmpty()) {
                Box(
                    Modifier.fillMaxSize().padding(16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (pending == null) "加载中…" else "暂无待删除好友\n开启「仅预演」跑一轮后会在这里生成名单",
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
                    items(items = pending!!, key = { it.userId }) { item ->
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
                                        text = item.displayName,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = MiuixTheme.colorScheme.onBackground
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = item.reasons,
                                        fontSize = 12.sp,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                    )
                                    if (item.time > 0) {
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            text = "预演时间: " + SimpleDateFormat(
                                                "yyyy-MM-dd HH:mm", locale
                                            ).format(Date(item.time)),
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
                    android.app.AlertDialog.Builder(activity)
                        .setTitle(target.name)
                        .setItems(arrayOf("加入白名单", "转至好友统计")) { _, which ->
                            if (which == 0) {
                                if (FriendCleanupModel.addWhiteList(activity.userId.orEmpty(), target.userId)) {
                                    FriendCleanupPending.remove(activity.userId.orEmpty(), target.userId)
                                    ToastUtil.show(activity, "已加入白名单并从待删除名单移除")
                                    pending = FriendCleanupPending.getList(activity.userId.orEmpty())
                                } else {
                                    ToastUtil.show(activity, "加入白名单失败")
                                }
                            } else {
                                activity.startActivity(
                                    Intent(activity, MiuixFriendStatsActivity::class.java)
                                        .putExtra("focusUserId", target.userId)
                                )
                            }
                            menuTarget = null
                        }
                        .setNegativeButton("取消") { _, _ -> menuTarget = null }
                        .show()
                }
            }
        }
    }
}
