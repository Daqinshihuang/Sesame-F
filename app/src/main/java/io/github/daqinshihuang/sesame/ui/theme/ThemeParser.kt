package io.github.daqinshihuang.sesame.ui.theme

import androidx.compose.ui.graphics.Color
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.ArrayNode
import com.fasterxml.jackson.databind.node.ObjectNode
import io.github.daqinshihuang.sesame.ui.settings.ThemePackagePolicy
import java.util.Locale

/** 主题包解析/校验失败时抛出，message 直接展示给用户 */
class ThemeImportException(message: String) : Exception(message)

/**
 * 声明式主题包 theme.json（schema 2）的解析、校验与序列化。
 * 主题 = 设计 token + 页面 UI 树（pages）+ 自己的设置项；不执行代码、不依赖 Miuix 组件。
 */
object ThemeParser {
    private const val MAX_JSON_CHARS = 512 * 1024
    private const val MAX_NAME_LENGTH = 60
    private const val MAX_AUTHOR_LENGTH = 60
    private const val MAX_VERSION_LENGTH = 24
    private const val MAX_DESCRIPTION_LENGTH = 200
    private const val MAX_SETTINGS = 12
    private const val MAX_TREE_DEPTH = 16
    private const val MAX_TREE_NODES = 600

    private val ID_REGEX = Regex("^[A-Za-z0-9][A-Za-z0-9._-]*$")
    private val SETTING_KEY_REGEX = Regex("^[A-Za-z][A-Za-z0-9_]*$")
    private val COLOR_KEY_REGEX = Regex("^[A-Za-z][A-Za-z0-9_]*$")
    private val PAGE_ID_REGEX = Regex("^[A-Za-z][A-Za-z0-9]*$")
    private val ENGINE_ID_REGEX = Regex("^[a-z][a-z0-9-]{0,31}$")
    private val ASSET_NAME_REGEX = Regex("^[A-Za-z0-9][A-Za-z0-9._-]*\\.(png|jpe?g|webp)$", RegexOption.IGNORE_CASE)

    private val BINDING_TYPES = mapOf(
        BINDING_FLOATING_NAV to ThemeSettingType.BOOLEAN,
        BINDING_MONET to ThemeSettingType.BOOLEAN,
        BINDING_GLASS_LEVEL to ThemeSettingType.CHOICE,
        BINDING_GLASS_REFRACTION to ThemeSettingType.CHOICE,
        BINDING_CLASSIC_TEXT_STYLE to ThemeSettingType.CHOICE,
        BINDING_REPLACE_HOME_ONLY to ThemeSettingType.BOOLEAN,
        BINDING_LOG_CATEGORY_STYLE to ThemeSettingType.CHOICE,
        BINDING_FLOATING_NAV_GLASS to ThemeSettingType.BOOLEAN
    )
    private val BINDING_VALUES = mapOf(
        BINDING_GLASS_LEVEL to setOf("off", "standard", "enhanced"),
        BINDING_GLASS_REFRACTION to setOf("weak", "medium", "strong"),
        BINDING_CLASSIC_TEXT_STYLE to setOf("theme", "classic"),
        BINDING_LOG_CATEGORY_STYLE to setOf("dropdown", "tabs")
    )
    private val BINDING_DEFAULT = mapOf(
        BINDING_FLOATING_NAV to "true",
        BINDING_MONET to "true",
        BINDING_GLASS_LEVEL to "enhanced",
        BINDING_GLASS_REFRACTION to "medium",
        BINDING_CLASSIC_TEXT_STYLE to "theme",
        BINDING_REPLACE_HOME_ONLY to "false",
        BINDING_LOG_CATEGORY_STYLE to "dropdown",
        BINDING_FLOATING_NAV_GLASS to "true"
    )

    /** 允许的声明式组件类型（容器类可带 children） */
    private val CONTAINER_WIDGETS = setOf("column", "row", "card")
    private val LEAF_WIDGETS = setOf(
        "text", "icon", "spacer", "divider", "button", "pill",
        "illustratedHeader", "statsOverview", "accountStatsCard", "shortcutGrid", "logsPage"
    )

    private val mapper = ObjectMapper()

    fun isSafeAssetName(name: String?): Boolean =
        name != null && name.length <= 80 && ASSET_NAME_REGEX.matches(name)

