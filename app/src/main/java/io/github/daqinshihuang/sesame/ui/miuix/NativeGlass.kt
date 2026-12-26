package io.github.daqinshihuang.sesame.ui.miuix

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import io.github.daqinshihuang.sesame.ui.theme.ThemePrefs
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 内置「经典」的原生卡片容器：不透明 surfaceContainer + 原生圆角/轻阴影，
 * 不再用页面底色填充卡片、不画玻璃高光/半透描边。
 */
@Composable
fun NativeCardColumn(
    modifier: Modifier = Modifier,
    showShadow: Boolean = true,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = remember { RoundedCornerShape(16.dp) }
    val dark = uiIsDark()
    val cardBg = cardSurfaceColor()
    val sharedBackground = LocalPageBackdropActive.current && cardBg != MiuixTheme.colorScheme.surfaceContainer
    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (showShadow) Modifier.shadow(
                    elevation = 2.dp,
                    shape = shape,
                    clip = false,
                    ambientColor = if (dark) androidx.compose.ui.graphics.Color(0x22000000)
                    else androidx.compose.ui.graphics.Color(0x14000000),
                    spotColor = if (dark) androidx.compose.ui.graphics.Color(0x2A000000)
                    else androidx.compose.ui.graphics.Color(0x18000000)
                ) else Modifier
            )
            .clip(shape)
            .background(cardBg, shape)
            .then(
                if (sharedBackground) Modifier.border(
                    1.dp,
                    if (dark) androidx.compose.ui.graphics.Color.White.copy(alpha = 0.12f)
                    else androidx.compose.ui.graphics.Color.White.copy(alpha = 0.55f),
                    shape
                ) else Modifier
            ),
        content = content
    )
}

@Composable
fun NativeGlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(0.dp),
    content: @Composable BoxScope.() -> Unit
) {
    // 经典日志顶栏：直接透出页面背景，不再单独铺一块纯色方块
    Box(modifier, content = content)
}

@Composable
fun NativeGlassCapsule(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
    content: @Composable RowScope.() -> Unit
) {
    val scheme = MiuixTheme.colorScheme
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(scheme.surfaceContainerHigh, RoundedCornerShape(percent = 50))
            .padding(contentPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        content = content
    )
}

/** 经典/低版本降级用的不透明原生胶囊底栏 */
@Composable
fun NativeFloatingNavBar(
    items: List<GlassNavItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MiuixTheme.colorScheme
    val shape = remember { RoundedCornerShape(percent = 50) }
    val navBg = navBarSurfaceColor()
    Row(
        modifier = modifier
            .widthIn(max = 560.dp)
            .fillMaxWidth()
            .height(64.dp)
            .shadow(
                6.dp,
                shape,
                clip = false,
                ambientColor = androidx.compose.ui.graphics.Color(0x1A000000),
                spotColor = androidx.compose.ui.graphics.Color(0x22000000)
            )
            .clip(shape)
            .background(navBg, shape)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        items.forEachIndexed { index, item ->
            val selected = index == selectedIndex
            val tint = if (selected) scheme.primary else scheme.onSurfaceVariantSummary
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { onSelect(index) }
                    ),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = item.icon,
                    contentDescription = item.label,
                    tint = tint,
                    modifier = Modifier.size(23.dp)
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = item.label,
                    fontSize = 11.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = tint
                )
            }
        }
    }
}
