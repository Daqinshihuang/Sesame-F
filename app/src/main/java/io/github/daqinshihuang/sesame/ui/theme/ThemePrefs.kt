package io.github.daqinshihuang.sesame.ui.theme

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.daqinshihuang.sesame.ui.miuix.GlassLevel
import io.github.daqinshihuang.sesame.ui.miuix.GlassRefraction
import io.github.daqinshihuang.sesame.ui.miuix.LiquidGlass
import io.github.daqinshihuang.sesame.ui.settings.SettingMetrics
import io.github.daqinshihuang.sesame.ui.settings.AppearanceBindingPolicy
import io.github.daqinshihuang.sesame.ui.settings.ThemeKeyPolicy
import io.github.daqinshihuang.sesame.ui.settings.ThemeResetPolicy
import io.github.daqinshihuang.sesame.ui.settings.ThemePrefsCache
import io.github.daqinshihuang.sesame.ui.settings.ThemeWriteBatch
import io.github.daqinshihuang.sesame.util.Log

/**
 * 全局主题偏好与「按主题独立保存」的设置项。
 *
 * - 所有主题（内置经典、内置液态玻璃、每个导入主题）各自拥有一份设置项取值与字体百分比；
 * - 在某个主题自己的设置页里修改，只影响该主题保存的值；只有当前启用主题的修改会立刻应用到界面；
 * - 切换主题时自动加载该主题的设置并写入 LiquidGlass 生效状态；
 * - 首次升级把旧版全局外观偏好快照给内置经典 / 内置液态玻璃主题，并按旧玻璃开关选中对应内置主题。
 */
object ThemePrefs {
    private const val PREFS_NAME = "sesame_theme_state"
    private const val KEY_ACTIVE_ID = "active_theme_id"
    private const val KEY_BUILTIN_MIGRATED = "builtin_themes_migrated"
    private const val KEY_FONT_PREFIX = "font:"
    private const val KEY_UI_PREFIX = "ui:"
    private const val KEY_DISPLAY_PREFIX = "display:"
    val FONT_SECTIONS = listOf("home", "logs", "config", "settings")
    private const val KEY_SETTING_PREFIX = "setting:"
    private const val KEY_CONFIG_VERSION = "config_version"
    private const val CONFIG_VERSION = 3
    private const val FLUSH_DELAY_MS = 120L

    private var loaded = false
    private val prefsCache = ThemePrefsCache()
    private val writeBatch = ThemeWriteBatch()
    private var flushScheduled = false
    @Volatile
    private var pendingApp: Context? = null
    private val flushRunnable = Runnable {
        flushScheduled = false
        flushPendingWrites()
    }

    var themeId by mutableStateOf(DefaultBuiltInTheme.prefId)
        private set

    var installedThemes by mutableStateOf<List<ThemePackage>>(emptyList())
        private set

    var activeTheme by mutableStateOf(DefaultBuiltInTheme)
        private set

    /** 当前主题生效的全局字体百分比（40–300） */
    var fontPercent by mutableStateOf(THEME_FONT_PERCENT_DEFAULT)
        private set

    /** 当前主题生效的整体 UI 缩放百分比（50–200） */
    var uiPercent by mutableStateOf(THEME_UI_PERCENT_DEFAULT)
        private set

    /** 悬浮底栏是否使用液态玻璃：默认开启，主题声明 floatingNavGlass=false 才关闭 */
    val floatingNavGlassEnabled: Boolean
        get() {
            val pkg = activeTheme
            val def = pkg.effectiveSettings().firstOrNull { it.binding == BINDING_FLOATING_NAV_GLASS }
            if (def != null) return (settingValues[def.key] ?: def.defaultValue) == "true"
            return (pkg.fixedBindings[BINDING_FLOATING_NAV_GLASS] ?: "true") == "true"
        }

    /** 当前主题声明设置项的生效取值：key -> 字符串值 */
    var settingValues by mutableStateOf<Map<String, String>>(emptyMap())
        private set

    /** 每个主题自己的显示模式（system/light/dark），仅对 colorMode=both 的主题生效 */
    private var allDisplayModes by mutableStateOf<Map<String, String>>(emptyMap())

    /** 读取某个主题自己的显示模式：跟随系统 / 浅色 / 深色 */
    fun displayModeFor(theme: ThemePackage): String {
        if (theme.colorMode == THEME_COLOR_MODE_LIGHT) return "light"
        if (theme.colorMode == THEME_COLOR_MODE_DARK) return "dark"
        return allDisplayModes[theme.prefId]?.takeIf { it == "system" || it == "light" || it == "dark" } ?: "system"
    }

