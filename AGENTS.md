# AGENTS.md — 宝宝成长记（BabyGrowth）项目工程与安全规范

本文件供所有协作 AI Agent 与开发者遵循。涉及代码修改、测试、提交或推送远程仓库前，必须先遵守以下红线与约定。

---

## 一、最高优先级安全红线（推送 GitHub / 远程仓库前必守）

> [!CAUTION]
> **严禁将任何私密文件、密钥、Token、AK/SK、密码、签名证书、个人私密 Bucket/域名或真实家庭数据提交到 Git 或推送到 GitHub / Gitee！**

1. **严禁入库的敏感文件黑名单**（已在 [.gitignore](.gitignore) 排除，严禁 `git add -f`）：
   - 本地配置与密钥：`local.properties`、`keystore.properties`、`signing.properties`、`.env`、`*.env.*`
   - 签名证书与私钥：`*.keystore`、`*.jks`、`*.p12`、`*.pem`、`*.key`
   - 构建产物与备份包：`*.apk`、`*.aab`、`*.zip`（含家庭照片与数据库备份）
2. **严禁硬编码任何凭据或私有地址**：
   - 禁止在源码、Gradle 脚本、Workflow、注释、测试或文档中写入任何 Qiniu / S3 / WebDAV / GitHub / Gitee 的 `AK`、`SK`、`Token`、`Password`、`Cookie`、个人私有 Bucket 名或私有同步域名。
   - 所有发版与签名参数**只能**通过本机 `local.properties`、环境变量或 CI Encrypted Secrets 注入（见 `app/build.gradle.kts` 与 `gradle/qiniu-release.gradle.kts`）。
3. **Agent 运行时保密约束**：
   - **禁止读取、打印、`cat`、`echo` 或在日志/回复中暴露** `local.properties`、签名证书口令、七牛云 AK/SK 或任何个人 Token。
4. **私有云存储隔离原则**：
   - 存储家庭同步数据与宝宝照片的云端空间**必须始终保持私有**，严禁为图下载方便将其改为公开空间；对外公开分发 APK 必须走独立的公开渠道（如 GitHub Release 或完全隔离的独立公开存储桶）。
5. **每次 `git commit` / `git push` 前强制自检**：
   ```bash
   # 1. 确认暂存区与工作区无任何敏感文件
   git status -s
   # 2. 确认无任何密钥/证书文件被 Git 跟踪
   git ls-files | grep -iE 'local\.properties|keystore|\.jks|\.p12|\.pem|secret|token|\.env|\.apk' || echo "CLEAN"
   # 3. 核对即将提交的 diff 中无明文凭据或私有地址
   git diff --cached
   ```

---

## 二、项目定位与核心技术栈

- **应用**：`com.family.babygrowth`（「宝宝成长记」），纯本地离线优先 + 家庭私有云增量同步 Android 应用。
- **技术栈**：Kotlin、Jetpack Compose + Material 3、Room SQLite（当前 Schema `v9`）、WorkManager、OkHttp、Coil 3、kotlinx.serialization。
- **产品红线（DO NOT BUILD）**：
  - 不做广告、社交动态、资讯流、打卡焦虑或商业推广；
  - 不做医疗诊断、过敏自动判定或退烧药自动剂量计算（仅忠实记录客观事实方便家人与医生核对）。

---

## 三、数据安全、签名与兼容性约束

1. **零数据丢失（Room 迁移规范）**：
   - 严禁使用 `fallbackToDestructiveMigration()`；
   - 如确需升级 Room Schema，必须编写显式 `MIGRATION_X_Y`、导出 `app/schemas/.../<ver>.json` 并编写内存 SQLite 迁移回归测试。
2. **家族签名连续性**：
   - 发版必须保持家族签名证书指纹一致（`app/build.gradle.kts` 中 `expectedSignerSha256` 校验公钥指纹），确保家人手机覆盖安装无损。
3. **云同步与备份向后兼容**：
   - 云同步 `state.json.gz` 维持协议版本 `2`（旧端开启 `ignoreUnknownKeys` 可平滑读写）；新增字段须提供默认值并在必要时使用 `@EncodeDefault(EncodeDefault.Mode.NEVER)` 保持增量包轻量；
   - 本地完整 `.zip` 备份保留流式写入与照片 SHA-256 校验和，staging 阶段校验失败必须立即中止恢复以保护本机数据。
