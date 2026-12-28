# LxhGET- 设计文档 v2

> Status: Historical Spec (Superseded by v1.2.0)

> 免费、无广告、开源的《罗小黑战记》节气壁纸工具；Fork 后改一个配置文件即可追更任意画师 / IP。
> 分工：本工程交付网站、Android 客户端与确定性 CLI；**Hermes Agent** 负责确认官方新图、标注主体框、验收质检图、发布上线。

## 0. 总纲

**首次引导一次性配齐，后续零打扰；效果由内部保证，该要的权限一次说明白要全，不该要的绝不申请。**

- 用户侧：装上 → 首次引导走完「选换哪里 + 配齐通知/电池白名单/自启动」→ 结束。之后彻底省心，不用等到漏更了才回头折腾。
- 复杂度全部由系统吸收：裁切由主体框 + 设备实际分辨率自动算；更新节奏由服务端下发；权限与保活引导集中在首次一步配齐。

---

## 1. 目标 / 非目标 / 反目标

**目标**
1. 粉丝访问 `lxh.yeliyang.cn`：看最新一期与近一年图库、下载官方原图、下载 APK（附签名证书指纹）、按指引配置 iOS 快捷指令。
2. 构图不改：服务端只做等比缩放（不裁、不加蒙版、不扩图），裁切在端侧按真实屏幕完成。
3. 克制的 Android 客户端：手动选旧图后不被覆盖，直到新一期上线；关掉自动更新就彻底停止。
4. 国内可用、省电、抗突发流量：纯静态 + 服务端下发轮询策略，零 GMS。
5. 失败时体面降级：拿到 HTML 质询、图片损坏或系统拦截时，不闪退、不黑屏。
6. 开源干净：仓库零官方图、零密钥；Fork 只改 `config/project.config.json`。

**非目标（v1）**：自建后端 / 数据库 / 账号；FCM 与厂商推送（保留 `SyncTrigger` 接口）；应用内安装 APK；壁纸蒙版或扩图；动态壁纸模式（列为 v1.1 候选）；检测用户在 App 外更换壁纸（用户没关自动更新即视为接受自动更换）。

**反目标**：官方图、`qa_*`、证书、Token 进入公开仓库或线上站点；把用户壁纸刷成黑屏；防护规则连坐 `yeliyang.cn` 其他服务；手动选的旧图被后台覆盖。

---

## 2. 环境与平台边界（已实测 / 已核实）

- 本机：Python 3.15.2 + Pillow、Node 26.14 / npm 11.21、git、ffmpeg、winget；**缺少 JDK、Android SDK、wrangler**（实施 Task 0 安装最小化工具链）。工作区为空，尚未 `git init`。
- Workers Static Assets：单文件 ≤ 25 MiB；免费版每个版本最多 20,000 个文件；静态请求免费、不限量、不计 Worker 调用次数；部署按版本原子切换，可用 `wrangler rollback` 回滚。
- **Cloudflare 的 Bot Fight Mode 和 Under Attack 都是整个 zone 生效的，无法只限定子域**，禁止开启（见 §8）。
- iOS：未签名的 `.shortcut` 文件无法导入，需要 iCloud 共享链接；「设定墙纸照片」需要用户自建一个定时个人自动化。

---

## 3. 关键取舍

| 维度 | 选定 | 理由 |
|---|---|---|
| 分发 | 纯静态 Workers Static Assets | 零成本扛住突发流量，部署原子化 |
| 更新节奏 | **服务端在 manifest 里下发 `next_expected` + `poll` 策略**，App 不内置节气表 | 节气数据只有一份；Fork 可适配任意更新节奏；不发版也能调频或紧急降频 |
| 裁切 | **Hermes 标注 `subject_box`（主体框）**，端侧按设备实际宽高计算 | 能表达"哪块绝对不能裁掉"；任意比例（含横屏 / 折叠屏）都能算对；`preview` 能自动判断主体是否被裁 |
| 图片变体 | `thumb`（640 WebP）/ `display`（长边 2560 JPEG，构图不变）/ `orig`（原始文件） | 默认用 `display` 省流量；原图交给用户开关和网页下载 |
| 触发 | 服务端策略驱动的轮询 + 每次打开 App 检查一次 | 国内稳定；后台被杀也能在打开时补上 |
| UI 栈 | Kotlin + XML/ViewBinding + Material 3 | APK 约 2–4 MB |
| 升级 | App 内提示 → 跳转浏览器下载 | 零安装器权限 |
| 首次引导与保活 | **首次启动一步配齐**：必选「换哪里」+ 一次性申请通知、电池白名单与国产机型自启动/锁屏画报引导 + 双出口（「立即换上」/「仅保存设置」） | 一次配置到位，后续彻底省心，避免用户日后遇到后台被杀或漏更 |