    /** 该主题在当前系统深浅下最终是否为深色 */
    fun isDarkFor(theme: ThemePackage, systemDark: Boolean): Boolean = when (theme.colorMode) {
        THEME_COLOR_MODE_DARK -> true
        THEME_COLOR_MODE_LIGHT -> false
        else -> when (displayModeFor(theme)) {
            "dark" -> true
            "light" -> false
            else -> systemDark
        }
    }

    fun isDarkForActive(context: Context, systemDark: Boolean): Boolean =
        isDarkFor(activeTheme, systemDark)

    /** 修改某个主题自己的显示模式；仅对该主题 colorMode=both 生效 */
    fun setDisplayModeFor(context: Context, theme: ThemePackage, mode: String) {
        if (theme.colorMode != THEME_COLOR_MODE_BOTH) return
        val normalized = when (mode) {
            "light", "dark", "system" -> mode
            else -> "system"
        }
        val app = context.applicationContext
        if ((allDisplayModes[theme.prefId] ?: "system") == normalized) {
            SettingMetrics.onThemeWriteDedup()
            return
        }
        allDisplayModes = allDisplayModes + (theme.prefId to normalized)
        writeBatch.putString(displayKey(theme.prefId), normalized)
        scheduleFlush(app)
        SettingMetrics.onThemeWriteQueued()
    }

    /** 经典布局页面的文字/强调色方案：theme=跟随当前主题，classic=保持内置经典配色 */
    val classicTextStyle: String
        get() {
            val pkg = activeTheme
            if (!pkg.isDeclarative) return "classic"
            val def = pkg.effectiveSettings().firstOrNull { it.binding == BINDING_CLASSIC_TEXT_STYLE }
            if (def != null) return settingValues[def.key] ?: def.defaultValue
            return pkg.fixedBindings[BINDING_CLASSIC_TEXT_STYLE] ?: "classic"
        }

    /** 全部主题（内置 + 已导入）的设置项取值缓存，供各自主题设置页读取并触发重组 */
    private var allSettingValues by mutableStateOf<Map<String, String>>(emptyMap())

    /** 全部主题的字体百分比缓存 */
    private var allFontPercents by mutableStateOf<Map<String, Int>>(emptyMap())

    /** 全部主题的 UI 缩放百分比缓存 */
    private var allUiPercents by mutableStateOf<Map<String, Int>>(emptyMap())

    val fontScale: Float
        get() = fontPercent / 100f

    val uiScale: Float
        get() = uiPercent / 100f

    fun ensureLoaded(context: Context) {
        val app = context.applicationContext
        val sp = prefs(app)
        if (!loaded) {
            LiquidGlass.ensureLoaded(app)
            migrateBuiltInSettingsIfNeeded(sp)
            migrateThemeConfigVersion(sp)
            val stored = sp.getString(KEY_ACTIVE_ID, null)
            themeId = stored?.takeIf { it.isNotBlank() } ?: DefaultBuiltInTheme.prefId
            loaded = true
        }
        refreshInstalledInternal(app)
        val signature = themeSignature()
        if (prefsCache.shouldReload(signature)) {
            if (prefsCache.shouldClean(signature)) {
                cleanupOrphanThemeSettings(app)
            } else {
                SettingMetrics.onThemeCleanupSkipped()
            }
            reloadAllThemeValues(app)
            prefsCache.markReloaded(signature)
            SettingMetrics.onThemeReload()
        } else {
            // 普通页面跳转反复进入：主题集合与已加载值都没变，跳过全量清理与重读
            SettingMetrics.onThemeReloadSkipped()
        }
        val resolved = resolve(themeId)
        if (resolved.prefId != themeId) {
            themeId = resolved.prefId
            sp.edit().putString(KEY_ACTIVE_ID, themeId).apply()
        }
        applyActive(app, resolved)
    }

    /** 导入/删除主题后刷新已安装列表，并在当前主题失效时回退默认内置主题 */
    fun refreshInstalled(context: Context) {
        val app = context.applicationContext
        refreshInstalledInternal(app)
        cleanupOrphanThemeSettings(app)
        reloadAllThemeValues(app)
        prefsCache.markReloaded(themeSignature())
        val resolved = resolve(themeId)
        if (resolved.prefId != themeId) {
            themeId = resolved.prefId
            prefs(app).edit().putString(KEY_ACTIVE_ID, themeId).apply()
        }
        applyActive(app, resolved)
    }

