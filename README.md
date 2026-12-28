# 嘿·节气（LxhGET-）

免费、无广告、开源的 24 节气 / 周期插画自动壁纸全栈框架（当前版本 `v1.2.2`）——装好极简小工具，每逢目标内容源发布新图自动换上手机壁纸，并支持按节气年或公历年浏览历年归档；同时保持彻底解耦与干净开源，**Fork 后修改 `config/project.config.json`（及按需替换品牌图标与 Wrangler 路由）即可拿去追更任意授权画师、摄影师或内容源**。

> **版权声明**：本公开仓库**不包含任何第三方插画、官方标识、签名证书或部署密钥**。所有内容作品版权均归原作者及对应版权方所有，本项目仅提供中立开源技术框架，严禁用于商业用途或未经授权的版权分发。

---

## 核心特性

- **纯静态零后端、双轨解耦抗压架构**：基于 Cloudflare Workers Static Assets 纯静态托管（无动态 Worker 拦截），静态请求免费不限次、零流量费、零 Worker 每日配额消耗、原子版本回滚；支持在同域名下将**站点壳与 APK（`--mode site`）**与**节气图库内容（`--mode content`）**拆分为两个独立纯静态 Worker，改网页/发新 App 与定期更新图库彻底隔离、互不覆盖（Fork 用户也可使用默认的单 Worker `--mode full` 一键部署）；可选边缘 WAF 限流规则严格限定于独立子域名，绝不连坐主站其他服务。
- **原图构图不篡改 + 端侧主体框裁切**：服务端仅做等比缩放（`thumb` 640px WebP / `display` 长边 2560px JPEG / `orig` 无损原图），自动处理 EXIF 方向并透传广色域 ICC Profile；内容发布时标注画面 `subject_box` 主体框，Android 客户端按真机实际宽高（含 20:9、21:9、折叠屏、横屏平板）实时端侧裁切，Python 与 Kotlin 共享同一份跨语言黄金测试向量。
- **历年节气年分年归档（立春 → 次年大寒）**：全量历史节气图按官方节气年分组生成内容哈希命名的不可变静态 JSON（`/v1/years/<year>.<sha8>.json`），Web 与 Android 均通过液态玻璃年份下拉菜单按需懒加载切换，首屏轻量秒开。
- **克制透明的 Android 客户端「嘿·节气」（原生 Kotlin + Material 3，Release APK < 5 MB）**：
  - **首次打开一步配齐**：明确选择壁纸生效范围（锁屏+桌面 / 仅锁屏 / 仅桌面）并一次性完成通知、忽略电池优化白名单与国产 ROM 自启动引导，后续省心免折腾；
  - **隐藏最近任务**：首次引导完成后默认在系统「最近任务」列表中隐藏卡片（设置内可随时开关），安静常驻不打扰多任务切换；
  - **手动选旧图高水位防覆盖**：手动挑选任意历年往期旧图后自动锚定高水位，后台绝不覆盖回当前最新期，直到真正新一期节气发布才自动切新；关闭自动更新即彻底取消全部后台任务；
  - **零安装器权限的安全更新**：通过独立 `/v1/app-release.json`（兼容回退 `/v1/manifest.json`）即时检测新版本并展示更新说明，一键跳转系统浏览器从官网或 GitHub Release 下载安装（不申请 `REQUEST_INSTALL_PACKAGES`、不内置 `FileProvider`，避免国产 ROM 高危未知来源拦截）；
  - 默认使用高清展示版省流量，设置内可选「使用官方原图」与「仅 Wi-Fi 自动更新」；
  - 无 GMS/FCM 依赖，由服务端下发下一期窗口与轮询策略，国内网络 100% 稳定；内置防 HTML 质询拦截、流式 SHA-256 校验与 `BitmapRegionDecoder` 防黑屏防 OOM 保护。
