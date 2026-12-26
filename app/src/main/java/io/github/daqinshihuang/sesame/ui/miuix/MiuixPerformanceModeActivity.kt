package io.github.daqinshihuang.sesame.ui.miuix

import android.os.Bundle
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.daqinshihuang.sesame.data.PerformanceModeFields
import io.github.daqinshihuang.sesame.util.ToastUtil
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle

/** 全局执行强度设置页，字段值直接写入公共配置文件。 */
class MiuixPerformanceModeActivity : MiuixBaseActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setAppContent {
            PerformanceModeScreen(this)
        }
    }
}

@Composable
fun PerformanceModeScreen(activity: MiuixPerformanceModeActivity) {
    val context = LocalContext.current
    var version by remember { mutableStateOf(0) }
    Scaffold(
        topBar = {
            LogTopBar(title = "执行强度", onBack = { activity.finish() })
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
            SmallTitle(text = "全账号、全配置生效，优先级最高")
            CardColumn {
                PerformanceModeFields.getFields().values.forEach { field ->
                    FieldItem(
                        field = field,
                        onGlobalChanged = {
                            version++
                            ToastUtil.show(context, "已保存")
                        },
                        refreshKey = version
                    )
                }
            }
        }
    }
}