    fun parse(jsonText: String, currentAppVersion: String = ""): ThemePackage {
        if (jsonText.isBlank()) throw ThemeImportException("theme.json 为空")
        if (jsonText.length > MAX_JSON_CHARS) throw ThemeImportException("theme.json 过大（上限 512KB）")
        val root = try {
            mapper.readTree(jsonText.removePrefix("\uFEFF"))
        } catch (t: Throwable) {
            throw ThemeImportException("theme.json 不是合法 JSON：${t.message ?: "解析失败"}")
        }
        if (root == null || !root.isObject) throw ThemeImportException("theme.json 顶层必须是对象")

        val schemaNode = root.get("schema") ?: throw ThemeImportException("theme.json 缺少 schema")
        if (!schemaNode.isIntegralNumber) throw ThemeImportException("schema 必须是整数")
        val schema = schemaNode.asInt()
        if (schema > THEME_SCHEMA) {
            throw ThemeImportException("主题包版本过高（schema=$schema），请升级应用后再导入")
        }
        if (schema != THEME_SCHEMA) {
            throw ThemeImportException("不支持的 schema=$schema，请使用新版主题包格式（schema=$THEME_SCHEMA）")
        }

        val id = requireText(root, "id", "id", 40)
        if (!ID_REGEX.matches(id)) {
            throw ThemeImportException("id 只能包含字母、数字、点、下划线和短横线，且需以字母或数字开头")
        }
        if (isBuiltInThemeId(id)) {
            throw ThemeImportException("id「$id」是内置保留名，请换一个")
        }
        val name = requireText(root, "name", "name", MAX_NAME_LENGTH)
        val author = optionalText(root, "author", "author", MAX_AUTHOR_LENGTH).takeIf { it.isNotBlank() } ?: "未知作者"
        val version = optionalText(root, "version", "version", MAX_VERSION_LENGTH).takeIf { it.isNotBlank() } ?: "1.0"
        val description = optionalText(root, "description", "description", MAX_DESCRIPTION_LENGTH)
        val updateSummary = optionalText(root, "updateSummary", "updateSummary", 300).takeIf { it.isNotBlank() }
        val minAppVersion = optionalText(root, "minAppVersion", "minAppVersion", MAX_VERSION_LENGTH)
            .takeIf { it.isNotBlank() }
        if (minAppVersion != null && !ThemePackagePolicy.isValidVersion(minAppVersion)) {
            throw ThemeImportException("minAppVersion 版本号格式非法：$minAppVersion")
        }
        if (minAppVersion != null && currentAppVersion.isNotBlank() &&
            compareAppVersions(currentAppVersion, minAppVersion) < 0
        ) {
            throw ThemeImportException("主题需要应用版本 $minAppVersion 及以上（当前 $currentAppVersion）")
        }

        val backgroundNode = root.get("background")
        if (backgroundNode != null && !backgroundNode.isNull && !backgroundNode.isObject) {
            throw ThemeImportException("background 必须是对象")
        }
        val backgroundLight = optionalAssetName(backgroundNode, "light", "background.light")
        val backgroundDark = optionalAssetName(backgroundNode, "dark", "background.dark")
        val preview = optionalAssetName(root, "preview", "preview")

        val fontNode = root.get("fontPercent")
        val fontPercent = if (fontNode == null || fontNode.isNull) {
            THEME_FONT_PERCENT_DEFAULT
        } else {
            if (!fontNode.isIntegralNumber) throw ThemeImportException("fontPercent 必须是整数（百分比）")
            val percent = fontNode.asInt()
            if (percent < THEME_FONT_PERCENT_MIN || percent > THEME_FONT_PERCENT_MAX) {
                throw ThemeImportException("fontPercent 需在 ${THEME_FONT_PERCENT_MIN}–${THEME_FONT_PERCENT_MAX} 之间")
            }
            percent
        }

        val uiNode = root.get("uiPercent")
        val uiPercent = if (uiNode == null || uiNode.isNull) {
            THEME_UI_PERCENT_DEFAULT
        } else {
            if (!uiNode.isIntegralNumber) throw ThemeImportException("uiPercent 必须是整数（百分比）")
            val percent = uiNode.asInt()
            if (percent < THEME_UI_PERCENT_MIN || percent > THEME_UI_PERCENT_MAX) {
                throw ThemeImportException("uiPercent 需在 ${THEME_UI_PERCENT_MIN}–${THEME_UI_PERCENT_MAX} 之间")
            }
            percent
        }

        val fontSettingsStyleNode = root.get("fontSettingsStyle")
        val fontSettingsStyle = if (fontSettingsStyleNode == null || fontSettingsStyleNode.isNull) {
            FONT_SETTINGS_STYLE_COMBINED
        } else {
            if (!fontSettingsStyleNode.isTextual) throw ThemeImportException("fontSettingsStyle 必须是字符串")
            val style = fontSettingsStyleNode.asText().trim()
            if (style != FONT_SETTINGS_STYLE_EXPANDED && style != FONT_SETTINGS_STYLE_COMBINED) {
                throw ThemeImportException("fontSettingsStyle 只能是 expanded 或 combined")
            }
            style
        }

        val colorModeNode = root.get("colorMode")
        val colorMode = if (colorModeNode == null || colorModeNode.isNull) {
            THEME_COLOR_MODE_BOTH
        } else {
            if (!colorModeNode.isTextual) throw ThemeImportException("colorMode 必须是字符串")
            val value = colorModeNode.asText().trim().lowercase(Locale.ROOT)
            if (value != THEME_COLOR_MODE_BOTH && value != THEME_COLOR_MODE_LIGHT && value != THEME_COLOR_MODE_DARK) {
                throw ThemeImportException("colorMode 只能是 both / light / dark")
            }
            value
        }

        val engineNode = root.get("engine")
        val explicitEngine = if (engineNode == null || engineNode.isNull) null else {
            if (!engineNode.isTextual) throw ThemeImportException("engine 必须是字符串")
            val value = engineNode.asText().trim()
            if (!ENGINE_ID_REGEX.matches(value)) throw ThemeImportException("engine 引擎 id 非法：$value")
            value
        }

        val tokens = parseTokens(root.get("tokens"))
        val settings = parseSettings(root.get("settings"))
        val fixedBindings = parseFixedBindings(root.get("fixedBindings"), settings)
        val pagesNode = root.get("pages") ?: throw ThemeImportException("theme.json 缺少 pages（声明式 UI 页面）")
        if (!pagesNode.isObject || pagesNode.size() == 0) {
            throw ThemeImportException("pages 必须是非空对象（至少定义一个页面，如 home）")
        }
        val budget = intArrayOf(0)
        val pages = LinkedHashMap<String, ThemeNode>()
        val fields = pagesNode.fields()
        while (fields.hasNext()) {
            val entry = fields.next()
            val pageId = entry.key
            if (!PAGE_ID_REGEX.matches(pageId)) {
                throw ThemeImportException("页面 id「$pageId」只能包含字母和数字，且以字母开头")
            }
            pages[pageId] = parseNode(entry.value, "pages.$pageId", 0, budget)
        }

        val legacyNative = ThemeRenderEngines.isLegacyLayout(pages["home"]?.str("sesameLayout"))
        val renderEngine = explicitEngine
            ?: if (legacyNative) ThemeRenderEngines.COMPAT_HOME else ThemeRenderEngines.DECLARATIVE
        if (!ThemeRenderEngines.isSupported(renderEngine)) {
            throw ThemeImportException("主题声明的渲染引擎「$renderEngine」当前应用不支持，请升级应用后再导入")
        }

        val navNode = root.get("nav")
        val hideOn = LinkedHashSet<String>()
        if (navNode != null && !navNode.isNull) {
            if (!navNode.isObject) throw ThemeImportException("nav 必须是对象")
            val hideNode = navNode.get("hideOn")
            if (hideNode != null && !hideNode.isNull) {
                if (!hideNode.isArray) throw ThemeImportException("nav.hideOn 必须是数组")
                for (item in hideNode) {
                    if (!item.isTextual) throw ThemeImportException("nav.hideOn 每项必须是字符串")
                    val pageId = item.asText().trim()
                    if (!PAGE_ID_REGEX.matches(pageId)) throw ThemeImportException("nav.hideOn 页面 id 非法：$pageId")
                    if (pageId in pages) hideOn.add(pageId)
                }
            }
        }

        return ThemePackage(
            schema = schema,
            id = id,
            name = name,
            author = author,
            version = version,
            description = description,
            updateSummary = updateSummary,
            minAppVersion = minAppVersion,
            backgroundLight = backgroundLight,
            backgroundDark = backgroundDark,
            preview = preview,
            tokens = tokens,
            pages = pages,
            navHideOn = hideOn,
            settings = settings,
            defaultFontPercent = fontPercent,
            defaultUiPercent = uiPercent,
            fontSettingsStyle = fontSettingsStyle,
            colorMode = colorMode,
            renderEngine = renderEngine,
            fixedBindings = fixedBindings,
            builtIn = false
        )
    }

