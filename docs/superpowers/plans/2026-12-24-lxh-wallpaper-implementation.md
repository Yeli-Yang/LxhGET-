# LxhGET- 实施计划 v2

> **Spec:** [design_spec.md](file:///C:/Users/Jasper/.gemini/antigravity/brain/41afaf02-5c7f-4c8c-9e3c-f6488d43e9ed/design_spec.md)（v2，获批后归档到 `docs/superpowers/specs/`）
> 每个 Task 先写测试（TDD）→ 实现 → 跑通测试 → 单独提交一次 commit。

**Goal:** 从零搭建网站、Android 客户端和 Hermes CLI，三端共用同一套协议，仓库零版权素材、零密钥，Fork 后只改一个配置文件即可复用。
**Tech Stack:** Python 3.10+（Pillow、jsonschema、pytest）· Vite + TS + Vitest + Wrangler · Kotlin + ViewBinding + Material 3 + WorkManager + DataStore + OkHttp + Coil（minSdk 26 / targetSdk 35）· GitHub Actions

## User Review Required

> [!IMPORTANT]
> 获批后 **Task 0** 会在本机安装：JDK 17（通过 winget）、Android Command-Line Tools（装到 `%LOCALAPPDATA%\Android\Sdk`，只装 platform-tools、platforms;android-35、build-tools;35.0.0），以及项目内的 Python `.venv` 和 `web/node_modules`。

> [!WARNING]
> 以下停靠点我不会擅自执行：真实 `wrangler deploy`、Cloudflare 规则与 Token、正式签名 Keystore、真实官方图片、iOS iCloud 链接、`config.sources[]` 官方信源列表（需要你填写）。

## Global Constraints
- 仓库内的图片只允许出现在白名单路径（SVG 图标）；不得包含 `qa_*`、密钥、证书、`.env`。
- 服务端只做等比缩放；三档图片变体分别为 thumb 640 WebP、display 长边 2560 JPEG q90、orig 原始文件。
- `crop.py` 与 `CropCalculator.kt` 必须通过同一份 `schema/crop-golden-vectors.json`。
- App 不内置节气表，所有调度参数都来自 manifest 的 `next_expected` 和 `poll`。
- Android 权限只允许 spec §7.1 清单里的那几项；Release APK 小于 5 MB。
- Cloudflare 规则只作用于 `lxh.yeliyang.cn`；不限流 `/v1/*`；禁止开启整个 zone 生效的功能。

## Review Focus（必须有测试覆盖）
1. HTML 质询页伪装成 200 返回 → 客户端判定 `BLOCKED`，不动壁纸（Task 4）。
2. 手动选了旧图之后，同一期出了修正版（rev+1）→ **不**覆盖；而自动应用的那一期出了修正版 → 重新应用（Task 4）。
3. 横屏平板、21:9 屏幕、主体框贴边或放不下 → 裁切不越界，`clipped` 判断正确（Task 1，Kotlin 端在 Task 4 复用同一份向量）。
4. 冬至到小寒跨年时 `next_expected` 计算正确；`next_expected` 为 null 或已过期时客户端退回 idle 节奏（Task 1 / Task 4）。
5. 图片 SHA 不匹配、文件截断、HTML 伪装成图片 → 不调用 `setBitmap`（Task 5）。

---

### Task 0：仓库、Schema、配置、工具链
- 执行 `git init -b main`；编写 `.gitignore`（屏蔽 `.venv`、`node_modules`、`dist`、`**/qa/`、`*.jks`、`*.keystore`、`*.p12`、`*.pem`、`.env*`、`local.properties`、`android/**/build`）。
- 创建 `config/project.config.json`（包含 `site_url`、`app_id`、名称与版权文案、`cadence: "solar_terms"`、`retention_months: 12`、`sources: []`、`signing_cert_sha256: ""`、`ios_shortcut_url: ""`）。
- 编写 `schema/` 下的 project-config / issue-meta / manifest / ios-latest / cli-output 共 5 份 Schema。
- 安装工具链。
- **验证**：`java -version`、`sdkmanager --list_installed`、`pytest --version` 均正常；配置文件通过 Schema 校验。

### Task 1：裁切与节奏内核（`tools/lxh_tool/crop.py`、`schedule.py`、`fixtures.py`）
- `compute_crop(W, H, dw, dh, box) -> CropResult(x, y, w, h, clipped)`
- `next_expected(cadence, today) -> {date, window_start, window_end} | None`（内置 `solar_terms` 节奏，使用 2025–2040 年天文表，节气时刻按 UTC+8 处理；另支持 `none` 节奏）
- `generate_fixture(path, w, h, seed)`
- **测试**：`schema/crop-golden-vectors.json`（覆盖 1:1、3:4、16:9、9:16、超宽、超窄、横屏目标、主体框贴边、主体框大于裁切框）以及跨年用例。
- 运行 `pytest tools/tests/test_crop.py tools/tests/test_schedule.py`。

### Task 2：Hermes CLI（`next`、`preview`、`register`、`remove`、`stage`、`verify`、`check-hygiene`、`gen-fixtures`）
- `preview` 输出一张拼好 5 个设备档案的 `qa_sheet.png`，同时在 JSON 里给出每个档案的 `clipped` / `clock_overlap` 警告。
- `register` 遇到 SHA 重复返回 4；同一个 id 换图必须加 `--revise`。
- `stage` 生成 3 个变体（文件名带哈希）、manifest（含 `next_expected`、`poll`）、ios-latest 和 APK 条目。
- 所有命令按 `cli-output.schema.json` 输出 JSON，并使用统一的退出码。
- **测试**：12 个月窗口裁剪、rev 递增、`--revise` 防护、`verify` 拦截 `qa_*` 和超过 25 MiB 的文件、hygiene 拦截密钥和白名单外的图片、display 不放大小图。
- **端到端**：`gen-fixtures → preview → register → stage → verify` 全部返回 0，并目视检查 `qa_sheet.png`。

### Task 3：网站（`web/`）
- 包含 `api.ts`（manifest 校验与降级）、`ua.ts`（识别小红书、微信、QQ、微博的内置浏览器）、`render.ts`（最新一期、图库、原图下载、APK 卡片含证书指纹、内置浏览器遮罩、未知来源安装指引、iOS 4 步 + 防覆盖指引）、`styles.css`、`wrangler.jsonc`、`public/_headers`。
- **测试**：Vitest 覆盖 manifest 解析、`javascript:` URL 过滤、UA 识别、`app_release` 为空时的降级。
- 运行 `npm test && npm run build`，把产物 stage 进 `dist/` 后跑 `verify`，再在本地预览中检查桌面视口、手机视口和模拟小红书 UA 下的页面。

### Task 4：Android 领域层与网络层（纯 JVM 测试）
- 搭建 Gradle 工程（从 `../config/project.config.json` 注入 `applicationId`、`SITE_URL`），配置 R8 和 ViewBinding。
- 实现 `CropCalculator`、`PollScheduler`（按 manifest 中的 poll 参数、抖动和静默时段计算下次检查时间）、`SyncDecision`（spec §7.3 的规则，包括 rev 和 `by` 字段）、`SyncTrigger`、`ManifestModels`、`ManifestRepository`（OkHttp 缓存 + 内容类型与 Schema 校验）。
- **测试**：CropCalculator 读取同一份黄金向量；PollScheduler 覆盖窗口内、窗口外、null、已过期、静默时段；SyncDecision 覆盖新一期、rev 修正（AUTO 与 MANUAL 两种情况）、关闭开关、首次引导两个出口；用 MockWebServer 测试 304、HTML 伪装 200、403、429 和非法 JSON。
- 运行 `gradlew testDebugUnitTest`。

### Task 5：Android 壁纸、后台、首次引导与保活、UI
- 实现 `AppPreferences`、`ImageFetcher`（流式 SHA-256、25 MiB 上限、区域解码）、`WallpaperApplier`、`GallerySaver`（API 29+ 用 MediaStore，26–28 用 SAF）、`SyncWorker`（`wifi_only` 时加不计费网络约束；失败时发通知）、`WorkManagerSyncTrigger`。
- 实现 `KeepAliveHelper`：国产激进杀后台厂商识别（小米/红米、华为、荣耀、OPPO、一加、realme、vivo、iQOO）、通知权限与电池白名单实时状态检测、各厂商自启动设置页 Intent 及应用详情页退回方案、澎湃 OS 锁屏画报提示文案。
- UI：`OnboardingDialog`（**首次启动一步配齐**：必选换哪里 + 权限与保活清单〔通知权限、一键电池白名单、国产机型自启动跳转〕+ 立即换上 / 仅保存双出口）、`MainActivity`（最新一期、降级提示条、升级横幅、图库、设置按钮权限缺口微提示点）、`IssueDetailSheet`、`SettingsSheet`（自动更新、换哪里、使用原图、仅 Wi-Fi、权限与后台保活复查区、关于与证书指纹）。
- **测试**：`ImageFetcherSecurityTest`、`KeepAliveHelperTest`（覆盖各厂商识别、原生/Pixel 不展示厂商自启动项、通知与白名单缺失状态计算）。
- 运行 `gradlew testDebugUnitTest lintDebug assembleDebug assembleRelease`，然后用 `aapt2 dump permissions` 核对权限清单并确认 APK 小于 5 MB。

### Task 6：文档、CI 与总验收
- 编写 `docs/HERMES_RUNBOOK.md`（节奏安排、命令、退出码表、回滚）、`CLOUDFLARE_SECURITY.md`（规则表达式、禁用项、Token 权限）、`FORK_GUIDE.md`、`RELEASE_SIGNING.md`、`ios/SHORTCUT_GUIDE.md`、`README.md`、`.github/workflows/ci.yml`。
- 全量验证（命令见下），按 Product Craft 的 Gate 3/4 自查，最后输出 walkthrough。

## Verification Plan
```powershell
tools\.venv\Scripts\python -m lxh_tool check-hygiene --repo .
tools\.venv\Scripts\pytest tools\tests -v
cd web; npm test; npm run build; cd ..
tools\.venv\Scripts\python -m lxh_tool gen-fixtures --private-dir $env:TEMP\lxh-e2e   # 随后依次执行 preview / register / stage / verify
cd android; .\gradlew.bat testDebugUnitTest lintDebug assembleDebug assembleRelease
```
**人工**：真机走一遍完整流程（首次引导一次性配齐换哪里/通知/电池白名单/自启动 → 立即换上 → 手动选旧图 → 发布修正版和新一期 → 断网）；在 Cloudflare 按文档配置规则；Hermes 用真实图片完成首次发布；用国内三大运营商网络实测下载速度。
