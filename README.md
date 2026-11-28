# 芝麻粒-F（Sesame-F）

芝麻粒-F 是以 Sesame-M 为主体骨架、融合 Xu 与 Sesame-GR 能力的独立 Xposed 模块。项目保留原有任务、Hook、配置开关和上游版权信息，并使用独立包名、应用名称、图标、数据目录与广播通道，可与原版区分安装和识别。

- App 显示名：**芝麻粒-F**
- 项目与 APK 标识：`Sesame-F`
- 包名：`io.github.daqinshihuang.sesame`
- 目标仓库：<https://github.com/Daqinshihuang/Sesame-F>
- 运行环境：Android 8.0（API 26）及以上，LSPosed/LSPatch 等兼容 libxposed API 102 的框架

## 为了大家的资金安全与个人信息安全，强烈建议

1. **不要使用任何未开放源代码的修改版！**
2. **不要使用任何未开放源代码的修改版！**
3. **不要使用任何未开放源代码的修改版！**

本项目完全免费开源。请只从本仓库或你信任且能够提供完整对应源代码的构建获取程序，不要购买、传播或使用来源不明的闭源修改版。

## 主要功能

- **蚂蚁森林**：能量收取、好友互动、浇水、保护地与古树等上游任务能力。
- **多类自动任务**：覆盖庄园、新村、农场、神奇物种、神奇海洋、运动、会员、绿色经营、金豆夺宝等模块，并保留各模块配置开关。
- **扩展能力**：融合 Xu 与 Sesame-GR 的自动切号、MTOP 捕获与调试、拼图处理及其他已接入任务能力。
- **可选 AI 答题**：支持自定义兼容接口、通义和 Gemini；未配置或请求失败时可使用本地题库及兜底策略。
- **配置与日志**：按账号保存配置，支持定时执行、分类日志、运行状态查看与日志分享。
- **独立身份**：独立包名、应用名称、图标、SharedPreferences、广播和数据目录，不自动读取或迁移原版配置。

## 使用说明

1. 准备 Android 8.0 及以上设备，并安装兼容 libxposed API 102 的 LSPosed/LSPatch 等框架；具体 Root 要求取决于所用框架。
2. 从本仓库 Releases 或自行构建获得 APK，安装后在框架中启用 **芝麻粒-F**，将作用域设置为支付宝（`com.eg.android.AlipayGphone`）。
3. **彻底重启支付宝**，使模块代码注入宿主进程，再打开芝麻粒-F。
4. 阅读并确认应用内协议，按提示授予文件访问、精确闹钟和忽略电池优化等所需权限。
5. 在配置页按需开启功能。字段修改会在正常返回页面时保存；保存后返回首页手动执行，或等待已配置的定时任务。
6. 配置和日志保存在 `Android/media/com.eg.android.AlipayGphone/sesame-F/`。详细字段、保存规则、日志位置和账号管理方法见[使用说明](docs/使用说明.md)与[配置项说明](docs/配置项说明.md)。

> 本模块为非官方 Xposed 模块，不是支付宝官方客户端。启用前请先阅读[完整合规免责声明](DISCLAIMER.md)，自行评估账号、设备与平台协议风险。

## 上游来源与授权说明

本项目保留上游版权声明、许可证和移植来源注释：