    private fun parseTokens(node: JsonNode?): ThemeTokens {
        val base = ThemeTokens()
        if (node == null || node.isNull) return base
        if (!node.isObject) throw ThemeImportException("tokens 必须是对象")
        val colorsNode = node.get("colors")
        if (colorsNode != null && !colorsNode.isNull && !colorsNode.isObject) {
            throw ThemeImportException("tokens.colors 必须是对象")
        }
        fun parseColorMap(sub: JsonNode?, prefix: String): Map<String, Color> {
            if (sub == null || sub.isNull) return emptyMap()
            if (!sub.isObject) throw ThemeImportException("$prefix 必须是对象")
            val result = LinkedHashMap<String, Color>()
            val it = sub.fields()
            while (it.hasNext()) {
                val e = it.next()
                if (!COLOR_KEY_REGEX.matches(e.key)) throw ThemeImportException("$prefix 颜色键非法：${e.key}")
                if (result.size >= 128) throw ThemeImportException("$prefix 颜色数量过多")
                if (!e.value.isTextual) throw ThemeImportException("$prefix.${e.key} 必须是颜色字符串")
                result[e.key] = parseThemeColor(e.value.asText(), "$prefix.${e.key}")
            }
            return result
        }
        val colorsLight = parseColorMap(colorsNode?.get("light"), "tokens.colors.light")
        val colorsDark = parseColorMap(colorsNode?.get("dark"), "tokens.colors.dark")
        fun num(key: String, default: Float, min: Float, max: Float): Float {
            val v = node.get(key) ?: return default
            if (v.isNull) return default
            if (!v.isNumber) throw ThemeImportException("tokens.$key 必须是数字")
            return v.asDouble().toFloat().coerceIn(min, max)
        }
        fun color(key: String): Color? {
            val v = node.get(key) ?: return null
            if (v.isNull) return null
            if (!v.isTextual) throw ThemeImportException("tokens.$key 必须是颜色字符串")
            return parseThemeColor(v.asText(), "tokens.$key")
        }
        val statusIcons = node.get("statusBarIcons")?.takeIf { !it.isNull }?.let { v ->
            if (!v.isTextual) throw ThemeImportException("tokens.statusBarIcons 必须是字符串")
            StatusBarIconMode.fromJson(v.asText())
                ?: throw ThemeImportException("tokens.statusBarIcons 只能是 light / dark / auto")
        } ?: base.statusBarIcons
        return ThemeTokens(
            colorsLight = colorsLight,
            colorsDark = colorsDark,
            cardRadiusDp = num("cardRadiusDp", base.cardRadiusDp, 0f, 40f),
            smallCardRadiusDp = num("smallCardRadiusDp", base.smallCardRadiusDp, 0f, 40f),
            dialogRadiusDp = num("dialogRadiusDp", base.dialogRadiusDp, 0f, 40f),
            cardShadow = color("cardShadow") ?: base.cardShadow,
            titleShadow = color("titleShadow") ?: base.titleShadow,
            darkScrimTop = color("darkScrimTop") ?: base.darkScrimTop,
            darkScrimBottom = color("darkScrimBottom") ?: base.darkScrimBottom,
            statusBarIcons = statusIcons
        )
    }

