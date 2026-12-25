package io.github.daqinshihuang.sesame.ui.miuix

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.lifecycleScope
import io.github.daqinshihuang.sesame.data.ConfigPreload
import io.github.daqinshihuang.sesame.data.ConfigV2
import io.github.daqinshihuang.sesame.data.Model
import io.github.daqinshihuang.sesame.data.ModelGroup
import io.github.daqinshihuang.sesame.model.normal.answerAI.AnswerAI
import io.github.daqinshihuang.sesame.ui.settings.AiChatPolicy
import io.github.daqinshihuang.sesame.util.FileUtil
import io.github.daqinshihuang.sesame.util.Log
import io.github.daqinshihuang.sesame.util.Statistics
import io.github.daqinshihuang.sesame.util.ToastUtil
import io.github.daqinshihuang.sesame.util.idMap.UserIdMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal data class AIChatMessage(val id: Long, val fromMe: Boolean, val text: String)
internal data class AIChatAccount(val userId: String?, val title: String, val summary: String?)

class MiuixAIChatActivity : MiuixBaseActivity() {

    companion object {
        private const val PREFS_NAME = "sesame_ui_state"
        private const val KEY_USER_ID = "ai_chat_user_id"
        private val sessionGeneration = AtomicLong(0)
    }

    internal val messages = mutableStateListOf<AIChatMessage>()
    internal val accounts = mutableStateListOf<AIChatAccount>()
    internal var userId by mutableStateOf<String?>("")
    internal var busy by mutableStateOf(false)
    internal var showAccountDialog by mutableStateOf(false)
    internal var accountsLoaded by mutableStateOf(false)

