---
name: sesame-f-release
description: Builds, signs, tags and releases the Sesame-F Android APK via GitHub Actions, then verifies package name, label and signature. Invoke when releasing a new Sesame-F version or verifying a signed Sesame-F APK.
---

# Sesame-F Release & Verification

End-to-end recipe for cutting a signed Sesame-F release and verifying the produced APK.
Project root: `/workspace/Sesame-F`. Package: `io.github.daqinshihuang.sesame`. App label: `芝麻粒-F`.

## 0. Read the local records first

Every new session starts by reading these two local files instead of trusting memory:

- `/workspace/.local-guard/发版台账.md` — what was released, hashes, site/backup results;
- `/workspace/.local-guard/对话记录/<latest date>.md` — last Q&A and the user's decisions.

After a successful release, append one row to the ledger. After each Q&A round, append to that day's transcript.
Both files stay local and never enter the repo.


## 1. Sandbox build environment (persisted paths)

The sandbox periodically resets `/opt` and `/root`, so keep caches under `/workspace`:

- JDK 17: `/root/.local/share/mise/installs/java/17.0.20+101`
- Android SDK: `/workspace/.android-sdk` (`ANDROID_HOME` / `ANDROID_SDK_ROOT`)
- Gradle cache: `/workspace/.gradle-home` (`GRADLE_USER_HOME`)
- Gradle wrapper: `./gradlew` in the repo (downloads Gradle 9.4.1 on first use)
- Build-tools aapt/apksigner: `/workspace/.android-sdk/build-tools/37.0.0/`

Sandbox has ~4 GB RAM. A default `assembleNormalRelease` can OOM-kill the sandbox
at R8/lint. Always build with:

```bash
export JAVA_HOME=/root/.local/share/mise/installs/java/17.0.20+101
export PATH="$JAVA_HOME/bin:$PATH"
export ANDROID_HOME=/workspace/.android-sdk ANDROID_SDK_ROOT=/workspace/.android-sdk
export GRADLE_USER_HOME=/workspace/.gradle-home
export GRADLE_OPTS='-Dhttp.proxyHost=127.0.0.1 -Dhttp.proxyPort=18080 -Dhttps.proxyHost=127.0.0.1 -Dhttps.proxyPort=18080'
./gradlew assembleNormalRelease --no-daemon --console=plain \
  -Dorg.gradle.jvmargs='-Xmx1024M -XX:MaxMetaspaceSize=384M -Dfile.encoding=UTF-8' \
  -Dkotlin.compiler.execution.strategy=in-process \
  --max-workers=1
```

### Quick local Kotlin compile (for UI-tuning iterations)

During rapid visual iteration you don't need a full signed release build locally — CI does that.
Just verify the Kotlin compiles (much faster, lower memory). Fix errors, then commit + tag so CI
produces the signed APK:

```bash
export JAVA_HOME=/root/.local/share/mise/installs/java/17.0.20+101
export PATH="$JAVA_HOME/bin:$PATH"
export ANDROID_HOME=/workspace/.android-sdk ANDROID_SDK_ROOT=/workspace/.android-sdk
export GRADLE_USER_HOME=/workspace/.gradle-home
export GRADLE_OPTS='-Dhttp.proxyHost=127.0.0.1 -Dhttp.proxyPort=18080 -Dhttps.proxyHost=127.0.0.1 -Dhttps.proxyPort=18080'
./gradlew :app:compileNormalDebugKotlin --no-daemon --console=plain \
  -Dorg.gradle.jvmargs='-Xmx1024M -XX:MaxMetaspaceSize=384M -Dfile.encoding=UTF-8' \
  -Dkotlin.compiler.execution.strategy=in-process \
  --max-workers=1
```

For a full pre-release check add the Java compile and unit tests:

```bash
./gradlew :app:compileNormalDebugKotlin :app:compileNormalDebugJavaWithJavac \
  :app:testNormalDebugUnitTest --no-daemon --console=plain \
  -Dorg.gradle.jvmargs='-Xmx1536M -XX:MaxMetaspaceSize=512M -Dfile.encoding=UTF-8' \
  -Dkotlin.compiler.execution.strategy=in-process --max-workers=1
```

