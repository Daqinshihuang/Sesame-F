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
    JADE_DEW(
        value = "jade_dew",
        label = "漱玉",
        summary = "水珠挂在玻璃上，像碎玉漱过",
        imageRes = R.drawable.backdrop_jade_dew,
        darkImage = false,
        lightColor = Color(0xFFE7E7E8),
        darkColor = Color(0xFF1E2022)
    ),
    DISTANT_HILLS(
        value = "distant_hills",
        label = "远岫",
        summary = "宣纸未干，青绿远山层层退去",
        imageRes = R.drawable.backdrop_distant_hills,
        darkImage = false,
        lightColor = Color(0xFFEDE6D6),
        darkColor = Color(0xFF1C211A)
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
    CLOUD_TRAIL(
        value = "cloud_trail",
        label = "云痕",
        summary = "长空澄蓝，一道白烟划开云层",
        imageRes = R.drawable.backdrop_cloud_trail,
        darkImage = false,
        lightColor = Color(0xFFD6E7EE),
        darkColor = Color(0xFF0F242C)
    ),
    NIGHT_SEA_STARS(
        value = "night_sea_stars",
        label = "夜海浮星",
        summary = "深蓝夜潮起伏，星屑碎在浪尖",
        imageRes = R.drawable.backdrop_night_sea_stars,
        darkImage = true,
        lightColor = Color(0xFF16303E),
        darkColor = Color(0xFF08151D)
    ),
    CRIMSON_FIELD(
        value = "crimson_field",
        label = "赤夜原野",
        summary = "星野铺到天边，一线赤霞烧在草浪尽头",
        imageRes = R.drawable.backdrop_crimson_field,
        darkImage = true,
        lightColor = Color(0xFF26262C),
        darkColor = Color(0xFF121216)
    );

    /** 当前明暗模式下实际生效的底色；「无」返回 null，表示不改页面底色 */
    fun color(dark: Boolean): Color? =
        if (this == NONE) null else if (dark) darkColor else lightColor

    companion object {
        fun fromValue(value: String?): BackdropStyle = when (value?.trim()?.lowercase()) {
            // 换图前的旧键：沿用原槽位，避免升级后已选背景被重置
            "sunset", "lavender" -> JADE_DEW
            "morning" -> DISTANT_HILLS
            "rain", "stone" -> CLOUD_TRAIL
            "ink" -> NIGHT_SEA_STARS
            "dusk" -> CRIMSON_FIELD
            else -> entries.firstOrNull { it.value.equals(value?.trim(), ignoreCase = true) } ?: NONE
        }

        /**
         * 「浅色背景」设置的可选项：只列偏亮的几张。
         * <p>浅色模式配浅壁纸、深色模式配暗壁纸，界面明暗与壁纸明暗始终一致，
         * 不会出现暗色模式配浅壁纸、浅色文字压在白底上这类反差问题。
         */
        fun lightSettingOptions(): List<ThemeSettingOption> =
            listOf(ThemeSettingOption(NONE.value, "无", "浅色模式不铺壁纸")) +
                entries.filter { it != NONE && !it.darkImage }.map { ThemeSettingOption(it.value, it.label, it.summary) }

        /** 「深色背景」设置的可选项：只列偏暗的几张。 */
        fun darkSettingOptions(): List<ThemeSettingOption> =
            listOf(ThemeSettingOption(NONE.value, "无", "深色模式沿用浅色背景")) +
                entries.filter { it != NONE && it.darkImage }.map { ThemeSettingOption(it.value, it.label, it.summary) }
    }
}
