# 示例主题包

在「设置 → 外观 → 主题」中导入下表的单个文件，选中后生效。主题包不会自动安装。切换回内置主题即可恢复默认界面。8 套示例包统一版本 `1.1`（后续在线主题可按版本检测升级）。主题列表/设置页缩略图和点击放大预览均由应用实时渲染并注入同一份示例数据（统计、7 天历史、会员积分；六套兼容布局另含示例日志与每日目标），不读取真实账号数据、不写业务偏好；包内 `preview` 图仅作为静态缩略图资源保留。

## 六套可导入布局

| 文件 | pages.home.sesameLayout | 首页特色 |
| --- | --- | --- |
| [晶蓝轻透](sf43-blue.sftheme) | BLUE | 钻盾、快捷宫格、趋势 |
| [日光琥珀](sf43-sun.sftheme) | SUN | 一周统计和日志时间线 |
| [雾紫行囊](sf43-lilac.sftheme) | LILAC | 账号与分组工具卡 |
| [深海极光](sf43-sea.sftheme) | SEA | 深色趋势图与分类列表 |
| [薄荷年轮](sf43-mint.sftheme) | MINT | 三层进度环与每日目标 |
| [朱砂月历](sf43-date.sftheme) | DATE | 月份切换和按日查询 |

## 两套通用声明式示例

| 文件 | 页面 | 特点 |
| --- | --- | --- |
| [樱花粉](sakura-pink.sftheme) | home、logs | 樱花瓣背景与粉色卡片，支持设置绑定组合 |
| [芝麻树](sesame-tree.sftheme) | home、logs | 蓝天树岛背景与卡片式主页，六个入口替代底栏 |

八个包均沿用 [schema 2](../主题包格式规范.md) 并声明 `engine`：六套布局包为 `compat-home`（配合 `pages.home.sesameLayout`），两套通用声明式示例为 `declarative`。宿主只按内置引擎白名单选择渲染器，不执行主题包代码；六套兼容布局的深色/浅色配色、背景渐变与图标均由各自主题包的 `tokens.colors.light/dark` 控制，不在宿主里写死。旧客户端使用包里的通用组件树，显示效果会不同。未声明布局名或使用未知值时沿用原版渲染。打开「仅替换首页」后，日志、配置和设置继续走原版页面。

六套布局包除原始 `theme.json`、`light.png`、`dark.png`、`preview.png` 外，还带有可选 WebP 插画 `crystal_shield.webp`、`crystal_suitcase.webp`、`crystal_banner.webp`；宿主 APK 不内置这些图片，兼容层从当前激活/预览主题包读取，缺少图片时留空显示。两套通用声明式示例使用各自的背景图和 `preview.webp`，不带上述插画。

专属首页的历史图表使用此应用在统计刷新时保存的每日合计，缺失日期不补值。图片中的数字是预览示意。每日目标和历史快照分别保存在应用私有的 `sesame_theme_daily_goals` 和 `sesame_theme_dashboard_days` 偏好中，切换这六套主题时共享。

悬浮底栏（含樱花粉、芝麻树默认开启）统一使用液态玻璃效果，主题自身不单独关闭。每个主题的设置页都提供基础项「字体设置（嵌套）」「UI 比例」「恢复默认设置」，并只声明与自身设计相关的功能项：8 套示例均保留「悬浮底栏、日志分类切换、仅替换首页」；动态取色（已停用）与玻璃档位/强度不显示在菜单中，改用 `fixedBindings` 按主题固定（晶蓝轻透/雾紫行囊/深海极光固定增强，薄荷年轮固定标准，日光琥珀/朱砂月历/樱花粉/芝麻树固定关闭）。

底栏使用 [AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass) 的背景采样库和适配过的导航组件，见 [Apache-2.0 许可](../../licenses/LICENSE-AndroidLiquidGlass.txt)。本地依赖 app/libs/backdrop.aar 的 SHA-256 为 D4A83E9A5303345321BA7C2C09BF1CABED611F17726532BFACB7CD890733B095。
- `colorMode`：主题自带明暗设计套数，`both`（默认）/`light`/`dark`；只有 `both` 的主题设置页显示「深色模式」（跟随系统/浅色/深色）。
