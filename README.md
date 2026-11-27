# 芝麻粒-F（Sesame-F）

芝麻粒-F 是以 Sesame-M 为主体骨架、融合 Xu 与 Sesame-GR 能力的独立 Xposed 模块。项目保留原有任务、Hook、配置开关和上游版权信息，并使用独立包名、应用名称、图标、数据目录与广播通道，可与原版区分安装和识别。

- App 显示名：**芝麻粒-F**
- 项目与 APK 标识：`Sesame-F`
- 包名：`io.github.daqinshihuang.sesame`
- 目标仓库：<https://github.com/Daqinshihuang/Sesame-F>
- 运行环境：Android 8.0（API 26）及以上，LSPosed/LSPatch 等兼容 libxposed API 102 的框架

## 能力来源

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

# 使用 sign/release-signing.properties 或外部环境变量构建签名 Release APK
VERSION_NAME=1.0.0 sign/release-sign.sh --no-daemon
```

Debug 密钥和真实签名配置均被 `.gitignore` 排除。Release 不会回退使用 Debug 密钥。详见[签名与发布](docs/签名与发布.md)。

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
- [合规与免责](docs/合规与免责.md)

## 合规与免责

本项目仅供个人学习与技术研究，是非官方开源项目，与蚂蚁集团、支付宝及其关联方无任何隶属、合作、授权或背书关系。注入和自动化行为可能违反平台协议，并可能导致账号限制、权益回收或封禁；使用者须自行评估并承担全部风险。

**禁止营销薅羊毛、绕过风控等违规用途。** 不得用于商业牟利、代挂、批量控制账号、代他人操作或任何违法违规行为。项目按“现状”提供，不附带可用性、连续性或不被平台识别的担保。

完整条款见[合规与免责](docs/合规与免责.md)。问题与权利通知请提交到[项目 Issues](https://github.com/Daqinshihuang/Sesame-F/issues)。

## 许可证

项目遵循上游 GPL-3.0 许可证，见[LICENSE](LICENSE)。第三方许可证原文保留在[licenses/](licenses/)目录；上游名称和来源注释不构成对任何违规用途的授权或背书。