1. [aw1y2z/Sesame-M](https://github.com/aw1y2z/Sesame-M)：主体骨架、任务体系、UI、RPC 与构建基础。
2. [yu1989324402/Xu](https://github.com/yu1989324402/Xu)：独立任务模块、MTOP 实例捕获、自动切号等能力。
3. [Dragon813/Sesame-GR](https://github.com/Dragon813/Sesame-GR)：拼图处理、账号限制处理、金豆夺宝、包裹游历、芝麻炼金和更多 AI 提供商等能力。

同时保留 Sesame-GR 上游所标注的 Sesame-TK、XQuickEnergy 等项目的来源与许可证。详细去重和接线策略见[融合说明与冲突解决](docs/融合说明与冲突解决.md)。

## 独立身份

- `applicationId`、Android `namespace`、源码目录和 Xposed 入口统一为 `io.github.daqinshihuang.sesame`。
- 应用 label 为“芝麻粒-F”，图标为独立的 `ic_launcher_sesame_f`。
- 本机数据目录为 `Android/media/com.eg.android.AlipayGphone/sesame-F/`。
- 宿主广播使用 `sesame_f.*`，SharedPreferences 文件使用 `sesame_f_*` 前缀，回环调试端口为 `18081`。
- 完整改动见[项目隔离改动清单](docs/项目隔离改动清单.md)。

## 构建

要求 JDK 17、Android SDK `platforms;android-37.0` 和对应 build-tools。详细环境配置见[编译与打包](docs/编译与打包.md)。

```bash
# 自动生成或复用本地随机 Debug 密钥，并构建 Debug APK
VERSION_NAME=1.0.0 sign/debug-sign.sh --no-daemon

# 通过外部环境变量（SESAME_RELEASE_*）构建签名 Release APK，不读取仓库内任何签名配置
VERSION_NAME=1.0.0 sign/release-sign.sh --no-daemon
```

Debug 密钥与 `local.properties` 均被 `.gitignore` 排除，不允许提交。Release 签名只读取环境变量 / CI 加密 Secrets，不会回退使用 Debug 密钥。详见[签名与发布](docs/签名与发布.md)。

## 自动提交与 Release

```bash
# 包名归一、检查私钥、提交并推送 main
scripts/git-auto.sh "feat: 描述本次改动"

# 推送版本标签，由 GitHub Actions 构建、签名并发布
scripts/github-release.sh 1.0.0
```

Release 工作流上传 universal APK、对应 SHA-256 文件和根据 Git 提交记录生成的更新日志。GitHub 签名 Secrets 的配置方法见[签名与发布](docs/签名与发布.md)。

## 上游同步

```bash
# 同步全部上游；也可将 all 换成 remote-m、remote-xu 或 remote-gr
upstream-sync/sync-upstream.sh all
```

脚本只接受 Git 能自动合并的结果。出现冲突会立即停止、保留现场并在 `upstream-sync/reports/` 生成报告，不会猜测或强行改写冲突代码。成功合并后自动执行包名归一和残留检查。详见[上游同步教程](docs/上游同步.md)。

## 文档

- [使用说明](docs/使用说明.md)
- [配置项说明](docs/配置项说明.md)
- [融合说明与冲突解决](docs/融合说明与冲突解决.md)
- [项目隔离改动清单](docs/项目隔离改动清单.md)
- [编译与打包](docs/编译与打包.md)
- [签名与发布](docs/签名与发布.md)
- [上游同步教程](docs/上游同步.md)
- [完整合规免责声明](DISCLAIMER.md)

## 合规与免责

本项目仅供个人学习与技术研究，是非官方开源项目，与蚂蚁集团、支付宝及其关联方无任何隶属、合作、授权或背书关系。注入和自动化行为可能违反平台协议，并可能导致账号限制、权益回收或封禁；使用者须自行评估并承担全部风险。

**禁止营销薅羊毛、绕过风控等违规用途。** 不得用于商业牟利、代挂、批量控制账号、代他人操作或任何违法违规行为。项目按“现状”提供，不附带可用性、连续性或不被平台识别的担保。

完整条款见[DISCLAIMER.md](DISCLAIMER.md)。问题与权利通知请提交到[项目 Issues](https://github.com/Daqinshihuang/Sesame-F/issues)。

## 许可证

项目遵循上游 **GPL-3.0** 许可证，见[LICENSE](LICENSE)。修改和分发时必须保留相应版权、来源和许可证信息，并履行 GPL-3.0 的对应源代码提供义务。第三方许可证原文保留在[licenses/](licenses/)目录；上游名称和来源注释不构成对任何违规用途的授权或背书。