---

## 4. 目录结构

```text
LxhGET-/                              # 公开仓库
├── config/project.config.json        # Fork 唯一配置：名称、域名、版权声明、信源列表、节奏类型、证书指纹、iOS 链接
├── schema/                           # project-config / issue-meta / manifest / ios-latest / cli-output / crop-golden-vectors
├── tools/lxh_tool/                   # Hermes CLI（Python 3.10+，依赖 Pillow、jsonschema）
│   ├── cli.py  crop.py  schedule.py  preview.py  register.py  stage.py  verify.py  hygiene.py  fixtures.py
│   └── tests/
├── web/                              # Vite + TS 静态站 + wrangler.jsonc + public/_headers
├── android/                          # Kotlin 客户端（包名 cn.yeliyang.lxhwallpaper，由配置注入）
├── ios/SHORTCUT_GUIDE.md
├── docs/HERMES_RUNBOOK.md  CLOUDFLARE_SECURITY.md  FORK_GUIDE.md  RELEASE_SIGNING.md
└── .github/workflows/ci.yml

LxhGET-private/                       # 仓库外，绝不进 Git
├── issues/<id>/  orig.<ext>  issue.json  qa/qa_sheet.png
├── releases/  app-<ver>.apk  release.json
├── keys/  release.keystore           # 必须异地备份，丢失后用户将无法覆盖升级
└── dist/                             # stage 产物，直接用于 wrangler deploy
```

---

## 5. 数据协议

### 5.1 期号（通用化）
- `id`：`^[a-z0-9][a-z0-9-]{2,63}$`，按约定使用 `YYYY-MM-DD-<slug>`（如 `2026-12-22-dongzhi`），字典序即时间序，跨年也不会错乱。
- 节气只是可选标签：`tags.term_key`、`tags.term_name_zh`。Fork 到其他 IP 时可以不填。

### 5.2 `/v1/manifest.json`
```jsonc
{
  "schema_version": 1,
  "generated_at": "2026-12-22T09:30:00Z",
  "site_url": "https://lxh.yeliyang.cn",
  "latest_issue_id": "2026-12-22-dongzhi",
  "next_expected": {                    // 由 stage 根据配置的节奏类型计算；为 null 时客户端走 idle 节奏
    "date": "2027-01-05",
    "window_start": "2027-01-04T00:00:00Z",
    "window_end": "2027-01-07T15:00:00Z"
  },
  "poll": {                             // 服务端可随时调整，无需发版
    "window_interval_min": 45, "idle_interval_hours": 24,
    "jitter_min": 15, "quiet_hours_local": [23, 8], "min_interval_min": 30
  },
  "notice": null,                       // 可选公告，如"项目暂停"或下架说明
  "app_release": { "version_code": 3, "version_name": "1.0.2", "apk_url": "/downloads/app/lxh-1.0.2.apk",
                   "sha256": "…", "size_bytes": 3145728, "min_sdk": 26, "notes": "…" },
  "issues": [{
    "id": "2026-12-22-dongzhi", "date": "2026-12-22", "title": "冬至",
    "tags": { "term_key": "dongzhi", "term_name_zh": "冬至" },
    "rev": 1,                           // 同一期修正重传时 +1
    "published_at": "2026-12-22T09:30:00Z",
    "source_credit": "《罗小黑战记》官方", "source_url": "https://…",
    "subject_box": { "x": 0.30, "y": 0.18, "w": 0.42, "h": 0.60 },
    "thumb":   { "url": "/assets/issues/<id>/thumb.<sha8>.webp",   "w": 640,  "h": 853,  "mime": "image/webp", "size_bytes": 0, "sha256": "…" },
    "display": { "url": "/assets/issues/<id>/display.<sha8>.jpg",  "w": 1920, "h": 2560, "mime": "image/jpeg", "size_bytes": 0, "sha256": "…" },
    "orig":    { "url": "/assets/issues/<id>/orig.<sha8>.<ext>",   "w": 3000, "h": 4000, "mime": "image/png",  "size_bytes": 0, "sha256": "…" }
  }]
}
```
- `latest_issue_id` = `date` 最大的一期（补发旧期不会触发客户端自动切换）。
- 保留窗口：最近 12 个月（`config.retention_months`）。
- 资源文件名带内容哈希，因此可以用 1 年 `immutable` 缓存，修正重传也不会命中脏缓存。
- `display`：长边 ≤ 2560，JPEG q90，**只做等比缩放**；如果原图本身更小，直接复用原图。