## 2. Signing contract (never break it)

- Release signing reads **`local.properties` first**, then `SESAME_RELEASE_*` env vars as fallback.
  See `app/build.gradle` (`loadPropertiesFile` → `hasReleaseSigning`).
- Four required keys: `SESAME_RELEASE_STORE_FILE`, `SESAME_RELEASE_STORE_PASSWORD`,
  `SESAME_RELEASE_KEY_ALIAS`, `SESAME_RELEASE_KEY_PASSWORD`.
- If any is missing: release is **not signed and not built** (no silent fallback to debug).
- **Forbidden**: hardcoding keystore paths, passwords, or base64 key material anywhere
  in code, config, commits, or logs. `local.properties`, `*.jks`, `*.keystore`, `*.pem`,
  `sign/*-signing.properties` must stay in `.gitignore` and never be tracked.
- Verify before commit:
  - `git grep -nE 'storePassword\s*=\s*["'"'"'][^$]' -- app/build.gradle sign/ .github/` → must be empty
  - `git ls-files | grep -iE '\.jks|\.keystore|signing\.properties'` → must be empty
  - `git check-ignore -v local.properties` → must list a rule

## 3. GitHub Actions release pipeline

Workflow: `.github/workflows/release.yml`, triggered by tag push `v*`
(plus `workflow_dispatch`). It:

1. Reads 4 repository secrets: `KEYSTORE_B64`, `KEY_ALIAS`, `KEYSTORE_PASSWORD`, `KEY_PASSWORD`
   (these are the **actual** secret names in the repo — do not rename back to `ANDROID_*`).
2. Decodes `KEYSTORE_B64` to `$RUNNER_TEMP/sesame-f-release.jks` (outside the repo, not committed).
3. Generates a runtime `local.properties` (chmod 600) with `sdk.dir` + the 4 signing keys.
4. Builds, signs, runs `apksigner verify`, generates SHA-256 and changelog.
5. Creates/updates the GitHub Release and uploads the universal APK + `.sha256`.

### Critical gotcha: tag-triggered workflows use the workflow file at the tag commit

If you fix `release.yml` after tagging, the tag still points at the old (broken) workflow file.
Fix → commit → push `main` → **move the tag** to the new commit → push tag again:

```bash
git tag -d v1.0.0
git push origin :refs/tags/v1.0.0
git tag -a v1.0.0 -m "Release v1.0.0"
git push origin v1.0.0
```

If only the secrets changed (no code/workflow change), re-run the existing run instead:
`gh run rerun <run-id>` (it pulls fresh secrets).

### Common failure: `DerInputStream.getLength(): lengthTag=109, too big`

At `:app:packageNormalRelease` with `Failed to read key *** from store ...jks`.
Cause: `KEYSTORE_B64` does not decode to a valid JKS/PKCS12 (wrong base64 encoding,
or raw binary was pasted into the secret instead of base64). Regenerate a valid keystore
and overwrite the 4 secrets (see §5), then `gh run rerun`.

## 4. Authentication & push (sandbox pitfalls)

- **Device code is the only working auth path when `gh` is not logged in** (verified): POST
  `https://github.com/login/device/code` with `client_id=178c6fc778ccc68e1d6a` (GitHub CLI) and
  `scope=repo`, show the returned `user_code` to the user, they enter it at
  `https://github.com/login/device`, then poll
  `https://github.com/login/oauth/access_token` (`grant_type=urn:ietf:params:oauth:grant-type:device_code`)
  every 5s until `access_token` appears. Codes expire in 15 minutes.
- A `scope=repo`-only token **fails** `gh auth login --with-token` with
  `missing required scope 'read:org'`. Persist it for `git` instead:
  write `https://x-access-token:<TOKEN>@github.com` into `~/.git-credentials` (chmod 600) and set
  `git config --global credential.helper store`; `git push origin main` then works unattended.
  The token lives there across sessions — revoke it in GitHub settings if it ever leaks.
