# iOS 快捷指令配置与分发指引

## 1. 先讲清 iOS 系统的真实能力边界

1. **为什么网页不直接提供 `.shortcut` 文件下载？**  
   iOS 15 及以上系统已禁止直接导入未签名的 `.shortcut` 文件。公开分发一键导入快捷指令，必须通过 **iCloud 共享链接**（在 iPhone / iPad / Mac 的「快捷指令」App 内创建后点共享生成），或用 macOS 命令行 `shortcuts sign --mode anyone` 签名。
2. **为什么不能像 Android 一样后台静默响应新图？**  
   iOS 快捷指令不支持静默后台推送触发，需要用户在「自动化」里添加一条「特定时间」个人自动化（关闭「运行前询问」）。
3. **为什么锁屏槽位必须用户自己点选一次？**  
   「设定墙纸照片」动作绑定的是当前设备本地的某套**照片类锁屏**（不能是纯色/天气/表情符号锁屏），跨设备无法自动继承，导入后点选一次自己的锁屏即可。

---

## 2. 服务端接口约定（零重编码）

站点会同步维护静态 JSON：`https://lxh.yeliyang.cn/v1/ios/latest.json`

```json
{
  "schema_version": 1,
  "issue_id": "2026-12-22-dongzhi",
  "rev": 1,
  "date": "2026-12-22",
  "title": "冬至",
  "display_url": "https://lxh.yeliyang.cn/assets/issues/2026-12-22-dongzhi/display.a1b2c3d4.jpg",
  "orig_url": "https://lxh.yeliyang.cn/assets/issues/2026-12-22-dongzhi/orig.e5f6a7b8.png",
  "sha256": "..."
}
```

> **字段说明**：
> - `sha256` 对应的是 **`display_url`**（高清展示版 JPEG）的 SHA-256 哈希值，并非 `orig_url` 的哈希值。
> - **空库边界（新 Fork 站点）**：当新站点尚未发布首期作品时，`issue_id`、`date`、`display_url`、`orig_url` 与 `sha256` 均为 `null`（`rev` 为 `0`、`title` 为 `""`），请在快捷指令中先判空再下载，避免报错。

---

## 3. 四步手建快捷指令（带防覆盖逻辑）

在 iPhone「快捷指令」App 中新建一条指令，依次添加以下动作：

1. **拉取最新期号与图片地址（含空值保护）**
   - `URL`：`https://lxh.yeliyang.cn/v1/ios/latest.json`
   - `获取 URL 内容`
   - `获取词典值`：键填 `issue_id`，设为变量 `IssueId`
   - `获取词典值`：键填 `rev`，设为变量 `Rev`
   - `获取词典值`：键填 `display_url`（若偏好完整无损原图则改填 `orig_url`），设为变量 `ImgUrl`
   - **空值判断**：`如果` `ImgUrl` **没有任何值**（例如新站点尚未发布首期图，返回 `null`）→ `停止此快捷指令`
   - `文本`：拼出 `IssueId@Rev`，设为变量 `CurrentTag`
2. **防覆盖校验（不覆盖用户手动换好的壁纸）**
   - `获取文件`：从 iCloud Drive `Shortcuts/lxh_last_tag.txt` 读取（关闭「未找到时报错」）
   - `如果` 读取内容 **是** `CurrentTag` → `停止此快捷指令`
3. **下载并设置壁纸**
   - `URL`：`ImgUrl` → `获取 URL 内容`
   - `设定墙纸照片`：选择你正在使用的照片类锁屏 → 展开选项关闭「显示预览」
   - `存储文件`：把 `CurrentTag` 覆盖保存到 `Shortcuts/lxh_last_tag.txt`
4. **绑定每日自动运行**
   - 切到「自动化」页 → 点右上角 `+` → 选「特定时间」（建议每天 `12:30` 或 `20:00`）→ 选「立即运行」并关闭「运行时通知」→ 绑定上面新建的快捷指令。

---

## 4. 站长如何开启网页「一键导入」按钮

在自己的 iPhone / Mac 上按第 3 节建好指令 → 点击「共享」→「拷贝 iCloud 链接」→ 将链接粘贴到 `config/project.config.json` 的 `ios_shortcut_url` 字段并重新构建发布，网页的 iOS 区域会自动显示「一键导入 iCloud 快捷指令」按钮。