    private fun parseNode(node: JsonNode, path: String, depth: Int, budget: IntArray): ThemeNode {
        if (depth > MAX_TREE_DEPTH) throw ThemeImportException("$path 组件嵌套层级过深（上限 $MAX_TREE_DEPTH）")
        budget[0]++
        if (budget[0] > MAX_TREE_NODES) throw ThemeImportException("主题页面组件数量过多（上限 $MAX_TREE_NODES）")
        if (!node.isObject) throw ThemeImportException("$path 必须是对象")
        val type = requireText(node, "type", "$path.type", 40)
        if (type !in CONTAINER_WIDGETS && type !in LEAF_WIDGETS) {
            throw ThemeImportException("$path.type 不支持的组件：$type（支持：${(CONTAINER_WIDGETS + LEAF_WIDGETS).joinToString(", ")}）")
        }
        val props = LinkedHashMap<String, Any?>()
        val fields = node.fields()
        while (fields.hasNext()) {
            val e = fields.next()
            if (e.key == "type" || e.key == "children") continue
            if (!ThemePackagePolicy.isPropsKeyAllowed(e.key)) {
                throw ThemeImportException("$path 属性名过长：${e.key}")
            }
            if (props.size >= ThemePackagePolicy.MAX_PROPS_KEYS) {
                throw ThemeImportException("$path 属性数量过多（上限 ${ThemePackagePolicy.MAX_PROPS_KEYS}）")
            }
            props[e.key] = toKotlinValue(e.value, "$path.${e.key}", 0)
        }
        val childrenNode = node.get("children")
        val children = ArrayList<ThemeNode>()
        if (childrenNode != null && !childrenNode.isNull) {
            if (type !in CONTAINER_WIDGETS) throw ThemeImportException("$path 类型 $type 不支持 children")
            if (!childrenNode.isArray) throw ThemeImportException("$path.children 必须是数组")
            var idx = 0
            for (child in childrenNode) {
                children.add(parseNode(child, "$path.children[$idx]", depth + 1, budget))
                idx++
            }
        }
        if (type in CONTAINER_WIDGETS && children.isEmpty()) {
            throw ThemeImportException("$path 容器缺少 children")
        }
        return ThemeNode(type = type, props = props, children = children)
    }