### 5.3 `/v1/ios/latest.json`
`{ schema_version, issue_id, rev, title, display_url, orig_url, sha256 }`（URL 均为绝对 HTTPS 地址）。

### 5.4 主体框裁切算法（`crop.py` ⇄ `CropCalculator.kt`，共享黄金测试向量）
输入：原图 `(W,H)`、设备**实际**壁纸尺寸 `(dw,dh)`（**不做横竖规范化**）、`subject_box` 归一化矩形。
1. `r = dw/dh`。基准框取原图内能放下的最大 `r` 比例矩形：若 `W/H > r`，则 `ch = H, cw = H·r`；否则 `cw = W, ch = W/r`。
2. 主体框中心 `(cx, cy)` 换算为像素。
3. `left = clamp(cx − cw/2, 0, W − cw)`，`top = clamp(cy − ch/2, 0, H − ch)`；取整后保证 `w, h ≥ 1` 且不越界。
4. `clipped = 主体框没有被裁切框完整包含`，只用于 `preview` 报警，客户端照常应用。
5. 端侧解码：先 `inJustDecodeBounds` 读尺寸 → 计算 `Rect` → 选 `inSampleSize` → `BitmapRegionDecoder.decodeRegion`（不支持时退回采样整图解码再裁切）→ 缩放到 `(dw,dh)`。

> 如实说明：1:1 或 3:4 的图裁成竖屏时高度已经铺满，只能左右取景。如果官方构图里主体本身就在画面顶部，锁屏时钟必然会压上去，`preview` 只能报警，没有其他手段可以避开。

---

## 6. Hermes CLI 契约

所有子命令都向 stdout 输出单个 JSON 对象（格式见 `schema/cli-output.schema.json`，包含 `ok`、`warnings[]`、`errors[]` 和各命令的专属字段）。退出码：`0` 成功；`2` 参数错误；`3` 校验失败（拒绝发布）；`4` 重复或冲突；`5` I/O 错误。

| 命令 | 作用 |
|---|---|
| `next [--from <date>]` | 输出下一期预计日期与窗口，供 Hermes 安排自己的唤醒时间 |
| `preview --input <img> --box x,y,w,h --private-dir <p> --issue <id>` | 生成 `qa/qa_sheet.png`，一张图里拼好 5 个设备档案（Android 20:9、21:9、iPhone 19.5:9、折叠屏内屏、横屏平板），每格叠加模拟锁屏时钟、主体框和时钟区；同时在 JSON 里输出每个档案的 `clipped` 与 `clock_overlap` 警告 |
| `register --input --issue --date --title [--term-key] --box --source-credit [--source-url] --private-dir [--revise]` | 登记原图和元数据；SHA 与已登记图片相同则返回码 4；同一个 id 换图必须加 `--revise`（此时 `rev+1`） |
| `remove --issue <id> --private-dir` | 下架一期（保留归档，只是不再发布） |
| `stage --config --web-dist --private-dir --out` | 白名单组装 `dist/`：生成 3 个图片变体、manifest、ios-latest，打包 APK，计算 `next_expected`，裁剪 12 个月窗口；**跳过 `qa/` 和 `keys/`** |
| `verify --dist` | 检查 Schema、SHA-256、可解码、单文件 ≤ 25 MiB、零 `qa_*` 和敏感文件；全部通过后 Hermes 才执行 `wrangler deploy` |
| `check-hygiene --repo` | 仓库白名单扫描：图片只允许出现在 `web/public/*.svg` 等指定路径；拒绝密钥、证书、`.env` |
| `gen-fixtures --private-dir` | 生成几何合成图，用于端到端联调 |

**Hermes 节奏**：用 `lxh-tool next` 得到窗口 → 窗口内按配置里的 `sources[]`（官方渠道列表，由你填写）检查 → 确认是节气图 → `preview` 并调整主体框直到满意 → `register` → `stage` → `verify` → `wrangler deploy`。出问题时用 `wrangler rollback` 回滚。

