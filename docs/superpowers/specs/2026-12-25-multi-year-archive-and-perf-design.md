# LxhGET- 历年节气归档（2016–2030+）、年份切换器与全链路渲染提速设计规格

> Status: Historical Spec (Superseded by v1.2.0)

- **日期**：2026-12-25
- **范围**：数据协议（JSON Schema） + Python 发布工具链（`tools/lxh_tool/`） + 静态 Web 端（`web/`） + 托管缓存头（`web/public/_headers`）
- **兼容性承诺**：**100% 向后兼容已发布的 Android v1.0.0**（不改动 Android 代码，不发 v1.1.0）

---

## 1. 背景与目标（Intent & Why）

Cloudflare Workers Static Assets 免费版单次部署支持最多 20,000 个静态文件、单文件 25 MiB 且零流量费；按每期 3 个产物文件计，2016–2030 共 15 年（360 期）仅占 1,080 个文件（免费额度的 5.4%）。项目具备将《罗小黑战记》历年 24 节气图全部归档供粉丝一站式回看、同时保持官网首屏秒开与顺滑交互的条件。

### 核心目标（Goals）
1. **官方节气年历年归档**：以官方画风换季口径——**节气年（立春 → 次年大寒）**分组归档 2016–2030+ 全部有效节气图，每一年输出内容哈希命名的不可变静态 JSON（`/v1/years/<year>.<sha8>.json`）。
2. **首页方案 B 交互形态**：打开首页默认展示**「近一年」滚动 24 节气圆环**（一年四季画廊永远是满的，正中央聚焦最新一期），上方配一条极简液态玻璃**横向年份切换条**（`近一年 | 2026 | 2025 | … | 2016`）；切年份时优先停留在用户正在看的同一个节气（如 `2026 冬至 → 2025 冬至`），方便跨年对比同节气画作。
3. **Web 首屏与拖拽渲染全面提速**：
   - 首屏串行等待归零化（`<link rel="preload">` + `localStorage` Stale-While-Revalidate + 首帧骨架占位）；
   - 网络带宽向居中主图倾斜（`fetchPriority="high"`、跳过不可见远端槽位、先秒出缩略图再按序升级高清图）；
   - 主题色预算到清单 JSON（首帧零闪烁，免去主线程 `<canvas>` 像素采样阻塞）；
   - 消除拖拽时的 3 层大半径 GPU `filter: blur(82px)` 掉帧瓶颈；
   - `lxh-tool stage` 引入按原图 SHA-256 寻址的本地变体与色板缓存，使 360+ 期重打包从分钟级降至秒级。
4. **零破坏兼容**：已发布到 GitHub Releases 的 Android v1.0.0 无需升级即可继续拉取轻量 `/v1/manifest.json` 正常运行。

### 非目标（Non-Goals，明确留到下一轮）
- **Android 端改动（留待 v1.1.0）**：本轮不改 Android 代码；下一轮将同步加入「历年年份筛选」与「应用内自动更新下载/校验/安装机制」（按需评估并引入 `REQUEST_INSTALL_PACKAGES` 权限调整）。
- **历年历史图片抓取**：由另一台设备上的 Hermes Agent 按既定 `lxh-tool register` 与 `docs/HERMES_RUNBOOK.md` 逐步补录，公开仓库继续保持零官方图片、零密钥。

### 反目标（Anti-Goals）
- 严禁把 360 期全量塞进 `/v1/manifest.json`，导致首屏和 Android 后台轮询每次拉取数百 KB。
- 严禁在历史年份（如仅收录 8 期的 2016 年）渲染 16 张空白「暂未收录」占位卡。
- 严禁因为新增年份切换条而把桌面（`1440×900`、`1280×720`）或手机（`390×844`、`360×740`、`375×667`）撑出纵向滚动条。
- 严禁让本地构建缓存目录（`<private>/.cache/`）或任何非白名单文件泄露到 `dist/` 或公开仓库。

---

## 2. 方案对比与选型（Approaches）