    private fun toKotlinValue(node: JsonNode?, path: String, depth: Int): Any? {
        if (node == null || node.isNull) return null
        if (!ThemePackagePolicy.isPropsDepthAllowed(depth)) {
            throw ThemeImportException("$path 属性值嵌套层级过深（上限 ${ThemePackagePolicy.MAX_PROPS_DEPTH}）")
        }
        return when {
            node.isTextual -> {
                val text = node.asText()
                if (!ThemePackagePolicy.isPropsStringAllowed(text)) {
                    throw ThemeImportException("$path 字符串过长（上限 ${ThemePackagePolicy.MAX_PROPS_STRING_LENGTH}）")
                }
                text
            }
            node.isBoolean -> node.asBoolean()
            node.isIntegralNumber -> node.asLong()
            node.isFloatingPointNumber -> node.asDouble()
            node.isArray -> {
                if (!ThemePackagePolicy.isPropsArrayAllowed(node.size())) {
                    throw ThemeImportException("$path 数组元素过多（上限 ${ThemePackagePolicy.MAX_PROPS_ARRAY_ITEMS}）")
                }
                val list = ArrayList<Any?>()
                for (item in node) list.add(toKotlinValue(item, path, depth + 1))
                list
            }
            node.isObject -> {
                if (!ThemePackagePolicy.isPropsCountAllowed(node.size())) {
                    throw ThemeImportException("$path 对象属性过多（上限 ${ThemePackagePolicy.MAX_PROPS_KEYS}）")
                }
                val map = LinkedHashMap<String, Any?>()
                val fields = node.fields()
                while (fields.hasNext()) {
                    val e = fields.next()
                    if (!ThemePackagePolicy.isPropsKeyAllowed(e.key)) {
                        throw ThemeImportException("$path.${e.key} 属性名过长")
                    }
                    map[e.key] = toKotlinValue(e.value, "$path.${e.key}", depth + 1)
                }
                map
            }
            else -> throw ThemeImportException("$path 包含不支持的 JSON 值")
        }
    }

    private fun parseFixedBindings(node: JsonNode?, settings: List<ThemeSettingDefinition>?): Map<String, String> {
        if (node == null || node.isNull) return emptyMap()
        if (!node.isObject) throw ThemeImportException("fixedBindings 必须是对象")
        val declaredBindings = settings.orEmpty().map { it.binding }.toSet()
        val result = LinkedHashMap<String, String>()
        val fields = node.fields()
        while (fields.hasNext()) {
            val (binding, valueNode) = fields.next()
            val expectedType = BINDING_TYPES[binding]
                ?: throw ThemeImportException("fixedBindings 不支持：$binding")
            if (binding in declaredBindings) {
                throw ThemeImportException("fixedBindings 的 $binding 已在 settings 中声明，不能重复")
            }
            if (valueNode == null || valueNode.isNull) throw ThemeImportException("fixedBindings.$binding 不能为空")
            val value = when (expectedType) {
                ThemeSettingType.BOOLEAN -> when {
                    valueNode.isBoolean -> valueNode.asBoolean().toString()
                    valueNode.isTextual && valueNode.asText().trim().lowercase(Locale.ROOT) in setOf("true", "false") ->
                        valueNode.asText().trim().lowercase(Locale.ROOT)
                    else -> throw ThemeImportException("fixedBindings.$binding 必须是 true / false")
                }
                ThemeSettingType.CHOICE -> {
                    if (!valueNode.isTextual) throw ThemeImportException("fixedBindings.$binding 必须是字符串")
                    val v = valueNode.asText().trim()
                    val allowed = BINDING_VALUES[binding]
                    if (allowed != null && v !in allowed) {
                        throw ThemeImportException("fixedBindings.$binding 取值不合法（允许：${allowed.joinToString(", ")}）")
                    }
                    v
                }
            }
            result[binding] = value
        }
        return result
    }

