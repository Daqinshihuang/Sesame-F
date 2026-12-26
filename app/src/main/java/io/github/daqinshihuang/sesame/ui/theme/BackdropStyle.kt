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
        label = "原野",
        summary = "草绿、青绿与嫩黄撞色",
        lightColor = Color(0xFFD8E9DF),
        darkColor = Color(0xFF142016)
    ),
    DAWN(
        value = "dawn",
        label = "暖阳",
        summary = "橙金与珊瑚暖色撞色",
        lightColor = Color(0xFFF5E2C8),
        darkColor = Color(0xFF251A12)
    ),
    SUNSET(
        value = "sunset",
        label = "晚霞",
        summary = "粉红、橘光与暮紫撞色",
        lightColor = Color(0xFFF2D9E0),
        darkColor = Color(0xFF251522)
    ),
    MORNING(
        value = "morning",
        label = "晨光",
        summary = "天蓝、桃光与淡紫撞色",
        lightColor = Color(0xFFE5EDF0),
        darkColor = Color(0xFF151D28)
    ),
    OCEAN(
        value = "ocean",
        label = "星空",
        summary = "星蓝、紫罗兰与深靛撞色",
        lightColor = Color(0xFFD8E1F2),
        darkColor = Color(0xFF0E1628)
    ),
    RAIN(
        value = "rain",
        label = "听雨",
        summary = "雨青、雾蓝与深灰蓝撞色",
        lightColor = Color(0xFFDCE8EC),
        darkColor = Color(0xFF111D24)
    ),
    LAVENDER(
        value = "lavender",
        label = "雪梅",
        summary = "梅粉、雪紫与深莓色撞色",
        lightColor = Color(0xFFF2E6ED),
        darkColor = Color(0xFF211821)
    ),
    STONE(
        value = "stone",
        label = "静夜",
        summary = "石灰、暗紫与深夜蓝撞色",
        lightColor = Color(0xFFE2E4EA),
        darkColor = Color(0xFF15161D)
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
