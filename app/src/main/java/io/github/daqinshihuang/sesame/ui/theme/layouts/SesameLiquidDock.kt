package io.github.daqinshihuang.sesame.ui.theme.layouts

import io.github.daqinshihuang.sesame.ui.miuix.*

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.catalog.components.LiquidBottomTab
import com.kyant.backdrop.catalog.components.LiquidBottomTabs

internal class DockSize(width: Dp, availableHeight: Dp, floating: Boolean, fontScale: Float) {
    private val compact = width < 360.dp || availableHeight < 480.dp
    val margin = if (floating) (width * .03f).coerceIn(9.dp,16.dp) else 2.dp
    val maxWidth = 680.dp
    val icon = when { compact -> 20.dp; width >= 600.dp -> 24.dp; else -> 22.dp }
    val height = icon + 32.dp + (14f * (fontScale - 1f).coerceIn(0f,1f)).dp
}

private data class Destination(val title: String, val outline: ImageVector, val filled: ImageVector)
private val destinations = listOf(
    Destination("首页", Icons.Outlined.Home, Icons.Rounded.Home),
    Destination("日志", Icons.Outlined.Description, Icons.Rounded.Description),
    Destination("配置", Icons.Outlined.Widgets, Icons.Rounded.Widgets),
    Destination("设置", Icons.Outlined.Settings, Icons.Rounded.Settings)
)

@Composable
internal fun SesameLiquidDock(
    backdrop: Backdrop,
    size: DockSize,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    edgeHighlightAlpha: Float = 1f,
    capsuleChromaticAberration: Boolean = true
) {
    val dark = CrystalTheme.colorScheme.surface.luminance() < .35f
    val level = packLevel
    val selectedState = rememberUpdatedState(selectedIndex)
    val select = rememberUpdatedState(onSelect)
    val glass = level != GlassLevel.OFF && android.os.Build.VERSION.SDK_INT >= 31
    val strength = if (level == GlassLevel.ENHANCED && LiquidGlass.supported)
        packRefraction.dp / 24f else 0f
    LiquidBottomTabs(
        selectedTabIndex = remember { { selectedState.value } },
        onTabSelected = { if (selectedState.value != it) select.value(it) },
        backdrop = backdrop,
        tabsCount = destinations.size,
        modifier = modifier.fillMaxWidth().height(size.height),
        isLightTheme = !dark,
        accentColor = CrystalTheme.colorScheme.primary,
        glass = glass,
        refraction = strength,
        edgeHighlightAlpha = edgeHighlightAlpha,
        capsuleChromaticAberration = capsuleChromaticAberration
    ) {
        destinations.forEachIndexed { index, item ->
            val active = selectedIndex == index
            val scheme = CrystalTheme.colorScheme
            val ink = if (active) {
                scheme.primary
            } else scheme.onSurfaceVariantSummary
            LiquidBottomTab(onClick = { select.value(index) }, modifier = Modifier.semantics { selected = active }) {
                Icon(if (active) item.filled else item.outline, contentDescription = null,
                    tint = ink, modifier = Modifier.size(size.icon))
                BasicText(item.title, maxLines = 1, style = TextStyle(
                    fontSize = 11.sp, lineHeight = 14.sp, color = ink,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                ))
            }
        }
    }
}
