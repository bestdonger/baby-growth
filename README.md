<div align="center">

# 宝宝成长记 · BabyGrowth

**轻量、离线优先、零广告、零追踪的家庭自用 Android 育儿成长记录应用**

<p align="center">
  <img src="https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-3DDC84?logo=android&logoColor=white" alt="Android" height="20" />
  <img src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin" height="20" />
  <img src="https://img.shields.io/badge/UI-Material%203-6750A4" alt="Material 3" height="20" />
  <img src="https://img.shields.io/badge/Privacy-Local--First%20%26%20Zero%20Ads-2E7D32" alt="Local First" height="20" />
  <img src="https://img.shields.io/badge/License-MIT-blue" alt="License" height="20" />
</p>

[下载最新安装包 (Releases)](../../releases) · [核心功能](#核心功能) · [隐私与架构](#隐私与数据架构) · [本地构建](#本地构建与测试)

</div>

---

## 界面预览

| 首页 · 今日照护 | 20 颗乳牙可视化图谱 | WHO 生长曲线 | 睡眠规律 & 区间明细 |
| :---: | :---: | :---: | :---: |
| <img src="docs/screenshots/home.png" alt="首页今日照护" width="195" /> | <img src="docs/screenshots/teething.png" alt="20颗乳牙可视化图谱" width="195" /> | <img src="docs/screenshots/growth.png" alt="WHO生长曲线" width="195" /> | <img src="docs/screenshots/care.png" alt="睡眠规律与区间明细" width="195" /> |

---

## 核心功能

| 模块 | 解决的真实育儿痛点 |
| :--- | :--- |
| **日常照护 & 规律分析** | 亲喂（记忆左右侧）、瓶喂（高频奶量一键记）、跨午夜睡眠计时、换尿布、辅食排敏；内置 **24h 昼夜节律条 + 7 天睡眠趋势**、独立 **辅食台账**、无跳动吸顶明细与 **起止日期区间月历** |
| **生长曲线 & 乳牙图谱** | 内置 **WHO 0–5 岁** 身高/体重/头围百分位曲线（P3–P97）；可爱宝宝口腔上下颌马蹄形牙弓 **20 颗乳牙可视化图谱**，点选即可记录并同步出牙日记 |
| **疫苗提醒 & 儿保体检** | 内置免费/自费疫苗计划与提前提醒（支持改期、跳过、批量补录、凭证拍照）；**生病/发烧体温给药时间线** + 首页 24h 交接条 + 一键复制就诊摘要；**儿保体检一页总览**与待问医生清单 |
| **成长日记 & 年度纪念** | 日记 / 里程碑 / 按月照片墙、多词全文搜索、**「那年今日 · 成长回顾」**；应用内相册支持 **直接横向拖动连续多选**（全站日记/体检/疫苗复用）；一键生成 **成长纪念卡** 与 **0–12 月成长年鉴长图** |
| **主题颜值 & 永久归档** | 5 套开源高辨识配色 × 浅色 / 柔暗夜间模式（共 10 套）；支持流式大体积 `.zip` 完整备份（内置照片 SHA-256 防篡改校验），并可一键导出 **脱离 App 也能永久打开的 CSV + 按月照片归档包** |

---

## 隐私与数据架构

- **100% 离线优先**：所有记录与照片默认仅保存在本机 Room SQLite 与应用私有目录，**零广告、零统计 SDK、零自建账号服务器**；
- **克制边界**：不做医疗诊断、过敏自动判定或退烧药自动剂量计算，仅忠实记录客观事实方便家人与医生核对；
- **可选私有云双机同步**：支持家人各自填报自有私有对象存储（兼容 S3 / 七牛云 Kodo / WebDAV），凭据由 Android Keystore AES-GCM 硬件级加密保存，增量同步包仅 5–30 KB。

```mermaid
flowchart LR
    A["妈妈手机 (离线优先)<br/>Room SQLite + 本地压缩相册"] <-->|"可选：自有私有云增量同步<br/>(S3 / 七牛云 / WebDAV)"| Cloud["用户自有私有存储<br/>(仅存加密凭据访问)"]
    Cloud <--> B["爸爸手机 (离线优先)<br/>自动无冲突双向合并"]
    A -->|"随时一键带走"| Archive["永久可读归档包 .zip<br/>(UTF-8 BOM CSV + 按月 JPG)"]
```

---

## 下载与安装

前往右侧 **[Releases](../../releases)** 页面直接下载最新 `.apk` 安装包（无需登录 GitHub）：

- 每次发版均附带 `.apk.sha256` 校验文件，安装前可核对完整性；
- 同签名证书发布的后续版本可直接覆盖安装，本地数据与照片无损保留。

---

## 本地构建与测试

环境要求：**JDK 17**、Android SDK。

```bash
# 运行全部单元测试与 Android Lint
./gradlew testDebugUnitTest lintDebug --no-daemon

# 本地编译 APK
./gradlew assembleDebug --no-daemon
```

> 安全红线：任何个人配置、签名证书或云存储密钥请仅保留在本地 `.gitignore` 排除的 `local.properties` 或环境变量中，严禁提交到 Git（详见 [AGENTS.md](AGENTS.md)）。

---

<details>
<summary><strong>维护者指南：GitHub Actions 自动发版配置（点击展开）</strong></summary>

本仓库已内置两套工作流：
- `.github/workflows/ci.yml`：Push / PR 自动运行单元测试与 Android Lint；
- `.github/workflows/release.yml`：推送 `v*` 标签（如 `git tag v4.3 && git push origin v4.3`）或在 Actions 页手动触发时，自动完成 **单元测试 → Lint → 签名打包 → `apksigner` 验签 → 生成 SHA-256 → 发布 GitHub Release**。

### 一次性配置 Secrets

1. 在本地将签名证书编码为 Base64（仅在本地复制，严禁写入代码库）：
   ```bash
   base64 -i ~/.babygrowth-signing/family-signing.keystore | tr -d '\n' | pbcopy
   ```
2. 在 GitHub 仓库进入 **Settings → Secrets and variables → Actions → New repository secret**，添加以下 4 项（永久加密保存，其他人无法查看，配置一次即可长期复用）：
   - `SIGNING_KEYSTORE_BASE64`：证书 Base64 字符串
   - `SIGNING_STORE_PASSWORD`：Keystore 密码
   - `SIGNING_KEY_ALIAS`：Key Alias
   - `SIGNING_KEY_PASSWORD`：Key 密码
   - `SIGNING_EXPECTED_SHA256`（可选）：预期签名证书公钥 SHA-256 指纹，用于防错签校验
3. 后续发版只需更新 `app/build.gradle.kts` 版本号，提交并推送标签：
   ```bash
   git tag v4.4
   git push origin master --tags
   ```

</details>

---

## License

[MIT](LICENSE)