- `gh auth login -h github.com -p https -w -s repo,workflow` (device flow).
  The older `--skip-ssh-key` flag is **not** supported in this gh version; pipe `y` if prompted.
- After login run `gh auth setup-git` so `git` uses the `gh` credential helper — this
  avoids the sandbox's `/root/.git-credentials.lock` permission-denied failure.
- Never claim push success on a non-zero exit. Distinguish "Everything up-to-date" (nothing to push)
  from a real auth/permission error.
- In this sandbox prefix GitHub commands with
  `export GH_CONFIG_DIR=/workspace/.gh-config HTTPS_PROXY=http://127.0.0.1:18080`
  and push with `git -c credential.helper='!gh auth git-credential' push origin main`.
  (Not needed when `~/.git-credentials` exists: plain network access to github.com works.)
- Commit identity is explicit:
  `git -c user.name='trae-solo-agent' -c user.email='solo-agent@trae.ai' commit -am "..."`.

## 5. (Re)generating the release keystore

Only do this if the existing secret is broken or you need a brand-new key.
**A lost key means future updates cannot be signed with the same identity — back it up.**

```bash
export JAVA_HOME=/root/.local/share/mise/installs/java/17.0.20+101
export PATH="$JAVA_HOME/bin:$PATH"
KS=/tmp/sesame-f-release.jks
ALIAS=sesame-f-release
PASS=$(openssl rand -base64 24 | tr -d '/+=\n' | head -c 24)
keytool -genkeypair -v -keystore "$KS" -alias "$ALIAS" -keyalg RSA -keysize 2048 \
  -validity 10000 -storetype PKCS12 \
  -storepass "$PASS" -keypass "$PASS" \
  -dname "CN=Sesame-F, OU=Daqinshihuang, O=Sesame-F, C=CN"
# verify it is readable
keytool -list -keystore "$KS" -storepass "$PASS"
# upload to repo secrets (values never appear in repo/logs)
base64 -w0 "$KS" | gh secret set KEYSTORE_B64
printf '%s' "$ALIAS" | gh secret set KEY_ALIAS
printf '%s' "$PASS"  | gh secret set KEYSTORE_PASSWORD
printf '%s' "$PASS"  | gh secret set KEY_PASSWORD
```

Hand the alias + both passwords + the base64 to the user for offline backup, and delete
the local `/tmp` artifacts afterward (they are ephemeral but keep them only as long as needed).

## 6. Verifying a released APK

Download from the Release and check identity + integrity:

```bash
VER=1.5.15
BT=/workspace/.android-sdk/build-tools/37.0.0
TMP=/tmp/sf-verify && rm -rf "$TMP" && mkdir -p "$TMP"
cd /workspace/Sesame-F
# APK filename pattern: Sesame-F-Normal-v<VER>-signed.apk (+ .sha256)
# Download via gh (handles auth/redirects more reliably than raw curl).
gh release download "v$VER" --dir "$TMP"
APK="$TMP/Sesame-F-Normal-v$VER-signed.apk"
# package + versionCode + versionName + label
"$BT/aapt" dump badging "$APK" | grep -E "^package:|application-label:"
# signature + cert fingerprint (compare to baseline b2bd3e7f…)
"$BT/apksigner" verify --print-certs "$APK" | grep "SHA-256 digest"
# sha256 must equal the released .sha256 file
echo "released: $(cat "$APK.sha256" | cut -d' ' -f1)"
echo "computed: $(sha256sum "$APK" | cut -d' ' -f1)"
# download URL reachable (sandbox needs the proxy)
curl -sIL -x http://127.0.0.1:18080 \
  "https://github.com/Daqinshihuang/Sesame-F/releases/download/v$VER/Sesame-F-Normal-v$VER-signed.apk" \
  | grep -iE '^HTTP'
```

Expected values to assert:
- package: `io.github.daqinshihuang.sesame`
- application-label: `芝麻粒-F`
- versionName matches the tag; versionCode = commit count at the release commit.
- cert SHA-256 = `b2bd3e7fb80a680025587dda004e47287cbaf764309ec5742e85c8e52462401b` (consistent across releases).
- computed sha256 == released `.sha256`.
- final HTTP status `200`.

