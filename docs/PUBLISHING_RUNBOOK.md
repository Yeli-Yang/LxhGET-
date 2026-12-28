# 内容巡检与双轨发布手册（Publishing Runbook）

本文档定义确定性工具链 `lxh-tool` 的标准输入输出契约与发布流程。自动化巡检任务与人工维护者均**无需临时手写图像处理、JSON 拼接或部署脚本**，按以下步骤执行即可。

---

## 1. 架构分工（双 Worker 路径分治 / 单 Worker 一体模式）

本工程同时支持两种纯静态托管模式（均基于 Cloudflare Workers Static Assets，零 Worker 执行配额消耗）：

- **双 Worker 路径分治（推荐用于长期自动化运营）**：
  - **站点与客户端发布端（`--mode site` → `web/wrangler.jsonc`）**：挂 Custom Domain，仅部署 Web 前端、签名 APK（`/downloads/app/*.apk`）与独立版本清单 `/v1/app-release.json`。更新网页或发版客户端时可随时独立发布，绝不影响图库内容。
  - **内容巡检与图库更新端（`--mode content` → `content/wrangler.jsonc`）**：挂精确路径路由（`/assets/issues/*`、`/v1/manifest.json`、`/v1/years/*`、`/v1/ios/*`），仅维护节气图片变体与数据清单，**不依赖前端构建产物 `web/dist`，也不接触本地 APK 或签名证书**。
- **单 Worker 一体模式（`--mode full`，默认）**：将前端、APK 与全部内容打入同一个静态包，适合新 Fork 项目 5 分钟快速起步。

---

## 2. 环境准备（跨平台 Linux / macOS / Windows 通用）

1. 克隆本公开仓库，在**仓库外部**建立独立私有目录（例如 `../LxhGET-private/`，切勿放在 Git 仓库内）：
   ```text
   LxhGET-private/
   ├── raw/            # 新获取的官方原始图片
   ├── issues/         # lxh-tool 自动维护的归档原图、issue.json 与本地 qa/
   ├── releases/       # 站点维护者离线签名放入的 release.json 与 .apk（仅站点发布端需要）
   ├── keys/           # 仅本地保存的签名密钥与部署凭据（仅站点维护者需要）
   ├── dist-site/      # --mode site 产出的站点静态目录
   └── dist-content/   # --mode content 产出的内容静态目录
   ```
2. 安装工具链：
   - **内容巡检端**：仅需 Python 3.10+（无需构建前端）：
     ```bash
     python -m venv tools/.venv
     # Linux/macOS: source tools/.venv/bin/activate
     # Windows:     tools\.venv\Scripts\activate
     pip install -e tools
     ```
   - **站点发布端（或单 Worker 一体模式）**：额外需要 Node.js 20+：
     ```bash
     cd web && npm ci && npm run build && cd ..
     ```

---

## 3. 结构化输出与退出码契约

`lxh-tool` 的所有子命令均向 `stdout` 输出单个 JSON 对象（严格符合 `schema/cli-output.schema.json`）：

```json
{
  "ok": true,
  "command": "verify",
  "exit_code": 0,
  "warnings": [],
  "errors": [],
  "data": {}
}
```

| 退出码 | 含义 | 处理动作 |
|---|---|---|
| `0` | 成功 | 继续下一步 |
| `2` | 参数或坐标格式错误 | 修正命令参数后重试 |
| `3` | 校验 / 防泄漏门禁失败 | **严禁部署**，根据 `errors[]` 修复后重新 `stage` + `verify` |
| `4` | 重复原图 SHA 或未加 `--revise` 冲突 | 确认是否误传了往期旧图；若确系修正同一期，附加 `--revise` |
| `5` | 文件读写 I/O 错误 | 检查输入路径与磁盘权限 |

---

## 4. 每期内容更新 SOP（内容巡检端专用）

### Step 1：获取下次唤醒窗口与官方原图（主源 → 免登录备源 → 人工兜底）
```bash
lxh-tool next --cadence solar_terms
```
根据返回的 `data.next_expected.window_start` 与 `window_end` 安排唤醒检查。经实测，《罗小黑战记》官方固定在**节气当天北京时间 `08:00:00`** 准点发布，建议从节气当天 **`08:05 CST`** 起按以下优先级低频巡检（每次间隔 `15–30` 分钟，查到即停，不刷频率）：

1. **主源：官方 X `@lxhcat`（`https://x.com/lxhcat`）**
   - 检查 `@lxhcat` 最新原创帖（过滤转发、番宣、周边广告与二创，节气图正文通常极简，如「冬至～」「小寒～」）；
   - 获取到新推文 ID 后，下载带 `?name=orig` 的无水印原图（如 `https://pbs.twimg.com/media/<id>.jpg?name=orig`），也可通过公开只读接口 `https://api.fxtwitter.com/lxhcat/status/<tweet_id>` 提取 `media.photos[0].url`。
2. **备用源（免登录、零验证码）：`lxh-fan-wiki.site` + `fxtwitter`**
   - 若主源不可用，切到 `lxh-fan-wiki.site` 的公开只读 MediaWiki API：
     `https://lxh-fan-wiki.site/api.php?action=parse&page=二十四節気/二十四節気_<节气年>&prop=wikitext&format=json`
   - **年份边界提醒**：该站按节气年（立春→次年大寒）归档，**1 月的小寒/大寒位于上一年词条末尾**（例如 2027 年 1 月小寒/大寒在 `二十四節気_2026`，2 月立春起切到 `二十四節気_2027`）；
   - 从词条提取当期 `https://x.com/lxhcat/status/<tweet_id>`，再拉取 `?name=orig` 官方原图。
   - *(注：`luoxiaohei.huijiwiki.com` 存在交互式人机验证，不要用无头脚本请求。)*