| 方案 | 形态 | 权衡 | 结论 |
| :--- | :--- | :--- | :--- |
| 方案 A | 年份条 + 默认当年 24 节气圆环 | 每年初刚跨节气年时，当年只有 1–2 张图、两侧全是倒计时空框，首屏显得冷清 | 放弃 |
| **方案 B（已选定）** | **`近一年` 默认满画廊 + 历年液态玻璃年份切换条** | **打开即见满格近一年 24 节气画廊，又能一键翻阅 2016–2030 历年并同节气对比；仅顶部多一条 34px 轻盈胶囊栏** | **采用** |
| 方案 C | 首页仅近期 + 二级历年网格页（`#/archive`） | 大批量扫图快，但打破首页直接逛画廊的一体感，多一层页面跳转 | 放弃 |

**分年口径选型（已选定）**：采用**官方节气年（立春 → 次年大寒）**，而非公历年（小寒 → 冬至）。因为《罗小黑战记》官方系列画风均以立春为岁首切换，按节气年切分可确保同一年内全部 24 张画风完全统一，并与 `lxh-fan-wiki` 资料口径一致。

---

## 3. 核心算法与数据协议设计

### 3.1 节气年归属与排序规则（Python 与 TypeScript 严格一致）

1. **单期作品所属节气年 `get_solar_term_year(date_str, term_key)`**：
   - 若 `term_key`（忽略大小写去空白）为 `"xiaohan"` 或 `"dahan"` → 返回 `date.year - 1`。
   - 否则若 `term_key` 属于其余 22 个节气（`"lichun"` .. `"dongzhi"`） → 返回 `date.year`。
   - 兜底（未填 `term_key` 或自定义非节气 IP）：用天文公式算出 `date.year` 年北京时间立春公历日期 `lichun_date`；若 `date < lichun_date` 返回 `date.year - 1`，否则返回 `date.year`。
   - 当 `year_grouping == "calendar_year"`（仅用于 `cadence == "none"` 的通用 Fork）时，直接返回 `date.year`。
2. **当前节气年 `get_current_solar_term_year(today_cst)`**：
   - 计算 `today_cst.year` 年北京时间立春日期；若 `today_cst < lichun_date` 返回 `today_cst.year - 1`，否则返回 `today_cst.year`。
   - 例：`2026-12-25` → `2026`；`2027-01-10` → `2026`（仍在 2026《流年》系列，小寒/大寒归属 2026）；`2027-02-04`（立春当天）→ `2027`。
3. **节气年 `Y` 的 24 节气标准顺序**：
   - `1..22`：`Y` 年立春（`lichun`）→ `Y` 年冬至（`dongzhi`）
   - `23..24`：`Y+1` 年小寒（`xiaohan`）、`Y+1` 年大寒（`dahan`）

### 3.2 项目配置（`config/project.config.json` & `schema/project-config.schema.json`）

保留现有必填字段语义不变（`retention_months: 12`、`max_issues: 24` 继续控制 `/v1/manifest.json` 中 `issues` 轻量近期列表），新增两个**可选字段**（不破坏已有 Fork 配置）：
- `"archive_all_years"`: `boolean`（`LxhGET-` 设为 `true`；schema 未提供时默认 `false`）
- `"year_grouping"`: `"solar_term_year" | "calendar_year"`（`LxhGET-` 设为 `"solar_term_year"`；未提供时 `cadence == "solar_terms"` 默认 `"solar_term_year"`，否则 `"calendar_year"`）

### 3.3 公开主清单 `/v1/manifest.json`（`schema/manifest.schema.json`）

- 保持 `"schema_version": 1`，**Android v1.0.0 零改动完全兼容**（`ManifestParser.kt` 通过 `JSONObject` 读取已知字段，天然忽略新增可选键）。
- `issues`：仍然只保留近 `retention_months` 个月且最多 `max_issues` 期的最新列表（倒序），当 `cadence == "solar_terms"` 时按 `term_key` 去重（同节气只留最新 1 期，彻底消除闰年 ±1 天重复问题）。
- 新增可选顶层字段 `archive_years`（按 `year` **降序**排列，仅收录至少有 1 期有效图的年份；当 `archive_all_years == false` 时为 `[]`）：
  ```json
  "archive_years": [
    {
      "year": 2026,
      "label": "2026",
      "count": 22,
      "url": "/v1/years/2026.a1b2c3d4.json",
      "sha256": "a1b2c3d4..."
    },
    {
      "year": 2025,
      "label": "2025",
      "count": 24,
      "url": "/v1/years/2025.e5f60718.json",
      "sha256": "e5f60718..."
    }
  ]
  ```
