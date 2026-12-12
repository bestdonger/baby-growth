package com.family.babygrowth.data.db

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.InvalidationTracker
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.family.babygrowth.data.IllnessCodec
import com.family.babygrowth.data.IllnessDetails
import com.family.babygrowth.data.SolidDetails
import com.family.babygrowth.data.SolidFoodCodec
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate

val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE child ADD COLUMN avatarPath TEXT")
    }
}

val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        for (table in listOf("child", "growth", "vaccination", "diary", "care_log", "medical")) {
            db.execSQL("ALTER TABLE $table ADD COLUMN syncId TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE $table ADD COLUMN updatedAt INTEGER NOT NULL DEFAULT 0")
        }
        db.execSQL("ALTER TABLE vaccine_option ADD COLUMN updatedAt INTEGER NOT NULL DEFAULT 0")
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS `sync_tombstone` (
                `entityType` TEXT NOT NULL,
                `syncKey` TEXT NOT NULL,
                `deletedAt` INTEGER NOT NULL,
                PRIMARY KEY(`entityType`, `syncKey`)
            )"""
        )
    }
}

val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE care_log ADD COLUMN solidDetails TEXT DEFAULT NULL")
        db.execSQL("DROP INDEX IF EXISTS index_care_log_childId")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_care_log_childId_start_id ON care_log(childId, start, id)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_care_log_childId_kind_start_id ON care_log(childId, kind, start, id)")
    }
}

val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE medical ADD COLUMN illnessDetails TEXT")
        db.execSQL("DROP INDEX IF EXISTS index_medical_childId")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_medical_childId_day_id ON medical(childId, day, id)")
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS `tooth_record` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `childId` INTEGER NOT NULL,
                `toothKey` TEXT NOT NULL,
                `eruptedDay` INTEGER NOT NULL,
                `note` TEXT NOT NULL,
                `syncId` TEXT NOT NULL,
                `updatedAt` INTEGER NOT NULL,
                FOREIGN KEY(`childId`) REFERENCES `child`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )"""
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_tooth_record_childId_toothKey` ON `tooth_record` (`childId`, `toothKey`)")
    }
}

val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE medical ADD COLUMN linkedGrowthSyncId TEXT DEFAULT NULL")
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS `checkup_question` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `childId` INTEGER NOT NULL,
                `syncId` TEXT NOT NULL,
                `text` TEXT NOT NULL,
                `checked` INTEGER NOT NULL,
                `createdAt` INTEGER NOT NULL,
                `updatedAt` INTEGER NOT NULL,
                FOREIGN KEY(`childId`) REFERENCES `child`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )"""
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_checkup_question_childId` ON `checkup_question` (`childId`)")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_checkup_question_syncId` ON `checkup_question` (`syncId`)")
    }
}