### One-shot verification script

`aapt`/`apksigner` differ enough between versions that a small python driver is more reliable
than a pile of shell asserts:

```bash
python3 - "$TMP" <<'PY'
import hashlib, pathlib, subprocess, sys
root = pathlib.Path(sys.argv[1])
aapt = '/workspace/.android-sdk/build-tools/37.0.0/aapt'
apksigner = '/workspace/.android-sdk/build-tools/37.0.0/apksigner'
apk = root / 'Sesame-F-Normal-v3.5.10-signed.apk'
badging = subprocess.check_output([aapt, 'dump', 'badging', str(apk)], text=True)
for line in badging.splitlines():
    if line.startswith(('package:', 'application-label:')):
        print(line)
certs = subprocess.check_output([apksigner, 'verify', '--print-certs', str(apk)], text=True)
baseline = 'b2bd3e7fb80a680025587dda004e47287cbaf764309ec5742e85c8e52462401b'
assert baseline in certs, 'signature changed!'
computed = hashlib.sha256(apk.read_bytes()).hexdigest()
released = (root / (apk.name + '.sha256')).read_text().split()[0]
assert computed == released, 'sha256 mismatch'
print('PASS', computed)
PY
```

## 6.5 Release discipline (current)

- **默认发布正式版**：创建 Release 时不要加 `--prerelease`，也不要事后改成 prerelease；
  只有用户明确说「测试版 / 预发布」时才加。发布后核对：
  `gh release view vX.Y.Z --json isDraft,isPrerelease` → 两者都为 `false`。
- **发版必须四件事一起做完，缺一件不算发完**（用户长期规则，不许漏、不许等提醒）：
  1. GitHub 正式版 Release（`vX.Y.Z`，非 prerelease）；
  2. 更新源码快照站 `37rn0dh5jmpikppd6fm`（`Sesame-F-source-main-<短提交>.zip`）；
  3. 更新源码/资料/签名 APK 站 `37rjmojsmme5aq9fy57`；
  4. 备份技能、脚本等关键资产：先把 `/workspace/.trae/skills/*/SKILL.md` 覆盖到仓库
     `skills-backup/<技能名>/SKILL.md`，再跑 `scripts/backup-sesame.sh` 生成整仓灾备。
     只发 Release 不更新站点、不备份技能，等于发布没做完。
- **Release 标题必须是 `芝麻粒-F X.Y.Z`**（CI 依据版本自动设置，不要加「正式版」等后缀）。
- **`versionCode` 自动递增** = `git rev-list --count HEAD`（每次提交 +1），覆盖安装要求同证书且更高。
- **签名证书基线（跨版本必须一致）**：
  `b2bd3e7fb80a680025587dda004e47287cbaf764309ec5742e85c8e52462401b`（SHA-256, V2 signer）。
- **预发行只保留最新一份（长期规则）**：新预发行由 CI 构建并核验成功后，删除此前预发行的
  GitHub Release、远端标签及本地标签；正式版不动。不得在新预发行成功前提前清理旧版。
- 提交作者可能不持久，显式设置：
  `git -c user.name='trae-solo-agent' -c user.email='solo-agent@trae.ai' commit -am "..."`。
- 发布后若模块商店需要同步，见 `sesame-f-sync` §3（CI 会自动做，也可手动补跑）。

## 6.6 Release notes — MANDATORY, always detailed

**Standing rule: every release must ship detailed, itemized notes. A one-line summary is a defect.**

- Source of truth: `changelog/vX.Y.Z.md` in the repo, written **before** tagging.
  CI (`Generate update notes`) reads it when present and appends the install section;
  otherwise it falls back to commit-subject grouping and emits an Actions warning.
- Format (see `changelog/v2.8.1.md` as the reference sample):

  ```markdown
  ## 更新内容

  ### 新增
  - **功能名**：做了什么、解决什么问题、用户看到什么变化。

  ### 优化
  - **优化项**：前后差异与收益。

  ### 修复
  - **问题现象**：触发条件、原因、修复后的表现。

  ### 合并
  - 合并 [作者/仓库](https://github.com/作者/仓库)：同步了哪些修复或优化。
  ```