- 每条 `IssueItem`（`manifest.json` 与 `years/*.json` 共用）新增可选字段 `palette`：
  ```json
  "palette": {
    "ambient_hue": 36,
    "accent_hue": 38,
    "accent_sat": 66
  }
  ```
  由 `tools/lxh_tool/palette.py` 在构建期按与前端 `theme.ts` 一致的 48×48 RGB→HSL 加权桶算法预算写入。

### 3.4 分年不可变归档清单 `/v1/years/<year>.<sha8>.json`（新增 `schema/year-archive.schema.json`）

```json
{
  "schema_version": 1,
  "year": 2025,
  "grouping": "solar_term_year",
  "issues": [ /* IssueItem[]，按 (date, id) 倒序排列 */ ]
}
```

- **确定性内容哈希（零缓存抖动）**：分年文件**刻意不包含随每次部署变动的 `generated_at`**，文件字节的 SHA-256 仅由 `{schema_version, year, grouping, issues}` 决定，取前 8 位作为 `<sha8>`。这样像 2016–2025 这些已完结的历史年份在后续每次新节气部署时文件名和哈希**完全不变**，`wrangler deploy` 自动跳过上传、Cloudflare 边缘与浏览器磁盘缓存长年 100% 命中。
- **缓存响应头（`web/public/_headers`）**：由于 Cloudflare Workers Static Assets 按路径字典序拼接重复头，必须使用显式 `! Cache-Control` 覆盖 `/v1/*`：
  ```text
  /v1/*
    Cache-Control: public, max-age=300, s-maxage=300, stale-while-revalidate=600

  /v1/years/*
    ! Cache-Control
    Cache-Control: public, max-age=31536000, immutable
  ```

---

## 4. Python 发布工具链升级（`tools/lxh_tool/`）

1. **新增 `tools/lxh_tool/palette.py`**：与 `web/src/theme.ts` `extractHueAccentFromRgba` 同算法的 48×48 RGB→HSL 主色提取函数，返回 `{ambient_hue, accent_hue, accent_sat}`（全部整数，约束在 `[0..359]` / `[38..82]`）。
2. **`tools/lxh_tool/schedule.py`**：新增 `solar_term_year_for_issue(issue_date, term_key=None)` 与 `current_solar_term_year(today_cst)`，并补全跨立春边界单元测试（如 `2027-01-05 xiaohan → 2026`、`2027-02-04 lichun → 2027`）。
3. **`tools/lxh_tool/stage.py`**：
   - **本地内容寻址构建缓存**：在 `<private>/.cache/variants/<orig_sha256>/` 缓存 `display.jpg`、`thumb.webp` 与 `meta.json`（含尺寸、SHA-256、palette、编码器版本号 `cache_version: 1`）。命中缓存时直接 `shutil.copy2` 写入 `dist/assets/issues/<id>/`，完全跳过 Pillow 缩放/编码/色板计算；未命中时编码后原子写入缓存再复制到 `dist`。
   - **归档模式构建**：
     - 当 `archive_all_years == True`：所有 `removed != True` 的历史有效期数全部输出静态资源到 `dist/assets/issues/<id>/`，并按 `year_grouping` 分桶写出 `/v1/years/<year>.<sha8>.json` 及 `manifest.archive_years`；同时 `manifest.issues` 依然只放近 `retention_months` / `max_issues` 期（并在 `cadence == "solar_terms"` 时按 `term_key` 去重）。
     - 当 `archive_all_years == False`：保持现有行为（仅输出滚动窗口内的资源，`archive_years: []`）。
   - 返回的 `stage` 摘要新增 `archived_year_count`、`total_staged_issue_count`、`cache_hits`、`cache_misses`（均保留现有字段兼容）。
4. **`tools/lxh_tool/verify.py`**：
   - 禁止 `.cache` 目录泄露进 `dist/`；
   - 校验 `manifest.archive_years` 中每一条对应的 `/v1/years/<year>.<sha8>.json` 存在、SHA-256 匹配、通过 `schema/year-archive.schema.json`；
   - 去重校验 `manifest.issues` + 全部 `years/*.json` 中每一项 `thumb`/`display`/`orig` 的文件存在、字节数、SHA-256、宽高和图像可解码性；
   - 新增 Cloudflare Workers Free 20,000 文件上限守卫：超过 `16,000` 个文件发出 warning，超过 `20,000` 个文件直接报错拦截（exit 3）。

