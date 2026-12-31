package io.github.daqinshihuang.sesame.ui.theme

import androidx.compose.ui.graphics.Color
import java.io.File

/** 内置经典主题：使用默认经典界面，液态玻璃关闭 */
const val THEME_ID_CLASSIC = "classic"
/** 内置液态玻璃主题：开启液态玻璃 */
const val THEME_ID_LIQUID_GLASS = "liquid-glass"

fun isBuiltInThemeId(id: String): Boolean =
    id.equals(THEME_ID_CLASSIC, ignoreCase = true) ||
        id.equals(THEME_ID_LIQUID_GLASS, ignoreCase = true)

/** 导入主题在偏好里的前缀："imported:<id>" */
const val THEME_ID_PREFIX_IMPORTED = "imported:"
/** 当前声明式 UI 主题包 schema 版本 */
const val THEME_SCHEMA = 2

/** 字体缩放百分比范围与默认值（每个主题自己的设置项） */
const val THEME_FONT_PERCENT_MIN = 40
const val THEME_FONT_PERCENT_MAX = 300
const val THEME_FONT_PERCENT_DEFAULT = 100

/** 整体 UI 缩放百分比范围与默认值（每个主题自己的设置项；同时缩放卡片/间距/图标与文字） */
const val THEME_UI_PERCENT_MIN = 50
const val THEME_UI_PERCENT_MAX = 200
const val THEME_UI_PERCENT_DEFAULT = 100

/** 主题设置页字体项的呈现方式：expanded=全局+4个分界面逐项展开；combined=合并为一个「字体设置」入口，点入后按列表切换 */
const val FONT_SETTINGS_STYLE_EXPANDED = "expanded"
const val FONT_SETTINGS_STYLE_COMBINED = "combined"

/** 状态栏/导航栏图标明暗策略（主题页面使用） */
enum class StatusBarIconMode(val jsonName: String) {
    LIGHT("light"),
    DARK("dark"),
    AUTO("auto");

    companion object {
        fun fromJson(value: String): StatusBarIconMode? =
            entries.firstOrNull { it.jsonName.equals(value.trim(), ignoreCase = true) }
    }
}

/**
 * 声明式主题的设计 token：主题自己的配色、圆角、阴影、背景蒙层。
 * 主题 UI 完全由这套 token 与 JSON 页面树驱动，不依赖/覆盖 Miuix 组件风格。
 */
data class ThemeTokens(
    val colorsLight: Map<String, Color> = emptyMap(),
    val colorsDark: Map<String, Color> = emptyMap(),
    val cardRadiusDp: Float = 22f,
    val smallCardRadiusDp: Float = 18f,
    val dialogRadiusDp: Float = 20f,
    val cardShadow: Color = Color(0x22052A44),
    val titleShadow: Color = Color(0x66001E33),
    val darkScrimTop: Color = Color(0xB3061C2E),
    val darkScrimBottom: Color = Color(0x99061C2E),
    val statusBarIcons: StatusBarIconMode = StatusBarIconMode.AUTO
) {
    fun colors(dark: Boolean): Map<String, Color> = if (dark) colorsDark else colorsLight
}

/**
 * 声明式 UI 树节点。props 只包含 JSON 基础类型（String/Number/Boolean/List/Map），
 * 渲染器根据 type 选择组件并把样式/动作/数据绑定到宿主能力上。
 */
data class ThemeNode(
    val type: String,
    val props: Map<String, Any?> = emptyMap(),
    val children: List<ThemeNode> = emptyList()
) {
    fun str(key: String): String? = props[key]?.toString()
    fun bool(key: String, default: Boolean = false): Boolean = props[key] as? Boolean ?: default
    fun number(key: String): Double? = (props[key] as? Number)?.toDouble()
    fun int(key: String, default: Int = 0): Int = (props[key] as? Number)?.toInt() ?: default
    fun list(key: String): List<*> = props[key] as? List<*> ?: emptyList<Any?>()
    fun map(key: String): Map<*, *> = props[key] as? Map<*, *> ?: emptyMap<String, Any?>()
}