---

## 7. Android 客户端

### 7.1 权限（最终清单，首次引导一次性说明并配齐）
| 权限 / 系统项 | 类型 | 何时引导用户 |
|---|---|---|
| `INTERNET`、`ACCESS_NETWORK_STATE`、`SET_WALLPAPER` | 普通 | 安装时不弹窗 |
| `RECEIVE_BOOT_COMPLETED` | 普通 | 由 WorkManager 自动合并进清单，用于重启后恢复调度 |
| `POST_NOTIFICATIONS`（Android 13+） | 运行时 | **首次引导清单项 ①**：说明用于后台受限时提醒换图，一键拉起系统授权弹窗 |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | 普通（触发系统对话框） | **首次引导清单项 ②**：说明用于防止系统杀后台漏更，一键拉起电池白名单对话框 |
| 厂商自启动 / 锁屏画报指引（仅国产激进杀后台机型） | 系统设置跳转 | **首次引导清单项 ③**（仅小米/红米/华为/荣耀/OPPO/一加/realme/vivo/iQOO 显示）：一键跳转自启动设置页（失败退回应用详情页），小米/澎湃 OS 附关闭「锁屏画报」提示 |

不申请存储权限：Android 10+ 通过 MediaStore 保存图片；Android 8–9 使用系统「另存为」选择器（SAF）。也不申请安装权限（`REQUEST_INSTALL_PACKAGES`）、不接入 GMS。

### 7.2 设置项（DataStore 单一数据源）
`onboarding_done`、`target ∈ {BOTH, LOCK, HOME}`、`auto_update`（默认开）、`use_original`（默认关）、`wifi_only`（默认关）、`last_auto_handled = {id, rev}`、`applied = {id, rev, by: AUTO|MANUAL}`、`jitter_seed`、`last_bg_sync_ok_at`、`oem_autostart_visited`。HTTP 条件请求（ETag）交给 OkHttp 缓存自动处理。

### 7.3 状态规则
- **首次引导（一步到位）**：
  1. 必选「换哪里」（锁屏 + 桌面 / 仅锁屏 / 仅桌面）并确认自动更新开关（默认开）；
  2. 同屏/下步展示**权限与后台保活清单**，逐项实时显示当前状态（已就绪 / 未开启），一键触发：通知权限、忽略电池优化白名单、国产机型自启动设置跳转（原生/Pixel 机型自动隐藏该项）。允许用户跳过单步不强卡死，但默认高亮引导全部点绿；
  3. 确认出口：「完成并立即换上最新一期」（`last_auto_handled = null`，前台立即应用）或「仅保存设置（下次节气生效）」（将 `last_auto_handled` 锚定为当前最新一期）。
- **手动应用 X**：`applied = {X, MANUAL}`，同时把 `last_auto_handled` 锚定为当前线上最新一期。
- **自动应用条件**：`auto_update` 开启，且满足以下任一：
  (a) `latest.id` ≠ `last_auto_handled.id`（新的一期）；
  (b) `latest.id` 与 `last_auto_handled.id` 相同但 `rev` 更大，**且** `applied.by == AUTO`（修正图；用户手动选的图不受影响）。
- 关闭 `auto_update`：取消全部 WorkManager 任务。
- 下载哪个变体：`use_original ? orig : display`；`wifi_only` 开启时，后台任务加上「不按流量计费网络」约束，前台手动操作不受限制。

### 7.4 调度（完全由 manifest 驱动）
- 现在处于 `[window_start, window_end]` 内，且最新一期的 `date` 早于 `next_expected.date` → 下次检查 = `window_interval + 随机(0..jitter)`；落在 `quiet_hours` 内的顺延到时段结束 + 抖动。
- 其他情况 → `min(idle_interval + 抖动, window_start + 抖动)`。
- 所有间隔不低于 `min_interval_min`。
- 每次打开 App 都会做一次前台检查。

