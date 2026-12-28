# Fork 指南：5 分钟复刻给任意画师或 IP

本仓库在架构设计之初就与特定 IP 解耦：**零硬编码官方图片、零私有密钥、单一主配置源**。如果你想 Fork 本仓库用来追更自己喜欢的画师、漫画或摄影师，按以下 4 步即可完成部署：

## 1. 修改全局配置文件 `config/project.config.json`

只需改动这一份文件，Web 前端（含页面 `<title>` 与描述）、Android 客户端（包括 `applicationId`、`app_name`、`SITE_URL`、`cadence`）和 Python CLI 会自动同步：

- `project_id` / `display_name` / `short_name` / `tagline`：你的站点与 App 名称。
- `site_url`：你的 Cloudflare 域名（例如 `https://wallpapers.example.com`）。
- `github_repo_url`：你 Fork 后的 GitHub 仓库地址。
- `android_application_id`：改成你自己的包名（例如 `com.example.artistwallpaper`）。
- `cadence`：
  - 若对方按中国 24 节气更新，保持 `"solar_terms"`；
  - 若对方不固定日期更新，改为 `"none"`（隐藏农历与节气文案，服务端不下发节气窗口，客户端默认走 `poll.idle_interval_hours` 定时检查，可在配置里调成 `12` 或 `24` 小时）。
- `archive_all_years` / `year_grouping`：是否按年归档全部历史作品及分组口径（`"solar_term_year"` 或 `"calendar_year"`）。
- `sources`：可选填写你关注的内容源列表（若不想公开具体源地址，可留空 `[]` 并在仓库外私有目录单独维护）。
- `source_default_credit` 与 `copyright_notice`：明确署名与版权归属。
- `signing_cert_sha256` / `ios_shortcut_url`：准备好签名证书和 iCloud 快捷指令链接后再填，留空时页面会自动隐藏对应条目。

### 可选：替换品牌矢量图标

本仓库默认自带「嘿·节气」的纯矢量品牌字标，如果你 Fork 用于其他画师或 IP，可按需替换为自己的纯矢量图标：
- **Android 桌面图标与顶栏徽标**：替换 `android/app/src/main/res/drawable/ic_launcher_foreground.xml`（桌面自适应启动图标前景）与 `android/app/src/main/res/drawable/ic_brand_hei.xml`（App 顶栏品牌徽标）。
- **Web 浏览器标签页图标**：替换 `web/public/favicon.svg`（公开仓库防泄漏门禁只允许 `web/public/*.svg` 矢量文件，严禁放入 `.png`/`.jpg` 位图）。

## 2. 准备仓库外的私有目录

在仓库外面新建一个目录（例如 `../my-ip-private/`），专门存放图片原件、签名 Keystore 与 `dist/`，**永远不要把有版权的图片或密钥放进 Git 仓库**。运行 `lxh-tool check-hygiene --repo .` 可以随时自检仓库是否干净。

## 3. 构建网页与 Android 客户端

```bash
# 1. 安装 Python 工具链与构建静态网页
python -m venv tools/.venv
tools/.venv/bin/pip install -e tools          # Windows: tools\.venv\Scripts\pip.exe install -e tools
cd web && npm ci && npm run build && cd ..

# 2. 用你的本地图登记、打包并校验
lxh-tool preview --input "../my-ip-private/raw/01.jpg" --issue 2026-12-22-demo --box "0.25,0.3,0.5,0.5" --private-dir "../my-ip-private"
lxh-tool register --input "../my-ip-private/raw/01.jpg" --issue 2026-12-22-demo --date 2026-12-22 --title "示例作品" --box "0.25,0.3,0.5,0.5" --source-credit "画师署名" --private-dir "../my-ip-private"
lxh-tool stage --config config/project.config.json --web-dist web/dist --private-dir "../my-ip-private" --out "../my-ip-private/dist"
lxh-tool verify --dist "../my-ip-private/dist"

# 3. 构建 Android 客户端
cd android && ./gradlew assembleRelease
```

## 4. 修改 Wrangler 配置并部署到 Cloudflare Workers Static Assets

> [!IMPORTANT]
> 本仓库的 `web/wrangler.jsonc` 与 `content/wrangler.jsonc` 保留了作者个人的自定义域名与路由配置（`lxh.yeliyang.cn`）。**Fork 后必须先修改或删除 `routes` 字段**，否则执行 `wrangler deploy` 时会因无权操作该 Zone 而直接报错！

1. 打开 `web/wrangler.jsonc`：
   - 将 `"name"` 改为你自己的 Worker 名称；
   - **删除 `"routes"` 数组**（稍后在 Cloudflare Dashboard 绑定自定义域名），或将 `"pattern"` 改为你自己在 Cloudflare 托管的自定义域名。
2. 执行单 Worker 纯静态部署（默认 `--mode full`，不消耗 Worker 脚本配额）：
   ```bash
   cd web && npx wrangler deploy --assets "../my-ip-private/dist"
   ```
3. 如果上一步删除了 `routes`，在 Cloudflare Dashboard 为该 Worker 绑定你的自定义域名即可上线。
4. *(可选进阶)* 如果你希望把「前端/APK 部署」与「定时内容更新」拆成两个互不干扰的 Worker，可参考 `content/wrangler.jsonc`（同样需替换为你的域名与 `zone_name`）和 [docs/PUBLISHING_RUNBOOK.md](./PUBLISHING_RUNBOOK.md) 使用 `--mode site` 与 `--mode content`。