    private val executor = Executors.newSingleThreadExecutor()
    private var nextMessageId = 0L
    private var loadGeneration = 0
    private var sessionId = 0L
    private var skipNextResume = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        userId = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_USER_ID, null) ?: ""
        reloadAccounts()
        synchronized(ConfigV2::class.java) {
            sessionId = sessionGeneration.incrementAndGet()
            Model.initAllModel()
            ConfigPreload.prepare(userId)
        }
        appendMessage(AiChatPolicy.WELCOME_TEXT, false)
        setAppContent {
            AIChatScreen(this)
        }
    }

    override fun onResume() {
        super.onResume()
        if (skipNextResume) {
            skipNextResume = false
        } else {
            reloadAccounts()
            synchronized(ConfigV2::class.java) {
                // 旧任务仍持旧 id，只有返回后的新任务使用新会话。
                sessionId = sessionGeneration.incrementAndGet()
                if (!busy) ConfigPreload.prepare(userId)
            }
        }
    }

    override fun onPause() {
        // 请求期间离开聊天页即取消写入资格，防止用户从别处打开设置后旧任务改写共享字段。
        if (busy) invalidateSession()
        super.onPause()
    }

    override fun onDestroy() {
        invalidateSession()
        executor.shutdownNow()
        super.onDestroy()
    }

    private fun invalidateSession() {
        // 与配置加载/保存共用锁：旧会话要么在离开前完成落盘，要么被判定为失效。
        synchronized(ConfigV2::class.java) {
            if (sessionGeneration.get() == sessionId) sessionGeneration.incrementAndGet()
        }
    }

    private fun isSessionCurrent(id: Long): Boolean {
        return sessionGeneration.get() == id
    }

    internal fun selectedAccountTitle(): String {
        if (!accountsLoaded) return AiChatPolicy.LOADING_TITLE
        return accounts.firstOrNull { it.userId == userId }?.title ?: AiChatPolicy.DEFAULT_TITLE
    }

    internal fun reloadAccounts() {
        val generation = ++loadGeneration
        lifecycleScope.launch {
            val list = withContext(Dispatchers.IO) {
                val result = mutableListOf(
                    AIChatAccount("", AiChatPolicy.DEFAULT_TITLE, AiChatPolicy.DEFAULT_SUMMARY)
                )
                try {
                    FileUtil.CONFIG_DIRECTORY_FILE.listFiles()?.sortedBy { it.name }?.forEach { dir ->
                        if (!dir.isDirectory) return@forEach
                        val uid = dir.name
                        // 只读读取 self.json：不触碰全局 userMap，避免遍历账号时把其它账号的数据清掉
                        val entity = UserIdMap.peekSelf(uid)
                        val title = UserIdMap.getAccountLabel(uid) ?: uid
                        result.add(
                            AIChatAccount(
                                uid,
                                title,
                                AiChatPolicy.accountSummary(entity?.showName, entity?.account, uid)
                            )
                        )
                    }
                } catch (t: Throwable) {
                    Log.printStackTrace(t)
                }
                result
            }
            // 期间又刷新过（例如从其它页面返回）：丢弃过期结果，避免旧列表覆盖新列表
            if (AiChatPolicy.isStale(generation, loadGeneration)) return@launch
            accounts.clear()
            accounts.addAll(list)
            accountsLoaded = true
            if (AiChatPolicy.shouldResetSelection(list.mapNotNull { it.userId }, userId)) {
                userId = ""
                saveSelectedAccount()
            }
        }
    }

    internal fun selectAccount(target: AIChatAccount) {
        if (busy) {
            ToastUtil.show(this, AiChatPolicy.busyToast())
            return
        }
        showAccountDialog = false
        if (target.userId == userId) return
        try {
            synchronized(ConfigV2::class.java) {
                ConfigPreload.prepare(target.userId)
            }
            userId = target.userId
            saveSelectedAccount()
            val targetName = if (target.userId.isNullOrEmpty()) AiChatPolicy.DEFAULT_CONFIG_NAME else target.title
            appendMessage(AiChatPolicy.switchMessage(targetName), false)
        } catch (t: Throwable) {
            Log.printStackTrace(t)
            ToastUtil.show(this, AiChatPolicy.loadFailedToast())
        }
    }

    private fun saveSelectedAccount() {
        getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().apply {
            if (userId.isNullOrEmpty()) remove(KEY_USER_ID) else putString(KEY_USER_ID, userId)
        }.apply()
    }

    internal fun openAIConfig() {
        if (busy) {
            ToastUtil.show(this, AiChatPolicy.busyToast())
            return
        }
        val uid = userId
        if (uid.isNullOrEmpty()) {
            startActivity(Intent(this, MiuixSettingsActivity::class.java).apply {
                // 显式传递默认配置标识；ConfigV2 同时兼容 null 与空串。
                putExtra(MiuixSettingsActivity.EXTRA_USER_ID, "")
            })
        } else {
            startActivity(Intent(this, MiuixGroupFieldsActivity::class.java).apply {
                putExtra(MiuixGroupFieldsActivity.EXTRA_USER_ID, uid)
                putExtra(MiuixGroupFieldsActivity.EXTRA_GROUP_CODE, ModelGroup.ANSWER_AI.name)
            })
        }
    }

    internal fun send(text: String): Boolean {
        val question = text.trim()
        if (question.isEmpty()) return false
        return runTask(question, "处理中…") { uid, guard ->
            val commandResult = AnswerAI.executeCommand(applicationContext, uid, question, guard)
            when {
                commandResult != null -> commandResult
                !guard.isValid -> "操作已取消。"
                !AnswerAI.isConfigured(uid, guard) -> "AI 尚未配置：请点右上角设置，填写当前提供商所需参数。"
                else -> AnswerAI.ask(question, uid, guard).takeIf { it.isNotBlank() }
                    ?: "AI 请求失败，请检查接口配置或网络（详见日志）。"
            }
        }
    }

    internal fun testConnection() {
        runTask("连接测试", "测试中…") { uid, guard -> AnswerAI.testConnection(uid, guard) }
    }

    internal fun summarizeEnergy() {
        runTask("总结今日能量", "统计中…") { uid, guard ->
            val statistics = Statistics.readFrom(uid)
            val stats = buildString {
                append("今日  收: ").append(statistics.dataOf(Statistics.TimeType.DAY, Statistics.DataType.COLLECTED))
                append(" 帮: ").append(statistics.dataOf(Statistics.TimeType.DAY, Statistics.DataType.HELPED))
                append(" 浇: ").append(statistics.dataOf(Statistics.TimeType.DAY, Statistics.DataType.WATERED))
                append("\n本月  收: ").append(statistics.dataOf(Statistics.TimeType.MONTH, Statistics.DataType.COLLECTED))
                append(" 帮: ").append(statistics.dataOf(Statistics.TimeType.MONTH, Statistics.DataType.HELPED))
                append(" 浇: ").append(statistics.dataOf(Statistics.TimeType.MONTH, Statistics.DataType.WATERED))
                append("\n被水次数  日: ").append(statistics.dataOf(Statistics.TimeType.DAY, Statistics.DataType.WATEREDCOUNT))
                append(" 月: ").append(statistics.dataOf(Statistics.TimeType.MONTH, Statistics.DataType.WATEREDCOUNT))
                append("\n浇水次数  日: ").append(statistics.dataOf(Statistics.TimeType.DAY, Statistics.DataType.WATERINGCOUNT))
                append(" 月: ").append(statistics.dataOf(Statistics.TimeType.MONTH, Statistics.DataType.WATERINGCOUNT))
            }
            if (!AnswerAI.isConfigured(uid, guard)) {
                stats
            } else {
                AnswerAI.ask("以下是我在蚂蚁森林的今日/本月能量数据，请用中文总结今日收能量情况，并给一句简短点评：\n$stats", uid, guard)
                    .takeIf { it.isNotBlank() } ?: stats
            }
        }
    }

    private fun runTask(
        userText: String,
        pendingText: String,
        block: (String?, AnswerAI.CommandGuard) -> String
    ): Boolean {
        if (busy) {
            ToastUtil.show(this, AiChatPolicy.busyToast())
            return false
        }
        appendMessage(userText, true)
        val pendingId = appendMessage(pendingText, false)
        busy = true
        val targetUserId = userId
        val targetSession = sessionId
        val guard = AnswerAI.CommandGuard { isSessionCurrent(targetSession) }
        executor.execute {
            val result = try {
                block(targetUserId, guard)
            } catch (t: Throwable) {
                Log.printStackTrace(t)
                "操作失败，请查看日志。"
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                val index = messages.indexOfFirst { it.id == pendingId }
                if (index >= 0) messages[index] = messages[index].copy(text = result)
                busy = false
            }
        }
        return true
    }

    private fun appendMessage(text: String, fromMe: Boolean): Long {
        val id = ++nextMessageId
        messages.add(AIChatMessage(id, fromMe, text))
        return id
    }
}