### 7.5 降级与防御
1. manifest 请求只接受 `200/304`、`application/json` 且通过 Schema 校验的响应；否则记为 `BLOCKED`，保留本地缓存，不动壁纸，首页显示提示条和「在浏览器打开」入口。
2. 图片：先下载到临时文件，边下载边算 SHA-256 并与 manifest 比对，再检查解码成功且尺寸正确；任何一步失败就删掉临时文件，**不调用** `setBitmap`。不做像素明暗检查（夜景图会被误判，而 SHA 已经保证了字节可信）。
3. 设置壁纸时出异常或被系统拦截 → 发通知提示「新一期壁纸已备好，点此换上」，点击后在前台完成应用。
4. **设置页权限与保活复查**：所有权限和保活已在首次引导要全；设置页保留「权限与后台保活状态」实时检查区（电池白名单、通知权限、厂商自启动入口与澎湃 OS 锁屏画报提示），若日后权限被系统回收，首页仅在设置图标处显示一个轻量状态点方便随时补开，不重复弹窗打扰。
5. 有新版 APK → 首页显示可关闭的横幅 → 跳转浏览器下载。

---

## 8. 网站与 Cloudflare

- **页面**：最新一期大图 + 下载原图；近一年图库（点开可下载原图）；Android 下载卡片（版本号、大小、**签名证书 SHA-256 指纹**，以及 GitHub Release 上的第二份校验值）；iOS 快捷指令指引；版权与开源声明。
- **内置浏览器引导**：识别小红书、微信、QQ、微博的 UA，显示「点右上角 ··· → 在浏览器打开」的遮罩引导；另外给出「允许安装未知来源应用」的分步说明。
- **iOS 快捷指令**（4 步 + 防覆盖）：读取 `latest.json` → 与「文件」里保存的 `issue_id@rev` 比较 → 不同才下载 `display_url` 并设定墙纸 → 写回新值。
- **`_headers`**：`/v1/*` 用 `max-age=300`；`/assets/*` 和 `/downloads/*` 用 `max-age=31536000, immutable`；全站加 `nosniff`、`Referrer-Policy`、`X-Frame-Options: DENY` 和严格 CSP。
- **防护（只作用于子域，宁松勿误伤）**：
  - 所有自定义规则都以 `http.host eq "lxh.yeliyang.cn"` 开头；**禁止开启整个 zone 生效的 Bot Fight Mode 和 Under Attack**。
  - 只对 `/downloads/*` 做宽松限流；**不限流 `/v1/*`**，因为国内大量用户共享出口 IP，限流会误伤，而触发质询后 App 收到的是 HTML。
  - 静态请求本身免费，被刷不会产生费用，防护的重点是不误伤真实用户。
  - Hermes 使用的 API Token 只开 Workers Scripts:Edit 和该路由所需的最小权限。
- 上线前用国内手机分别在移动、联通、电信网络下实测图片和 APK 的下载速度。

---

## 9. APK 发布与签名

- Release 包由你在本机构建签名（后续可改成 CI + Secrets），放进 `private/releases/` 并填写 `release.json`；Hermes 只负责 `stage` 和部署。
- 证书指纹写进 `config/project.config.json`，网页和 App「关于」页都展示；`keys/` 必须异地备份（流程见 `RELEASE_SIGNING.md`）。

---

## 10. 验证

| 模块 | 自动化 | 人工 |
|---|---|---|
| CLI / 协议 | pytest：黄金向量（含横屏、21:9、主体框贴边或放不下）、rev 与重复检测、12 个月窗口、`next_expected` 跨年、`verify` 拦截 `qa_*` 和超限文件、hygiene 白名单 | 目视检查 `qa_sheet.png` |
| Web | vitest（manifest 解析、URL 安全过滤、UA 识别）+ `npm run build` + `verify` 联调 | 桌面和手机视口；模拟小红书 UA |
| Android | JVM 单测：CropCalculator 读取同一份黄金向量、调度、状态规则（手动 / rev / 关闭开关 / 仅 Wi-Fi）、MockWebServer 模拟 HTML 质询和 429、图片 SHA 不匹配和损坏、权限/厂商保活项判定；`assembleRelease` 后检查体积 < 5 MB 与权限清单 | 真机：首次引导一次性配齐（换哪里 + 通知 + 电池白名单 + 自启动跳转）→ 立即换上 → 手动选旧图 → 模拟新一期 → 断网 |
| 发布 | CI 运行 hygiene + 全部测试 | 你在 Cloudflare 按文档配置；Hermes 首次真实发布 |

## 11. 留给实施者
页面配色与动效（克制、尊重 `prefers-reduced-motion`）；OkHttp 超时设置；各厂商自启动设置页的 Intent 列表维护；`argparse` 命令行细节。
