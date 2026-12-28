# Android 正式版构建、签名与指纹公示指南

为了保证公开仓库的安全性与用户安装信任，**正式签名证书（`release.keystore`）永远由站点维护者离线保管**；已签名 APK 直接随站点壳 Worker（`--mode site`）发布至 `/downloads/app/` 与 `/v1/app-release.json`，并与 GitHub Releases 双渠道校验，全程无需经过内容巡检端。

---

## 1. 生成正式签名证书（仅需执行一次）

> [!CAUTION]
> **`release.keystore` 与其密码必须做好异地加密备份！**  
> Android 覆盖升级严格校验签名一致性。如果该证书丢失，所有已安装旧版本的用户将永远无法直接覆盖升级，只能卸载重装。

在仓库外部的私有目录 `<private>/keys/` 中生成：
```bash
keytool -genkeypair -v \
  -keystore "<private>/keys/release.keystore" \
  -alias lxh-release \
  -keyalg RSA -keysize 2048 -validity 10000
```

## 2. 提取并公示签名证书 SHA-256 指纹

```bash
keytool -list -v -keystore "<private>/keys/release.keystore" -alias lxh-release
```
找到输出中的 `SHA256:` 一行（形如 `AB:CD:...:EF`），填入 `config/project.config.json` 的 `signing_cert_sha256` 字段。  
填写后：
- 网页下载区会固定展示该签名指纹；
- App 内的「设置 → 关于」也会展示同一指纹；
- 该指纹跨版本永久不变，比单纯同站展示 APK SHA-256 更有防篡改价值。

## 3. 构建、对齐并签名 Release APK

1. 编译未签名的 Release 包（已启用 R8 混淆与资源压缩）：
   ```bash
   cd android
   ./gradlew assembleRelease
   ```
2. 执行 `zipalign` 与 `apksigner`（位于 Android SDK `build-tools/35.0.0/`）：
   ```bash
   zipalign -f -p 4 \
     android/app/build/outputs/apk/release/app-release-unsigned.apk \
     "<private>/releases/lxh-aligned.apk"

   apksigner sign \
     --ks "<private>/keys/release.keystore" \
     --ks-key-alias lxh-release \
     --out "<private>/releases/lxh-wallpaper-1.2.1.apk" \
     "<private>/releases/lxh-aligned.apk"

   apksigner verify --print-certs "<private>/releases/lxh-wallpaper-1.2.1.apk"
   ```
3. 核验权限清单与包体大小（确保 `< 5 MB` 且零越权）：
   ```bash
   aapt2 dump permissions "<private>/releases/lxh-wallpaper-1.2.1.apk"
   ```

## 4. 站点独立发布 & GitHub Release 双渠道公示

1. 在 `<private>/releases/release.json` 写入版本元数据：
   ```json
   {
     "version_code": 4,
     "version_name": "1.2.1",
     "apk_filename": "lxh-wallpaper-1.2.1.apk",
     "min_sdk": 26,
     "notes": "版本更新说明。",
     "published_at": "2026-12-28T06:45:00Z"
   }
   ```
2. 执行站点壳打包、校验并部署（不影响内容 Worker）：
   ```bash
   cd web && npm ci && npm run build && cd ..
   lxh-tool stage --mode site --config config/project.config.json --web-dist web/dist --private-dir "<private>" --out "<private>/dist-site"
   lxh-tool verify --mode site --dist "<private>/dist-site"
   npx --prefix web wrangler deploy --config web/wrangler.jsonc --assets "<private>/dist-site"
   ```
3. 同时在 GitHub Releases 上传同一份已签名 APK 并附上 SHA-256，作为独立于官网的第二校验渠道。
4. 站点部署完成后，`/v1/app-release.json` 与网页下载区即时更新，Web 与 Android 客户端均会立即识别新版本。
