package io.github.daqinshihuang.sesame.ui.theme

import androidx.annotation.DrawableRes
import androidx.compose.ui.graphics.Color
import io.github.daqinshihuang.sesame.R

/** 内置主题的八套压缩壁纸（浅色四套、暗色四套）；value 保持原键值，已有选择在升级后继续生效。 */
enum class BackdropStyle(
    val value: String,
    val label: String,
    val summary: String,
    @DrawableRes val imageRes: Int?,
    /**
     * 壁纸本身是否偏暗。
     * <p>背景是图片时，界面明暗不能只看系统/主题设置：浅色模式下选了夜景壁纸，
     * 沿用深色文字就会糊在暗部里。这里按图片实际明暗决定前景反色。
     */
    val darkImage: Boolean,
    private val lightColor: Color,
    private val darkColor: Color
) {
    NONE(
        value = "none",
        label = "无",
        summary = "沿用主题默认底色",
        imageRes = null,
        darkImage = false,
        lightColor = Color.Unspecified,
        darkColor = Color.Unspecified
    ),
    MIST(
        value = "mist",
        label = "青漪",
        summary = "青绿玻璃，层层涟漪",
        imageRes = R.drawable.backdrop_green_ripple,
        darkImage = false,
        lightColor = Color(0xFFD8E7DE),
        darkColor = Color(0xFF10251F)
    ),
    DAWN(
        value = "dawn",
        label = "橙夜微光",
        summary = "橙光落入深夜磨砂",
        imageRes = R.drawable.backdrop_orange_night,
        darkImage = true,
        lightColor = Color(0xFFE4DCE0),
        darkColor = Color(0xFF211B27)
    ),
    SUNSET(
        value = "sunset",
        label = "粉汐",
        summary = "粉色晚霞与温柔海潮",
        imageRes = R.drawable.backdrop_pink_tide,
        darkImage = false,
        lightColor = Color(0xFFEDD5E1),
        darkColor = Color(0xFF281C31)
    ),
    MORNING(
        value = "morning",
        label = "竹间雾",
        summary = "薄雾竹影，清淡留白",
        imageRes = R.drawable.backdrop_bamboo_cloud,
        darkImage = false,
        lightColor = Color(0xFFE9ECE5),
        darkColor = Color(0xFF17221D)
    ),
    OCEAN(
        value = "ocean",
        label = "日照丹峰",
        summary = "青蓝山色映衬丹红峰顶",
        imageRes = R.drawable.backdrop_red_peak,
        darkImage = true,
        lightColor = Color(0xFFD3E0E5),
        darkColor = Color(0xFF101D27)
    ),
    RAIN(
        value = "rain",
        label = "浮金",
        summary = "金灰浮光，细腻磨砂",
        imageRes = R.drawable.backdrop_golden_mist,
        darkImage = false,
        lightColor = Color(0xFFE4DED0),
        darkColor = Color(0xFF28251F)
    ),
    INK(
        value = "ink",
        label = "墨海",
        summary = "深蓝夜色，冷光沉在暗处",
        imageRes = R.drawable.backdrop_ink_sea,
        darkImage = true,
        lightColor = Color(0xFF0D1826),
        darkColor = Color(0xFF060C14)
    ),
    DUSK(
        value = "dusk",
        label = "暮紫",
        summary = "紫夜渐深，靛蓝透出微光",
        imageRes = R.drawable.backdrop_dusk_violet,
        darkImage = true,
        lightColor = Color(0xFF181127),
        darkColor = Color(0xFF0E0B16)
    );

    /** 当前明暗模式下实际生效的底色；「无」返回 null，表示不改页面底色 */
    fun color(dark: Boolean): Color? =
        if (this == NONE) null else if (dark) darkColor else lightColor

    companion object {
        fun fromValue(value: String?): BackdropStyle = when (value?.trim()?.lowercase()) {
            "lavender" -> SUNSET
            "stone" -> RAIN
            else -> entries.firstOrNull { it.value.equals(value?.trim(), ignoreCase = true) } ?: NONE
        }

        /**
         * 「浅色背景」设置的可选项：只列偏亮的几张。
         * <p>浅色模式配浅壁纸、深色模式配暗壁纸，界面明暗与壁纸明暗始终一致，
         * 不会出现暗色模式配浅壁纸、浅色文字压在白底上这类反差问题。
         */
        fun lightSettingOptions(): List<ThemeSettingOption> =
            listOf(ThemeSettingOption(NONE.value, "无", "浅色模式不铺壁纸")) +
                entries.filter { !it.darkImage }.map { ThemeSettingOption(it.value, it.label, it.summary) }

        /** 「深色背景」设置的可选项：只列偏暗的几张。 */
        fun darkSettingOptions(): List<ThemeSettingOption> =
            listOf(ThemeSettingOption(NONE.value, "无", "深色模式沿用浅色背景")) +
                entries.filter { it.darkImage }.map { ThemeSettingOption(it.value, it.label, it.summary) }
    }
}
