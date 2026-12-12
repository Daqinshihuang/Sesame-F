# 芝麻粒-F（Sesame-F）

芝麻粒-F 是以 [Sesame-M](https://github.com/aw1y2z/Sesame-M) 为主体骨架，融合 [Xu](https://github.com/yu1989324402/Xu) 与 [Sesame-GR](https://github.com/Dragon813/Sesame-GR) 能力的独立 Xposed 模块。项目保留原有任务、Hook、配置开关和上游版权信息，并使用独立包名、应用名称、图标、数据目录与广播通道。

- App 显示名：**芝麻粒-F**
- 项目与 APK 标识：`Sesame-F`
- 包名：`io.github.daqinshihuang.sesame`
- 目标仓库：<https://github.com/Daqinshihuang/Sesame-F>
- 运行环境：Android 8.0（API 26）及以上，LSPosed/LSPatch 等兼容 libxposed API 102 的框架
- QQ 交流群：658552430（方便大家反馈问题与建议）

## 为了大家的资金安全与个人信息安全，强烈建议

1. **不要使用任何未开放源代码的修改版！**
2. **不要使用任何未开放源代码的修改版！**
3. **不要使用任何未开放源代码的修改版！**

本项目完全免费开源。请只从本仓库或你信任且能够提供完整对应源代码的构建获取程序，不要购买、传播或使用来源不明的闭源修改版。

## 主要功能

- **蚂蚁森林**：能量收取、好友互动、浇水、保护地与古树等上游任务能力。
- **多类自动任务**：覆盖庄园、新村、农场、神奇物种、神奇海洋、运动、会员、绿色经营、金豆夺宝等模块，并保留各模块配置开关。
- **GR 融合能力**：自动验证（滑动和拼图）、解除登录账号数限制、自动切换登录账号（含账号顺序、切号间隔、常态保持账号、定时切号）。
- **扩展能力**：Xu 的独立任务模块、MTOP 实例捕获与调试，以及拼图处理等已接入任务能力。
- **可选 AI 答题**：支持自定义兼容接口、通义和 Gemini；未配置或请求失败时可使用本地题库及兜底策略。
- **配置与日志**：按账号保存配置，支持定时执行、分类日志、运行状态查看与日志分享。
- **独立身份**：独立包名、应用名称、图标、SharedPreferences、广播和数据目录，不自动读取或迁移原版配置。

## 使用说明

1. 准备 Android 8.0 及以上设备，并安装 LSPosed/LSPatch/NPatch 或传统 Xposed 框架；具体 Root 要求取决于所用框架。
2. 从本仓库 Releases 或自行构建获得 **Normal 单包通吃版**：同一 APK 同时支持 libxposed API 102 与传统 Xposed API 82~93，安装一个即可。安装后在框架中启用 **芝麻粒-F**，将作用域设置为支付宝（`com.eg.android.AlipayGphone`）。
3. **彻底重启支付宝**，使模块代码注入宿主进程，再打开芝麻粒-F。
4. 阅读并确认应用内协议，按提示授予文件访问、精确闹钟和忽略电池优化等所需权限。
5. 在「基础」页打开**启用模块**总开关，再按需开启其余功能；字段修改会在正常返回页面时保存。
6. 保存后返回首页手动执行，或等待已配置的定时任务。

> 本模块为非官方 Xposed 模块，不是支付宝官方客户端。启用前请先阅读[完整合规免责声明](DISCLAIMER.md)，自行评估账号、设备与平台协议风险。
>
> 安装、权限、界面结构、配置保存时机、日志排查与账号管理详见[使用说明](docs/使用说明.md)；逐项字段含义见[配置项说明](docs/配置项说明.md)。

## 授权说明

本项目基于以下上游项目开发，并保留其版权声明、许可证与来源注释：

| 上游项目 | 在本次融合中的角色 | 许可证 |
| --- | --- | --- |
| [aw1y2z/Sesame-M](https://github.com/aw1y2z/Sesame-M) | 主体骨架、任务体系、UI、RPC 与构建基础 | GPL-3.0 |
| [byff/Sesame-M](https://github.com/byff/Sesame-M) | 自动切号体系（轮次/常态保持/定时切号）、滑块拼图验证、解除账号限制与各任务增强 | GPL-3.0 |
| [yu1989324402/Xu](https://github.com/yu1989324402/Xu) | 独立任务模块、MTOP 实例捕获、自动切号等能力 | GPL-3.0 |
| [Dragon813/Sesame-GR](https://github.com/Dragon813/Sesame-GR) | 拼图处理、账号限制处理、金豆夺宝、包裹游历、芝麻炼金、更多 AI 提供商等能力 | GPL-3.0 |

Sesame-M 与 Sesame-GR 自身又承接了更早的项目：

```
LazyImmortal/Sesame → TKaxv-7S/Sesame-TK → Dragon813/Sesame-GR → aw1y2z/Sesame-M → Sesame-F
constanline/XQuickEnergy ┐
pansong291/XQuickEnergy  ┴→ 各分支的早期实现
```

本项目采用 [MIUIX](https://github.com/compose-miuix-ui/miuix) 提供 Xiaomi HyperOS 设计风格的组件库，并基于 [libxposed](https://github.com/libxposed/api) API 102 运行于 LSPosed 框架。悬浮液态玻璃底栏的观感与交互参照 [c001apk](https://github.com/TG-Twilight/c001apk)（Flutter 实现），由本项目以 Jetpack Compose 自研重写。

完整的上游授权链条、许可证适用说明与分发义务见[授权与协议](docs/授权与协议.md)。

## 开源协议

本项目遵循上游 **GPL-3.0** 协议，见 [LICENSE](LICENSE)。作者**不建议**将本项目用于任何商业用途，也不接受以获利为目的的功能贡献；上述表述为作者意愿，不构成对 GPL-3.0 所授予权利的额外限制。

第三方组件及其许可证原文收录于 [licenses/](licenses/) 目录：

| 组件 / 项目 | 许可证 | 文件 |
| --- | --- | --- |
| 本项目自身 | GPL-3.0 | [LICENSE](LICENSE) |
| [Dragon813/Sesame-GR](https://github.com/Dragon813/Sesame-GR) | GPL-3.0 | [LICENSE-dragon813-sesame-gr.txt](licenses/LICENSE-dragon813-sesame-gr.txt) |
| [LSPosed/LSPosed](https://github.com/LSPosed/LSPosed) | GPL-3.0 | [LICENSE-lsposed.txt](licenses/LICENSE-lsposed.txt) |
| [constanline/XQuickEnergy](https://github.com/constanline/XQuickEnergy) | Apache-2.0 | [LICENSE-xquickenergy-constanline.txt](licenses/LICENSE-xquickenergy-constanline.txt) |
| [pansong291/XQuickEnergy](https://github.com/pansong291/XQuickEnergy) | Apache-2.0 | [LICENSE-xquickenergy-pansong291.txt](licenses/LICENSE-xquickenergy-pansong291.txt) |
| [compose-miuix-ui/miuix](https://github.com/compose-miuix-ui/miuix) | Apache-2.0 | [LICENSE-miuix.txt](licenses/LICENSE-miuix.txt) |
| [libxposed/api](https://github.com/libxposed/api) | Apache-2.0 | [LICENSE-libxposed-api.txt](licenses/LICENSE-libxposed-api.txt) |

修改和分发时必须保留相应版权、来源与许可证信息，并履行 GPL-3.0 的对应源代码提供义务。上游名称与来源注释不构成对任何违规用途的授权或背书。

## 本项目修改说明

相对上游，本仓库是**独立发行身份**，而非上游分支的直接镜像，主要改动集中在身份隔离、功能接线与构建发布三部分：

- **身份隔离**：独立包名、应用名、图标、数据目录、广播前缀、SharedPreferences 前缀与调试端口，不与原版互相覆盖或读取配置。
- **功能接线**：「基础」页补齐 GR 的自动验证、解除登录账号数限制、自动切换登录账号等入口，并修复全局开关不落盘、选项字段无法渲染的问题。
- **界面**：「关于」页参照 M/Xu 结构，补充「下载最新版本」入口。
- **构建发布**：Normal 单包双入口（libxposed 102 + 传统 Xposed 82~93）、统一 legacy JNI 打包、GitHub Actions 签名发布与分类更新日志。

逐项改动清单、修改的文件与作用见[修改说明](docs/修改说明.md)；包名与资源隔离的实现细节见[独立身份](docs/独立身份.md)与[项目隔离改动清单](docs/项目隔离改动清单.md)。

## 特别说明

- 本模块由作者免费开源提供，作者未收取任何费用，也未授权任何人代为收费分发。GPL-3.0 允许他人自行分发、甚至收取一定费用，但**通过第三方付费获得的副本与作者无关**，作者不保证其完整性、安全性与更新；如你付费购买，请向收款方主张权利。
- 鉴于项目的特殊性，作者不承诺持续更新，可能在任何时间**停止维护、停止更新或归档**本仓库。
- 本项目**不接受**任何以修改数据实际获利为目的的功能贡献。

## 特别感谢

- 感谢芝麻粒生态的维护者与贡献者们（TKaxv-7S、Dragon813、LazyImmortal、Fansirsqi、aw1y2z、byff、yu1989324402 等）的无私付出。
- 感谢早期项目 [constanline/XQuickEnergy](https://github.com/constanline/XQuickEnergy) 与 [pansong291/XQuickEnergy](https://github.com/pansong291/XQuickEnergy) 打下的基础。
- 感谢 [MIUIX](https://github.com/compose-miuix-ui/miuix)、[libxposed](https://github.com/libxposed/api)、[LSPosed](https://github.com/LSPosed/LSPosed) 等开源组件。
- 感谢 [c001apk](https://github.com/TG-Twilight/c001apk) 提供的液态玻璃底栏观感与交互参照。

完整的致谢名单与各方贡献说明见[致谢](docs/致谢.md)。

## 合规与免责

本项目仅供个人学习与技术研究，是非官方开源项目，与蚂蚁集团、支付宝及其关联方无任何隶属、合作、授权或背书关系。注入和自动化行为可能违反平台协议，并可能导致账号限制、权益回收或封禁；使用者须自行评估并承担全部风险。

**禁止营销薅羊毛、绕过风控等违规用途。** 不得用于商业牟利、代挂、批量控制账号、代他人操作或任何违法违规行为。项目按“现状”提供，不附带可用性、连续性或不被平台识别的担保。

完整条款见 [DISCLAIMER.md](DISCLAIMER.md) 与[合规与免责](docs/合规与免责.md)。问题与权利通知请提交到[项目 Issues](https://github.com/Daqinshihuang/Sesame-F/issues)。

## 文档

| 文档 | 内容 |
| --- | --- |
| [使用说明](docs/使用说明.md) | 安装与权限、界面结构、配置保存时机、数据目录、日志查看、账号管理与常见问题 |
| [配置项说明](docs/配置项说明.md) | 各模块配置项的逐项说明（code、显示名称、默认值与范围、依赖关系） |
| [修改说明](docs/修改说明.md) | 相对上游的全部改动：身份隔离、功能接线、界面、构建发布 |
| [独立身份](docs/独立身份.md) | 包名、应用名、图标、数据目录、广播与端口等身份隔离约定 |
| [项目隔离改动清单](docs/项目隔离改动清单.md) | 隔离改造涉及的文件级清单 |
| [授权与协议](docs/授权与协议.md) | 上游授权链条、许可证适用、第三方组件与分发义务 |
| [致谢](docs/致谢.md) | 上游维护者、贡献者与开源组件感谢名单 |
| [融合说明与冲突解决](docs/融合说明与冲突解决.md) | 三方代码的去重、接线与冲突处理策略 |
| [编译与打包](docs/编译与打包.md) | JDK、SDK、Gradle 环境与本地构建命令 |
| [签名与发布](docs/签名与发布.md) | 签名密钥约定、环境变量、GitHub Actions Secrets 与发布流程 |
| [自动提交与发布](docs/自动提交与发布.md) | `git-auto.sh`、`github-release.sh` 与 Release 资产、更新日志规则 |
| [上游同步](docs/上游同步.md) | 三个上游的 remote 配置、同步脚本与冲突处理 |
| [合规与免责](docs/合规与免责.md) | 项目性质、风险、数据处理、责任范围与权利通知的完整版 |
