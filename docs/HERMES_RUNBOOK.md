# Hermes Agent 运营与发布手册（Runbook）

本文档定义 **Hermes Agent**（内容主编）与本仓库确定性工具链 `lxh-tool` 之间的标准接口协议。Hermes **无需临时手写图像处理、JSON 拼接或部署脚本**，严格按以下确定性步骤操作即可。

---

## 1. 环境准备（跨平台 Linux / macOS / Windows 通用）

1. 克隆本公开仓库 `LxhGET-`，在**仓库外部**建立独立私有目录（例如 `../LxhGET-private/`，切勿放在 Git 仓库内）：
   ```text
   LxhGET-private/
   ├── raw/            # 新获取的官方原始图片
   ├── issues/         # lxh-tool 自动维护的归档原图、issue.json 与本地 qa/
   ├── releases/       # 由人类维护者签名放入的 release.json 与 .apk
   ├── keys/           # 仅本地保存的签名密钥与部署凭据
   └── dist/           # stage 产出的纯静态可部署目录
   ```
2. 安装工具链（Python 3.10+ 与 Node.js 20+）：
   ```bash
   python -m venv tools/.venv
   # Linux/macOS: source tools/.venv/bin/activate
   # Windows:     tools\.venv\Scripts\activate
   pip install -e tools
   cd web && npm ci && npm run build && cd ..
   ```

---

## 2. 结构化输出与退出码契约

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

| 退出码 | 含义 | Hermes 应对动作 |
|---|---|---|
| `0` | 成功 | 继续下一步 |
| `2` | 参数或坐标格式错误 | 修正命令参数后重试 |
| `3` | 校验 / 防泄漏门禁失败 | **严禁部署**，根据 `errors[]` 修复后重新 `stage` + `verify` |
| `4` | 重复原图 SHA 或未加 `--revise` 冲突 | 确认是否误传了往期旧图；若确系修正同一期，附加 `--revise` |
| `5` | 文件读写 I/O 错误 | 检查输入路径与磁盘权限 |

---

## 3. 每期发布标准 SOP

### Step 1：获取下次唤醒窗口
```bash
lxh-tool next --cadence solar_terms
```
根据返回的 `data.next_expected.window_start` 与 `window_end` 安排唤醒检查。在窗口内，对照 `config/project.config.json` 中的 `sources[]` 官方渠道确认是否发布了新一期节气插画，将无损原图保存到 `<private>/raw/<slug>.<ext>`。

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
- 检查 `warnings[]` 中的 `clipped`（主体框被裁到）与 `clock_overlap`（主体框落入锁屏时钟区）提示；若需调整主体框位置，修改 `--box` 重跑 `preview` 直至满意。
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
  --source-url "https://weibo.com/..." \
  --private-dir "<private>"
```
- 若发现已上线的一期需要更换更高清原图或修正主体框，在原命令末尾加 `--revise`（会自动将 `rev` 递增 `+1`，且 `stage` 生成新内容哈希路径，无需手动清 CDN 缓存）。
- 若某期需要临时下架，执行：
  ```bash
  lxh-tool remove --issue 2026-12-22-dongzhi --private-dir "<private>"
  ```

### Step 4：组装纯静态发布目录
确保 `web/dist` 已通过 `cd web && npm run build` 生成最新前端产物，随后运行：
```bash
lxh-tool stage \
  --config config/project.config.json \
  --web-dist web/dist \
  --private-dir "<private>" \
  --out "<private>/dist"
```
`stage` 会按白名单拷贝无损 `orig`、生成长边 `≤ 2560` 的高清 `display` 与 `≤ 640` 的 `thumb` WebP、自动裁剪超过 `retention_months`（默认 12 个月）的旧期、写入 `/v1/manifest.json` 与 `/v1/ios/latest.json`，并自动合入 `<private>/releases/` 下的签名 APK（如有）。

### Step 5：执行发布前强门禁校验
```bash
lxh-tool verify --dist "<private>/dist"
```
必须确认返回 `exit_code == 0` 且 `errors == []`。该门禁会拦截：Schema 错误、SHA-256 失配、损坏图片、超过 Cloudflare 25 MiB 上限的单文件，以及任何泄漏的 `qa_*`、`.keystore`、`.env` 文件。

### Step 6：原子发布到 Cloudflare Workers Static Assets
仅在 Step 5 返回 `0` 后执行部署（需要环境变量 `CLOUDFLARE_API_TOKEN` 与 `CLOUDFLARE_ACCOUNT_ID`，切勿写入 Git）：
```bash
cd web
npx wrangler deploy --assets "<private>/dist"
```

---

## 4. 紧急回滚

Cloudflare Workers Static Assets 每次部署均为原子版本切换。如上线后发现问题，立即执行：
```bash
cd web
npx wrangler rollback
```
即可秒级回滚至上一个健康版本。
