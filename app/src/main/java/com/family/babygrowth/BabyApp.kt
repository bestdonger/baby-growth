package com.family.babygrowth

import android.app.Application
import android.content.Context
import androidx.room.Room
import com.family.babygrowth.data.AppPrefs
import com.family.babygrowth.data.BabyRepository
import com.family.babygrowth.data.ImportedMediaSourceStore
import com.family.babygrowth.data.PhotoStore
import com.family.babygrowth.data.audio.WhiteNoiseController
import com.family.babygrowth.data.backup.BackupManager
import com.family.babygrowth.data.db.AppDatabase
import com.family.babygrowth.data.db.MIGRATION_1_2
import com.family.babygrowth.data.db.MIGRATION_2_3
import com.family.babygrowth.data.db.MIGRATION_3_4
import com.family.babygrowth.data.db.MIGRATION_4_5
import com.family.babygrowth.data.db.MIGRATION_5_6
import com.family.babygrowth.data.db.MIGRATION_6_7
import com.family.babygrowth.data.db.MIGRATION_7_8
import com.family.babygrowth.data.db.MIGRATION_8_9
import com.family.babygrowth.data.db.MIGRATION_9_10
import com.family.babygrowth.data.growth.WhoLmsRepository
import com.family.babygrowth.data.sync.WebDavConfigStore
import com.family.babygrowth.data.sync.WebDavSyncManager
import com.family.babygrowth.data.update.AppUpdateManager
import com.family.babygrowth.data.vaccine.VaccineCatalog
import com.family.babygrowth.data.vaccine.VaccineCatalogLoader
import com.family.babygrowth.work.CaptureBackfillWorker
import com.family.babygrowth.work.FamilyUpdateNotifications
import com.family.babygrowth.work.VaccineNotifications
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class AppContainer(context: Context) {
    val db: AppDatabase = Room.databaseBuilder(context, AppDatabase::class.java, "baby_growth.db")
        .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10)
        .build()
    val prefs = AppPrefs(context)
    val photoStore = PhotoStore(context)
    val mediaSourceStore = ImportedMediaSourceStore(context)
    val vaccineCatalog: VaccineCatalog by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        VaccineCatalogLoader.fromAssets(context)
    }
    val whoLms = WhoLmsRepository(context)
    val repo = BabyRepository(db, prefs, photoStore, mediaSourceStore)
    val backupManager = BackupManager(context, db, photoStore, prefs, mediaSourceStore)
    val webDavConfigStore = WebDavConfigStore(context)
    val webDavSync = WebDavSyncManager(context, webDavConfigStore, backupManager, prefs)
    val appUpdateManager = AppUpdateManager(context, prefs)
    val whiteNoiseController = WhiteNoiseController(context.applicationContext, prefs)
}

class BabyApp : Application() {
    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        // 仅在存在崩溃恢复挂起标记时才同步拦截恢复；正常冷启动零主线程 IO 阻塞
        if (container.backupManager.hasPendingRestoreMarkersSync()) {
            kotlinx.coroutines.runBlocking(Dispatchers.IO) {
                runCatching {
                    container.backupManager.recoverPendingRestoreIfNeeded(
                        onRolledForward = { container.webDavSync.invalidateCursorsAfterCrashRecovery() },
                    )
                }
            }
        }
        appScope.launch {
            runCatching { container.backupManager.cleanupStalePreviewDirs() }
            runCatching { container.mediaSourceStore.ensureLoaded() }
            runCatching { container.repo.migrateLegacyCheckupQuestionsIfNeeded() }
            // 后台预热疫苗目录与 WHO 生长表，避免首帧主线程解析资产
            runCatching { container.vaccineCatalog }
            runCatching { container.whoLms.table(com.family.babygrowth.data.growth.GrowthMetric.WEIGHT) }
            runCatching { container.whoLms.table(com.family.babygrowth.data.growth.GrowthMetric.HEIGHT) }
            runCatching { container.whoLms.table(com.family.babygrowth.data.growth.GrowthMetric.HEAD) }
            runCatching {
                VaccineNotifications.ensureChannel(this@BabyApp)
                FamilyUpdateNotifications.ensureChannel(this@BabyApp)
                if (container.prefs.reminderEnabled.value) {
                    VaccineNotifications.scheduleDaily(
                        this@BabyApp,
                        policy = androidx.work.ExistingPeriodicWorkPolicy.KEEP,
                    )
                } else {
                    VaccineNotifications.cancelDaily(this@BabyApp)
                }
                container.webDavSync.rescheduleAutoSync()
                if (container.webDavSync.hasPendingLocalUpload()) {
                    container.webDavSync.scheduleUploadAfterLocalMutation(
                        debounceMs = 2_000L,
                        replaceExistingWork = false,
                    )
                }
            }
        }
        CaptureBackfillWorker.schedule(this, initial = true)
        appScope.launch {
            container.photoStore.captureRefreshEpoch.collectLatest { epoch ->
                if (epoch != 0) {
                    delay(2_000L)
                    CaptureBackfillWorker.schedule(this@BabyApp, initial = false)
                }
            }
        }
        // 应用级监听本地写操作：短防抖 3 秒自动上传 + WorkManager 一次性持久化兜底，不随界面退后台或销毁中断
        appScope.launch {
            container.repo.localMutations.collect {
                container.webDavSync.scheduleUploadAfterLocalMutation()
            }
        }
    }
}
