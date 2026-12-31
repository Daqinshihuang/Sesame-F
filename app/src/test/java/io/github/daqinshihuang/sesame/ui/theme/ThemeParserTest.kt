package io.github.daqinshihuang.sesame.ui.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ThemeParserTest {

    @Test
    fun dualLayoutIsRecognizedAsNativeCompatHome() {
        val json = """
            {"schema":2,"id":"sf44-dual","name":"双览能量","pages":{"home":{"type":"column","children":[{"type":"text","text":"ok"}],"sesameLayout":"DUAL"}}}
        """.trimIndent()
        val theme = ThemeParser.parse(json, "3.9.8")
        assertEquals(ThemeRenderEngines.COMPAT_HOME, theme.renderEngine)
        assertTrue(ThemeRenderEngines.isLegacyLayout(theme.pages["home"]?.str("sesameLayout")))
    }
    private fun minimalJson(
        id: String = "minimal",
        name: String = "极简",
        homeBody: String = """"type":"column","children":[{"type":"text","text":"Hello"}]"""
    ): String = """
        {
          "schema": 2,
          "id": "$id",
          "name": "$name",
          "pages": {
            "home": { $homeBody }
          }
        }
    """.trimIndent()

    @Test
    fun minimalThemeParsesDefaults() {
        val pkg = ThemeParser.parse(minimalJson(), "3.6.0")
        assertEquals("minimal", pkg.id)
        assertEquals("极简", pkg.name)
        assertEquals("未知作者", pkg.author)
        assertEquals("1.0", pkg.version)
        assertNull(pkg.backgroundLight)
        assertNull(pkg.backgroundDark)
        assertNull(pkg.preview)
        assertNull(pkg.settings)
        assertTrue(pkg.effectiveSettings().isEmpty())
        assertEquals(THEME_FONT_PERCENT_DEFAULT, pkg.defaultFontPercent)
        assertTrue(pkg.tokens.colorsLight.isEmpty())
        assertTrue(pkg.tokens.colorsDark.isEmpty())
        assertEquals(StatusBarIconMode.AUTO, pkg.tokens.statusBarIcons)
        assertEquals("imported:minimal", pkg.prefId)
        assertFalse(pkg.builtIn)
        assertTrue(pkg.isDeclarative)
        assertTrue(pkg.navHideOn.isEmpty())
        assertEquals(setOf("home"), pkg.pages.keys)
        assertEquals("column", pkg.pages.getValue("home").type)
    }

    @Test
    fun fullThemeParsesTokensPagesNavSettingsAndFont() {
        val json = """
            {
              "schema": 2,
              "id": "illustrated",
              "name": "插画",
              "author": "someone",
              "version": "1.2.0",
              "description": "蓝天插画主题",
              "minAppVersion": "3.5.0",
              "background": { "light": "bg_light.webp", "dark": "bg_dark.png" },
              "preview": "preview.jpg",
              "fontPercent": 165,
              "tokens": {
                "colors": {
                  "light": {
                    "background": "#FFEAF6FF",
                    "cardTop": "#E6FFFFFF",
                    "green": "#FF2F9E5B"
                  },
                  "dark": {
                    "background": "#0D1B2A",
                    "cardTop": "#D9163853"
                  }
                },
                "cardRadiusDp": 18,
                "smallCardRadiusDp": 12,
                "dialogRadiusDp": 20,
                "cardShadow": "#22052A44",
                "titleShadow": "#66001E33",
                "darkScrimTop": "#B3061C2E",
                "darkScrimBottom": "#99061C2E",
                "statusBarIcons": "light"
              },
              "pages": {
                "home": {
                  "type": "column",
                  "scroll": true,
                  "children": [
                    { "type": "illustratedHeader" },
                    { "type": "spacer", "height": 10 },
                    {
                      "type": "shortcutGrid",
                      "columns": 3,
                      "items": [
                        { "title": "森林记录", "subtitle": "查看", "icon": "forest", "color": "green", "action": "openLog:FOREST" }
                      ]
                    }
                  ]
                },
                "logs": { "type": "logsPage", "categoryDropdown": true }
              },
              "nav": { "hideOn": ["home"] },
              "settings": [
                {
                  "key": "floatingNav",
                  "binding": "floatingNav",
                  "type": "boolean",
                  "title": "悬浮底栏",
                  "default": true
                },
                {
                  "key": "glassLevel",
                  "binding": "glassLevel",
                  "type": "choice",
                  "title": "玻璃档位",
                  "options": [
                    { "value": "standard", "label": "标准" },
                    { "value": "enhanced", "label": "增强", "summary": "带折射" }
                  ],
                  "default": "enhanced"
                }
              ]
            }
        """.trimIndent()
        val pkg = ThemeParser.parse(json, "3.6.0")
        assertEquals("illustrated", pkg.id)
        assertEquals("插画", pkg.name)
        assertEquals("someone", pkg.author)
        assertEquals("1.2.0", pkg.version)
        assertEquals("蓝天插画主题", pkg.description)
        assertEquals("3.5.0", pkg.minAppVersion)
        assertEquals("bg_light.webp", pkg.backgroundLight)
        assertEquals("bg_dark.png", pkg.backgroundDark)
        assertEquals("preview.jpg", pkg.preview)
        assertEquals(165, pkg.defaultFontPercent)

        assertEquals(Color(0xFFEAF6FF), pkg.tokens.colorsLight["background"])
        assertEquals(Color(0xE6FFFFFF), pkg.tokens.colorsLight["cardTop"])
        assertEquals(Color(0xFF2F9E5B), pkg.tokens.colorsLight["green"])
        assertEquals(Color(0xFF0D1B2A), pkg.tokens.colorsDark["background"])
        assertEquals(Color(0xFFD9163853), pkg.tokens.colorsDark["cardTop"])
        assertEquals(18f, pkg.tokens.cardRadiusDp)
        assertEquals(12f, pkg.tokens.smallCardRadiusDp)
        assertEquals(20f, pkg.tokens.dialogRadiusDp)
        assertEquals(Color(0xFF22052A44), pkg.tokens.cardShadow)
        assertEquals(Color(0xFF66001E33), pkg.tokens.titleShadow)
        assertEquals(Color(0xFFB3061C2E), pkg.tokens.darkScrimTop)
        assertEquals(Color(0xFF99061C2E), pkg.tokens.darkScrimBottom)
        assertEquals(StatusBarIconMode.LIGHT, pkg.tokens.statusBarIcons)

        assertEquals(setOf("home", "logs"), pkg.pages.keys)
        val home = pkg.pages.getValue("home")
        assertTrue(home.bool("scroll"))
        assertEquals(3, home.children.size)
        assertEquals("spacer", home.children[1].type)
        assertEquals(10.0, home.children[1].number("height")!!, 0.0)
        val logs = pkg.pages.getValue("logs")
        assertEquals("logsPage", logs.type)
        assertTrue(logs.bool("categoryDropdown"))
        assertEquals(setOf("home"), pkg.navHideOn)

        val settings = pkg.effectiveSettings()
        assertEquals(2, settings.size)
        assertEquals(BINDING_FLOATING_NAV, settings[0].binding)
        assertEquals(ThemeSettingType.BOOLEAN, settings[0].type)
        assertEquals("true", settings[0].defaultValue)
        assertEquals(BINDING_GLASS_LEVEL, settings[1].binding)
        assertEquals(ThemeSettingType.CHOICE, settings[1].type)
        assertEquals(listOf("standard", "enhanced"), settings[1].options.map { it.value })
        assertEquals("enhanced", settings[1].defaultValue)
    }

    @Test
    fun emptySettingsArrayParsesAsEmptyList() {
        val pkg = ThemeParser.parse("""
            {"schema":2,"id":"plain","name":"素","settings":[],"pages":{"home":{"type":"text","text":"hi"}}}
        """.trimIndent())
        assertNotNull(pkg.settings)
        assertTrue(pkg.effectiveSettings().isEmpty())
    }

    @Test
    fun rejectsUnsupportedSchema() {
        expectFail("schema") { ThemeParser.parse("""{"schema":1,"id":"a","name":"A","pages":{"home":{"type":"text","text":"x"}}}""") }
        expectFail("schema") { ThemeParser.parse("""{"schema":3,"id":"a","name":"A","pages":{"home":{"type":"text","text":"x"}}}""") }
        expectFail("schema") { ThemeParser.parse("""{"schema":"2","id":"a","name":"A","pages":{"home":{"type":"text","text":"x"}}}""") }
    }

    @Test
    fun rejectsReservedBuiltInIds() {
        expectFail("保留") { ThemeParser.parse(minimalJson(id = "classic")) }
        expectFail("保留") { ThemeParser.parse(minimalJson(id = "Liquid-Glass")) }
    }

    @Test
    fun rejectsInvalidIdAndMissingFields() {
        expectFail("id") { ThemeParser.parse(minimalJson(id = "../evil")) }
        expectFail("缺少 name") { ThemeParser.parse("""{"schema":2,"id":"a","pages":{"home":{"type":"text","text":"x"}}}""") }
        expectFail("缺少 pages") { ThemeParser.parse("""{"schema":2,"id":"a","name":"A"}""") }
        expectFail("非空") { ThemeParser.parse("""{"schema":2,"id":"a","name":"A","pages":{}}""") }
    }

    @Test
    fun validatesDeclarativeWidgetTree() {
        expectFail("不支持的组件") { ThemeParser.parse(minimalJson(homeBody = """"type":"column","children":[{"type":"WebView"}]""")) }
        expectFail("不支持 children") { ThemeParser.parse(minimalJson(homeBody = """"type":"text","text":"x","children":[{"type":"text","text":"y"}]""")) }
        expectFail("缺少 children") { ThemeParser.parse(minimalJson(homeBody = """"type":"column","children":[]""")) }
        expectFail("页面 id") { ThemeParser.parse("""
            {"schema":2,"id":"a","name":"A","pages":{"home":{"type":"text","text":"x"},"../x":{"type":"text","text":"y"}}}
        """.trimIndent()) }
    }

    @Test
    fun rejectsTooDeepOrTooManyNodes() {
        var deep = """{"type":"text","text":"x"}"""
        repeat(18) { deep = """{"type":"column","children":[$deep]}""" }
        val deepJson = """
            {"schema":2,"id":"deep","name":"深","pages":{"home":$deep}}
        """.trimIndent()
        expectFail("层级过深") { ThemeParser.parse(deepJson) }

        val children = (0 until 600).joinToString(",") { """{"type":"spacer"}""" }
        expectFail("数量过多") {
            ThemeParser.parse(minimalJson(homeBody = """"type":"column","children":[$children]"""))
        }
    }

    @Test
    fun rejectsInvalidColorsFontAndAssets() {
        val badColor = """
            {"schema":2,"id":"a","name":"A","tokens":{"colors":{"light":{"background":"red"}}},"pages":{"home":{"type":"text","text":"x"}}}
        """.trimIndent()
        expectFail("颜色") { ThemeParser.parse(badColor) }

        val badFont = """
            {"schema":2,"id":"a","name":"A","fontPercent":301,"pages":{"home":{"type":"text","text":"x"}}}
        """.trimIndent()
        expectFail("fontPercent") { ThemeParser.parse(badFont) }

        val badAsset = """
            {"schema":2,"id":"a","name":"A","background":{"light":"../bg.png"},"pages":{"home":{"type":"text","text":"x"}}}
        """.trimIndent()
        expectFail("文件名") { ThemeParser.parse(badAsset) }
    }

    @Test
    fun validatesSettingsBindingsAndDefaults() {
        val badBinding = """
            {"schema":2,"id":"a","name":"A","settings":[{"key":"x","binding":"themeColor","type":"boolean","title":"X"}],"pages":{"home":{"type":"text","text":"x"}}}
        """.trimIndent()
        expectFail("binding") { ThemeParser.parse(badBinding) }

        val wrongType = """
            {"schema":2,"id":"a","name":"A","settings":[{"key":"glassLevel","binding":"glassLevel","type":"boolean","title":"玻璃"}],"pages":{"home":{"type":"text","text":"x"}}}
        """.trimIndent()
        expectFail("type=choice") { ThemeParser.parse(wrongType) }

        val badOption = """
            {"schema":2,"id":"a","name":"A","settings":[{"key":"glassLevel","binding":"glassLevel","type":"choice","title":"玻璃","options":[{"value":"ultra","label":"极强"}]}],"pages":{"home":{"type":"text","text":"x"}}}
        """.trimIndent()
        expectFail("选项值") { ThemeParser.parse(badOption) }

        val badDefault = """
            {"schema":2,"id":"a","name":"A","settings":[{"key":"glassLevel","binding":"glassLevel","type":"choice","title":"玻璃","options":[{"value":"standard","label":"标准"}],"default":"enhanced"}],"pages":{"home":{"type":"text","text":"x"}}}
        """.trimIndent()
        expectFail("default") { ThemeParser.parse(badDefault) }
    }

    @Test
    fun rejectsInvalidNavHideOn() {
        val json = """
            {"schema":2,"id":"a","name":"A","nav":{"hideOn":["../home"]},"pages":{"home":{"type":"text","text":"x"}}}
        """.trimIndent()
        expectFail("页面 id") { ThemeParser.parse(json) }
    }

    @Test
    fun rejectsTooLargeJson() {
        val huge = minimalJson().replace("Hello", "x".repeat(520 * 1024))
        expectFail("过大") { ThemeParser.parse(huge) }
    }

    @Test
    fun roundTripsThroughToJson() {
        val json = """
            {
              "schema": 2,
              "id": "roundtrip",
              "name": "往返",
              "author": "tester",
              "version": "1.1",
              "description": "round trip",
              "fontPercent": 120,
              "tokens": {
                "colors": {"light": {"background": "#FFEAF6FF"}, "dark": {"background": "#FF0D1B2A"}},
                "cardRadiusDp": 16,
                "statusBarIcons": "dark"
              },
              "pages": {
                "home": {
                  "type": "column",
                  "children": [
                    {"type": "text", "text": "你好", "sizeSp": 16, "weight": "bold"},
                    {"type": "card", "children": [
                      {"type": "shortcutGrid", "items": [{"title": "配置", "action": "openConfig"}]}
                    ]}
                  ]
                },
                "logs": {"type": "logsPage", "categoryDropdown": true}
              },
              "nav": {"hideOn": ["home"]},
              "settings": [
                {"key": "monet", "binding": "monet", "type": "boolean", "title": "动态取色", "default": false}
              ]
            }
        """.trimIndent()
        val first = ThemeParser.parse(json)
        val exported = ThemeParser.toJson(first)
        val second = ThemeParser.parse(exported)
        assertEquals(first.id, second.id)
        assertEquals(first.name, second.name)
        assertEquals(first.author, second.author)
        assertEquals(first.version, second.version)
        assertEquals(first.description, second.description)
        assertEquals(first.defaultFontPercent, second.defaultFontPercent)
        assertEquals(first.tokens.colorsLight, second.tokens.colorsLight)
        assertEquals(first.tokens.colorsDark, second.tokens.colorsDark)
        assertEquals(first.tokens.cardRadiusDp, second.tokens.cardRadiusDp)
        assertEquals(first.tokens.statusBarIcons, second.tokens.statusBarIcons)
        assertEquals(first.navHideOn, second.navHideOn)
        assertEquals(first.pages.keys, second.pages.keys)
        assertEquals(first.pages.getValue("home").children.size, second.pages.getValue("home").children.size)
        assertEquals(first.pages.getValue("home").children[1].children[0].list("items").size,
            second.pages.getValue("home").children[1].children[0].list("items").size)
        assertEquals(first.effectiveSettings(), second.effectiveSettings())
    }

    @Test
    fun enforcesMinAppVersion() {
        val json = """
            {"schema":2,"id":"a","name":"A","minAppVersion":"3.7.0","pages":{"home":{"type":"text","text":"x"}}}
        """.trimIndent()
        expectFail("3.7.0") { ThemeParser.parse(json, "3.6.0") }
        val ok = ThemeParser.parse(json, "3.7.0")
        assertEquals("3.7.0", ok.minAppVersion)
        assertEquals(0, ThemeParser.compareAppVersions("3.7", "3.7.0"))
        assertTrue(ThemeParser.compareAppVersions("3.10.0", "3.9.9") > 0)
        assertTrue(ThemeParser.compareAppVersions("3.6.0", "3.7.0") < 0)
    }

    @Test
    fun parsesAndFormatsColors() {
        assertEquals(Color(0xFF112233), ThemeParser.parseThemeColor("#112233", "c"))
        assertEquals(Color(0x80010203), ThemeParser.parseThemeColor("#80010203", "c"))
        assertEquals("#80010203", ThemeParser.colorToHex(ThemeParser.parseThemeColor("#80010203", "c")))
        assertEquals("#FF112233", ThemeParser.colorToHex(Color(0xFF112233)))
    }

    @Test
    fun builtInThemesHaveTheirOwnSettings() {
        assertEquals("经典", BuiltInClassicTheme.name)
        assertEquals("液态玻璃", BuiltInLiquidGlassTheme.name)
        assertTrue(BuiltInClassicTheme.builtIn)
        assertTrue(BuiltInLiquidGlassTheme.builtIn)
        assertFalse(BuiltInClassicTheme.isDeclarative)
        assertFalse(BuiltInLiquidGlassTheme.isDeclarative)
        assertEquals("off", BuiltInClassicTheme.fixedBindings[BINDING_GLASS_LEVEL])
        assertNull(BuiltInLiquidGlassTheme.fixedBindings[BINDING_GLASS_LEVEL])

        assertEquals(
            listOf("floatingNav", "monet", "backdropStyle", "backdropStyleDark"),
            BuiltInClassicTheme.effectiveSettings().map { it.binding }
        )
        assertEquals(
            listOf("floatingNav", "monet", "backdropStyle", "backdropStyleDark", "glassLevel", "glassRefraction"),
            BuiltInLiquidGlassTheme.effectiveSettings().map { it.binding }
        )
        val classicNav = BuiltInClassicTheme.effectiveSettings().first { it.binding == BINDING_FLOATING_NAV }
        assertEquals("false", classicNav.defaultValue)
        val glass = BuiltInLiquidGlassTheme.effectiveSettings().first { it.binding == BINDING_GLASS_LEVEL }
        assertEquals(listOf("standard", "enhanced"), glass.options.map { it.value })
        assertEquals("enhanced", glass.defaultValue)
        // 背景色：经典默认「无」，液态玻璃默认「雾青」，让玻璃有底色可衬托
        val classicBackdrop = BuiltInClassicTheme.effectiveSettings().first { it.binding == BINDING_BACKDROP_STYLE }
        assertEquals(BackdropStyle.NONE.value, classicBackdrop.defaultValue)
        assertEquals(BackdropStyle.lightSettingOptions().map { it.value }, classicBackdrop.options.map { it.value })
        // 「无」只能出现一次，否则壁纸选择器里会有两个「无」
        assertEquals(classicBackdrop.options.size, classicBackdrop.options.map { it.value }.toSet().size)
        val glassBackdrop = BuiltInLiquidGlassTheme.effectiveSettings().first { it.binding == BINDING_BACKDROP_STYLE }
        assertEquals(BackdropStyle.MIST.value, glassBackdrop.defaultValue)
    }

    @Test
    fun backdropStyleResolvesValuesAndColors() {
        assertEquals(BackdropStyle.NONE, BackdropStyle.fromValue(null))
        assertEquals(BackdropStyle.NONE, BackdropStyle.fromValue("unknown"))
        assertEquals(BackdropStyle.OCEAN, BackdropStyle.fromValue(" OCEAN "))
        assertNull(BackdropStyle.NONE.color(false))
        assertNull(BackdropStyle.NONE.color(true))
        assertNotNull(BackdropStyle.MIST.color(false))
        assertNotNull(BackdropStyle.MIST.color(true))
        assertNotEquals(BackdropStyle.MIST.color(false), BackdropStyle.MIST.color(true))
    }

    @Test
    fun fixedBindingsParseSerializeAndValidate() {
        val pkg = ThemeParser.parse("""
            {"schema":2,"id":"a","name":"A","fontSettingsStyle":"combined",
             "settings":[{"key":"floatingNav","binding":"floatingNav","type":"boolean","title":"悬浮底栏","default":false}],
             "fixedBindings":{"monet":false,"glassLevel":"enhanced","glassRefraction":"weak","classicTextStyle":"theme","logCategoryStyle":"tabs"},
             "pages":{"home":{"type":"text","text":"x"}}}
        """.trimIndent(), "3.9.1")
        assertEquals("false", pkg.fixedBindings["monet"])
        assertEquals("enhanced", pkg.fixedBindings["glassLevel"])
        assertEquals("weak", pkg.fixedBindings["glassRefraction"])
        assertEquals("theme", pkg.fixedBindings["classicTextStyle"])
        assertEquals("tabs", pkg.fixedBindings["logCategoryStyle"])
        val restored = ThemeParser.parse(ThemeParser.toJson(pkg), "3.9.1")
        assertEquals(pkg.fixedBindings, restored.fixedBindings)
        assertEquals(FONT_SETTINGS_STYLE_COMBINED, restored.fontSettingsStyle)

        expectFail("不支持") {
            ThemeParser.parse("""{"schema":2,"id":"a","name":"A","fixedBindings":{"unknown":"x"},"pages":{"home":{"type":"text","text":"x"}}}""")
        }
        expectFail("不能重复") {
            ThemeParser.parse("""{"schema":2,"id":"a","name":"A","settings":[{"key":"floatingNav","binding":"floatingNav","type":"boolean","title":"底栏"}],"fixedBindings":{"floatingNav":true},"pages":{"home":{"type":"text","text":"x"}}}""")
        }
        expectFail("取值不合法") {
            ThemeParser.parse("""{"schema":2,"id":"a","name":"A","fixedBindings":{"glassLevel":"ultra"},"pages":{"home":{"type":"text","text":"x"}}}""")
        }
        expectFail("true / false") {
            ThemeParser.parse("""{"schema":2,"id":"a","name":"A","fixedBindings":{"monet":"yes"},"pages":{"home":{"type":"text","text":"x"}}}""")
        }
    }

    private fun expectFail(expectedPart: String, block: () -> Unit) {
        try {
            block()
            fail("应当抛出 ThemeImportException（包含：$expectedPart）")
        } catch (e: ThemeImportException) {
            assertTrue("错误信息应包含「$expectedPart」，实际：${e.message}", e.message.orEmpty().contains(expectedPart))
        }
    }
}
