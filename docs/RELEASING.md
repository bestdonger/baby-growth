# 发布与自动构建指南（维护者）

本仓库内置两套 GitHub Actions 工作流：
- [`.github/workflows/ci.yml`](../.github/workflows/ci.yml)：每次推送或 PR 自动运行 JDK 17 单元测试与 Android Lint；
- [`.github/workflows/release.yml`](../.github/workflows/release.yml)：推送 `v*` 标签（如 `v4.3`）或在 Actions 页手动触发时，自动完成 **单元测试 → Android Lint → 签名打包 → `apksigner` 验签 → 生成 `.sha256` → 发布 GitHub Release**。

---

## 一次性配置 GitHub Secrets

为确保后续版本可无缝覆盖安装（保留用户本地数据与照片），请在 GitHub 仓库进入 **Settings → Secrets and variables → Actions → New repository secret** 配置签名证书（永久加密保存，配置一次即可长期复用）：

1. 在本地将签名证书转为 Base64（**仅在本地复制，严禁提交到代码库**）：
   ```bash
   base64 -i ~/.babygrowth-signing/family-signing.keystore | tr -d '\n' | pbcopy
   ```
2. 添加以下 Secrets：
   - `SIGNING_KEYSTORE_BASE64`：上一步复制的证书 Base64 字符串
   - `SIGNING_STORE_PASSWORD`：Keystore 密码
   - `SIGNING_KEY_ALIAS`：Key Alias
   - `SIGNING_KEY_PASSWORD`：Key 密码
   - `SIGNING_EXPECTED_SHA256`（可选）：预期签名证书公钥 SHA-256 指纹，用于发版前强制防错签校验

---

## 发版流程

1. 更新 `app/build.gradle.kts` 中的 `appVersionCode` 与 `appVersionName`；
2. 本地跑通测试与静态检查：
   ```bash
   ./gradlew testDebugUnitTest lintDebug --no-daemon
   ```
3. 提交变更并推送版本标签：
   ```bash
   git tag v4.4
   git push origin master --tags
   ```
4. 前往 GitHub 仓库的 **Actions** 页确认构建与验签通过，随后即可在 **Releases** 页面看到新版本 APK 与 `.sha256` 校验文件。
