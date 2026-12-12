# 照片墙拍摄时间 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox syntax for tracking.

**Goal:** 补写跨月日记后，照片与视频按实际拍摄时间出现在照片墙。

**Architecture:** 导入时采集，Room 保存，备份和同步携带同一份信息。历史文件后台补齐，浏览只读数据库。

**Tech Stack:** Kotlin、Compose、Room、ExifInterface、MediaMetadataRetriever、WorkManager、kotlinx.serialization。

**Spec:** [已确认设计](../specs/2026-12-12-wall-capture-time-design.md)

## Global Constraints

- Room 9→10 显式迁移，ZIP 保留校验和与恢复前校验，云协议 v2。无新增权限，不改原文件。
- 不动日记时间、附件顺序或删除标记。未知时间只在显示时取 effectiveCreatedAt()。
- 下文源码相对 app/src/main/java/com/family/babygrowth，测试相对 app/src/test/java/com/family/babygrowth。
- 每节先写测试，运行 `./gradlew testDebugUnitTest --tests '*测试类名' --no-daemon`（替换类名），确认缺少目标行为导致失败。实现后重跑须零失败。每节通过后按 AGENTS.md 三项自检，仅按路径提交本节文件，排除已有 Gradle 和 skill 修改。

## Review Focus

1. 旧库已有非日记照片，迁移保留原记录。
2. 无时区、无相册权限或时间损坏时仍能导入。
3. 旧端漏字段、并发删除与多设备冲突时保留有效数据。
4. 下载延迟或回填时条目被删，不留错误关联。
5. 同秒混排和跨月改期后，大图仍能准确返回。

### Task 1: 数据库

- [ ] 新建 CaptureMigrationTest.kt，v9 内存 SQLite 插入日记、非日记照片和视频，迁移后断言 `assertEquals(beforeIds, afterIds)`、`assertNull(capturedAt)`、`assertEquals(0, captureSource)`，运行红测。
- [ ] data/db/Entities.kt 中 Photo、DiaryVideo 追加 `capturedAt: Long? = null`（毫秒）及 `captureSource: Int = 0`（未知 0、相册 1、原始 2），序列化省略默认值。data/db/Database.kt 注册 MIGRATION_9_10，SQL 默认值匹配实体。
- [ ] 复测并核对 app/schemas/com.family.babygrowth.data.db.AppDatabase/10.json 仅新增预期列及版本信息。

### Task 2: 导入与编辑

- [ ] 新建 CaptureTimeTest.kt，originalWins、invalidFallsThrough、localZone、editKeepsTime 分别断言 `assertEquals(2, chosen.source)`、`assertNull(unavailable)`、`assertEquals(0L, parsedEpoch)`（上海 1970-01-01 08:00:00，解析层）、`assertEquals(old.capturedAt, edited.capturedAt)`。覆盖拒绝查询和无效日期，运行红测。
- [ ] 新建 data/CaptureTime.kt 定义 `CaptureTime(val millis: Long, val source: Int)`，data/PhotoStore.kt 添加 `suspend fun readCaptureTime(uri: Uri, video: Boolean): CaptureTime?`。转码前读照片原始 EXIF 或视频录制时间，尊重偏移，无时区按设备解释。失败查 DATE_TAKEN，排除无效值，保留协程取消。
- [ ] ui/diary/DiaryEditorSheet.kt 按导入结果路径绑定时间，经 ui/diary/DiaryScreen.kt 传入 data/BabyRepository.kt 保存入口新增的 `captureByPath: Map<String, CaptureTime> = emptyMap()`。重建照片行保留已有值，新增视频写入同名列。复测含 DiaryStreamingMediaImportTest。

### Task 3: 同步与备份

- [ ] 扩展 FamilySyncMergerTest.kt，roundTrip、missingField、deleted、threeHeads 分别断言 `assertEquals(payload, restored)`、`assertEquals(known, mergedTime)`、`assertTrue(deletedVideos.isEmpty())`、`assertEquals(merge(merge(a,b),c), merge(a,merge(b,c)))`。覆盖旧 ZIP、交换顺序、重复合并和仅拍摄时间变化，运行红测。
- [ ] data/CaptureTime.kt 添加 `fun bestCapture(a: CaptureTime?, b: CaptureTime?): CaptureTime?`，有效来源优先，同级取早。data/sync/FamilySyncMerger.kt 在存活附件上按日记 syncId 加照片路径或视频 syncId 合并，保留删除优先级。
- [ ] 核对 data/backup/BackupManager.kt 导出、恢复与重映射，检查 data/sync/{S3SyncTransport,WebDavSyncTransport}.kt 对应同步流程的变化检测，确保仅补齐时间也上传，旧端缺字段不清空。复测。

### Task 4: 历史回填

- [ ] 新建 CaptureBackfillTest.kt，missingThenDownloaded、removedDuringRead、repeat 分别断言 `assertEquals(1, writesAfterDownload)`、`assertEquals(0, affectedRows)`、`assertEquals(0, secondWrites)`。覆盖恢复、损坏文件和超过一批的缺文件，运行红测。
- [ ] 新建 work/CaptureBackfillWorker.kt，`override suspend fun doWork(): Result` 按主键游标每批 64 条，仅读未知的日记附件。复用第 2 节解析，仅可靠关联时查询原相册，不用文件修改时间。data/db/Database.kt 中 BabyDao 条件更新匹配原身份、路径且仍未知的行，不插入。
- [ ] BabyApp.kt 升级首次启动与 data/PhotoStore.kt 的 notifyMediaDownloaded 落盘或恢复通知触发合并调度，避免遗漏运行中到达的文件。成功写入接入第 3 节同步。复测。

### Task 5: 照片墙

- [ ] 扩展 DiaryGalleryHelperTest.kt，mixedMonths、sameSecond、redate、returnTarget 断言 `assertEquals(listOf("dec","nov","oct"), paths)`、`assertEquals(originalOrder, tiedPaths)`、`assertEquals(newDiaryTime, unknownTime)`、`assertEquals(expectedRow, returnRow)`。覆盖月龄边界、已知时间不随改期变化和原日记顺序，运行红测。
- [ ] ui/diary/DiaryGalleryHelper.kt 保持 buildWallLayout 签名，按附件取时间，按秒稳定倒序后计算月份、月龄、跳转和索引。保留 buildEntryGallery 原语义。核对同目录 DiaryScreen.kt、DiaryFullscreenViewer.kt 以附件身份维持翻页、回墙和看原日记。复测。
- [ ] JDK 17 关闭代理，执行 `./gradlew testDebugUnitTest lintDebug --no-daemon`，检查 XML 零失败及 SARIF 零代码问题，依赖提示单列。可用测试设备上用合成媒体验证离线、同步、恢复、翻页定位，未实测项单列。不发版。