// ---------- 主题自己的设置项（按主题独立保存取值） ----------

const val BINDING_FLOATING_NAV = "floatingNav"
const val BINDING_MONET = "monet"
const val BINDING_GLASS_LEVEL = "glassLevel"
const val BINDING_GLASS_REFRACTION = "glassRefraction"
const val BINDING_CLASSIC_TEXT_STYLE = "classicTextStyle"
const val BINDING_REPLACE_HOME_ONLY = "replaceHomeOnly"
const val BINDING_LOG_CATEGORY_STYLE = "logCategoryStyle"
/** 内置主题专属的页面背景色绑定：只由宿主读取渲染，不开放给主题包声明 */
const val BINDING_BACKDROP_STYLE = "backdropStyle"
/** 深色模式专用壁纸：与 [BINDING_BACKDROP_STYLE] 组成一对，随深浅模式自动切换 */
const val BINDING_BACKDROP_STYLE_DARK = "backdropStyleDark"

val SUPPORTED_SETTING_BINDINGS = listOf(
    BINDING_FLOATING_NAV,
    BINDING_MONET,
    BINDING_GLASS_LEVEL,
    BINDING_GLASS_REFRACTION,
    BINDING_CLASSIC_TEXT_STYLE,
    BINDING_REPLACE_HOME_ONLY,
    BINDING_LOG_CATEGORY_STYLE
)

enum class ThemeSettingType(val jsonName: String) {
    BOOLEAN("boolean"),
    CHOICE("choice")
}

data class ThemeSettingOption(
    val value: String,
    val label: String,
    val summary: String = ""
)

data class ThemeSettingDefinition(
    val key: String,
    val binding: String,
    val type: ThemeSettingType,
    val title: String,
    val summary: String = "",
    val options: List<ThemeSettingOption> = emptyList(),
    val defaultValue: String
)

/** 内置主题/迁移参考的默认外观设置定义 */
val defaultThemeSettings: List<ThemeSettingDefinition> = listOf(
    ThemeSettingDefinition(
        key = "floatingNav",
        binding = BINDING_FLOATING_NAV,
        type = ThemeSettingType.BOOLEAN,
        title = "悬浮底栏",
        summary = "在主界面使用悬浮底栏；Android 13 以下效果不完整",
        defaultValue = "true"
    ),
    ThemeSettingDefinition(
        key = "monet",
        binding = BINDING_MONET,
        type = ThemeSettingType.BOOLEAN,
        title = "动态取色",
        summary = "跟随系统壁纸颜色 (Android 12+)",
        defaultValue = "true"
    ),
    ThemeSettingDefinition(
        key = "glassLevel",
        binding = BINDING_GLASS_LEVEL,
        type = ThemeSettingType.CHOICE,
        title = "液态玻璃",
        summary = "卡片与底栏的玻璃材质档位",
        options = listOf(
            ThemeSettingOption("off", "关闭", "卡片与底栏使用不透明纯色"),
            ThemeSettingOption("standard", "标准", "真实背景磨砂（Android 13+），低版本半透明渐变"),
            ThemeSettingOption("enhanced", "增强", "标准效果 + 边缘折射与光照（Android 13+）")
        ),
        defaultValue = "enhanced"
    ),
    ThemeSettingDefinition(
        key = "glassRefraction",
        binding = BINDING_GLASS_REFRACTION,
        type = ThemeSettingType.CHOICE,
        title = "玻璃强度",
        summary = "仅液态玻璃增强档生效；边缘折射强度，越大弯曲越明显",
        options = listOf(
            ThemeSettingOption("weak", "弱", "16dp"),
            ThemeSettingOption("medium", "中", "24dp"),
            ThemeSettingOption("strong", "强", "32dp")
        ),
        defaultValue = "medium"
    )
)

/**
 * 主题渲染引擎白名单：主题包只能声明宿主内置的引擎 id，不携带、不加载任何可执行代码。
 * 新增引擎需随宿主版本发布并在这里注册；未知引擎在导入时直接拒绝。
 */