    /**
     * 切换当前主题。返回 false 表示应用过程抛异常，此时内存状态与持久化 id 都回滚到切换前，
     * 并把旧主题重新应用一遍，避免出现「选中了新主题但界面还是旧的」或一半绑定的中间态。
     * 主题集合签名没变时不再重读全部主题配置，切换只更新当前主题与其绑定。
     */
    fun setThemeId(context: Context, prefId: String): Boolean {
        val app = context.applicationContext
        val previousId = themeId
        val previousTheme = activeTheme
        val previousFont = fontPercent
        val previousUi = uiPercent
        val previousSettings = settingValues
        var resolved = resolve(prefId)
        if (resolved.prefId == DefaultBuiltInTheme.prefId && prefId != DefaultBuiltInTheme.prefId) {
            // 目标不在内存列表里：可能刚在别处导入，或已被删除；再扫一次磁盘确认
            refreshInstalledInternal(app)
            resolved = resolve(prefId)
        }
        val signature = themeSignature()
        if (prefsCache.shouldReload(signature)) {
            if (prefsCache.shouldClean(signature)) {
                cleanupOrphanThemeSettings(app)
            } else {
                SettingMetrics.onThemeCleanupSkipped()
            }
            reloadAllThemeValues(app)
            prefsCache.markReloaded(signature)
        } else {
            SettingMetrics.onThemeReloadSkipped()
        }
        return try {
            themeId = resolved.prefId
            prefs(app).edit().putString(KEY_ACTIVE_ID, themeId).apply()
            applyActive(app, resolved)
            true
        } catch (t: Throwable) {
            themeId = previousId
            activeTheme = previousTheme
            fontPercent = previousFont
            uiPercent = previousUi
            settingValues = previousSettings
            runCatching { prefs(app).edit().putString(KEY_ACTIVE_ID, previousId).apply() }
            runCatching { applyActive(app, previousTheme) }
            Log.err("ThemePrefs", "切换主题失败：${t.message ?: t.javaClass.simpleName}")
            false
        }
    }

    /** 经典布局页面跟随主题时的文字/强调色 */
    data class HostTint(
        val background: Color,
        val surface: Color,
        val primary: Color,
        val onPrimary: Color,
        val secondary: Color,
        val textPrimary: Color,
        val textSecondary: Color,
        val textMuted: Color,
        val outline: Color
    )

    fun hostTint(dark: Boolean): HostTint? {
        val pkg = activeTheme
        if (!pkg.isDeclarative) return null
        val palette = resolveThemePalette(pkg.tokens, dark)
        return HostTint(
            background = palette.background,
            surface = palette.surface,
            primary = palette.selectedGreen,
            onPrimary = if (dark) palette.background else Color.White,
            secondary = palette.textMuted,
            textPrimary = palette.textPrimary,
            textSecondary = palette.textSecondary,
            textMuted = palette.textMuted,
            outline = palette.outline
        )
    }

    /** 仅替换首页：开启后日志/配置/设置等沿用经典主题及其自己的设置 */
    val replaceHomeOnly: Boolean
        get() {
            val pkg = activeTheme
            if (!pkg.isDeclarative) return false
            val def = pkg.effectiveSettings().firstOrNull { it.binding == BINDING_REPLACE_HOME_ONLY }
            if (def != null) return (settingValues[def.key] ?: def.defaultValue) == "true"
            return pkg.fixedBindings[BINDING_REPLACE_HOME_ONLY] == "true"
        }

    /**
     * 当前生效的页面背景色。
     * 只有内置主题声明了这项设置；导入主题一律「无」，保持主题包自带的背景与配色。
     * 「仅替换首页」时取内置经典主题的值，与底栏/取色等绑定的来源保持一致。
     */
    val backdropStyle: BackdropStyle
        get() {
            val source = if (replaceHomeOnly) BuiltInClassicTheme else activeTheme
            if (source.isDeclarative) return BackdropStyle.NONE
            val def = source.effectiveSettings().firstOrNull { it.binding == BINDING_BACKDROP_STYLE }
                ?: return BackdropStyle.NONE
            val current = if (source.prefId == activeTheme.prefId) settingValues[def.key] else null
            return BackdropStyle.fromValue(current ?: settingValueFor(source, def.key))
        }

    fun logCategoryDropdown(defaultValue: Boolean): Boolean {
        val pkg = activeTheme
        if (!pkg.isDeclarative) return defaultValue
        val def = pkg.effectiveSettings().firstOrNull { it.binding == BINDING_LOG_CATEGORY_STYLE }
        val value = if (def != null) (settingValues[def.key] ?: def.defaultValue)
        else pkg.fixedBindings[BINDING_LOG_CATEGORY_STYLE] ?: return defaultValue
        return value != "tabs"
    }

