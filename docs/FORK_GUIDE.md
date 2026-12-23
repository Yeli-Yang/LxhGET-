# Fork 指南：5 分钟复刻给任意画师或 IP

本仓库在架构设计之初就与特定 IP 解耦：**零硬编码节气表、零官方图片、单一配置源**。如果你想 Fork 本仓库用来追更自己喜欢的画师、漫画或摄影师，只需要以下 4 步：

## 1. 修改唯一配置文件 `config/project.config.json`

只需改动这一份文件，Web 前端、Android 客户端（包括 `applicationId`、`app_name`、`SITE_URL`）和 Python CLI 会自动全部同步：

- `project_id` / `display_name` / `short_name` / `tagline`：你的站点与 App 名称。
- `site_url`：你的 Cloudflare 域名（例如 `https://wallpapers.example.com`）。
- `github_repo_url`：你 Fork 后的 GitHub 仓库地址。
- `android_application_id`：改成你自己的包名（例如 `com.example.artistwallpaper`）。
- `cadence`：
  - 若对方按中国 24 节气更新，保持 `"solar_terms"`；
  - 若对方不固定日期更新，改为 `"none"`（服务端不下发节气窗口，客户端默认走 `poll.idle_interval_hours` 定时检查，可在配置里调成 `12` 或 `24` 小时）。
- `sources`：填入你关注的画师官方主页链接（供你的 Agent 或你自己巡检用）。
- `source_default_credit` 与 `copyright_notice`：明确署名与版权归属。
- `signing_cert_sha256` / `ios_shortcut_url`：准备好签名证书和 iCloud 快捷指令链接后再填，留空时页面会自动隐藏对应条目。

## 2. 准备仓库外的私有目录

在仓库外面新建一个目录（例如 `../my-ip-private/`），专门存放图片原件、签名 Keystore 与 `dist/`，**永远不要把有版权的图片或密钥放进 Git 仓库**。运行 `lxh-tool check-hygiene --repo .` 可以随时自检仓库是否干净。

## 3. 构建网页与 Android 客户端

```bash
# 1. 构建静态网页
cd web && npm ci && npm run build && cd ..

# 2. 用你的本地图登记、打包并校验
lxh-tool preview --input "../my-ip-private/raw/01.jpg" --issue 2026-12-22-demo --box "0.25,0.3,0.5,0.5" --private-dir "../my-ip-private"
lxh-tool register --input "../my-ip-private/raw/01.jpg" --issue 2026-12-22-demo --date 2026-12-22 --title "示例作品" --box "0.25,0.3,0.5,0.5" --source-credit "画师署名" --private-dir "../my-ip-private"
lxh-tool stage --config config/project.config.json --web-dist web/dist --private-dir "../my-ip-private" --out "../my-ip-private/dist"
lxh-tool verify --dist "../my-ip-private/dist"

# 3. 构建 Android 客户端
cd android && ./gradlew assembleRelease
```

## 4. 部署到 Cloudflare Workers Static Assets

在 `web/wrangler.jsonc` 中修改 `"name"` 为你的 Worker 名称，然后：
```bash
cd web && npx wrangler deploy --assets "../my-ip-private/dist"
```
在 Cloudflare Dashboard 为该 Worker 绑定你的自定义域名即可上线。