---

## 5. Web 端交互形态与渲染提速设计（`web/`）

### 5.1 首页形态与年份切换器（方案 B）

```text
┌────────────────────────────────────────────────────────┐
│ 罗小黑节气壁纸                             [ A | ☀ | ☾ ] │  ~48px
│ 今日 · 丙午年冬月十六                                     │
├────────────────────────────────────────────────────────┤
│       ( 近一年 )  2026  2025  2024  2023 … 2016         │  ~36px（液态玻璃横向胶囊）
├────────────────────────────────────────────────────────┤
│                                                        │
│       [ 大雪 ]     [   冬 至  (大图)   ]     [ 小寒 ]    │  calc(100dvh - 基准 - 年份条高)
│                                                        │
├────────────────────────────────────────────────────────┤
│                   ‹    冬至    ›                        │  ~60px
│                2026-12-22 · 本期最新  22/24              │
├────────────────────────────────────────────────────────┤
│         [ 下载 Android 版 ]   [ iPhone 快捷指令 ]        │  ~46px
├────────────────────────────────────────────────────────┤
│  GitHub 开源仓库   Android v1.0.0 · 签名指纹与安装说明    │  ~74px
└────────────────────────────────────────────────────────┘
```

- **年份条显隐策略（Builder Call）**：
  - 仅当 `manifest.archive_years.length >= 2` 时显示年份条（只有 1 年数据时隐藏，避免给刚起步的 Fork 显示冗余单年条；待 Hermes 录完任意第二年如 2025 后自动亮出）。
  - 通过在 `#app` 上切换 `.has-year-bar` 控制 CSS 变量 `--year-bar-h`（隐藏时 `0px`，显示时桌面 `42px` / 手机 `38px`），并把桌面 `.carousel-stage` 设为 `clamp(340px, calc(100dvh - 274px - var(--year-bar-h)), 660px)`、手机设为 `clamp(300px, calc(100dvh - 258px - var(--year-bar-h)), 560px)`，**确保无论有无年份条，在 `1440×900`、`1280×720`、`390×844`、`360×740`、`375×667` 下均严格零纵向滚动条**。
- **各视图槽位规则**：
  - **`近一年`（默认，哈希 `#/`）**：以当前节气年（`立春 → 次年大寒`）24 节气为环形骨架，从 `manifest.issues` 按 `term_key` 填充已发布图，当年未到节气显示倒计时占位；默认聚焦 `manifest.latest_issue_id`。
  - **当前节气年（如 `2026`，哈希 `#/year/2026`）**：同为 `立春 → 次年大寒` 24 槽，来自该年归档 JSON 的已发布图 + 当年剩余未到节气倒计时。
  - **往年归档（`year < currentSolarTermYear`，如 `2025`、`2016`，哈希 `#/year/2025`）**：**只展示该年实际收录的已发布作品**，按节气年正序（立春 → … → 大寒）排列成平滑圆环，**零空占位卡**；当某往年只有 1 张图时退化为居中单卡展示（现有 `poolSize = count === 1 ? 1 : 7` 已支持）。
- **跨年同节气记忆与防竞态**：
  - 切换年份时记录当前聚焦卡片的 `term_key`（如 `dongzhi`），新一年数据就绪后优先定位到同一 `term_key`（例如 `2026 冬至 → 2025 冬至 → 2024 冬至`），若目标年份未收录该节气则落在该年最新一期。
  - 按年请求使用内存缓存 `Map<number, YearArchive>`，且用递增 `switchRequestId` 丢弃过期的异步响应，连点 `2025 → 2024 → 2023` 绝不串态；加载中在目标年份胶囊上显示柔和脉冲高亮（`aria-busy="true"`），加载失败则优雅提示并停留在原视图。
  - 路由支持：`#/`（近一年）、`#/year/YYYY`（指定节气年，支持分享直达与浏览器前进后退）、`#/android`、`#/ios`。

### 5.2 渲染与加载速度优化（4 项硬核优化）