    fun hostStyle(dark: Boolean): HostThemeStyle? {
        val pkg = activeTheme
        if (!pkg.isDeclarative || replaceHomeOnly || classicTextStyle != "theme") return null
        // 原生布局主题的 background 图片是整页设计稿截图（含插画与示例文字），
        // 直接铺到经典子页/设置页背景上会和真实内容重叠；经典页面只用主题配色底色。
        val nativeLayout = io.github.daqinshihuang.sesame.ui.theme.layouts.resolveNativeLayout(pkg) != null
        return HostThemeStyle(
            palette = resolveThemePalette(pkg.tokens, dark),
            dark = dark,
            tokens = pkg.tokens,
            backgroundPath = if (nativeLayout) null else pkg.backgroundFile(dark)?.absolutePath
        )
    }

    /** 读取某个主题自己的设置项值（当前值或主题包默认值） */
    fun settingValueFor(theme: ThemePackage, key: String): String {
        val def = theme.effectiveSettings().firstOrNull { it.key == key } ?: return ""
        return allSettingValues[valueKey(theme.prefId, key)] ?: normalizeValue(def, def.defaultValue)
    }

    /** 读取某个主题自己的字体百分比 */
    fun fontPercentFor(theme: ThemePackage, section: String? = null): Int {
        val fallback = if (section == null) theme.defaultFontPercent else THEME_FONT_PERCENT_DEFAULT
        return (allFontPercents[fontValueKey(theme.prefId, section)] ?: fallback)
            .coerceIn(THEME_FONT_PERCENT_MIN, THEME_FONT_PERCENT_MAX)
    }

    fun sectionFontScale(section: String): Float =
        (fontPercent.coerceIn(THEME_FONT_PERCENT_MIN, THEME_FONT_PERCENT_MAX) / 100f) *
            (fontPercentFor(activeTheme, section) / 100f)

    /** 读取某个主题自己的整体 UI 缩放百分比 */
    fun uiPercentFor(theme: ThemePackage): Int =
        (allUiPercents[theme.prefId] ?: theme.defaultUiPercent)
            .coerceIn(THEME_UI_PERCENT_MIN, THEME_UI_PERCENT_MAX)

    /** 修改某个主题自己的设置项；仅当该主题正在启用时立即应用到界面 */
    fun setSettingFor(context: Context, theme: ThemePackage, key: String, value: String) {
        val app = context.applicationContext
        val def = theme.effectiveSettings().firstOrNull { it.key == key } ?: return
        val normalized = normalizeValue(def, value)
        val cacheKey = valueKey(theme.prefId, key)
        if (allSettingValues[cacheKey] == normalized) {
            SettingMetrics.onThemeWriteDedup()
            return
        }
        allSettingValues = allSettingValues + (cacheKey to normalized)
        writeBatch.putString(settingKey(theme.prefId, key), normalized)
        scheduleFlush(app)
        SettingMetrics.onThemeWriteQueued()
        if (activeTheme.prefId == theme.prefId) {
            settingValues = settingValues + (key to normalized)
            applyBindingsToApp(app)
        } else if (replaceHomeOnly && theme.prefId == THEME_ID_CLASSIC) {
            applyBindingsToApp(app)
        }
    }

    /** 修改某个主题自己的字体百分比；仅当该主题正在启用时立即应用到界面 */
    fun setFontPercentFor(context: Context, theme: ThemePackage, percent: Int, section: String? = null) {
        val app = context.applicationContext
        val clamped = percent.coerceIn(THEME_FONT_PERCENT_MIN, THEME_FONT_PERCENT_MAX)
        val cacheKey = fontValueKey(theme.prefId, section)
        if (allFontPercents[cacheKey] == clamped) {
            SettingMetrics.onThemeWriteDedup()
            return
        }
        allFontPercents = allFontPercents + (cacheKey to clamped)
        writeBatch.putInt(fontKey(theme.prefId, section), clamped)
        scheduleFlush(app)
        SettingMetrics.onThemeWriteQueued()
        if (activeTheme.prefId == theme.prefId && section == null) fontPercent = clamped
    }

    /** 修改某个主题自己的整体 UI 缩放百分比；仅当该主题正在启用时立即应用到界面 */
    fun setUiPercentFor(context: Context, theme: ThemePackage, percent: Int) {
        val app = context.applicationContext
        val clamped = percent.coerceIn(THEME_UI_PERCENT_MIN, THEME_UI_PERCENT_MAX)
        if (allUiPercents[theme.prefId] == clamped) {
            SettingMetrics.onThemeWriteDedup()
            return
        }
        allUiPercents = allUiPercents + (theme.prefId to clamped)
        writeBatch.putInt(uiKey(theme.prefId), clamped)
        scheduleFlush(app)
        SettingMetrics.onThemeWriteQueued()
        if (activeTheme.prefId == theme.prefId) uiPercent = clamped
    }