val MIGRATION_6_7 = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("DROP INDEX IF EXISTS `index_diary_childId`")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_diary_childId_time_id` ON `diary` (`childId`, `time`, `id`)")
        db.execSQL("DROP INDEX IF EXISTS `index_growth_childId`")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_growth_childId_day_id` ON `growth` (`childId`, `day`, `id`)")
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS `diary_video` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `childId` INTEGER NOT NULL,
                `diarySyncId` TEXT NOT NULL,
                `syncId` TEXT NOT NULL,
                `videoPath` TEXT NOT NULL,
                `posterPath` TEXT NOT NULL,
                `durationMs` INTEGER NOT NULL,
                `sizeBytes` INTEGER NOT NULL,
                `sha256` TEXT NOT NULL,
                `mimeType` TEXT NOT NULL,
                `sort` INTEGER NOT NULL,
                `updatedAt` INTEGER NOT NULL,
                FOREIGN KEY(`childId`) REFERENCES `child`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )"""
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_diary_video_childId` ON `diary_video` (`childId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_diary_video_diarySyncId_sort_id` ON `diary_video` (`diarySyncId`, `sort`, `id`)")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_diary_video_syncId` ON `diary_video` (`syncId`)")
    }
}

val MIGRATION_7_8 = object : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `diary` ADD COLUMN `authorMemberSyncId` TEXT")
        db.execSQL("ALTER TABLE `diary` ADD COLUMN `authorLabelSnapshot` TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE `diary` ADD COLUMN `authorUpdatedAt` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE `medical` ADD COLUMN `recordedBySyncId` TEXT")
        db.execSQL("ALTER TABLE `medical` ADD COLUMN `recordedBySnapshot` TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE `medical` ADD COLUMN `recordedByUpdatedAt` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE `checkup_question` ADD COLUMN `askedBySyncId` TEXT")
        db.execSQL("ALTER TABLE `checkup_question` ADD COLUMN `askedBySnapshot` TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE `checkup_question` ADD COLUMN `askedByUpdatedAt` INTEGER NOT NULL DEFAULT 0")
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS `family_member` (
                `syncId` TEXT NOT NULL,
                `roleCode` TEXT NOT NULL,
                `displayName` TEXT NOT NULL,
                `avatarPath` TEXT,
                `avatarUpdatedAt` INTEGER NOT NULL,
                `avatarClearedAt` INTEGER NOT NULL,
                `archived` INTEGER NOT NULL,
                `sort` INTEGER NOT NULL,
                `updatedAt` INTEGER NOT NULL,
                PRIMARY KEY(`syncId`)
            )"""
        )
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS `diary_comment` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `childId` INTEGER NOT NULL,
                `diarySyncId` TEXT NOT NULL,
                `syncId` TEXT NOT NULL,
                `authorMemberSyncId` TEXT,
                `authorLabelSnapshot` TEXT NOT NULL,
                `body` TEXT NOT NULL,
                `replyToSyncId` TEXT,
                `createdAt` INTEGER NOT NULL,
                `updatedAt` INTEGER NOT NULL,
                FOREIGN KEY(`childId`) REFERENCES `child`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )"""
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_diary_comment_childId` ON `diary_comment` (`childId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_diary_comment_childId_diarySyncId_createdAt_id` ON `diary_comment` (`childId`, `diarySyncId`, `createdAt`, `id`)")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_diary_comment_syncId` ON `diary_comment` (`syncId`)")
    }
}

val MIGRATION_8_9 = object : Migration(8, 9) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `diary` ADD COLUMN `createdAt` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE `diary` ADD COLUMN `createdAtUpdatedAt` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("UPDATE `diary` SET `createdAt` = `time` WHERE `createdAt` <= 0")
        db.execSQL("DROP INDEX IF EXISTS `index_diary_childId_time_id`")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_diary_childId_createdAt_syncId_id` ON `diary` (`childId`, `createdAt`, `syncId`, `id`)")
    }
}

val MIGRATION_9_10 = object : Migration(9, 10) {
    override fun migrate(db: SupportSQLiteDatabase) {
        for (table in listOf("photo", "diary_video")) {
            db.execSQL("ALTER TABLE `$table` ADD COLUMN `capturedAt` INTEGER")
            db.execSQL("ALTER TABLE `$table` ADD COLUMN `captureSource` INTEGER NOT NULL DEFAULT 0")
        }
    }
}

val MIGRATION_10_11 = object : Migration(10, 11) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `child` ADD COLUMN `avatarUpdatedAt` INTEGER")
        db.execSQL("ALTER TABLE `child` ADD COLUMN `avatarTimeEstimated` INTEGER NOT NULL DEFAULT 0")
    }
}

class BabyTypeConverters {
    @TypeConverter
    fun fromSolidDetails(value: SolidDetails?): String? = SolidFoodCodec.encodeToJson(value)

    @TypeConverter
    fun toSolidDetails(raw: String?): SolidDetails? = SolidFoodCodec.decodeFromJson(raw)

    @TypeConverter
    fun fromIllnessDetails(value: IllnessDetails?): String? = IllnessCodec.encodeToJson(value)

    @TypeConverter
    fun toIllnessDetails(raw: String?): IllnessDetails? = IllnessCodec.decodeFromJson(raw)
}

@Database(
    entities = [
        Child::class, GrowthRecord::class, VaccinationRecord::class, ChildVaccineOption::class,
        DiaryEntry::class, CareLog::class, MedicalRecord::class, ToothRecord::class,
        CheckupQuestionEntity::class, DiaryVideo::class, FamilyMember::class, DiaryComment::class,
        Photo::class, SyncTombstone::class,
    ],
    version = 11,
    exportSchema = true,
)
@TypeConverters(BabyTypeConverters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dao(): BabyDao

    /** 监听所有业务表变更（含普通写入、备份恢复、远端同步合并），供首页只读刷新待同步状态 */
    fun allTableChanges(): Flow<Unit> = callbackFlow {
        val tables = arrayOf(
            "child", "growth", "vaccination", "vaccine_option",
            "diary", "care_log", "medical", "tooth_record", "checkup_question", "diary_video",
            "family_member", "diary_comment", "photo", "sync_tombstone",
        )
        val observer = object : InvalidationTracker.Observer(tables) {
            override fun onInvalidated(tables: Set<String>) {
                trySend(Unit)
            }
        }
        invalidationTracker.addObserver(observer)
        trySend(Unit)
        awaitClose { invalidationTracker.removeObserver(observer) }
    }.conflate()
}

@Dao
interface BabyDao {
    // ---- 孩子 ----
    @Query("SELECT * FROM child ORDER BY birthDay")
    fun children(): Flow<List<Child>>

    @Query("SELECT * FROM child ORDER BY birthDay")
    suspend fun childrenNow(): List<Child>

    @Query("SELECT * FROM child WHERE id = :id")
    fun child(id: Long): Flow<Child?>

    @Query("SELECT * FROM child WHERE id = :id")
    suspend fun childById(id: Long): Child?

    @Upsert
    suspend fun upsertChild(c: Child): Long

    @Query("DELETE FROM child WHERE id = :id")
    suspend fun deleteChild(id: Long)

    // ---- 生长 ----
    @Query("SELECT * FROM growth WHERE childId = :childId ORDER BY day DESC, id DESC")
    fun growth(childId: Long): Flow<List<GrowthRecord>>

    @Query("SELECT * FROM growth WHERE childId = :childId AND weightKg IS NOT NULL ORDER BY day DESC, id DESC LIMIT 1")
    fun latestWeightOfChild(childId: Long): Flow<GrowthRecord?>

    @Query("SELECT * FROM growth WHERE childId = :childId AND heightCm IS NOT NULL ORDER BY day DESC, id DESC LIMIT 1")
    fun latestHeightOfChild(childId: Long): Flow<GrowthRecord?>

    @Query("SELECT * FROM growth WHERE id = :id")
    suspend fun growthById(id: Long): GrowthRecord?

    @Query("SELECT * FROM growth WHERE childId = :childId AND day = :day ORDER BY id DESC")
    suspend fun growthOfChildOnDay(childId: Long, day: Long): List<GrowthRecord>

    @Query("SELECT * FROM growth WHERE childId = :childId AND syncId = :syncId LIMIT 1")
    suspend fun growthBySyncId(childId: Long, syncId: String): GrowthRecord?

    @Upsert
    suspend fun upsertGrowth(r: GrowthRecord): Long

    @Delete
    suspend fun deleteGrowth(r: GrowthRecord)

    // ---- 疫苗 ----
    @Query("SELECT * FROM vaccination WHERE childId = :childId")
    fun vaccinations(childId: Long): Flow<List<VaccinationRecord>>

    @Query("SELECT * FROM vaccination WHERE childId = :childId")
    suspend fun vaccinationsNow(childId: Long): List<VaccinationRecord>

    @Query("SELECT * FROM vaccination WHERE childId = :childId AND doseKey = :doseKey LIMIT 1")
    suspend fun vaccinationByKey(childId: Long, doseKey: String): VaccinationRecord?

    @Upsert
    suspend fun upsertVaccination(r: VaccinationRecord): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putVaccination(r: VaccinationRecord): Long

    @Query("DELETE FROM vaccination WHERE childId = :childId AND doseKey = :doseKey")
    suspend fun deleteVaccination(childId: Long, doseKey: String)

    @Query("SELECT optionKey FROM vaccine_option WHERE childId = :childId")
    fun options(childId: Long): Flow<List<String>>

    @Query("SELECT optionKey FROM vaccine_option WHERE childId = :childId")
    suspend fun optionsNow(childId: Long): List<String>

    @Query("SELECT * FROM vaccine_option WHERE childId = :childId AND optionKey = :optionKey LIMIT 1")
    suspend fun optionByKey(childId: Long, optionKey: String): ChildVaccineOption?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addOption(o: ChildVaccineOption)

    @Delete
    suspend fun removeOption(o: ChildVaccineOption)

    // ---- 日记（严格按 createdAt 倒序排列，跨设备以 syncId 稳态兜底，绝不看 updatedAt） ----
    @Query("SELECT * FROM diary WHERE childId = :childId ORDER BY createdAt DESC, syncId DESC, id DESC")
    fun diary(childId: Long): Flow<List<DiaryEntry>>

    @Query("SELECT * FROM diary WHERE childId = :childId ORDER BY createdAt DESC, syncId DESC, id DESC LIMIT 1")
    fun latestDiaryOfChild(childId: Long): Flow<DiaryEntry?>

    @Query("SELECT * FROM diary WHERE id = :id")
    suspend fun diaryById(id: Long): DiaryEntry?

    @Upsert
    suspend fun upsertDiary(e: DiaryEntry): Long

    @Query("DELETE FROM diary WHERE id = :id")
    suspend fun deleteDiary(id: Long)

    // ---- 日常记录 ----
    @Query("SELECT * FROM care_log WHERE childId = :childId ORDER BY start DESC, id DESC LIMIT :limit")
    fun care(childId: Long, limit: Int = 2000): Flow<List<CareLog>>

    @Query("SELECT * FROM care_log WHERE childId = :childId AND kind IN (:kinds) ORDER BY start DESC, id DESC LIMIT :limit")
    fun careByKinds(childId: Long, kinds: List<String>, limit: Int = 2000): Flow<List<CareLog>>

    @Query(
        """SELECT * FROM care_log
           WHERE childId = :childId
           ORDER BY start DESC, id DESC LIMIT :limitPlusOne"""
    )
    fun carePageLatest(childId: Long, limitPlusOne: Int): Flow<List<CareLog>>

    @Query(
        """SELECT * FROM care_log
           WHERE childId = :childId AND start < :beforeExclusive
           ORDER BY start DESC, id DESC LIMIT :limitPlusOne"""
    )
    fun carePageBefore(childId: Long, beforeExclusive: Long, limitPlusOne: Int): Flow<List<CareLog>>

    @Query(
        """SELECT * FROM care_log
           WHERE childId = :childId AND kind IN (:kinds)
           ORDER BY start DESC, id DESC LIMIT :limitPlusOne"""
    )
    fun carePageByKindsLatest(
        childId: Long,
        kinds: List<String>,
        limitPlusOne: Int,
    ): Flow<List<CareLog>>

    @Query(
        """SELECT * FROM care_log
           WHERE childId = :childId AND kind IN (:kinds) AND start < :beforeExclusive
           ORDER BY start DESC, id DESC LIMIT :limitPlusOne"""
    )
    fun carePageByKindsBefore(
        childId: Long,
        kinds: List<String>,
        beforeExclusive: Long,
        limitPlusOne: Int,
    ): Flow<List<CareLog>>

    @Query(
        """SELECT * FROM care_log
           WHERE childId = :childId AND start >= :startInclusive AND start < :endExclusive
           ORDER BY start DESC, id DESC LIMIT :limitPlusOne"""
    )
    fun carePageInRange(
        childId: Long,
        startInclusive: Long,
        endExclusive: Long,
        limitPlusOne: Int,
    ): Flow<List<CareLog>>

    @Query(
        """SELECT * FROM care_log
           WHERE childId = :childId AND kind IN (:kinds) AND start >= :startInclusive AND start < :endExclusive
           ORDER BY start DESC, id DESC LIMIT :limitPlusOne"""
    )
    fun carePageByKindsInRange(
        childId: Long,
        kinds: List<String>,
        startInclusive: Long,
        endExclusive: Long,
        limitPlusOne: Int,
    ): Flow<List<CareLog>>

    @Query("SELECT MIN(start) FROM care_log WHERE childId = :childId")
    fun earliestCareStart(childId: Long): Flow<Long?>

    @Query("SELECT MIN(start) FROM care_log WHERE childId = :childId AND kind IN (:kinds)")
    fun earliestCareStartByKinds(childId: Long, kinds: List<String>): Flow<Long?>

    @Query("SELECT * FROM care_log WHERE childId = :childId AND kind = 'SOLID' ORDER BY start DESC, id DESC")
    fun allSolidLogs(childId: Long): Flow<List<CareLog>>

    @Query("SELECT * FROM care_log WHERE childId = :childId AND kind = 'SLEEP' AND end IS NULL ORDER BY start DESC, id DESC")
    fun activeSleep(childId: Long): Flow<List<CareLog>>

    @Query("SELECT * FROM care_log WHERE childId = :childId AND kind = 'SLEEP' AND end IS NULL ORDER BY start DESC, id DESC")
    suspend fun activeSleepOnce(childId: Long): List<CareLog>

    @Query("SELECT * FROM care_log WHERE childId = :childId AND kind = 'SLEEP' AND end IS NOT NULL ORDER BY end DESC, id DESC LIMIT 1")
    fun latestCompletedSleep(childId: Long): Flow<CareLog?>

    @Query("SELECT * FROM care_log WHERE childId = :childId AND kind = 'DIAPER' ORDER BY start DESC, id DESC LIMIT 1")
    fun latestDiaper(childId: Long): Flow<CareLog?>

    @Query("SELECT * FROM care_log WHERE childId = :childId AND (start >= :from OR end IS NULL OR end >= :from) ORDER BY start DESC")
    fun careSince(childId: Long, from: Long): Flow<List<CareLog>>

    @Query("SELECT * FROM care_log WHERE childId = :childId AND start < :to AND (end IS NULL OR end >= :from OR start >= :from) ORDER BY start DESC")
    fun careInRange(childId: Long, from: Long, to: Long): Flow<List<CareLog>>

    @Query("SELECT * FROM care_log WHERE childId = :childId AND kind IN ('BREAST', 'BOTTLE', 'FORMULA') ORDER BY start DESC LIMIT 1")
    fun latestMilk(childId: Long): Flow<CareLog?>

    @Query("SELECT * FROM care_log WHERE childId = :childId AND kind IN ('BREAST', 'BOTTLE', 'FORMULA') ORDER BY start DESC LIMIT :limit")
    fun recentMilk(childId: Long, limit: Int = 30): Flow<List<CareLog>>

    @Query("SELECT * FROM care_log WHERE id = :id")
    suspend fun careById(id: Long): CareLog?

    @Upsert
    suspend fun upsertCare(c: CareLog): Long

    @Delete
    suspend fun deleteCare(c: CareLog)

    // ---- 体检就医 ----
    @Query("SELECT * FROM medical WHERE childId = :childId ORDER BY day DESC, id DESC")
    fun medical(childId: Long): Flow<List<MedicalRecord>>

    @Query("SELECT * FROM medical WHERE id = :id")
    suspend fun medicalById(id: Long): MedicalRecord?

    @Upsert
    suspend fun upsertMedical(m: MedicalRecord): Long

    @Query("DELETE FROM medical WHERE id = :id")
    suspend fun deleteMedical(id: Long)

    // ---- 乳牙萌出 ----
    @Query("SELECT * FROM tooth_record WHERE childId = :childId ORDER BY eruptedDay ASC, toothKey ASC")
    fun teeth(childId: Long): Flow<List<ToothRecord>>

    @Query("SELECT * FROM tooth_record WHERE childId = :childId AND toothKey = :toothKey LIMIT 1")
    suspend fun toothByKey(childId: Long, toothKey: String): ToothRecord?

    @Upsert
    suspend fun upsertTooth(t: ToothRecord): Long

    @Query("DELETE FROM tooth_record WHERE childId = :childId AND toothKey = :toothKey")
    suspend fun deleteTooth(childId: Long, toothKey: String)

    // ---- 照片 ----
    @Query("SELECT * FROM photo WHERE ownerType = :type ORDER BY ownerId, sort, id")
    fun photosOfType(type: String): Flow<List<Photo>>

    @Query("SELECT * FROM photo WHERE ownerType = 'DIARY' AND ownerId IN (SELECT id FROM diary WHERE childId = :childId) ORDER BY ownerId, sort, id")
    fun photosOfChildDiaries(childId: Long): Flow<List<Photo>>

    @Query("SELECT * FROM photo WHERE ownerType = 'MEDICAL' AND ownerId IN (SELECT id FROM medical WHERE childId = :childId) ORDER BY ownerId, sort, id")
    fun photosOfChildMedical(childId: Long): Flow<List<Photo>>

    @Query("SELECT * FROM photo WHERE ownerType = 'VACCINE' AND ownerId IN (SELECT id FROM vaccination WHERE childId = :childId) ORDER BY ownerId, sort, id")
    fun photosOfChildVaccines(childId: Long): Flow<List<Photo>>

    @Query("SELECT * FROM photo WHERE ownerType = :type AND ownerId = :ownerId ORDER BY sort, id")
    fun photosOfOwnerFlow(type: String, ownerId: Long): Flow<List<Photo>>

    @Query("SELECT * FROM photo WHERE ownerType = :type AND ownerId = :ownerId ORDER BY sort, id")
    suspend fun photosOf(type: String, ownerId: Long): List<Photo>

    // ---- 日记短视频 ----
    @Query("SELECT * FROM diary_video WHERE childId = :childId ORDER BY sort ASC, id ASC")
    fun diaryVideosOfChild(childId: Long): Flow<List<DiaryVideo>>

    @Query("SELECT * FROM diary_video WHERE diarySyncId = :diarySyncId ORDER BY sort ASC, id ASC")
    fun diaryVideosByDiarySyncIdFlow(diarySyncId: String): Flow<List<DiaryVideo>>

    @Query("SELECT * FROM diary_video WHERE diarySyncId = :diarySyncId ORDER BY sort ASC, id ASC")
    suspend fun diaryVideosByDiarySyncIdNow(diarySyncId: String): List<DiaryVideo>

    @Query("SELECT * FROM diary_video WHERE syncId = :syncId LIMIT 1")
    suspend fun diaryVideoBySyncId(syncId: String): DiaryVideo?

    @Query("SELECT COUNT(*) FROM diary_video WHERE videoPath = :path OR posterPath = :path")
    suspend fun videoReferenceCount(path: String): Int

    @Upsert
    suspend fun upsertDiaryVideo(v: DiaryVideo): Long

    @Query("DELETE FROM diary_video WHERE syncId = :syncId")
    suspend fun deleteDiaryVideoBySyncId(syncId: String)

    @Query("DELETE FROM diary_video WHERE diarySyncId = :diarySyncId")
    suspend fun deleteDiaryVideosByDiarySyncId(diarySyncId: String)

    @Query("SELECT COUNT(*) FROM photo WHERE path = :path")
    suspend fun photoReferenceCount(path: String): Int

    @Query("SELECT COUNT(*) FROM child WHERE avatarPath = :path")
    suspend fun avatarReferenceCount(path: String): Int

    @Query("SELECT * FROM photo WHERE ownerType='DIARY' AND capturedAt IS NULL AND id > :after ORDER BY id LIMIT 64")
    suspend fun undatedPhotos(after: Long): List<Photo>

    @Query("SELECT * FROM diary_video WHERE capturedAt IS NULL AND id > :after ORDER BY id LIMIT 64")
    suspend fun undatedVideos(after: Long): List<DiaryVideo>

    @Query("""UPDATE photo SET capturedAt=:millis, captureSource=:source
              WHERE id=:id AND ownerType='DIARY' AND ownerId=:ownerId AND path=:path AND capturedAt IS NULL""")
    suspend fun datePhoto(id: Long, ownerId: Long, path: String, millis: Long, source: Int): Int

    @Query("""UPDATE diary_video SET capturedAt=:millis, captureSource=:source
              WHERE id=:id AND syncId=:syncId AND diarySyncId=:diary AND videoPath=:path AND capturedAt IS NULL""")
    suspend fun dateVideo(id: Long, syncId: String, diary: String, path: String, millis: Long, source: Int): Int

    @Insert
    suspend fun insertPhotos(p: List<Photo>)

    @Query("DELETE FROM photo WHERE ownerType = :type AND ownerId = :ownerId")
    suspend fun deletePhotosOf(type: String, ownerId: Long)

    @Query(
        """SELECT * FROM photo WHERE
           (ownerType = 'DIARY' AND ownerId IN (SELECT id FROM diary WHERE childId = :childId)) OR
           (ownerType = 'MEDICAL' AND ownerId IN (SELECT id FROM medical WHERE childId = :childId)) OR
           (ownerType = 'VACCINE' AND ownerId IN (SELECT id FROM vaccination WHERE childId = :childId))"""
    )
    suspend fun photosOfChild(childId: Long): List<Photo>

    @Delete
    suspend fun deletePhotos(p: List<Photo>)

    // ---- 墓碑 ----
    @Query("SELECT * FROM sync_tombstone")
    suspend fun allTombstones(): List<SyncTombstone>

    @Query("SELECT * FROM sync_tombstone WHERE entityType = :type AND syncKey = :key LIMIT 1")
    suspend fun tombstone(type: String, key: String): SyncTombstone?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putTombstone(t: SyncTombstone)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTombstones(l: List<SyncTombstone>)

    @Query("DELETE FROM sync_tombstone WHERE entityType = :type AND syncKey = :key")
    suspend fun clearTombstone(type: String, key: String)

    // ---- 儿保待问医生问题 ----
    @Query("SELECT * FROM checkup_question WHERE childId = :childId ORDER BY createdAt ASC, id ASC")
    fun checkupQuestions(childId: Long): Flow<List<CheckupQuestionEntity>>

    @Query("SELECT * FROM checkup_question WHERE childId = :childId ORDER BY createdAt ASC, id ASC")
    suspend fun checkupQuestionsOfChildNow(childId: Long): List<CheckupQuestionEntity>

    @Query("SELECT * FROM checkup_question WHERE syncId = :syncId LIMIT 1")
    suspend fun checkupQuestionBySyncId(syncId: String): CheckupQuestionEntity?

    @Upsert
    suspend fun upsertCheckupQuestion(q: CheckupQuestionEntity): Long

    @Query("DELETE FROM checkup_question WHERE syncId = :syncId")
    suspend fun deleteCheckupQuestionBySyncId(syncId: String)

    // ---- 家庭成员与日记评论 ----
    @Query("SELECT * FROM family_member ORDER BY sort ASC, syncId ASC")
    fun familyMembers(): Flow<List<FamilyMember>>

    @Query("SELECT * FROM family_member ORDER BY sort ASC, syncId ASC")
    suspend fun allFamilyMembers(): List<FamilyMember>

    @Query("SELECT * FROM family_member WHERE syncId = :syncId LIMIT 1")
    suspend fun familyMemberBySyncId(syncId: String): FamilyMember?

    @Upsert
    suspend fun upsertFamilyMember(member: FamilyMember)

    @Query("DELETE FROM family_member WHERE syncId = :syncId")
    suspend fun deleteFamilyMemberBySyncId(syncId: String)

    @Query("SELECT COUNT(*) FROM family_member WHERE avatarPath = :path")
    suspend fun memberAvatarReferenceCount(path: String): Int

    @Query("SELECT * FROM diary_comment WHERE childId = :childId ORDER BY createdAt ASC, id ASC")
    fun diaryCommentsOfChild(childId: Long): Flow<List<DiaryComment>>

    @Query("SELECT * FROM diary_comment WHERE diarySyncId = :diarySyncId ORDER BY createdAt ASC, id ASC")
    suspend fun diaryCommentsByDiarySyncIdNow(diarySyncId: String): List<DiaryComment>

    @Query("SELECT * FROM diary_comment WHERE childId = :childId ORDER BY createdAt ASC, id ASC")
    suspend fun diaryCommentsOfChildNow(childId: Long): List<DiaryComment>

    @Query("SELECT * FROM diary_comment WHERE syncId = :syncId LIMIT 1")
    suspend fun diaryCommentBySyncId(syncId: String): DiaryComment?

    @Upsert
    suspend fun upsertDiaryComment(comment: DiaryComment): Long

    @Query("DELETE FROM diary_comment WHERE syncId = :syncId")
    suspend fun deleteDiaryCommentBySyncId(syncId: String)

    @Query("DELETE FROM diary_comment WHERE diarySyncId = :diarySyncId")
    suspend fun deleteCommentsOfDiarySyncId(diarySyncId: String)

    // ---- 备份 ----
    @Query("SELECT * FROM growth") suspend fun allGrowth(): List<GrowthRecord>
    @Query("SELECT * FROM vaccination") suspend fun allVaccinations(): List<VaccinationRecord>
    @Query("SELECT * FROM vaccine_option") suspend fun allOptions(): List<ChildVaccineOption>
    @Query("SELECT * FROM diary") suspend fun allDiary(): List<DiaryEntry>
    @Query("SELECT * FROM care_log") suspend fun allCare(): List<CareLog>
    @Query("SELECT * FROM medical") suspend fun allMedical(): List<MedicalRecord>
    @Query("SELECT * FROM tooth_record") suspend fun allTeeth(): List<ToothRecord>
    @Query("SELECT * FROM checkup_question ORDER BY createdAt ASC, id ASC") suspend fun allCheckupQuestions(): List<CheckupQuestionEntity>
    @Query("SELECT * FROM diary_video ORDER BY sort ASC, id ASC") suspend fun allDiaryVideos(): List<DiaryVideo>
    @Query("SELECT * FROM diary_comment ORDER BY createdAt ASC, id ASC") suspend fun allDiaryComments(): List<DiaryComment>
    @Query("SELECT * FROM photo") suspend fun allPhotos(): List<Photo>

    @Insert suspend fun insertChildren(l: List<Child>)
    @Insert suspend fun insertGrowth(l: List<GrowthRecord>)
    @Insert suspend fun insertVaccinations(l: List<VaccinationRecord>)
    @Insert suspend fun insertOptions(l: List<ChildVaccineOption>)
    @Insert suspend fun insertDiary(l: List<DiaryEntry>)
    @Insert suspend fun insertCare(l: List<CareLog>)
    @Insert suspend fun insertMedical(l: List<MedicalRecord>)
    @Insert suspend fun insertTeeth(l: List<ToothRecord>)
    @Insert suspend fun insertCheckupQuestions(l: List<CheckupQuestionEntity>)
    @Insert suspend fun insertDiaryVideos(l: List<DiaryVideo>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertFamilyMembers(l: List<FamilyMember>)
    @Insert suspend fun insertDiaryComments(l: List<DiaryComment>)
}
