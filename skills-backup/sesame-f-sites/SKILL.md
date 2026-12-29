---
name: sesame-f-sites
description: Keeps the three private Sesame-F distribution sites up to date — source snapshot site, source/kit bundle site, and test APK site — including the deploy command, file-count limits and post-deploy verification. Invoke when the user asks to upload source, kits or APKs to the sites, or to check what is currently published.
---

# Sesame-F 分发站点

> 重建版：原文已丢失，本文件依据 `/workspace/.local-guard/sites.md` 与
> `Sesame-F/docs/自动提交与发布.md` 第 4 节重写。若作者手上有原文，以原文为准。

## 0. 三个固定站点（不要新建站点）

> 对外口径：仓库、提交信息、下载页只写「源码快照站 / 资料与 APK 站 / 测试站」，
> 不写 site_id、域名或平台名；要指路就说「见维护者本机记录」。下面的表只在本机用。

| 用途 | site_id | 地址 |
| --- | --- | --- |
| 源码快照 / 随源码的工具包 | `37rn0dh5jmpikppd6fm` | https://a071624b42.traesite.cn |
| 源码包 / 资料包 / 签名 APK 汇总 | `37rjmojsmme5aq9fy57` | https://0d334d2fea.traesite.cn |
| 测试 APK（液玻实验、共存版） | `37rxc8xx2jv0ggmjtf1` | https://84c74224a7.traesite.cn |

> 2026-12-28 起三个分发站改用随机前缀，与 site_id 同名的旧域名已失效（404）。
> 站点显示名改为「存档页一/二/三」，平台上不再出现项目名。

预览站 `37q43dluuzxc3nmzgef` 只用于预览，不用于分发。

用户说「上传网站 / 传到站点」时，指的就是这三个站：源码与源码快照走前两个，测试 APK 走第三个；
不要新建站点，也不要把测试版塞进正式分发页。

## 1. 更新步骤（一次部署 = 整站替换）

1. `base=/tmp/site-$RANDOM`，`mkdir -p $base/public`（源目录必须在 `/tmp` 下，不能放工作区）。
2. 先 `curl` 取回线上现有全部文件（看 `index.html` 里的链接），漏了会把老文件删掉。
3. 追加新文件并生成 `.sha256`。
4. 改 `public/index.html` 加下载卡。
5. `echo '{}' > $base/exec.json`。
6. `cd /data/user/plugins/trae-remote-official/deployment/0.0.59/skills/deployment`。
7. `sh scripts/trae-deploy deployments create --site-id <id> --title <一句话> --description <含源目录> --type static-web --source-dir $base --execution-config $base/exec.json --app-tags 289,123`。
8. `sh scripts/trae-deploy deployments wait --deployment-id <id>`。
9. 校验：`curl` 页面 + `curl ... | sha256sum` 对比本地。

限制：静态站 ≤ 99 文件、≤ 50 MiB；部署即整站替换。

## 2. 打包规则

- 不放密钥：`*.jks` / `*.keystore` / `*.pem` / `local.properties` / 任何密码都不进包、不上传。
- 包内不能再套压缩包（平台会报「嵌套压缩包深度 2」）。
- 源码快照用 `git archive` 解出后 `zip -qr`，顶层目录 `Sesame-F-main/`；文件数超限先排除
  `app/src/test`（v3.9.0 起 983 个文件），并在下载页注明。
- `SHA256SUMS` 覆盖包内除 `README.md` 外所有文件；外层压缩包另存 `.sha256`，核对后再发布。
- 整包（APK + 源码压缩包）只留本地 `/workspace/deliverables/` 作灾备，不上传。

## 3. 发布记录

每次部署后在 `docs/自动提交与发布.md` 的「发布记录」表追加一行：日期、版本、站点、地址、
内容与哈希。宣布成功必须等到 `deployments wait` 进入终态，并完成页面与哈希校验。