    /** 外观页全局开关对应的绑定来源：仅替换首页时用内置经典主题自己的设置 */
    private fun bindingSource(): ThemePackage = if (replaceHomeOnly) BuiltInClassicTheme else activeTheme

    /** 外观页开关是否由当前主题声明（声明后改动写入主题设置，而不是只改全局状态） */
    fun isGlobalBindingThemeManaged(binding: String): Boolean =
        bindingSource().effectiveSettings().any { it.binding == binding }

    /** 外观页开关是否被当前主题固定（如经典主题固定关闭液态玻璃） */
    fun isGlobalBindingLocked(binding: String): Boolean {
        val source = bindingSource()
        return AppearanceBindingPolicy.isLocked(
            source.effectiveSettings().any { it.binding == binding },
            source.fixedBindings.containsKey(binding)
        )
    }

    /** 当前主题固定绑定的取值，供外观页提示文案使用；未固定返回 null */
    fun globalBindingFixedValue(binding: String): String? = bindingSource().fixedBindings[binding]

    /**
     * 外观页改动同步写回主题设置：主题声明了该绑定就写它自己的设置并立即应用，返回 true；
     * 未声明则返回 false，由调用方直接改 LiquidGlass 全局状态。
     */
    fun applyGlobalBinding(context: Context, binding: String, value: String): Boolean {
        val app = context.applicationContext
        val source = bindingSource()
        val def = source.effectiveSettings().firstOrNull { it.binding == binding } ?: return false
        return try {
            setSettingFor(app, source, def.key, value)
            true
        } catch (t: Throwable) {
            Log.err("ThemePrefs", "应用外观绑定失败（$binding）：${t.message ?: t.javaClass.simpleName}")
            false
        }
    }

    /** 把某个主题自己的字体与设置项清空，恢复主题包/内置定义的默认值 */
    fun resetThemeSettings(context: Context, theme: ThemePackage) {
        val app = context.applicationContext
        // 先把未提交的合并写盘刷掉，避免稍后延迟批次把刚重置掉的 key 又写回来
        flushPendingWrites()
        val editor = prefs(app).edit()
        for (def in theme.effectiveSettings()) {
            editor.remove(settingKey(theme.prefId, def.key))
        }
        editor.remove(fontKey(theme.prefId, null))
        for (section in FONT_SECTIONS) editor.remove(fontKey(theme.prefId, section))
        editor.remove(uiKey(theme.prefId))
        if (theme.colorMode == THEME_COLOR_MODE_BOTH) editor.remove(displayKey(theme.prefId))
        editor.apply()
        reloadAllThemeValues(app)
        prefsCache.markReloaded(themeSignature())
        if (ThemeResetPolicy.shouldApplyActive(activeTheme.prefId, theme.prefId)) {
            applyActive(app, theme)
        } else if (ThemeResetPolicy.shouldReapplyBindings(activeTheme.prefId, theme.prefId, replaceHomeOnly, THEME_ID_CLASSIC)) {
            // 仅替换首页时经典主题为主界面提供底栏/取色/玻璃绑定，重置后必须重新套用
            applyBindingsToApp(app)
        }
    }

    private fun applyActive(context: Context, pkg: ThemePackage) {
        activeTheme = pkg
        val defs = pkg.effectiveSettings()
        settingValues = defs.associate { def -> def.key to settingValueFor(pkg, def.key) }
        fontPercent = fontPercentFor(pkg)
        uiPercent = uiPercentFor(pkg)
        applyBindingsToApp(context)
    }