4. **日记时间戳契约（Room v9）**：
   - 日记排序与全站展示/检索/导出统一读取 `DiaryEntry.effectiveCreatedAt()`，**严禁使用 `updatedAt`**；
   - 仅允许用户在编辑页通过日期选择器显式改期（保留原 `HH:mm:ss`）并推进 `createdAtUpdatedAt`，改文案/增删媒体/改署名/发评论绝不自动改动 `createdAt`，同时镜像 `time = createdAt` 兼容旧端；
   - `FamilySyncMerger` 的字段级 LWW 合并必须严格满足幂等性、交换律与 N 路 WebDAV 结合律；带显式改期（`createdAtUpdatedAt > 0`）的 payload 必须触发 `BackupPayload.hasV51FamilyData()` 强制落盘设备独占 WebDAV 同步头。
5. **云同步媒体响应式加载铁律**：
   - S3/WebDAV 云同步采用「先写 Room 库、后下缺失媒体」顺序，**禁止在 UI 中直接把 `photoStore.fileOfOrNull(path)` 传给 Coil `AsyncImage`**（否则文件未落盘时 Coil 会永久停在空白 Error 态）；
   - 所有本地媒体渲染入口必须使用 `rememberExistingMediaFile(photoStore, path)`（未落盘时展示柔和占位、落盘瞬间自动重载）；任何落盘/恢复/切目录路径必须调用 `photoStore.notifyMediaDownloaded(...)`。
6. **已确认的 UI/UX 视觉约定（避免反复走回头路）**：
   - **手记时间轴**：按宝宝真实月龄周期分组（`birth.plusMonths(m)`，如 `4个月 2026.11.25–12.24`、`出生首月`），不按自然月分组；同日多篇在日期头右侧显示 `共N篇`；每张卡片右上角统一显示轻量日期+时分秒（`12月7日 16:25:11`，跨年带年份）；不加顶部悬浮吸顶日期栏；
   - **底 Tab 导航栏**：全宽贴底固定导航栏（无缝延伸覆盖 `navigationBarsPadding()`），不使用底部留缝的悬浮胶囊；
   - **日记详情顶栏**：月龄以柔和胶囊置于作者名右侧（`FlowRow` 防孤字折行），第二行专显完整创建时间；
   - **全屏看图放缩**：双击放缩与捏合回弹必须使用单进度无过冲 `spring` 驱动 `graphicsLayer`（零逐帧重组），动画落定后再升/降 4K 缓冲。

---

## 四、构建、测试与发版门禁

1. **本地测试与静态检查**（需 JDK 17，关闭本机代理以避免 Gradle 异常）：
   ```bash
   export JAVA_HOME=/opt/homebrew/opt/openjdk@17
   export PATH=$JAVA_HOME/bin:$PATH
   unset HTTP_PROXY HTTPS_PROXY http_proxy https_proxy ALL_PROXY all_proxy
   ./gradlew testDebugUnitTest lintDebug --no-daemon
   ```
   - 门禁要求：**全部单元测试 100% 通过**、**Android Lint 0 Error / 0 Warning**。
   - Lint 统计以 `app/build/reports/lint-results-debug.sarif` 为准，代码级问题必须为 `0`（不因外部依赖新版本提示 `NewerVersionAvailable` 在功能中途擅自升级 Kotlin/AGP）。
2. **发版前必跑 Codex 只读审查**：
   - 每次功能升级发版前，必须使用 Codex 只读模式（`--sandbox read-only`，禁止读取 `local.properties` 等私密文件）审查全部未提交变更，清零 P0 / P1 / P2 问题后方可提交与发版。
3. **发版校验**：
   - 通过 `apksigner + aapt2` 强校验（包名、版本号、家族签名指纹）后才允许上传发布产物。
4. **GitHub Actions 发版防误触**：
   - `.github/workflows/release.yml` 会对每个推送的 `v*` Tag 触发完整构建与发版；本地累积多个版本后仅推送 `master` 与目标发版 Tag（`git push origin master refs/tags/vX.Y`），**严禁 `git push --tags`**。