    private fun parseSettings(node: JsonNode?): List<ThemeSettingDefinition>? {
        if (node == null || node.isNull) return null
        if (!node.isArray) throw ThemeImportException("settings 必须是数组")
        if (node.size() > MAX_SETTINGS) throw ThemeImportException("settings 最多 $MAX_SETTINGS 项")
        val result = ArrayList<ThemeSettingDefinition>()
        val keys = HashSet<String>()
        val bindings = HashSet<String>()
        for (item in node) {
            if (!item.isObject) throw ThemeImportException("settings 每一项必须是对象")
            val key = requireText(item, "key", "settings[].key", 32)
            if (!SETTING_KEY_REGEX.matches(key)) {
                throw ThemeImportException("设置项 key「$key」只能包含字母、数字、下划线，且以字母开头")
            }
            if (!keys.add(key)) throw ThemeImportException("设置项 key 重复：$key")
            val binding = requireText(item, "binding", "settings[].binding", 32)
            if (!bindings.add(binding)) {
                throw ThemeImportException("设置项 binding 重复：$binding（同一外观能力不能声明多个设置项）")
            }
            val expectedType = BINDING_TYPES[binding]
                ?: throw ThemeImportException("设置项 $key 的 binding 不支持：$binding（支持：${SUPPORTED_SETTING_BINDINGS.joinToString(", ")}）")
            val typeText = requireText(item, "type", "settings[].type", 16)
            val type = ThemeSettingType.entries.firstOrNull { it.jsonName == typeText }
                ?: throw ThemeImportException("设置项 $key 的 type 只能是 boolean / choice")
            if (type != expectedType) {
                throw ThemeImportException("设置项 $key 的绑定 $binding 需要 type=${expectedType.jsonName}")
            }
            val title = requireText(item, "title", "settings[].title", 30)
            val summary = optionalText(item, "summary", "settings[].summary", 120)
            if (type == ThemeSettingType.BOOLEAN) {
                val opts = item.get("options")
                if (opts != null && !opts.isNull && (!opts.isArray || opts.size() > 0)) {
                    throw ThemeImportException("设置项 $key 是 boolean，不能声明 options")
                }
                val defaultNode = item.get("default")
                val defaultValue = when {
                    defaultNode == null || defaultNode.isNull -> BINDING_DEFAULT[binding] ?: "true"
                    defaultNode.isBoolean -> defaultNode.asBoolean().toString()
                    defaultNode.isTextual && defaultNode.asText().trim().lowercase(Locale.ROOT) in setOf("true", "false") ->
                        defaultNode.asText().trim().lowercase(Locale.ROOT)
                    else -> throw ThemeImportException("设置项 $key 的 default 必须是 true / false")
                }
                result.add(ThemeSettingDefinition(key, binding, type, title, summary, emptyList(), defaultValue))
            } else {
                val optsNode = item.get("options") ?: throw ThemeImportException("设置项 $key 需要 options")
                if (!optsNode.isArray || optsNode.size() == 0) throw ThemeImportException("设置项 $key 的 options 必须是非空数组")
                if (optsNode.size() > 6) throw ThemeImportException("设置项 $key 的 options 最多 6 项")
                val allowedValues = BINDING_VALUES[binding]
                val options = ArrayList<ThemeSettingOption>()
                val values = HashSet<String>()
                for (optNode in optsNode) {
                    if (!optNode.isObject) throw ThemeImportException("设置项 $key 的 options 每项必须是对象")
                    val value = requireText(optNode, "value", "settings[].options[].value", 24)
                    if (allowedValues != null && value !in allowedValues) {
                        throw ThemeImportException("设置项 $key 的选项值 $value 不合法（允许：${allowedValues.joinToString(", ")}）")
                    }
                    if (!values.add(value)) throw ThemeImportException("设置项 $key 的选项值重复：$value")
                    val label = requireText(optNode, "label", "settings[].options[].label", 20)
                    val optSummary = optionalText(optNode, "summary", "settings[].options[].summary", 60)
                    options.add(ThemeSettingOption(value, label, optSummary))
                }
                val defaultNode = item.get("default")
                val defaultValue = if (defaultNode == null || defaultNode.isNull) {
                    options.first().value
                } else {
                    if (!defaultNode.isTextual) throw ThemeImportException("设置项 $key 的 default 必须是字符串")
                    val v = defaultNode.asText().trim()
                    if (v !in values) throw ThemeImportException("设置项 $key 的 default 必须是 options 中的值")
                    v
                }
                result.add(ThemeSettingDefinition(key, binding, type, title, summary, options, defaultValue))
            }
        }
        return result
    }