    /**
     * 只应用当前主题**显式声明**的设置项：
     * - 主题未声明底栏/动态取色：保持当前应用状态不变（“不影响悬浮底栏”）；
     * - 主题未声明液态玻璃档位：默认按经典风格关闭玻璃；声明了则用该主题自己的档位/强度。
     */
    private fun applyBindingsToApp(context: Context) {
        // 仅替换首页开启时，液态玻璃/底栏/取色按内置经典主题自己的设置生效
        val source = if (replaceHomeOnly) BuiltInClassicTheme else activeTheme
        val declared = source.effectiveSettings().associateBy { it.binding }
        fun valueOf(binding: String): String? {
            val def = declared[binding]
            if (def != null) {
                return if (source.prefId == activeTheme.prefId) {
                    settingValues[def.key] ?: settingValueFor(source, def.key)
                } else {
                    settingValueFor(source, def.key)
                }
            }
            return source.fixedBindings[binding]
        }
        fun applySafely(binding: String, action: () -> Unit) {
            try {
                action()
            } catch (t: Throwable) {
                Log.err("ThemePrefs", "应用主题绑定失败（$binding）：${t.message ?: t.javaClass.simpleName}")
            }
        }
        // 主题声明了底栏/取色才应用；未声明的导入主题不影响系统当前底栏与取色状态
        // 只写与当前生效值不同的项：基线每次页面 onCreate 都会 4 次 edit().apply() 全量写盘
        // 四个绑定各自隔离：某一项失败（如宿主设置页缺权限）不能阻断其余三项生效
        applySafely(BINDING_FLOATING_NAV) {
            valueOf(BINDING_FLOATING_NAV)?.toBooleanStrictOrNull()?.let {
                if (LiquidGlass.floatingNavEnabled == it) SettingMetrics.onBindingWriteSkipped()
                else LiquidGlass.setFloatingNavEnabled(context, it)
            }
        }
        applySafely(BINDING_MONET) {
            valueOf(BINDING_MONET)?.toBooleanStrictOrNull()?.let {
                if (LiquidGlass.monetEnabled == it) SettingMetrics.onBindingWriteSkipped()
                else LiquidGlass.setMonetEnabled(context, it)
            }
        }
        // 未声明液态玻璃的主题按“经典风格”处理（关闭玻璃），需要玻璃由液态玻璃主题或主题包显式声明
        applySafely(BINDING_GLASS_LEVEL) {
            val glassLevel = valueOf(BINDING_GLASS_LEVEL)?.let { glassLevelFromValue(it) } ?: GlassLevel.OFF
            if (LiquidGlass.level == glassLevel) SettingMetrics.onBindingWriteSkipped()
            else LiquidGlass.setLevel(context, glassLevel)
        }
        applySafely(BINDING_GLASS_REFRACTION) {
            val refraction = valueOf(BINDING_GLASS_REFRACTION)?.let { glassRefractionFromValue(it) }
                ?: GlassRefraction.MEDIUM
            if (LiquidGlass.refraction == refraction) SettingMetrics.onBindingWriteSkipped()
            else LiquidGlass.setRefraction(context, refraction)
        }
    }

    /** 主题配置结构版本：后续字段升级/迁移在此集中处理 */
    private fun migrateThemeConfigVersion(sp: SharedPreferences) {
        val version = sp.getInt(KEY_CONFIG_VERSION, 1)
        if (version < CONFIG_VERSION) {
            sp.edit().putInt(KEY_CONFIG_VERSION, CONFIG_VERSION).apply()
        }
    }

    /** 删除主题时清理它的全部独立配置（设置项、全局字体、分界面字体） */
    fun clearThemeSettings(context: Context, prefId: String) {
        val app = context.applicationContext
        removeThemeSettingsKeys(app, prefId)
        cleanupOrphanThemeSettings(app)
        reloadAllThemeValues(app)
        prefsCache.markReloaded(themeSignature())
    }

    /**
     * 删除主题后的单次刷新：清配置 → 重扫已安装列表 → 裁孤儿 key → 重读全部主题值 →
     * 当前主题失效则回退默认并重新应用绑定。
     * 不再分两步调用：基线 clearThemeSettings 执行时 installedThemes 还含已删除主题，
     * 随后 refreshInstalled 又全量重载一次，既重复扫描也暴露「配置已清但列表未刷新」的中间态。
     */
    fun onThemeDeleted(context: Context, prefId: String) {
        val app = context.applicationContext
        removeThemeSettingsKeys(app, prefId)
        refreshInstalledInternal(app)
        cleanupOrphanThemeSettings(app)
        reloadAllThemeValues(app)
        prefsCache.markReloaded(themeSignature())
        val resolved = resolve(themeId)
        if (resolved.prefId != themeId) {
            themeId = resolved.prefId
            prefs(app).edit().putString(KEY_ACTIVE_ID, themeId).apply()
        }
        applyActive(app, resolved)
    }

    /** 把某个主题的配置键从 sesame_theme_state 移除（先刷掉延迟批次，避免稍后又写回来） */
    private fun removeThemeSettingsKeys(app: Context, prefId: String) {
        flushPendingWrites()
        val sp = prefs(app)
        val editor = sp.edit()
        for (key in sp.all.keys) {
            if (key.startsWith("$KEY_SETTING_PREFIX$prefId|") ||
                key == fontKey(prefId, null) ||
                key.startsWith("$KEY_FONT_PREFIX$prefId:") ||
                key == "$KEY_UI_PREFIX$prefId" ||
                key == displayKey(prefId)
            ) {
                editor.remove(key)
            }
        }
        editor.apply()
    }

