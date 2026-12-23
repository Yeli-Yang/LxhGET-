# Cloudflare 子域托管与安全隔离指南（`lxh.yeliyang.cn`）

本文档用于在不连坐 `yeliyang.cn` 下其他任何服务的前提下，为 `lxh.yeliyang.cn` 配置抗突发流量与基础防刷策略。

---

## 1. 架构原理：为什么纯静态不怕突发流量

本站点使用 **Cloudflare Workers Static Assets** 纯静态托管（无 `run_worker_first` 动态拦截）：
- 静态文件（HTML、CSS、JS、`/v1/manifest.json`、图片、APK）的边缘请求 **免费且不限量、零流量费**，且不消耗 Workers 免费版每日 10 万次的脚本调用额度。
- 即使小红书爆帖引发瞬间数万访问，或有人解包 APK 轮询 `/v1/manifest.json`，全部由 Cloudflare 边缘缓存吸收，**不会产生意外账单**。
- 单文件硬上限为 **25 MiB**（由 `lxh-tool verify` 在上线前强制兜底；本项目的 Release APK 经 R8 压缩后远小于 5 MiB）。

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

## 3. 推荐的最小误伤子域防护策略

国内移动网络（移动 / 联通 / 电信）大量用户共用同一个运营商级 NAT（CGNAT）出口 IP。**过度按 IP 限流 `/v1/*` 会误伤真实粉丝**（一旦返回 HTML 质询页，App 就会降级提示无法同步）。因此策略遵循「**宁松勿误伤**」：

1. **不要对 `/v1/manifest.json` 和 `/assets/*` 设置严格的按 IP 限流**
   - `web/public/_headers` 已为 `/v1/*` 配置 `max-age=300, s-maxage=300`、为 `/assets/*` 配置 `max-age=31536000, immutable`。
   - Android 客户端内置 `OkHttp Cache`（自动携带 `If-None-Match`）与随机抖动，常规访问几乎全部命中边缘缓存。
2. **仅对 APK 下载路径配置宽松限流（Rate Limiting Rule）**
   - 规则名：`LXH APK Download Loose Limit`
   - 匹配表达式：
     ```text
     (http.host eq "lxh.yeliyang.cn") and (starts_with(http.request.uri.path, "/downloads/app/"))
     ```
   - 阈值建议：单 IP 每 `1 分钟` 超过 `20 次` 触发 `Block` 或 `Managed Challenge`（正常粉丝点下载 1–2 次绝不会触发，可有效拦住无脑并发刷 APK 的脚本）。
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

Cloudflare 免费版在国内部分运营商线路下偶有抖动。小红书正式发帖前，建议用手机分别在**中国移动、中国联通、中国电信** 4G/5G 网络下实测：
1. 打开 `https://lxh.yeliyang.cn` 首屏大图（`display.*.jpg`）的加载耗时；
2. 点击下载 APK 是否能完整拉取且 SHA-256 一致；
3. 从小红书/微信内直接打开链接，确认顶部「请用浏览器打开」引导条正常弹出。