- **面向移动端分享访问的静态网页**：应用内置浏览器下载拦截提示、历年节气画廊与原图直下、动态主题色板、APK 签名证书 SHA-256 指纹校验与 iOS 快捷指令防覆盖指引。
- **确定性发布 CLI (`lxh-tool`)**：`next`、`preview`（输出 5 机型本地锁屏质检图）、`register`（防重复图 + 25 MiB 入口门禁 + 原子写 + `--revise` 修正）、`remove`、`stage`（支持 `full` / `site` / `content` 三种纯静态分包模式 + EXIF/ICC 处理 + 本地变体缓存 + 历年分年归档 + 内容哈希 APK 路径）、`verify`（分模式 Schema / `ios/latest.json` 与 `app-release.json` 一致性 / 跨边界泄漏 / 反向孤儿文件 / 25 MiB / 防泄漏硬门禁）、`check-hygiene`。

---

## 仓库目录结构

```text
LxhGET-/
├── config/project.config.json     # Fork 核心全局配置文件
├── schema/                        # JSON Schema 与跨语言裁切黄金向量
├── tools/lxh_tool/                # 跨平台 Python 确定性发布 CLI
├── web/                           # Vite + TypeScript 静态站 + 站点壳 Worker 配置
├── content/                       # 内容端 Worker 路径路由配置（双 Worker 模式）
├── android/                       # 原生 Kotlin Android 客户端（自动读取 project.config.json）
├── ios/SHORTCUT_GUIDE.md          # iOS 快捷指令防覆盖指引与边界说明
└── docs/
    ├── PUBLISHING_RUNBOOK.md      # 内容巡检与双轨发布 SOP 与退出码契约
    ├── CLOUDFLARE_SECURITY.md     # 子域隔离、双 Worker 纯静态托管与可选 WAF 配置
    ├── RELEASE_SIGNING.md         # Android Release Keystore 签名与指纹公示
    └── FORK_GUIDE.md              # 5 分钟 Fork 复刻给其他画师/IP 指南
```

---

## Android 权限透明说明

本应用坚持最小权限原则：**零存储权限**（Android 10+ 走 MediaStore 无权限保存，Android 8–9 走系统 SAF 另存为）、**零安装器权限**（不声明 `REQUEST_INSTALL_PACKAGES`，更新一键跳转系统浏览器从官网或 GitHub Release 下载安装）、**零 Google Play Services / 统计 SDK**，并由 GitHub Actions CI 的 **Fail-Closed 权限白名单门禁**在每次构建强制核验：

| 权限（5 项应用声明权限） | 用途 |
|---|---|
| `INTERNET` | 拉取 `/v1/manifest.json`、`/v1/app-release.json`、历年归档与节气图片 |
| `ACCESS_NETWORK_STATE` | 检测网络连接与 Wi-Fi 状态（支持「仅 Wi-Fi 自动更新」） |
| `SET_WALLPAPER` | 设置锁屏/桌面壁纸 |
| `POST_NOTIFICATIONS`（Android 13+ 可选） | 系统限制后台改锁屏时发送温和提醒，拒绝不影响核心功能 |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | 首次引导中由用户主动点击加入电池白名单，防止系统杀后台漏更 |

> **框架自动合并权限说明**：AndroidX WorkManager 会在构建时自动合并 `WAKE_LOCK`、`RECEIVE_BOOT_COMPLETED`、`FOREGROUND_SERVICE` 与 `${applicationId}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`，仅用于设备重启后恢复定时调度与可靠执行后台短任务；除此之外任何权限均会被 CI 白名单门禁直接拦截。

---

## 本地开发与验证

```bash
# 1. Python CLI 单测与仓库防泄漏自检
python -m venv tools/.venv
tools/.venv/bin/pip install -e "tools[dev]"     # Windows: tools\.venv\Scripts\pip.exe
tools/.venv/bin/pytest tools/tests -v
tools/.venv/bin/lxh-tool check-hygiene --repo .

# 2. 网页测试与构建
cd web && npm ci && npm test && npm run build && cd ..

# 3. Android 单元测试、Lint 与编包
cd android && ./gradlew testDebugUnitTest lintDebug assembleDebug assembleRelease
```
