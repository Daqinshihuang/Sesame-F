package io.github.daqinshihuang.sesame.ui.miuix

import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import io.github.daqinshihuang.sesame.ui.settings.SettingsFunctionPolicy
import androidx.lifecycle.lifecycleScope
import androidx.compose.runtime.LaunchedEffect
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import io.github.daqinshihuang.sesame.data.TokenConfig
import io.github.daqinshihuang.sesame.ui.HostBridge
import io.github.daqinshihuang.sesame.ui.settings.GuideExtensionPolicy
import io.github.daqinshihuang.sesame.util.ToastUtil
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

class MiuixExtensionsActivity : MiuixBaseActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setAppContent {
            ExtensionsScreen(this)
        }
    }

    /**
     * 扩展页的受限通道：这里只做「翻译」，白名单在宿主侧（forestQuery 7 个、walkPath 3 个 method），
     * 传什么都退不成任意 method + data 的旧 rpctest
     */
    fun sendItemsBroadcast(type: String, method: String, data: String?): Boolean {
        val sent = when (type) {
            "antForest" -> HostBridge.send(this, "forestQuery", null, method, data, false)
            "setCustomWalkPathIdList" ->
                HostBridge.send(this, "walkPath", null, "addCustomWalkPathId", data, false)
            "setCustomWalkPathIdQueue" ->
                HostBridge.send(this, "walkPath", null, method, data, false)
            else -> {
                ToastUtil.show(this, GuideExtensionPolicy.unknownRequestText(type))
                return false
            }
        }
        if (!sent) ToastUtil.show(this, SettingsFunctionPolicy.extensionSendFailedText())
        return sent
    }
}

@Composable
fun ExtensionsScreen(activity: MiuixExtensionsActivity) {
    val context = LocalContext.current
    var showDishDialog by remember { mutableStateOf(false) }
    var showClearQueueDialog by remember { mutableStateOf(false) }
    var inputMode by remember { mutableStateOf<String?>(null) }
    var inputText by remember { mutableStateOf("") }
    var dishCount by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(showDishDialog) {
        if (showDishDialog) {
            dishCount = null
            dishCount = withContext(Dispatchers.IO) {
                try {
                    TokenConfig.getDishImageCount()
                } catch (t: Throwable) {
                    -1
                }
            }
        }
    }

    Scaffold(
        topBar = {
            LogTopBar(
                title = "扩展功能",
                onBack = { activity.finish() }
            )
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
            SmallTitle(text = "森林查询")
            CardColumn {
                val forestButtons = listOf(
                    "查询浇水列表" to ("antForest" to "getWateredItems"),
                    "查询被浇列表" to ("antForest" to "getWateringItems"),
                    "查询古树列表" to ("antForest" to "getTreeItems"),
                    "查询新古树" to ("antForest" to "getNewTreeItems"),
                    "查询区域古树" to ("antForest" to "queryAreaTrees"),
                    "查询可解锁古树" to ("antForest" to "getUnlockTreeItems"),
                    "填入浇水好友" to ("antForest" to "fillWateredFriendList")
                )
                forestButtons.forEach { (label, pair) ->
                    ArrowPreference(
                        title = label,
                        onClick = {
                            if (activity.sendItemsBroadcast(pair.first, pair.second, null)) {
                                ToastUtil.show(context, SettingsFunctionPolicy.extensionQuerySentText())
                            }
                        }
                    )
                }
            }
            Spacer(Modifier.height(12.dp))

            SmallTitle(text = "自定义走路路径")
            CardColumn {
                ArrowPreference(
                    title = "设置自定义走路路径(list)",
                    onClick = { inputMode = "list"; inputText = "" }
                )
                ArrowPreference(
                    title = "设置自定义走路路径(queue)",
                    onClick = { inputMode = "queue"; inputText = "" }
                )
            }
            Spacer(Modifier.height(12.dp))

            SmallTitle(text = "助手")
            CardColumn {
                ArrowPreference(
                    title = "AI 助手",
                    summary = "自然语言问答、功能开关控制与能量总结",
                    onClick = { context.startActivity(Intent(context, MiuixAIChatActivity::class.java)) }
                )
            }
            Spacer(Modifier.height(12.dp))

            SmallTitle(text = "其他")
            CardColumn {
                ArrowPreference(
                    title = "清空光盘行动图片",
                    onClick = { showDishDialog = true }
                )
            }

            if (showDishDialog) {
                ConfirmDialog(
                    title = "清空光盘行动图片",
                    text = SettingsFunctionPolicy.dishCountText(dishCount),
                    onConfirm = onConfirm@{
                        if (dishCount == null || dishCount == -1) return@onConfirm
                        showDishDialog = false
                        val appContext = activity.applicationContext
                        activity.lifecycleScope.launch {
                            val ok = withContext(Dispatchers.IO) {
                                try {
                                    TokenConfig.clearDishImage()
                                } catch (t: Throwable) {
                                    false
                                }
                            }
                            ToastUtil.show(
                                appContext,
                                if (ok) SettingsFunctionPolicy.dishClearSuccessText()
                                else SettingsFunctionPolicy.dishClearFailedText()
                            )
                        }
                    },
                    onDismiss = { showDishDialog = false }
                )
            }

            if (showClearQueueDialog) {
                ConfirmDialog(
                    title = GuideExtensionPolicy.clearQueueTitle(),
                    text = GuideExtensionPolicy.clearQueueText(),
                    onConfirm = {
                        showClearQueueDialog = false
                        val sent = activity.sendItemsBroadcast("setCustomWalkPathIdQueue", "clearCustomWalkPathIdQueue", null)
                        if (sent) ToastUtil.show(context, GuideExtensionPolicy.clearQueueSentText())
                    },
                    onDismiss = { showClearQueueDialog = false }
                )
            }

            if (inputMode != null) {
                Dialog(onDismissRequest = { inputMode = null }) {
                    GlassDialogCard(contentPadding = PaddingValues(18.dp)) {
                        Text(
                            if (inputMode == "list") "设置自定义走路路径(list)" else "设置自定义走路路径(queue)",
                            color = MiuixTheme.colorScheme.onBackground
                        )
                        Spacer(Modifier.height(10.dp))
                        TextField(
                            value = inputText,
                            onValueChange = { inputText = it },
                            label = "路径ID",
                            singleLine = true,
                            colors = liquidTextFieldColors(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(14.dp))
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (inputMode == "queue") {
                                GlassPillButton(text = "清空队列", onClick = {
                                    inputMode = null
                                    showClearQueueDialog = true
                                })
                            }
                            GlassPillButton(text = "添加", emphasized = true, onClick = {
                                val error = GuideExtensionPolicy.validateWalkPathId(inputText)
                                if (error != null) {
                                    ToastUtil.show(context, error)
                                } else {
                                    val text = GuideExtensionPolicy.normalize(inputText)
                                    val sent = if (inputMode == "list") {
                                        activity.sendItemsBroadcast("setCustomWalkPathIdList", "addCustomWalkPathId", text)
                                    } else {
                                        activity.sendItemsBroadcast("setCustomWalkPathIdQueue", "addCustomWalkPathIdQueue", text)
                                    }
                                    if (sent) {
                                        ToastUtil.show(context, GuideExtensionPolicy.pathSentText(text))
                                        inputMode = null
                                    }
                                }
                            })
                        }
                    }
                }
            }
        }
    }
}