    fun toJson(pkg: ThemePackage): String {
        val root = mapper.createObjectNode()
        root.put("schema", THEME_SCHEMA)
        root.put("id", pkg.id)
        root.put("name", pkg.name)
        root.put("author", pkg.author)
        root.put("version", pkg.version)
        if (pkg.description.isNotBlank()) root.put("description", pkg.description)
        pkg.updateSummary?.takeIf { it.isNotBlank() }?.let { root.put("updateSummary", it) }
        pkg.minAppVersion?.takeIf { it.isNotBlank() }?.let { root.put("minAppVersion", it) }
        if (pkg.backgroundLight != null || pkg.backgroundDark != null) {
            val bg = root.putObject("background")
            pkg.backgroundLight?.let { bg.put("light", it) }
            pkg.backgroundDark?.let { bg.put("dark", it) }
        }
        pkg.preview?.let { root.put("preview", it) }
        root.put("fontPercent", pkg.defaultFontPercent)
        root.put("uiPercent", pkg.defaultUiPercent)
        root.put("fontSettingsStyle", pkg.fontSettingsStyle)
        root.put("colorMode", pkg.colorMode)
        root.put("engine", pkg.renderEngine)

        val tokens = root.putObject("tokens")
        val colors = tokens.putObject("colors")
        colors.set<JsonNode>("light", colorMapNode(pkg.tokens.colorsLight))
        colors.set<JsonNode>("dark", colorMapNode(pkg.tokens.colorsDark))
        tokens.put("cardRadiusDp", pkg.tokens.cardRadiusDp)
        tokens.put("smallCardRadiusDp", pkg.tokens.smallCardRadiusDp)
        tokens.put("dialogRadiusDp", pkg.tokens.dialogRadiusDp)
        tokens.put("cardShadow", colorToHex(pkg.tokens.cardShadow))
        tokens.put("titleShadow", colorToHex(pkg.tokens.titleShadow))
        tokens.put("darkScrimTop", colorToHex(pkg.tokens.darkScrimTop))
        tokens.put("darkScrimBottom", colorToHex(pkg.tokens.darkScrimBottom))
        tokens.put("statusBarIcons", pkg.tokens.statusBarIcons.jsonName)

        val pages = root.putObject("pages")
        for ((pageId, node) in pkg.pages) {
            pages.set<JsonNode>(pageId, nodeToJson(node))
        }
        if (pkg.navHideOn.isNotEmpty()) {
            val nav = root.putObject("nav")
            val hide = nav.putArray("hideOn")
            for (pageId in pkg.navHideOn) hide.add(pageId)
        }
        pkg.settings?.let { defs ->
            val array = root.putArray("settings")
            for (def in defs) {
                val node = array.addObject()
                node.put("key", def.key)
                node.put("binding", def.binding)
                node.put("type", def.type.jsonName)
                node.put("title", def.title)
                if (def.summary.isNotBlank()) node.put("summary", def.summary)
                if (def.options.isNotEmpty()) {
                    val opts = node.putArray("options")
                    for (opt in def.options) {
                        val o = opts.addObject()
                        o.put("value", opt.value)
                        o.put("label", opt.label)
                        if (opt.summary.isNotBlank()) o.put("summary", opt.summary)
                    }
                }
                node.put("default", def.defaultValue)
            }
        }
        if (pkg.fixedBindings.isNotEmpty()) {
            val fixed = root.putObject("fixedBindings")
            for (binding in pkg.fixedBindings.keys.sorted()) {
                val type = BINDING_TYPES[binding] ?: continue
                val value = pkg.fixedBindings[binding] ?: continue
                if (type == ThemeSettingType.BOOLEAN) fixed.put(binding, value == "true")
                else fixed.put(binding, value)
            }
        }
        return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(root)
    }

    private fun nodeToJson(node: ThemeNode): ObjectNode {
        val obj = mapper.createObjectNode()
        obj.put("type", node.type)
        for ((key, value) in node.props) writeValue(obj, key, value)
        if (node.children.isNotEmpty()) {
            val arr = obj.putArray("children")
            for (child in node.children) arr.add(nodeToJson(child))
        }
        return obj
    }