- **Upstream-synced work goes only into `### 合并`.** Anything merged from a fork
  (Sesame-M / Sesame-Y / Xu / Sesame-GR / Sesame-Lovesky / VoltX …) must not be repeated
  under 新增 / 优化 / 修复 — those sections describe what we changed ourselves.
- Every 合并 bullet must carry a clickable repo link in the fixed form
  `- 合并 [byff/Sesame-Y](https://github.com/byff/Sesame-Y)：<summary>`; one bullet per upstream.
- **If the sync produced no net new content, omit `### 合并` entirely.** Never write
  「无新增」「本地已先行实现」 — readers only care what this build actually gives them.
- Before merging an upstream, first check whether the upstream commit was itself synced from
  this repo: compare when the same capability landed here (`git log -S "<field/method>"
  --date=short`) against the upstream commit date. Local-earlier + same logic = reverse flow,
  do not merge; only advance the baseline in `upstream-sync/sync-state.json`.
- Each bullet: `- **short title**：1–3 sentences` covering *what changed + why + effect*.
  No file paths, class names, or commit hashes. Omit empty sections.
- After the release run, verify the published body is itemized:
  `gh release view vX.Y.Z --json body -q .body` must contain at least one `### ` section
  and multiple bullets — not a single line.
- If notes were wrong for an already-published release, fix in place:
  `gh release edit vX.Y.Z --notes-file changelog/vX.Y.Z.md`.

## 7. Release flow summary

**Never create the Release or upload APKs by hand.** `gh release create ... <apk>` uploads the local
`assembleNormalDebug` build (~25 MB, unminified), and the tag-triggered workflow then replaces it with
the `assembleNormalRelease` build (~4 MB, R8 + shrinkResources, uploaded with `--clobber`). The same
version therefore shows two different sizes and users think the package is broken. Tag push is the
only release action; assets always come from CI. Preview/share pages must use the CI-built
`assembleNormalRelease` artifact as well.

1. Write `changelog/vX.Y.Z.md` (detailed notes) and commit it.
2. Ensure `main` is clean and pushed.
3. `git tag -a vX.Y.Z -m "Release vX.Y.Z" && git push origin vX.Y.Z`
4. Monitor: `gh run list --workflow='Android Release'` then `gh run watch <id> --exit-status`
5. On failure: read `gh run view <id> --log-failed`, fix (secret name / keystore / workflow),
   move tag or rerun, repeat.
6. On success: download APK, verify package/label/signature/sha256, confirm the notes are
   itemized, then report the Release URL.
7. If a preview/share page mirrors the APK, copy the **downloaded CI release asset** there
   (`gh release download <tag> --pattern '*.apk'`), never the local debug build.

## 8. Liquid-glass visual tuning (hard-won lessons)

Most test releases tweak the liquid-glass home screen in
`app/src/main/java/io/github/daqinshihuang/sesame/ui/miuix/LiquidGlass.kt`.
These lessons were paid for across many iterations — do not relearn them:

- **Banding / "中间色块" root cause is NOT gradient quantization.** It is **shadow bleed-through**:
  `GlassCardColumn` uses `.shadow(elevation=…, clip=false)`, which paints the drop shadow *behind*
  the card. A **translucent** card fill lets the shadow's dark center bleed through → a dark block in
  the middle + horizontal bands at the edges. The lower the fill alpha, the worse it gets.
  **Fix: the card fill MUST be opaque (alpha 1.0).** Opaque vertical gradients are safe and do NOT band.
  (The nav bar never banded because it paints an opaque blurred-backdrop base first.)
- **Four-corner inconsistency root cause:** drawing highlights / inner-shadows with `drawRect`
  (an axis-aligned rectangle gradient) under a rounded-rect clip — the gradient sampling does not
  follow the corner curve, so the four corners render with different brightness, and stacked rect
  gradients create visible "segments". **Fix: paint every layer (fill, highlight, inner shadow,
  rim, border) with `drawRoundRect` inside a single `drawBehind`**, so sampling matches the corners.
