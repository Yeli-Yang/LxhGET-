# Cloudflare 子域托管与安全隔离指南（`lxh.yeliyang.cn`）

本文档用于在不连坐 `yeliyang.cn` 下其他任何服务的前提下，为 `lxh.yeliyang.cn` 配置纯静态抗突发流量托管与可选边缘防刷策略。

---

## 1. 架构原理：纯静态零配额消耗、不怕突发流量

本站点采用 **Cloudflare Workers Static Assets 纯静态托管**（**无 `worker.ts`、无 `run_worker_first` 动态拦截**）：
- 静态资产（HTML、CSS、JS、`/v1/manifest.json`、`/v1/years/*`、`/assets/*`、`/downloads/app/*`）由 Cloudflare 边缘节点直接响应，**免费不限量、零流量费、零 Worker 每日 10 万次调用配额消耗**。
- 即使小红书爆帖引发瞬间数万访问，或有脚本并发请求 `/v1/manifest.json` 与 `/downloads/app/*`，也不会消耗账号级 Workers 日配额，**既无意外账单，也绝不连坐同一 Cloudflare 账号下的其他 Worker 服务**。
- 图片、历年归档 JSON 与 APK 均采用内容哈希命名（如 `display.<sha8>.jpg`、`2026.<sha8>.json`、`lxh-wallpaper-1.2.0.<sha8>.apk`），配合 `web/public/_headers` 的 `max-age=31536000, immutable` 长期边缘缓存，同名重签或修订均不会缓存中毒。
- 单文件硬上限为 **25 MiB**（由 `lxh-tool register` 与 `lxh-tool verify` 双重兜底；Release APK 经 R8 压缩后远小于 5 MiB）。

---

## 2. 硬性红线（绝对不要开启的 Zone 全局开关）

> [!CAUTION]
> 以下两个 Cloudflare 开关作用于整个 `yeliyang.cn` 域名（Zone 级），**无法限定到单个子域**，开启会直接连坐你名下的其他服务：
> 1. **禁止开启 Zone 级 Bot Fight Mode**。
> 2. **禁止开启 Zone 级 Under Attack Mode**。

任何防护与限流规则**必须**写在 Custom Rules / Rate Limiting Rules / Cache Rules 中，并且表达式**强制以子域匹配开头**：
```text
(http.host eq "lxh.yeliyang.cn") and (...)
```

---

## 3. 可选的最小误伤子域防护策略

国内移动网络与校园网大量用户共用同一个运营商级 NAT（CGNAT）出口 IP。**过度按 IP 限流 `/v1/*` 会误伤真实粉丝**（一旦返回 HTML 质询页，App 就会降级提示无法同步）。因此策略遵循「**宁松勿误伤**」：

1. **不要对 `/v1/manifest.json`、`/v1/years/*` 和 `/assets/*` 设置严格的按 IP 限流**
   - `web/public/_headers` 已为 `/v1/*` 配置 `max-age=300, s-maxage=300`，为 `/v1/years/*`、`/assets/*`、`/downloads/*` 配置 `max-age=31536000, immutable`。
   - 常规访问由 Cloudflare 边缘缓存与客户端缓存吸收，零后端压力。
2. **可选：通过 Cloudflare WAF Rate Limiting Rule 对 `/downloads/app/*` 做边缘防刷**
   - 规则运行在 Cloudflare 边缘 WAF 层，**不触发 Worker 脚本执行、不消耗 Worker 配额**。
   - 规则名：`LXH APK Download Loose Limit`
   - 匹配表达式：
     ```text
     (http.host eq "lxh.yeliyang.cn") and (starts_with(http.request.uri.path, "/downloads/app/"))
     ```
   - 阈值建议：兼顾 CGNAT 出口与手机浏览器多线程分片 `Range` 下载，建议单 IP 每 `1 分钟` 超过 `60 次` 触发 `Block`（返回 `429`）或 `Managed Challenge`；日常小流量阶段也可以不启用。
3. **极端突发恶意攻击时的子域应急开关（Custom WAF Rule，平时关闭）**
   - 匹配表达式：
     ```text
     (http.host eq "lxh.yeliyang.cn") and (not starts_with(http.request.uri.path, "/v1/"))
     ```
   - 动作：`Managed Challenge`（仅对网页/下载路径开启质询，让已装 App 的老粉丝继续安静通过 `/v1/manifest.json` 更新，且绝不影响 `yeliyang.cn` 其他子域）。
   - 即便连 `/v1/` 也临时开启了质询，Android 客户端也会识别 HTML 响应并安全降级，绝不会把粉丝壁纸刷黑。

---

## 4. 给 Hermes 的最小权限 API Token

在 Cloudflare Dashboard → **My Profile → API Tokens → Create Custom Token** 为 Hermes 签发专用 Token（严禁使用 Global API Key）：
- **Account Permissions**：`Workers Scripts` → `Edit`
- **Zone Permissions**：`Workers Routes` → `Edit`（仅限特定 Zone：`yeliyang.cn`）
- **Account Resources**：仅限目标 Account
- 将 `CLOUDFLARE_API_TOKEN` 与 `CLOUDFLARE_ACCOUNT_ID` 存放在 Hermes 设备的环境变量或私有密钥文件中，绝不提交到本仓库。

---

## 5. 上线前国内网络实测清单

Cloudflare 免费版在国内部分运营商线路下偶有抖动。正式发帖前，建议用手机分别在**中国移动、中国联通、中国电信** 4G/5G 网络下实测：
1. 打开 `https://lxh.yeliyang.cn` 首屏大图（`display.*.jpg`）与年份切换的加载耗时；
2. 点击下载 APK 是否能完整拉取且 SHA-256 一致；
3. 从小红书/微信内直接打开链接，确认 Android 端顶部「请用浏览器打开」引导条正常弹出。