3. **超时人工兜底**：
   - 若节气当天超过北京时间 `20:00` 主备两源均未获取到新图，主动通知维护者人工提供原图或来源链接。

将验证确认后的无损原图保存到 `<private>/raw/<slug>.<ext>`。

### Step 2：标注主体框并生成多设备本地质检图
给出画面核心主体（例如角色面部与主体轮廓）的归一化矩形 `x,y,w,h`（范围 `0..1`），运行：
```bash
lxh-tool preview \
  --input "<private>/raw/2026-12-22-dongzhi.jpg" \
  --issue 2026-12-22-dongzhi \
  --box "0.30,0.35,0.40,0.45" \
  --private-dir "<private>"
```
- 打开返回的 `data.qa_sheet_path`（位于 `<private>/issues/<id>/qa/qa_sheet.png`，**严禁上传**）进行肉眼验收。
- 检查 `warnings[]` 中的 `clipped`（主体框被裁到）与 `clock_overlap`（主体框落入锁屏时钟区）提示；如需微调，修改 `--box` 重跑 `preview` 直至满意。
- **诚实边界说明**：对于 `1:1` 或 `3:4` 原图裁成 `20:9` 竖屏，垂直方向已占满原图高度，仅能左右平移取景。如果官方构图里主体本身就在画面顶部，锁屏时钟压字无法避免，记录后直接放行即可。

### Step 3：登记原图与元数据
```bash
lxh-tool register \
  --input "<private>/raw/2026-12-22-dongzhi.jpg" \
  --issue 2026-12-22-dongzhi \
  --date 2026-12-22 \
  --title "冬至" \
  --term-key dongzhi \
  --box "0.30,0.35,0.40,0.45" \
  --source-credit "《罗小黑战记》官方" \
  --source-url "https://x.com/lxhcat/status/..." \
  --private-dir "<private>"
```
- 若发现已上线的一期需要更换更高清原图或修正主体框，在原命令末尾加 `--revise`（会自动将 `rev` 递增 `+1`，且 `stage` 生成新内容哈希路径，无需手动清 CDN 缓存）。
- 若某期需要临时下架，执行：
  ```bash
  lxh-tool remove --issue 2026-12-22-dongzhi --private-dir "<private>"
  ```

### Step 4：组装纯静态内容包并校验（`--mode content`）
```bash
lxh-tool stage \
  --mode content \
  --config config/project.config.json \
  --private-dir "<private>" \
  --out "<private>/dist-content"

lxh-tool verify --mode content --dist "<private>/dist-content"
```
- `stage --mode content` 会按白名单拷贝无损 `orig`、自动按 EXIF 方向旋转并透传广色域 ICC Profile 生成长边 `≤ 2560` 的高清 `display` 与 `≤ 640` 的 `thumb` WebP（内置 `<private>/.cache/variants/` 本地按原图 SHA-256 缓存，历年 360+ 期重打包秒级完成）、预计算每张图的主题色 `palette`、按 `retention_months` 生成 `/v1/manifest.json` 与 `/v1/ios/latest.json`，并按官方**节气年（立春→次年大寒）**导出内容哈希的 `/v1/years/<year>.<sha8>.json` 以及内容路径专用的 `_headers`。
- **必须确认 `verify` 返回 `exit_code == 0` 且 `errors == []`**。该门禁会拦截：Schema 错误、`v1/ios/latest.json` 一致性错误、SHA-256 失配、损坏图片、孤儿文件、超过 Cloudflare 25 MiB 上限的单文件、混入站点壳/APK 文件，以及任何泄漏的 `qa_*`、`.keystore`、`.env`、`.dev.vars` 文件。

> **补录往年节气图**：无需特殊命令，直接对每张往期原图执行常规的 `lxh-tool preview` + `lxh-tool register`（日期与 `--term-key` 填真实节气日），最后跑一次 `stage --mode content` → `verify --mode content` → 部署内容 Worker 即可自动按节气年归档。

### Step 5：发布到内容 Worker（`lxh-wallpaper-content`）
仅在 `verify` 返回 `0` 后执行部署（使用仅限内容 Worker 的最小权限 Token，切勿写入 Git）：
```bash
npx --prefix web wrangler deploy --config content/wrangler.jsonc --assets "<private>/dist-content"
```

---

## 5. 站点前端与 APK 发版 SOP（站点部署端专用）

更新网页样式或签发新版 Android APK 时，**无需触碰图库与内容 Worker**，只需在站点部署端执行：

```bash
cd web && npm ci && npm test && npm run build && cd ..

lxh-tool stage \
  --mode site \
  --config config/project.config.json \
  --web-dist web/dist \
  --private-dir "<private>" \
  --out "<private>/dist-site"

lxh-tool verify --mode site --dist "<private>/dist-site"

npx --prefix web wrangler deploy --config web/wrangler.jsonc --assets "<private>/dist-site"
```

部署完成后，网页前端、`/downloads/app/<stem>.<sha8>.apk` 与 `/v1/app-release.json` 即刻生效；Web 与 Android 客户端会并行拉取 `/v1/app-release.json`（单 Worker 站点未提供该文件时自动回退至 `/v1/manifest.json` 中的 `app_release`）。

---

## 6. 紧急回滚

两个 Worker 均为原子版本切换，互不干扰。如任意一侧上线后发现问题，立即回滚对应 Worker 即可秒级恢复：
```bash
# 回滚内容 Worker
npx --prefix web wrangler rollback --config content/wrangler.jsonc

# 回滚站点壳 Worker
npx --prefix web wrangler rollback --config web/wrangler.jsonc
```