@Composable
private fun AIChatScreen(activity: MiuixAIChatActivity) {
    val context = LocalContext.current
    var input by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(activity.messages.size) {
        if (activity.messages.isNotEmpty()) {
            listState.animateScrollToItem(activity.messages.lastIndex)
        }
    }

    Scaffold(
        topBar = {
            LogTopBar(
                title = "AI 助手",
                onBack = { activity.finish() },
                actions = {
                    IconButton(onClick = { activity.openAIConfig() }) {
                        Icon(
                            imageVector = Icons.Filled.Settings,
                            contentDescription = "AI 配置",
                            tint = MiuixTheme.colorScheme.onBackground
                        )
                    }
                }
            )
        },
        containerColor = glassPageContainerColor()
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
        ) {
            Column(Modifier.padding(horizontal = 16.dp)) {
                CardColumn {
                    ArrowPreference(
                        title = "操作账号：${activity.selectedAccountTitle()}",
                        summary = "点击切换；指令只修改所选账号的配置",
                        onClick = { activity.showAccountDialog = true }
                    )
                }
                Spacer(Modifier.height(8.dp))
                CardColumn {
                    ArrowPreference(title = "测试连接", onClick = { activity.testConnection() })
                    ArrowPreference(title = "总结今日能量", onClick = { activity.summarizeEnergy() })
                }
            }
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(activity.messages.size) { index ->
                    AIChatBubble(activity.messages[index])
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TextField(
                    value = input,
                    onValueChange = { input = it },
                    label = "输入问题或功能指令",
                    singleLine = false,
                    maxLines = 4,
                    colors = liquidTextFieldColors(),
                    modifier = Modifier.weight(1f)
                )
                TextButton(text = "发送", onClick = {
                    if (input.isBlank()) {
                        ToastUtil.show(context, AiChatPolicy.emptyInputToast())
                    } else if (activity.send(input)) {
                        input = ""
                    }
                })
            }
        }
    }

    if (activity.showAccountDialog) {
        AccountPickerDialog(activity)
    }
}

@Composable
private fun AIChatBubble(message: AIChatMessage) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (message.fromMe) Arrangement.End else Arrangement.Start
    ) {
        val shape = RoundedCornerShape(18.dp)
        val background = if (message.fromMe) {
            MiuixTheme.colorScheme.primary
        } else {
            MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.12f)
        }
        Box(
            Modifier
                .widthIn(max = 320.dp)
                .background(background, shape)
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Text(
                text = message.text,
                color = if (message.fromMe) Color.White else MiuixTheme.colorScheme.onBackground,
                fontSize = 15.sp
            )
        }
    }
}

@Composable
private fun AccountPickerDialog(activity: MiuixAIChatActivity) {
    Dialog(onDismissRequest = { activity.showAccountDialog = false }) {
        // 与全局弹窗统一：玻璃底 + 亮描边；账号多时内部滚动
        GlassDialogCard(
            shape = RoundedCornerShape(22.dp),
            contentPadding = PaddingValues(20.dp)
        ) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    text = "选择操作账号",
                    color = MiuixTheme.colorScheme.onBackground,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(12.dp))
                if (!activity.accountsLoaded) {
                    Text(
                        text = AiChatPolicy.PENDING_LIST_TEXT,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        fontSize = 13.sp
                    )
                    Spacer(Modifier.height(8.dp))
                }
                activity.accounts.forEach { account ->
                    ArrowPreference(
                        title = (if (account.userId == activity.userId) "当前 · " else "") + account.title,
                        summary = account.summary,
                        onClick = { activity.selectAccount(account) }
                    )
                }
            }
        }
    }
}
