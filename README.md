# 宝宝成长记（BabyGrowth）

轻量、离线优先、零广告、零追踪的家庭自用 Android 育儿成长记录应用。  
使用 **Kotlin + Jetpack Compose (Material 3) + Room SQLite** 构建，支持多家人手机通过自有对象存储（七牛云 Kodo / 兼容 S3 / WebDAV）实现无冲突增量同步。

---

## 核心功能

- **日常照护与规律分析**
  - 亲喂（自动记忆左右侧）、瓶喂（高频奶量一键录入）、睡眠计时器（支持跨午夜）、换尿布、辅食排敏记录；
  - 24 小时昼夜节律条 + 7 天睡眠规律趋势与夜间最长连续睡眠统计；
  - 独立 **辅食台账**（首次尝试标记、疑似反应按餐次统计、快速筛选）；
  - 无跳动吸顶分类明细 + 自研无重叠月历 **起止日期区间筛选**。
- **生长发育与乳牙图谱**
  - 内置 WHO 0–5 岁身长/体重/头围百分位曲线（P3 / P15 / P50 / P85 / P97）；
  - 可爱宝宝口腔与上下颌马蹄形牙弓 **20 颗乳牙萌出可视化图谱**（支持点选预览、一键同步出牙日记）。
- **疫苗接种与健康就医**
  - 内置免费/自费疫苗接种计划与提前提醒（支持改期、跳过、批量补录、拍照留存凭证）；
  - **生病 / 发烧照护时间线**（体温曲线 + 给药记录 + 首页 24 小时交接条 + 一键复制儿科就诊摘要）；
  - **儿保体检一页总览**（自动汇总 WHO 趋势、疫苗进度、乳牙、辅食排敏、近 30 天就医与待问医生清单）。
- **成长日记与纪念**
  - 日记 / 里程碑 / 按月照片墙、全文关键词搜索、**「那年今日 · 成长回顾」**；
  - 应用内相册支持 **直接横向拖动连续多选**（无需长按，全站日记/体检/疫苗统一复用）；
  - 一键生成 **宝宝成长纪念卡** 与 **0–12 月成长年鉴高清长图**。
- **外观与数据永久安全**
  - 5 套高辨识度开源配色主题 × 浅色 / 柔暗夜间模式（共 10 套）；
  - 离线流式 `.zip` 完整备份（内置照片 SHA-256 防篡改强校验）；
  - **永久可读年度归档包**：一键导出 UTF-8 BOM 标准 CSV 表格 + `README.md` + 按 `YYYY-MM` 整理的普通照片文件夹，脱离本 App 也能随时打开。

---

## 隐私与安全原则

- **零广告、零第三方统计 SDK、零自建账号服务器**；
- 所有数据默认 100% 存储在手机本地；云同步完全可选，由用户填写自己的私有 S3 / 七牛云 / WebDAV 凭据（本地通过 Android Keystore AES-GCM 加密保存）；
- 不做医疗诊断、过敏自动判定或退烧药自动剂量计算，仅忠实记录客观事实方便家人与医生核对。

---

## 下载与安装

前往本仓库右侧 **[Releases](../../releases)** 页面，直接下载最新版本的 `.apk` 安装包（无需登录 GitHub）。

- 每个 Release 均附带 `.apk.sha256` 校验文件，安装前可核对哈希值确认安装包完整未被篡改；
- 同一签名证书发布的后续版本可直接覆盖安装，所有本地记录与照片无损保留。

---

## 本地构建与测试

环境要求：**JDK 17**、Android SDK（Gradle 会按需自动拉取依赖）。

```bash
# 运行全部单元测试与 Android Lint
./gradlew testDebugUnitTest lintDebug --no-daemon

# 本地编译调试版 APK
./gradlew assembleDebug --no-daemon
```

> 安全提示：任何个人配置、签名证书或云存储密钥请仅放在本地被 `.gitignore` 排除的 `local.properties` 或环境变量中，**切勿提交到 Git**（详见 [AGENTS.md](AGENTS.md)）。

---

## GitHub Actions 自动发版配置（面向仓库维护者）

本仓库已内置两套工作流：
- `.github/workflows/ci.yml`：每次推送或 PR 自动执行单元测试与 Android Lint；
- `.github/workflows/release.yml`：推送 `v*` 标签（例如 `git tag v4.3 && git push origin v4.3`）或在 Actions 页面手动触发时，自动完成 **单元测试 → Lint → 签名打包 → `apksigner` 验签 → 生成 SHA-256 → 发布 GitHub Release**。

### 配置步骤（仅需一次）

1. 在本地将签名证书转为 Base64（**仅在本地执行，切勿贴到任何代码或 Issue 中**）：
   ```bash
   base64 -i ~/.babygrowth-signing/family-signing.keystore | tr -d '\n' | pbcopy
   ```
2. 在 GitHub 仓库进入 **Settings → Secrets and variables → Actions → New repository secret**，添加以下 Secrets：
   - **必填（签名发布）**：
     - `SIGNING_KEYSTORE_BASE64`：上一步复制的证书 Base64 字符串
     - `SIGNING_STORE_PASSWORD`：Keystore 密码
     - `SIGNING_KEY_ALIAS`：Key Alias
     - `SIGNING_KEY_PASSWORD`：Key 密码
     - `SIGNING_EXPECTED_SHA256`（可选）：预期证书公钥 SHA-256 指纹，用于发版前强制防错签校验
   - **可选（同步推送到你的私有七牛云 Kodo，供自家 App 内自动更新）**：
     - `QINIU_REGION`（如 `cn-north-1`）
     - `QINIU_BUCKET`
     - `QINIU_PREFIX`（默认 `baby-growth`）
     - `QINIU_AK`
     - `QINIU_SK`
3. 以后每次发版只需修改 `app/build.gradle.kts` 的版本号、提交并推送标签：
   ```bash
   git tag v4.4
   git push origin master --tags
   ```

---

## License

[MIT](LICENSE)
