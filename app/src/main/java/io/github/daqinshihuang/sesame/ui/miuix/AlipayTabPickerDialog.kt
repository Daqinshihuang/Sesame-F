package io.github.daqinshihuang.sesame.ui.miuix

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 可隐藏的支付宝底栏按钮：(code, 显示名) */
private val ALIPAY_TABS = listOf(
    "finance" to "理财",
    "video" to "视频",
    "message" to "消息",
)

/** 按 code 取中文名，未知时原样返回 */
fun tabLabel(code: String): String =
    ALIPAY_TABS.firstOrNull { it.first == code }?.second ?: code

/**
 * 隐藏支付宝底栏按钮的选择对话框（miuix 风格，与其它设置项统一）。
 *
 * <p>勾选表示隐藏该按钮，取消勾选表示恢复显示。
 */
@Composable
fun AlipayTabPickerDialog(
    initial: List<String>,
    onConfirm: (List<String>) -> Unit,
    onDismiss: () -> Unit
) {
    var selected by remember { mutableStateOf(initial.toSet()) }

    Dialog(onDismissRequest = onDismiss) {
        Box(
            Modifier
                .fillMaxWidth()
                .background(MiuixTheme.colorScheme.surface, RoundedCornerShape(16.dp))
                .padding(16.dp)
        ) {
            Column {
                Text("隐藏支付宝底栏按钮", color = MiuixTheme.colorScheme.onBackground)
                Spacer(Modifier.height(4.dp))
                Text(
                    "勾选后隐藏，取消勾选恢复显示",
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
                Spacer(Modifier.height(12.dp))

                ALIPAY_TABS.forEach { (code, label) ->
                    val checked = selected.contains(code)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            state = if (checked) ToggleableState.On else ToggleableState.Off,
                            onClick = {
                                selected = if (checked) selected - code else selected + code
                            }
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(label, color = MiuixTheme.colorScheme.onBackground)
                    }
                }

                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(text = "取消", onClick = onDismiss)
                    Spacer(Modifier.width(8.dp))
                    TextButton(
                        text = "确定",
                        onClick = {
                            // 按固定顺序输出，保证存盘稳定
                            onConfirm(ALIPAY_TABS.map { it.first }.filter { selected.contains(it) })
                        }
                    )
                }
            }
        }
    }
}