    /** 清理已卸载/已删除导入主题残留的孤儿配置，避免同 id 再次导入继承旧配置 */
    private fun cleanupOrphanThemeSettings(context: Context) {
        val themes = BuiltInThemes + installedThemes
        val valid = themes.map { it.prefId }.toSet()
        // 覆盖导入后旧主题已不再声明的设置键也要清掉，否则同 id 新主题会继承旧值
        val declared = themes.associate { pkg -> pkg.prefId to pkg.effectiveSettings().map { def -> def.key }.toSet() }
        val sp = prefs(context)
        val editor = sp.edit()
        var changed = false
        for (key in sp.all.keys.toList()) {
            var prefId: String? = null
            if (key.startsWith(KEY_SETTING_PREFIX)) {
                val rest = key.removePrefix(KEY_SETTING_PREFIX)
                val idx = rest.lastIndexOf('|')
                if (idx > 0) prefId = rest.substring(0, idx)
            } else if (key.startsWith(KEY_FONT_PREFIX)) {
                var rest = key.removePrefix(KEY_FONT_PREFIX)
                for (sec in FONT_SECTIONS) {
                    if (rest.endsWith(":$sec")) { rest = rest.removeSuffix(":$sec"); break }
                }
                prefId = rest
            } else if (key.startsWith(KEY_UI_PREFIX)) {
                prefId = key.removePrefix(KEY_UI_PREFIX)
            } else if (key.startsWith(KEY_DISPLAY_PREFIX)) {
                prefId = key.removePrefix(KEY_DISPLAY_PREFIX)
            }
            if (prefId == null) continue
            val shouldRemove = if (prefId !in valid) {
                true
            } else if (key.startsWith(KEY_SETTING_PREFIX)) {
                ThemeKeyPolicy.shouldPruneUndeclared(key, prefId, declared[prefId])
            } else {
                false
            }
            if (shouldRemove) {
                editor.remove(key)
                changed = true
            }
        }
        if (changed) editor.apply()
    }

    private fun migrateBuiltInSettingsIfNeeded(sp: SharedPreferences) {
        if (sp.getBoolean(KEY_BUILTIN_MIGRATED, false)) return
        val oldLevel = LiquidGlass.level
        val oldRefraction = LiquidGlass.refraction
        val oldNav = LiquidGlass.floatingNavEnabled
        val oldMonet = LiquidGlass.monetEnabled
        val editor = sp.edit()
        // 内置经典主题：默认关闭悬浮底栏，承接旧版动态取色偏好，液态玻璃关闭
        editor.putString(settingKey(THEME_ID_CLASSIC, "floatingNav"), "false")
        editor.putString(settingKey(THEME_ID_CLASSIC, "monet"), oldMonet.toString())
        // 内置液态玻璃主题：完整承接旧版液态玻璃档位/强度与底栏/取色
        editor.putString(settingKey(THEME_ID_LIQUID_GLASS, "floatingNav"), oldNav.toString())
        editor.putString(settingKey(THEME_ID_LIQUID_GLASS, "monet"), oldMonet.toString())
        editor.putString(
            settingKey(THEME_ID_LIQUID_GLASS, "glassLevel"),
            when (oldLevel) {
                GlassLevel.STANDARD -> "standard"
                GlassLevel.ENHANCED -> "enhanced"
                GlassLevel.OFF -> "enhanced"
            }
        )
        editor.putString(
            settingKey(THEME_ID_LIQUID_GLASS, "glassRefraction"),
            glassRefractionValue(oldRefraction)
        )
        if (sp.getString(KEY_ACTIVE_ID, null).isNullOrBlank()) {
            editor.putString(
                KEY_ACTIVE_ID,
                if (oldLevel == GlassLevel.OFF) THEME_ID_CLASSIC else THEME_ID_LIQUID_GLASS
            )
        }
        editor.putBoolean(KEY_BUILTIN_MIGRATED, true).apply()
    }

    private fun refreshInstalledInternal(context: Context) {
        val list = try {
            ThemeStore.listInstalled(context)
        } catch (t: Throwable) {
            emptyList()
        }
        if (list != installedThemes) installedThemes = list
    }

    private fun reloadAllThemeValues(context: Context) {
        val sp = prefs(context)
        val values = HashMap<String, String>()
        val fonts = HashMap<String, Int>()
        val uis = HashMap<String, Int>()
        val modes = HashMap<String, String>()
        for (theme in BuiltInThemes + installedThemes) {
            for (def in theme.effectiveSettings()) {
                val stored = sp.getString(settingKey(theme.prefId, def.key), null)
                values[valueKey(theme.prefId, def.key)] = normalizeValue(def, stored ?: def.defaultValue)
            }
            val storedFont = sp.getInt(fontKey(theme.prefId, null), theme.defaultFontPercent)
            fonts[fontValueKey(theme.prefId, null)] = storedFont.coerceIn(THEME_FONT_PERCENT_MIN, THEME_FONT_PERCENT_MAX)
            for (section in FONT_SECTIONS) {
                val f = sp.getInt(fontKey(theme.prefId, section), THEME_FONT_PERCENT_DEFAULT)
                fonts[fontValueKey(theme.prefId, section)] = f.coerceIn(THEME_FONT_PERCENT_MIN, THEME_FONT_PERCENT_MAX)
            }
            val storedUi = sp.getInt(uiKey(theme.prefId), theme.defaultUiPercent)
            uis[theme.prefId] = storedUi.coerceIn(THEME_UI_PERCENT_MIN, THEME_UI_PERCENT_MAX)
            val storedMode = sp.getString(displayKey(theme.prefId), "system")
            modes[theme.prefId] = storedMode?.takeIf { it == "system" || it == "light" || it == "dark" } ?: "system"
        }
        allSettingValues = values
        allFontPercents = fonts
        allUiPercents = uis
        allDisplayModes = modes
    }