- **Glass "feel" ingredients (opaque card):** (1) opaque body with a symmetric vertical gradient,
  brightest at center (convex / bulging); (2) top mirror highlight (`White→Transparent`, upper ~50%);
  (3) faint bottom inner shadow for thickness; (4) an **inner-edge refraction highlight** — a thin
  bright stroke inset from the rim, simulating light refracting through the glass edge (this is the
  key "glass" cue); (5) soft outer shadow + bright rim border. Keep all layers stacked on the opaque
  base → no bleed, no banding.
- Key knobs: `LiquidGlass.cardSpec(level)` (border alphas), `glassFill` / `glassSurface` colors,
  the `GlassCardColumn` draw order, and `FloatingGlassNavBar` / `DropletOverlay`.
- `GlassLevel`: OFF / STANDARD / **ENHANCED (default)**, persisted in SharedPreferences key
  `liquid_glass_level`; `liquid_glass_floating_nav` defaults to true.

## 9. Commit message format — SINGLE convention, no exceptions

历史提交里出现过三套写法（`feat(森林): …`、`修复：…`、`发布：…`），GitHub 提交列表因此长短不一、
分类错乱。**从现在起只允许一种格式**：

```text
<type>(<scope>): <中文简述>
```

- 冒号必须是**半角 `:` + 一个空格**；`type` 与 `scope` 一律小写英文。
- 简述用中文，≤ 30 字，结尾不加句号，动词开头（新增 / 修复 / 移除 / 调整 / 优化）。
- 需要解释时在第二行空行后写正文（每行 ≤ 72 字），可再用 `- ` 列条目；不要写文件路径和提交哈希。
- 只有文档、版本说明、测试这类改动才用 `docs` / `test`；不要用「发布」「修复」「调整」作前缀。

### type 取值（与 `docs/自动提交与发布.md` 的更新日志归类一致）

| type | 用途 | 更新日志归类 |
| --- | --- | --- |
| `feat` | 新功能、新配置项 | 新增 |
| `fix` | 缺陷修复 | 修复 |
| `refactor` / `perf` / `style` | 重构、性能、UI 观感调整 | 优化 |
| `docs` | 文档、`changelog/` 更新说明 | 内部调整 |
| `test` | 仅测试代码 | 内部调整 |
| `build` / `ci` / `chore` / `deps` / `release` | 构建、工作流、依赖、发版杂务 | 内部调整 |

### scope 取值（模块名，取自现有功能分组）

`庄园` `森林` `新村` `海洋` `物种` `好友` `运动` `设置` `概览` `验证` `配置` `切号` `发布`
`构建` `依赖` `文档` `测试`。跨模块时省略 scope，不要写 `(多个)`。

### 正反例

```text
feat(好友): 新增好友检测宽限期
fix(庄园): 102 冷却不再跨账号复用
refactor(概览): 合并状态与卡片状态显示
docs(发布): v3.5.10 更新说明
chore(构建): 升级 Gradle 插件

feat(好友): 增加好友检测时间。        ← 结尾句号，禁止
修复：切号后施肥误停                  ← 中文前缀，禁止
feat: 修bug                          ← 缺少 scope 与中文简述，禁止
feat(好友) : 新增好友检测宽限期        ← 括号后有空格，禁止
```

### 提交前自检

```bash
cd /workspace/Sesame-F
git log -1 --pretty=%s | grep -Eq '^(feat|fix|refactor|perf|style|docs|test|build|ci|chore|deps|release)(\([^()[:space:]]+\))?: .+[^。.]$' \
  && echo OK || echo '格式不符，按 §9 重写'
```

提交本身仍用显式身份，保证作者稳定：

```bash
git -c user.name='trae-solo-agent' -c user.email='solo-agent@trae.ai' commit -m 'fix(庄园): 102 冷却不再跨账号复用'
```

已推送的历史提交**不改写**（会破坏 tag 与已发布 APK 的对应关系），只保证后续提交遵守此格式。