object ThemeRenderEngines {
    const val DECLARATIVE = "declarative"
    const val COMPAT_HOME = "compat-home"
    val SUPPORTED = setOf(DECLARATIVE, COMPAT_HOME)
    private val LEGACY_LAYOUTS = setOf("BLUE", "SUN", "LILAC", "SEA", "MINT", "DATE", "DUAL")
    fun isSupported(id: String): Boolean = id in SUPPORTED
    fun isLegacyLayout(value: String?): Boolean = value != null && value in LEGACY_LAYOUTS
}

/**
 * 主题包：内置主题（经典 / 液态玻璃，使用默认界面）或导入的声明式 UI 主题包。
 * 导入主题只提供数据（JSON UI 树 + 资源图 + token + 设置项定义），不执行代码。
 */
data class ThemePackage(
    val schema: Int = THEME_SCHEMA,
    val id: String,
    val name: String,
    val author: String = "",
    val version: String = "1.0",
    val description: String = "",
    /** 同 id 覆盖导入时展示给用户的更新内容简介（可自定义版本与更新说明） */
    val updateSummary: String? = null,
    val minAppVersion: String? = null,
    /** 主题 UI 背景图（声明式页面使用） */
    val backgroundLight: String? = null,
    val backgroundDark: String? = null,
    val preview: String? = null,
    val tokens: ThemeTokens = ThemeTokens(),
    /** pageId -> 声明式页面根节点；home / logs / config / settings 等，未定义的页面回退经典界面 */
    val pages: Map<String, ThemeNode> = emptyMap(),
    /** 这些页面隐藏底部导航栏（如插画首页用六入口替代底栏） */
    val navHideOn: Set<String> = emptySet(),
    /** 主题自己声明的设置项；空/未声明时只显示该主题自己的字体大小 */
    val settings: List<ThemeSettingDefinition>? = null,
    /** 主题默认字体百分比（每个主题自己的设置，40–300） */
    val defaultFontPercent: Int = THEME_FONT_PERCENT_DEFAULT,
    /** 主题默认整体 UI 缩放百分比（每个主题自己的设置，50–200） */
    val defaultUiPercent: Int = THEME_UI_PERCENT_DEFAULT,
    /** 主题设置页字体项呈现方式：expanded（默认）或 combined */
    val fontSettingsStyle: String = FONT_SETTINGS_STYLE_EXPANDED,
    /** 渲染引擎白名单 id：默认 declarative；六套兼容布局为 compat-home */
    val renderEngine: String = ThemeRenderEngines.DECLARATIVE,
    val builtIn: Boolean = false,
    /** 内置主题强制绑定的外观能力（不显示为设置项），例如经典主题强制关闭液态玻璃 */
    val fixedBindings: Map<String, String> = emptyMap(),
    val dirPath: String? = null
) {
    val prefId: String
        get() = if (builtIn) id else THEME_ID_PREFIX_IMPORTED + id

    val isClassic: Boolean
        get() = builtIn && id == THEME_ID_CLASSIC

    val isDeclarative: Boolean
        get() = pages.isNotEmpty()

    fun effectiveSettings(): List<ThemeSettingDefinition> = settings ?: emptyList()

    fun resolveFile(name: String?): File? {
        val dir = dirPath ?: return null
        val fileName = name?.takeIf { it.isNotBlank() } ?: return null
        return File(dir, fileName)
    }

    fun backgroundLightFile(): File? = resolveFile(backgroundLight)?.takeIf { it.isFile }

    fun backgroundDarkFile(): File? = resolveFile(backgroundDark)?.takeIf { it.isFile }

    fun previewFile(): File? = resolveFile(preview)?.takeIf { it.isFile }

    fun backgroundFile(dark: Boolean): File? {
        val light = backgroundLightFile()
        if (!dark) return light
        return backgroundDarkFile() ?: light
    }
}

