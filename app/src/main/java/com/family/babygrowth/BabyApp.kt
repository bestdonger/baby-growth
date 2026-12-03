package com.family.babygrowth

import android.app.Application
import android.content.Context
import androidx.room.Room
import com.family.babygrowth.data.AppPrefs
import com.family.babygrowth.data.BabyRepository
import com.family.babygrowth.data.PhotoStore
import com.family.babygrowth.data.backup.BackupManager
import com.family.babygrowth.data.db.AppDatabase
import com.family.babygrowth.data.db.MIGRATION_1_2
import com.family.babygrowth.data.db.MIGRATION_2_3
import com.family.babygrowth.data.db.MIGRATION_3_4
import com.family.babygrowth.data.db.MIGRATION_4_5
import com.family.babygrowth.data.db.MIGRATION_5_6
import com.family.babygrowth.data.growth.WhoLmsRepository
import com.family.babygrowth.data.sync.WebDavConfigStore
import com.family.babygrowth.data.sync.WebDavSyncManager
import com.family.babygrowth.data.update.AppUpdateManager
import com.family.babygrowth.data.vaccine.VaccineCatalog
import com.family.babygrowth.data.vaccine.VaccineCatalogLoader
import com.family.babygrowth.work.VaccineNotifications

class AppContainer(context: Context) {
    val db: AppDatabase = Room.databaseBuilder(context, AppDatabase::class.java, "baby_growth.db")
        .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
        .build()
    val prefs = AppPrefs(context)
    val photoStore = PhotoStore(context)
    val vaccineCatalog: VaccineCatalog = VaccineCatalogLoader.fromAssets(context)
    val whoLms = WhoLmsRepository(context)
    val repo = BabyRepository(db, prefs, photoStore)
    val backupManager = BackupManager(context, db, photoStore, prefs)
    val webDavConfigStore = WebDavConfigStore(context)
    val webDavSync = WebDavSyncManager(context, webDavConfigStore, backupManager)
    val appUpdateManager = AppUpdateManager(context, prefs)
}

class BabyApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        // 若上次 FULL 恢复过程中发生进程强杀，启动后先在 UI 与同步启动前完成目录恢复/回滚；随后一次性迁移旧版待问问题到 Room
        kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                container.backupManager.recoverPendingRestoreIfNeeded(
                    onRolledForward = { container.webDavSync.invalidateCursorsAfterCrashRecovery() },
                )
            }
            runCatching { container.backupManager.cleanupStalePreviewDirs() }
            runCatching { container.repo.migrateLegacyCheckupQuestionsIfNeeded() }
        }
        VaccineNotifications.ensureChannel(this)
        VaccineNotifications.scheduleDaily(this)
        container.webDavSync.rescheduleAutoSync()
    }
}
