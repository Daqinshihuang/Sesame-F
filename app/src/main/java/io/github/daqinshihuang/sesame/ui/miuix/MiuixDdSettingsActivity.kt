package io.github.daqinshihuang.sesame.ui.miuix

import android.os.Bundle
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.daqinshihuang.sesame.data.AccountSwitchConfig
import io.github.daqinshihuang.sesame.dingtalk.DdConfigV2
import io.github.daqinshihuang.sesame.util.ToastUtil
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 钉钉（贴贴）配置页：结构与支付宝账号配置一致，入口来自配置页「钉钉」卡片。
 * userId 为空表示「默认」配置，非空表示某个钉钉账号的独立配置。
 */
class MiuixDdSettingsActivity : MiuixBaseActivity() {

    companion object {
        const val EXTRA_USER_ID = "ddUserId"
    }

    private var userId: String? = null
    private var config: DdConfigV2? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        userId = intent.getStringExtra(EXTRA_USER_ID)
        // 存储权限缺失时 load 会抛异常：保持页面可打开，只提示无法读取
        config = runCatching { DdConfigV2.load(userId) }.getOrNull()
        setAppContent { DdSettingsContent(this, config, userId) }
    }

    override fun onBackPressed() {
        saveAndFinish()
    }

    fun saveAndFinish() {
        save()
        finish()
    }

    fun save() {
        val target = config ?: return
        val ok = runCatching { target.save(userId) }.getOrDefault(false)
        ToastUtil.show(this, if (ok) "保存成功！" else "保存失败，改动未落盘")
    }
}

/** 一个分组：标题 + 该组字段编码（顺序即展示顺序） */
private data class DdFieldGroup(val label: String, val codes: List<String>)

/** 与 GR 钉钉设置页的左侧分组保持一致：基础/互贴/浇水/提醒/运行/保活 */
private fun ddGroups(): List<DdFieldGroup> = listOf(
    DdFieldGroup(
        "基础",
        listOf(DdConfigV2.F_ENABLED, DdConfigV2.F_INTERVAL, DdConfigV2.F_EXEC_AT_TIMES)
    ),
    DdFieldGroup(
        "互贴",
        listOf(
            DdConfigV2.F_PER_USER_LIMIT, DdConfigV2.F_DAILY_MSG_LIMIT,
            DdConfigV2.F_DAILY_USER_LIMIT, DdConfigV2.F_MAX_SCAN, DdConfigV2.F_EMOTION_ANY_DAY
        )
    ),
    DdFieldGroup("浇水", listOf(DdConfigV2.F_WATERING_ENABLED)),
    DdFieldGroup("提醒", DdConfigV2.REMIND_FIELD_CODES.toList()),
    DdFieldGroup(
        "运行",
        listOf(
            DdConfigV2.F_MIN_INTERVAL, DdConfigV2.F_MAX_INTERVAL, DdConfigV2.F_RETRY,
            DdConfigV2.F_MESSAGE_KEEP_DAYS, DdConfigV2.F_LOG_KEEP_DAYS,
            DdConfigV2.F_CAPTURE, DdConfigV2.F_RUNTIME_LOG
        )
    )
)

@Composable
private fun DdSettingsContent(
    activity: MiuixDdSettingsActivity,
    config: DdConfigV2?,
    userId: String?
) {
    var refreshKey by remember { mutableIntStateOf(0) }
    Scaffold(
        topBar = {
            LogTopBar(
                title = if (userId.isNullOrEmpty()) "钉钉配置 · 默认" else "钉钉配置 · $userId",
                onBack = { activity.saveAndFinish() }
            )
        },
        containerColor = MiuixTheme.colorScheme.surface
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            if (config == null) {
                SmallTitle(text = "无法读取钉钉配置")
                Text(
                    text = "请先在模块首页授予「所有文件访问权限」，否则无法读写钉钉配置目录。",
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
                )
                return@Column
            }

            ddGroups().forEach { group ->
                SmallTitle(text = group.label)
                CardColumn {
                    group.codes.forEach { code ->
                        config.get(code)?.let { field ->
                            FieldItem(
                                field = field,
                                onFieldChanged = { refreshKey++ },
                                refreshKey = refreshKey
                            )
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }

            // 保活：Alipay 侧存在钉钉公共配置文件（DdCommon* 字段），钉钉侧存在账号切换配置
            SmallTitle(text = "保活")
            CardColumn {
                listOf(DdConfigV2.F_KEEP_ALIVE_ALIPAY, DdConfigV2.F_KEEP_ALIVE_INTERVAL).forEach { code ->
                    config.get(code)?.let { field ->
                        FieldItem(
                            field = field,
                            onFieldChanged = { refreshKey++ },
                            refreshKey = refreshKey
                        )
                    }
                }
                var keepAlive by remember { mutableStateOf(AccountSwitchConfig.isKeepAliveRimetEnabled()) }
                BooleanSwitch("保活钉钉", keepAlive, summary = "钉钉未运行时尝试拉起") {
                    AccountSwitchConfig.setKeepAliveRimetEnabled(it)
                    keepAlive = it
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