1. **首屏零白屏 & 预加载（`web/index.html`、`web/src/main.ts`、`web/src/api.ts`）**：
   - `index.html` `<head>` 加入 `<link rel="preload" href="/v1/manifest.json" as="fetch" crossorigin />`，让浏览器在解析 JS 模块的同时并发拉取清单。
   - `main.ts` 启动时先同步读取 `localStorage` 缓存的上一次合法 `manifest`（键 `lxh_manifest_cache_v1`，经 `parseManifest()` 严格校验），回访用户 **0ms 直接出画廊**，同时后台拉取最新 `/v1/manifest.json`，仅在 `generated_at` 或 `latest_issue_id` 或 `archive_years` 变化时静默更新并刷新缓存。
   - 首次冷访问（无缓存）时不再让 `#app` 保持空白，立即渲染顶栏、柔和玻璃占位骨架与底部双按钮，清单返回后无缝填入画廊。
2. **带宽优先级与分阶解码（`web/src/carousel.ts`）**：
   - 仅当槽位处于可见范围 `|d| <= 2.3` 时才为 `thumbImg` 赋值 `src`（远端 `±3` 透明槽不再抢首屏带宽）；
   - 居中卡片（`isCenter`）设 `thumbImg.fetchPriority = 'high'` 与 `displayImg.fetchPriority = 'high'`，侧边卡片设 `fetchPriority = 'low'`；
   - **取消首屏同时预拉 3 张 `display.jpg`**：仅当居中卡片的 `thumbImg` 就绪后才升级**居中卡本身**的 `displayImg`；±1 邻卡的 `displayImg` 仅在居中卡 `displayImg` 加载完成且处于空闲（`requestIdleCallback` 或 `setTimeout(..., 120)`）时按需预热。
3. **构建期主题色零闪烁（`web/src/render.ts`、`web/src/theme.ts`）**：
   - `onActiveChange` 优先直接读取 `slot.issue.palette` 应用主题色，**不等图片下载和解码完成**，首帧即呈现该节气真实配色，且完全消除 `<canvas>` `getImageData` 主线程同步阻塞；
   - 仅当旧清单缺少 `palette` 字段时降级回现有 `extractPaletteFromImage(img)`。
4. **消除拖拽 GPU 模糊瓶颈（`web/src/styles.css`）**：
   - 将 `.ambient-orb` 上的 `filter: blur(82px)` 改为零滤镜的多段柔和 `radial-gradient(...)`（`0%` → `35%` → `68%` → `transparent 100%`），视觉氛围柔和一致但彻底移除 3 层全屏大半径高斯模糊开销；
   - 为 `.gallery-card` 增加 `contain: layout style` 缩小浏览器重排/样式计算范围；
   - 桌面/手机拖拽中（`.carousel-stage.is-dragging`）保持 60fps 顺滑不卡顿。

---

## 6. 留给实施阶段（Builder）的工程细节

- 具体 CSS 颜色透明度微调、年份胶囊横向滚动边缘渐隐 mask 细节、以及 `requestIdleCallback` 在 Safari 下的 `setTimeout` 降级封装由实现阶段按既有代码风格直接落地。
- 测试覆盖要求：
  - Python `pytest`：覆盖 `solar_term_year_for_issue` 跨立春边界、`palette.py` 输出合法性、`stage.py` 多年度归档 + 缓存命中提速 + 内容哈希稳定性、`verify.py` 分年文件校验与篡改拦截 + 20,000 文件门槛。
  - Web `vitest`：覆盖 `solarTerms.ts` 节气年槽位构建（`近一年` / 当前节气年 / 历史残缺年份）、`api.ts` `archive_years` + `palette` + `YearArchive` 解析与缓存校验、`carousel.ts` 优先级/延后加载逻辑。
  - 浏览器实测：用包含 2024–2026 多年度（含 9:19 海报及残缺往年）的本地预览，在 `1440×900`、`1280×720`、`390×844`、`360×740`、`375×667` 下核验零滚动条、年份秒切、同节气保留、首屏请求数与加载优先级。
- 更新 `docs/HERMES_RUNBOOK.md`：简明补充 Hermes 如何补录往年节气图（直接 `lxh-tool register` 即可，`stage` 会自动按节气年分桶归档并命中本地转码缓存）。

---

## 7. Android `v1.1.0` 联动升级规格（已拍板纳入本轮）