private val floatingNavSetting: ThemeSettingDefinition =
    defaultThemeSettings.first { it.binding == BINDING_FLOATING_NAV }
private val monetSetting: ThemeSettingDefinition =
    defaultThemeSettings.first { it.binding == BINDING_MONET }

/** 内置主题共用的六套壁纸：可见背景与卡片、底栏共用同一采样源。 */
private val backdropSetting: ThemeSettingDefinition = ThemeSettingDefinition(
    key = "backdrop",
    binding = BINDING_BACKDROP_STYLE,
    type = ThemeSettingType.CHOICE,
    title = "浅色背景",
    summary = "浅色模式使用的壁纸，衬托卡片与底栏的液态玻璃",
    options = BackdropStyle.lightSettingOptions(),
    defaultValue = BackdropStyle.NONE.value
)

/** 深色模式下自动接替「浅色背景」的暗色壁纸；未选则深色模式沿用浅色那张。 */
private val backdropDarkSetting: ThemeSettingDefinition = ThemeSettingDefinition(
    key = "backdropDark",
    binding = BINDING_BACKDROP_STYLE_DARK,
    type = ThemeSettingType.CHOICE,
    title = "深色背景",
    summary = "深色模式自动切换使用；只列偏暗的壁纸，文字与卡片才衬托得住",
    options = BackdropStyle.darkSettingOptions(),
    defaultValue = BackdropStyle.NONE.value
)

/** 内置经典主题自己的设置项：底栏（默认关闭悬浮）、动态取色与背景色（液态玻璃强制关闭） */
val classicThemeSettings: List<ThemeSettingDefinition> = listOf(
    floatingNavSetting.copy(defaultValue = "false"),
    monetSetting,
    backdropSetting,
    backdropDarkSetting
)

/** 内置液态玻璃主题自己的设置项：底栏/动态取色 + 背景色 + 液态玻璃档位与玻璃强度 */
val liquidGlassThemeSettings: List<ThemeSettingDefinition> = listOf(
    floatingNavSetting,
    monetSetting,
    backdropSetting.copy(defaultValue = BackdropStyle.MIST.value),
    backdropDarkSetting.copy(defaultValue = BackdropStyle.DAWN.value),
    ThemeSettingDefinition(
        key = "glassLevel",
        binding = BINDING_GLASS_LEVEL,
        type = ThemeSettingType.CHOICE,
        title = "液态玻璃效果",
        summary = "真实背景磨砂或增强折射光照",
        options = listOf(
            ThemeSettingOption("standard", "标准", "真实背景磨砂（Android 13+），低版本半透明渐变"),
            ThemeSettingOption("enhanced", "增强", "标准效果 + 边缘折射与光照（Android 13+）")
        ),
        defaultValue = "enhanced"
    ),
    defaultThemeSettings.first { it.binding == BINDING_GLASS_REFRACTION }
)

/** 内置经典主题：默认经典界面（液态玻璃关闭） */
val BuiltInClassicTheme = ThemePackage(
    id = THEME_ID_CLASSIC,
    name = "经典",
    author = "Sesame-F",
    version = "1.0",
    description = "经典界面，关闭液态玻璃",
    settings = classicThemeSettings,
    fixedBindings = mapOf(
        BINDING_GLASS_LEVEL to "off",
        BINDING_GLASS_REFRACTION to "medium"
    ),
    builtIn = true
)

/** 内置液态玻璃主题：默认界面（开启液态玻璃） */
val BuiltInLiquidGlassTheme = ThemePackage(
    id = THEME_ID_LIQUID_GLASS,
    name = "液态玻璃",
    author = "Sesame-F",
    version = "1.0",
    description = "液态玻璃界面",
    settings = liquidGlassThemeSettings,
    builtIn = true
)

val BuiltInThemes: List<ThemePackage> = listOf(BuiltInClassicTheme, BuiltInLiquidGlassTheme)

/** 默认主题：默认开启液态玻璃 */
val DefaultBuiltInTheme: ThemePackage = BuiltInLiquidGlassTheme