    private fun resolve(prefId: String): ThemePackage {
        BuiltInThemes.firstOrNull { it.prefId == prefId }?.let { return it }
        if (prefId.startsWith(THEME_ID_PREFIX_IMPORTED)) {
            val id = prefId.removePrefix(THEME_ID_PREFIX_IMPORTED)
            installedThemes.firstOrNull { it.id == id }?.let { return it }
        }
        return DefaultBuiltInTheme
    }

    private fun normalizeValue(def: ThemeSettingDefinition, raw: String): String = when (def.type) {
        ThemeSettingType.BOOLEAN -> when (raw.trim().lowercase()) {
            "true" -> "true"
            "false" -> "false"
            else -> def.defaultValue
        }
        ThemeSettingType.CHOICE -> if (def.options.any { it.value == raw }) raw else def.defaultValue
    }

    private fun glassLevelFromValue(value: String): GlassLevel? = when (value) {
        "off" -> GlassLevel.OFF
        "standard" -> GlassLevel.STANDARD
        "enhanced" -> GlassLevel.ENHANCED
        else -> null
    }

    private fun glassRefractionValue(refraction: GlassRefraction): String = when (refraction) {
        GlassRefraction.WEAK -> "weak"
        GlassRefraction.MEDIUM -> "medium"
        GlassRefraction.STRONG -> "strong"
    }

    private fun glassRefractionFromValue(value: String): GlassRefraction? = when (value) {
        "weak" -> GlassRefraction.WEAK
        "medium" -> GlassRefraction.MEDIUM
        "strong" -> GlassRefraction.STRONG
        else -> null
    }

    private fun valueKey(prefId: String, key: String): String = "$prefId|$key"

    private fun settingKey(prefId: String, key: String): String = "$KEY_SETTING_PREFIX$prefId|$key"

    private fun fontKey(prefId: String, section: String? = null): String =
        if (section == null) "$KEY_FONT_PREFIX$prefId" else "$KEY_FONT_PREFIX$prefId:$section"

    private fun fontValueKey(prefId: String, section: String? = null): String =
        "$prefId|font|${section ?: ""}"

    private fun uiKey(prefId: String): String = "$KEY_UI_PREFIX$prefId"

    private fun displayKey(prefId: String): String = "$KEY_DISPLAY_PREFIX$prefId"

    /** 内置主题 + 已安装主题的稳定签名：只有主题集合变化才需要重读全部主题设置值。 */
    private fun themeSignature(): String =
        (BuiltInThemes + installedThemes).joinToString("|") { it.prefId }

    /** 把写盘请求合并到 120ms 后的一次 apply；滑块连续拖动只落盘最后一个整数值。 */
    private fun scheduleFlush(context: Context) {
        pendingApp = context.applicationContext
        if (flushScheduled) return
        flushScheduled = true
        Handler(Looper.getMainLooper()).postDelayed(flushRunnable, FLUSH_DELAY_MS)
    }

    /**
     * 立即落盘尚未提交的合并写入。
     * <p>页面退到后台就调一次：批次延迟只有 120ms，但用户改完立刻锁屏/杀进程时，
     * 定时任务可能永远不执行，改动就丢了。
     */
    fun flushPending(context: Context) {
        pendingApp = context.applicationContext
        flushScheduled = false
        Handler(Looper.getMainLooper()).removeCallbacks(flushRunnable)
        flushPendingWrites()
    }

    private fun flushPendingWrites() {
        if (writeBatch.isEmpty()) return
        val app = pendingApp ?: return
        val batch = writeBatch.drain()
        val editor = prefs(app).edit()
        for ((key, value) in batch) {
            when (value) {
                null -> editor.remove(key)
                is Int -> editor.putInt(key, value)
                else -> editor.putString(key, value.toString())
            }
        }
        editor.apply()
        SettingMetrics.onThemeWriteFlushed(batch.size)
    }

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}