### 7.1 国产 ROM 保活误判修复 & 移除右上角不明黄点
- **小米 / 华为 / OPPO / vivo 等国产 ROM 休眠开关适配**：在 `KeepAliveHelper.kt` 中增加 `shouldShowHibernationStep(context)`：
  - Android `< 11` 返回 `false`；
  - 对已知裁剪了原生 AOSP「不使用时暂停应用活动」开关的国产 ROM（`xiaomi` / `redmi` / `poco` / `huawei` / `honor` / `oppo` / `oneplus` / `realme` / `vivo` / `iqoo`），返回 `false` 且不再把 `isAutoRevokeWhitelisted` 计入缺失项（改由厂商「自启动 + 省电无限制」覆盖）；
  - 仅在原生 Android / 三星等真正具备该入口且 `resolveActivity` 可达的设备上展示「防长期休眠」按钮与状态。
- **彻底移除右上角常驻黄点**：隐藏/移除 `MainActivity` 顶栏无文字解释的 `settingsDot`，避免用户在主页看到莫名其妙的红/黄点；各项保活状态清晰呈现在设置抽屉的彩色状态胶囊中。

### 7.2 三个弹窗的真机液态玻璃美学重构
1. **`OnboardingDialogFragment`（首次引导弹窗）**：
   - 放弃 `MaterialAlertDialogBuilder` 外壳，改用原生自定义 `Dialog` + 带圆角半透明玻璃 Window 背景，真正激活 Android 12+ `window.setBackgroundBlurRadius(72)` + `FLAG_BLUR_BEHIND` 窗体实时高斯模糊，外留 `18dp` 呼吸边距；
   - 内部各分组卡片改为真正半透明磨砂玻璃层级（使用 `palette.surface` + 内高光描边，彻底去除实色不透明 `palette.bg` 糊底）；
   - 右侧状态按钮改用清晰的状态胶囊样式，小米机型自动隐藏无意义的「关闭长期未使用休眠」行。
2. **`SettingsBottomSheet`（设置与保活抽屉）**：
   - 统一半透明毛玻璃底板 + 顶部柔光描边 + 半透明内层分组卡片（去除实色 `palette.bg`）；
   - 保活状态改用直观的分项状态胶囊展示，小米等国产 ROM 自动隐藏「防长期休眠」按钮；
   - 新增「检查更新 / 版本 v1.1.0」卡片行，支持在设置内随时检查并一键应用内更新。
3. **`IssueDetailBottomSheet`（节气大图详情抽屉）**：
   - 预览图高度提升至响应式 `440dp`（`fitCenter` + 玻璃画框背景），完整舒展呈现 `9:19` 官方竖屏海报与底部书法题字；精简底部提示文案。

### 7.3 Android 端历年年份切换器
- 首页顶部保留「本期最新」大图卡片不变（同时优先使用 `issue.palette` 秒出主题色）；
- 下方「节气图库」标题下方新增横向可滚动液态玻璃年份胶囊条（`近一年 | 2026 | 2025 | …`），仅当 `manifest.archiveYears.size >= 2` 时显示；
- 点击某一年时通过 `ManifestRepository.fetchYearArchive()` 按需拉取 `/v1/years/<year>.<sha8>.json`（带 SHA-256 校验与内存缓存），无缝切换下方双列竖向图库并更新期数徽章。

### 7.4 正经应用级应用内更新机制（已批准新增 `REQUEST_INSTALL_PACKAGES`）
- `AndroidManifest.xml` 新增 `<uses-permission android:name="android.permission.REQUEST_INSTALL_PACKAGES" />`（仅在用户主动点击更新时触发系统授权一次）与 `androidx.core.content.FileProvider`（仅暴露 `cache-path` `updates/`）；同步更新 `.github/workflows/ci.yml` 权限门禁（放行 `REQUEST_INSTALL_PACKAGES`，其余存储/定位/GMS 仍严格禁止）。
- 新增 `AppUpdater.kt`：流式下载 `SITE_URL + appRelease.apkUrl`（上限 25 MiB）并回调实时下载进度 → 强制校验 `SHA-256` 与 `appRelease.sha256` 一致（不匹配立刻删除拒绝安装）→ 若系统尚未允许本应用安装未知来源应用，引导打开 `ACTION_MANAGE_UNKNOWN_APP_SOURCES` 并在返回 `onResume` 后自动续接拉起系统安装器 `ACTION_VIEW` + `FLAG_GRANT_READ_URI_PERMISSION`。
- `MainActivity` 顶部更新横幅与设置页均接入实时进度条与一键安装（下载失败时保留「前往官网下载」兜底）。
- 版本号升至 `versionCode = 2`、`versionName = "1.1.0"`。

