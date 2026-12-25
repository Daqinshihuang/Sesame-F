package io.github.daqinshihuang.sesame.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * 内置主题（经典 / 液态玻璃）可选的页面背景色。
 *
 * 只有内置主题开放这项设置：导入主题自带背景图与配色，保持原样。
 * 选中后替换页面底色（background / surface），卡片仍使用 surfaceContainer，
 * 页面因此有了带色调的底色，液态玻璃的磨砂、折射与底栏光泽才有东西可衬托。
 */
enum class BackdropStyle(
    val value: String,
    val label: String,
    val summary: String,
    private val lightColor: Color,
    private val darkColor: Color
) {
    NONE(
        value = "none",
        label = "无",
        summary = "沿用主题默认底色",
        lightColor = Color.Unspecified,
        darkColor = Color.Unspecified
    ),
    MIST(
        value = "mist",
        label = "雾青",
        summary = "浅青绿底，玻璃折光最自然",
        lightColor = Color(0xFFD8E9DF),
        darkColor = Color(0xFF14201C)
    ),
    DAWN(
        value = "dawn",
        label = "晨曦",
        summary = "暖杏底，阅读更柔和",
        lightColor = Color(0xFFF7EBDE),
        darkColor = Color(0xFF221B15)
    ),
    OCEAN(
        value = "ocean",
        label = "深海",
        summary = "冷蓝底，玻璃层次更明显",
        lightColor = Color(0xFFE1EAF6),
        darkColor = Color(0xFF111C2A)
    ),
    LAVENDER(
        value = "lavender",
        label = "紫夜",
        summary = "淡紫底，偏夜间观感",
        lightColor = Color(0xFFEBE5F5),
        darkColor = Color(0xFF1B1626)
    ),
    STONE(
        value = "stone",
        label = "素灰",
        summary = "中性灰底，最接近原生",
        lightColor = Color(0xFFECEEF0),
        darkColor = Color(0xFF191B1D)
    );

    /** 当前明暗模式下实际生效的底色；「无」返回 null，表示不改页面底色 */
    fun color(dark: Boolean): Color? =
        if (this == NONE) null else if (dark) darkColor else lightColor

    companion object {
        fun fromValue(value: String?): BackdropStyle =
            entries.firstOrNull { it.value.equals(value?.trim(), ignoreCase = true) } ?: NONE

        /** 主题设置页的可选项，顺序与枚举声明一致 */
        fun settingOptions(): List<ThemeSettingOption> =
            entries.map { ThemeSettingOption(it.value, it.label, it.summary) }
    }
}