    private fun writeValue(parent: ObjectNode, key: String, value: Any?) {
        when (value) {
            null -> parent.putNull(key)
            is String -> parent.put(key, value)
            is Boolean -> parent.put(key, value)
            is Int -> parent.put(key, value)
            is Long -> parent.put(key, value)
            is Float -> parent.put(key, value.toDouble())
            is Double -> parent.put(key, value)
            is Number -> parent.put(key, value.toDouble())
            is List<*> -> {
                val arr = parent.putArray(key)
                for (item in value) writeArrayValue(arr, item)
            }
            is Map<*, *> -> {
                val obj = parent.putObject(key)
                for ((k, v) in value) if (k != null) writeValue(obj, k.toString(), v)
            }
            else -> parent.put(key, value.toString())
        }
    }

    private fun writeArrayValue(arr: ArrayNode, value: Any?) {
        when (value) {
            null -> arr.addNull()
            is String -> arr.add(value)
            is Boolean -> arr.add(value)
            is Int -> arr.add(value)
            is Long -> arr.add(value)
            is Float -> arr.add(value.toDouble())
            is Double -> arr.add(value)
            is Number -> arr.add(value.toDouble())
            is List<*> -> {
                val sub = arr.addArray()
                for (item in value) writeArrayValue(sub, item)
            }
            is Map<*, *> -> {
                val obj = arr.addObject()
                for ((k, v) in value) if (k != null) writeValue(obj, k.toString(), v)
            }
            else -> arr.add(value.toString())
        }
    }

    private fun colorMapNode(colors: Map<String, Color>): ObjectNode {
        val node = mapper.createObjectNode()
        for ((key, color) in colors) node.put(key, colorToHex(color))
        return node
    }

    private fun requireText(parent: JsonNode, key: String, field: String, maxLength: Int): String {
        val node = parent.get(key) ?: throw ThemeImportException("theme.json 缺少 $field")
        if (!node.isTextual) throw ThemeImportException("$field 必须是字符串")
        val text = ThemePackagePolicy.cleanText(node.asText())
        if (text.isEmpty()) throw ThemeImportException("$field 不能为空")
        if (text.length > maxLength) throw ThemeImportException("$field 过长（上限 $maxLength 字）")
        return text
    }

    private fun optionalText(parent: JsonNode, key: String, field: String, maxLength: Int): String {
        val node = parent.get(key) ?: return ""
        if (node.isNull) return ""
        if (!node.isTextual) throw ThemeImportException("$field 必须是字符串")
        val text = ThemePackagePolicy.cleanText(node.asText())
        if (text.length > maxLength) throw ThemeImportException("$field 过长（上限 $maxLength 字）")
        return text
    }

    private fun optionalAssetName(parent: JsonNode?, key: String, field: String): String? {
        val node = parent?.get(key) ?: return null
        if (node.isNull) return null
        if (!node.isTextual) throw ThemeImportException("$field 必须是文件名")
        val name = node.asText().trim()
        if (name.isEmpty()) return null
        if (!isSafeAssetName(name)) {
            throw ThemeImportException("$field 必须是 png/jpg/jpeg/webp 文件名，不能包含路径或特殊字符")
        }
        return name
    }

    fun parseThemeColor(value: String, field: String): Color {
        val raw = value.trim()
        if (!raw.startsWith("#")) throw ThemeImportException("$field 颜色需以 # 开头")
        val hex = raw.substring(1)
        val argb: Long = when (hex.length) {
            6 -> ("FF$hex").toLongOrNull(16)
            8 -> hex.toLongOrNull(16)
            else -> null
        } ?: throw ThemeImportException("$field 颜色格式应为 #RRGGBB 或 #AARRGGBB")
        return Color(argb.toInt())
    }

    fun colorToHex(color: Color): String {
        fun channel(v: Float): Int = (v * 255f + 0.5f).toInt().coerceIn(0, 255)
        return String.format(
            Locale.ROOT, "#%02X%02X%02X%02X",
            channel(color.alpha), channel(color.red), channel(color.green), channel(color.blue)
        )
    }

    fun compareAppVersions(a: String, b: String): Int {
        fun parts(s: String): List<Int> = s.trim()
            .removePrefix("v").removePrefix("V")
            .substringBefore('-')
            .split('.')
            .map { it.toIntOrNull() ?: 0 }
        val pa = parts(a)
        val pb = parts(b)
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val x = pa.getOrElse(i) { 0 }
            val y = pb.getOrElse(i) { 0 }
            if (x != y) return x.compareTo(y)
        }
        return 0
    }
}
