<div align="center">

# 宝宝成长记 · BabyGrowth

**轻量、离线优先、零广告、零追踪的家庭自用 Android 育儿成长记录应用**

<p align="center">
  <img src="https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-3DDC84?logo=android&logoColor=white" alt="Android" height="20" />
  <img src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin" height="20" />
  <img src="https://img.shields.io/badge/UI-Material%203%20%C2%B7%2012%20Themes-325A85" alt="Material 3" height="20" />
  <img src="https://img.shields.io/badge/Privacy-Local--First%20%26%20Zero%20Ads-2E7D32" alt="Local First" height="20" />
  <img src="https://img.shields.io/badge/License-MIT-blue" alt="License" height="20" />
</p>

[下载最新安装包 (Releases)](../../releases) · [界面预览](#界面预览) · [核心功能](#核心功能) · [隐私与架构](#隐私与数据架构) · [本地构建](#本地构建与测试)

</div>

---

## 界面预览

| 首页 · 今日照护与实时交接 | 手记 · 月龄周期与家庭评论 | 助眠白噪声 · 8 音色纯 DSP |
| :---: | :---: | :---: |
| <img src="docs/screenshots/home.png" alt="首页今日照护与实时交接" width="240" /> | <img src="docs/screenshots/diary.png" alt="手记月龄周期与家庭评论" width="240" /> | <img src="docs/screenshots/white_noise.png" alt="助眠白噪声8音色纯DSP" width="240" /> |

| 照护 · 24h 节律与睡眠规律 | 成长 · WHO 0–5 岁百分位曲线 | 乳牙 · 20 颗口腔可视化图谱 |
| :---: | :---: | :---: |
| <img src="docs/screenshots/care.png" alt="照护24h节律与睡眠规律" width="240" /> | <img src="docs/screenshots/growth.png" alt="WHO生长曲线" width="240" /> | <img src="docs/screenshots/teething.png" alt="20颗乳牙可视化图谱" width="240" /> |

---

## 核心功能

| 模块 | 解决的真实育儿痛点 |
| :--- | :--- |
| **日常照护 & 规律分析** | 亲喂（自动记忆推荐左右侧）、奶粉（高频奶量一键记）、跨午夜实时睡眠计时、换尿布、辅食排敏与独立 **辅食台账**；内置 **24h 昼夜节律色带 + 近 7 天睡眠趋势** 与起止日期区间月历 |
| **护耳助眠白噪声** | 内置 **8 种 100% 纯 Kotlin 实时 DSP 无缝合成音色**（粉红噪声、棕噪声、柔和胎音、轻柔嘘声、吹风机、轻柔雨声、海浪声、柔和白噪），零音频包体积、无限不循环；支持 **随睡眠计时自动结束联动**、单次 2 小时护耳上限、4 秒轻柔渐弱停止与锁屏通知栏控制 |
| **生长曲线 & 乳牙图谱** | 内置 **WHO 0–5 岁** 体重/身长/头围百分位曲线（P3–P97），支持与儿保体检记录原子联动；可爱上下颌马蹄形牙弓 **20 颗乳牙可视化图谱**，点选即可记录并同步生成出牙日记 |
| **健康管理 & 疫苗提醒** | 内置免费/自费疫苗计划与提前提醒（改期、跳过、批量补录、凭证拍照）；**生病/发烧体温给药时间线**（支持用药记录人归属）+ 首页 24h 交接条 + 一键复制就诊摘要；**儿保体检一页总览**、0–36 月龄发育里程碑参考与待问医生清单 |
| **成长手记 & 家庭互动** | 按 **宝宝真实月龄周期**（如 `8个月 2026.11.25–12.24`）分组的杂志感时间轴、里程碑与按月照片墙、多词全文搜索、**「那年今日」**；支持 **WebP 视觉无损照片 + HEVC 高清短视频**、滑动连续多选相册（已导入自动灰显去重）、全屏弹簧双击放缩与单解码器视频播放；支持 **家庭成员身份/头像、手记署名、评论互动** 与家人更新系统通知；一键生成 **成长纪念卡** 与 **0–12 月成长年鉴长图** |
| **主题美学、安全更新 & 永久归档** | **6 套高定配色（默认北欧冰川 Nord）× 浅色 / 护眼深色 = 12 套主题**（全量通过 WCAG 2.1 AA 对比度门禁）；内置 **GitHub Releases + 多独立域名国内镜像竞速** 应用内静默预下载更新（APK 证书公钥验签防篡改）；支持流式 `.zip` 完整备份（内置照片 SHA-256 校验）与一键导出 **脱离 App 也能永久打开的 7 份 CSV + 按月照片归档包** |

---

## 隐私与数据架构

- **100% 离线优先**：所有记录与照片/视频默认仅保存在本机 Room SQLite（Schema `v9`）与应用私有目录，**零广告、零统计 SDK、零自建账号服务器**；
- **克制边界**：不做医疗诊断、过敏自动判定或退烧药自动剂量计算，仅忠实记录客观事实方便家人与医生核对；
- **可选私有云双机同步**：支持家人各自填报自有私有存储（兼容 S3 / 七牛云 Kodo / WebDAV），凭据由 Android Keystore AES-GCM 硬件级加密保存；采用字段级 LWW + 墓碑无冲突双向合并、内容寻址去重与响应式媒体下载，增量同步包仅 5–30 KB。

```mermaid
flowchart LR
    A["妈妈手机 (离线优先)<br/>Room SQLite v9 + WebP/HEVC 本地相册"] <-->|"可选：自有私有云增量同步<br/>(S3 / 七牛云 / WebDAV · 字段级无冲突合并)"| Cloud["用户自有私有存储<br/>(Keystore AES-GCM 加密凭据)"]
    Cloud <--> B["爸爸 / 家人手机 (离线优先)<br/>同步通知 + 评论互动 + 媒体按需拉取"]
    A -->|"随时一键带走"| Archive["永久可读归档包 .zip<br/>(7 份 UTF-8 BOM CSV + 按月媒体)"]
```

---

## 下载与安装

- **首次安装**：前往右侧 **[Releases](../../releases)** 页面直接下载最新 `.apk` 安装包（体积约 3.4 MB，无需登录 GitHub），每次发版均附带 `.apk.sha256` 校验文件；
- **后续升级**：应用内置 **GitHub Releases + 多独立根域名国内镜像自动测速竞速** 更新机制，发现新版本后自动静默预下载并校验公钥签名、SHA-256 与同证书身份，在首页即可一键无损覆盖升级，完整保留本地数据与照片。

---

## 本地构建与测试

环境要求：**JDK 17**、Android SDK（`compileSdk 37` / `minSdk 26`）。

```bash
# 运行全部单元测试与 Android Lint
./gradlew testDebugUnitTest lintDebug --no-daemon

# 本地编译 APK
./gradlew assembleDebug --no-daemon
```

> 安全红线：任何个人配置、签名证书或云存储密钥请仅保留在本地 `.gitignore` 排除的 `local.properties` 或环境变量中，严禁提交到 Git（详见 [AGENTS.md](AGENTS.md)）。  
> 仓库维护者自动发版与 GitHub Actions 签名配置请参考 [docs/RELEASING.md](docs/RELEASING.md)。

---

## License

[MIT](LICENSE)
