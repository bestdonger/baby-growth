package com.family.babygrowth

import androidx.sqlite.db.SupportSQLiteDatabase
import com.family.babygrowth.data.BabyRepository
import com.family.babygrowth.data.DevelopmentalMilestoneCatalog
import com.family.babygrowth.data.Formatters
import com.family.babygrowth.data.backup.BackupPayload
import com.family.babygrowth.data.backup.ReadableArchiveExporter
import com.family.babygrowth.data.db.Child
import com.family.babygrowth.data.db.DiaryEntry
import com.family.babygrowth.data.db.MIGRATION_8_9
import com.family.babygrowth.data.db.Photo
import com.family.babygrowth.data.sync.FamilySyncMerger
import com.family.babygrowth.ui.diary.DiaryGalleryHelper
import com.family.babygrowth.ui.diary.DiaryMemoryHelper
import com.family.babygrowth.ui.diary.DiarySearchHelper
import com.family.babygrowth.ui.diary.DiaryTimelineRow
import com.family.babygrowth.ui.share.YearbookMonthSlotPicker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.lang.reflect.Proxy
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.zip.ZipInputStream

class DiaryCreatedAtContractTest {

    private val shanghai = ZoneId.of("Asia/Shanghai")

    private fun epochMs(year: Int, month: Int, day: Int, hour: Int, min: Int, sec: Int, zone: ZoneId = shanghai): Long =
        LocalDateTime.of(year, month, day, hour, min, sec).atZone(zone).toInstant().toEpochMilli()

    private fun testPayload(
        children: List<Child>,
        diary: List<DiaryEntry>,
    ): BackupPayload = BackupPayload(
        version = BackupPayload.CURRENT_VERSION,
        exportedAt = 0L,
        children = children,
        growth = emptyList(),
        vaccinations = emptyList(),
        vaccineOptions = emptyList(),
        diary = diary,
        careLogs = emptyList(),
        medical = emptyList(),
        photos = emptyList(),
    )

    @Test
    fun migration8To9_addsCreatedAtBackfillsFromTimeAndRebuildsIndexAndSchema9() {
        val executedSql = mutableListOf<String>()
        val dbProxy = Proxy.newProxyInstance(
            SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java),
        ) { _, method, args ->
            if (method.name == "execSQL" && args != null && args.isNotEmpty()) {
                executedSql.add(args[0].toString())
            }
            null
        } as SupportSQLiteDatabase

        MIGRATION_8_9.migrate(dbProxy)

        assertTrue(
            "Expected ALTER TABLE diary ADD COLUMN createdAt",
            executedSql.any { it.contains("ALTER TABLE `diary` ADD COLUMN `createdAt` INTEGER NOT NULL DEFAULT 0") },
        )
        assertTrue(
            "Expected ALTER TABLE diary ADD COLUMN createdAtUpdatedAt",
            executedSql.any { it.contains("ALTER TABLE `diary` ADD COLUMN `createdAtUpdatedAt` INTEGER NOT NULL DEFAULT 0") },
        )
        assertTrue(
            "Expected backfill UPDATE diary SET createdAt = time WHERE createdAt <= 0",
            executedSql.any { it.contains("UPDATE `diary` SET `createdAt` = `time` WHERE `createdAt` <= 0") },
        )
        assertTrue(
            "Expected old index drop",
            executedSql.any { it.contains("DROP INDEX IF EXISTS `index_diary_childId_time_id`") },
        )
        assertTrue(
            "Expected new createdAt index creation",
            executedSql.any {
                it.contains("CREATE INDEX IF NOT EXISTS `index_diary_childId_createdAt_syncId_id`") &&
                    it.contains("(`childId`, `createdAt`, `syncId`, `id`)")
            },
        )

        val schema9File = listOf(
            File("schemas/com.family.babygrowth.data.db.AppDatabase/9.json"),
            File("app/schemas/com.family.babygrowth.data.db.AppDatabase/9.json"),
        ).firstOrNull { it.exists() }
        assertNotNull("Exported Room 9.json schema must exist", schema9File)
        val schema9Text = schema9File!!.readText(Charsets.UTF_8)
        assertTrue(schema9Text.contains("\"version\": 9"))
        assertTrue(schema9Text.contains("\"columnName\": \"createdAt\""))
        assertTrue(schema9Text.contains("\"columnName\": \"createdAtUpdatedAt\""))
        assertTrue(schema9Text.contains("index_diary_childId_createdAt_syncId_id"))
    }

    @Test
    fun effectiveCreatedAt_prefersPositiveCreatedAtAndFallsBackToLegacyTime() {
        val created = epochMs(2026, 11, 7, 10, 20, 30)
        val staleTime = epochMs(2025, 1, 1, 0, 0, 0)
        val hugeUpdatedAt = epochMs(2026, 12, 31, 23, 59, 59)

        val migrated = DiaryEntry(
            id = 1L,
            childId = 1L,
            time = staleTime,
            createdAt = created,
            updatedAt = hugeUpdatedAt,
            title = "已迁移",
        )
        assertEquals(created, migrated.effectiveCreatedAt())

        val legacy = DiaryEntry(
            id = 2L,
            childId = 1L,
            time = created,
            createdAt = 0L,
            updatedAt = hugeUpdatedAt,
            title = "旧备份",
        )
        assertEquals(created, legacy.effectiveCreatedAt())
    }

    @Test
    fun presentationHelpersIgnoreUpdatedAtAndReadCreatedAtExclusively() {
        val birthDay = LocalDate.of(2026, 7, 25).toEpochDay()
        val nov7Created = epochMs(2026, 11, 7, 10, 15, 20)
        val nov7LaterCreated = epochMs(2026, 11, 7, 18, 30, 45)
        val staleTime = epochMs(2025, 1, 2, 3, 4, 5)
        val dec7Updated = epochMs(2026, 12, 7, 22, 0, 0)

        val eOlder = DiaryEntry(
            id = 1L,
            syncId = "d-older",
            childId = 1L,
            time = staleTime,
            createdAt = nov7Created,
            updatedAt = dec7Updated + 5_000L, // edited later than eNewer!
            title = "上午散步",
            milestone = "第一次翻身",
        )
        val eNewer = DiaryEntry(
            id = 2L,
            syncId = "d-newer",
            childId = 1L,
            time = staleTime,
            createdAt = nov7LaterCreated,
            updatedAt = dec7Updated, // edited earlier than eOlder
            title = "傍晚大笑",
            milestone = "第一次翻身",
        )

        val entriesDescByCreatedAt = listOf(
            eNewer to listOf(Photo(id = 20L, ownerType = Photo.DIARY, ownerId = 2L, path = "p2.webp", sort = 0)),
            eOlder to listOf(Photo(id = 10L, ownerType = Photo.DIARY, ownerId = 1L, path = "p1.webp", sort = 0)),
        )

        // 1. Timeline groups by createdAt age-month (age_3: 2026.10.25–11.24), never by updatedAt (age_4) or stale time (pre-birth)
        val timeline = DiaryGalleryHelper.buildTimelineLayout(entriesDescByCreatedAt, birthDay, zone = shanghai)
        val monthChapter = timeline.rows.first() as DiaryTimelineRow.MonthChapter
        assertEquals("age_3", monthChapter.yearMonthKey)
        assertEquals("3个月", monthChapter.ageChapterLabel)
        assertEquals("2026.10.25–11.24", monthChapter.yearMonthLabel)
        val firstRow = timeline.rows[1] as DiaryTimelineRow.EntryItem
        assertEquals(LocalDate.of(2026, 11, 7), firstRow.dayDate)
        assertEquals(2L, firstRow.entry.id)

        // 2. Wall & caption use createdAt
        val wall = DiaryGalleryHelper.buildWallLayout(entriesDescByCreatedAt, birthDay, zone = shanghai)
        assertEquals("2026年11月", wall.months.single().monthKey)
        assertTrue(wall.photos.first().caption.startsWith("2026-11-07 18:30:45"))

        // 3. Search matches createdAt date, NOT updatedAt date
        assertEquals(2, DiarySearchHelper.filter(entriesDescByCreatedAt, "2026-11-07", zone = shanghai).size)
        assertEquals(0, DiarySearchHelper.filter(entriesDescByCreatedAt, "2026-12-07", zone = shanghai).size)

        // 4. Memory helper ("1 个月前的今天" on 2026-12-07) matches 2026-11-07 and sorts by createdAt desc
        val memories = DiaryMemoryHelper.findMemories(
            entries = listOf(eOlder to emptyList(), eNewer to emptyList()),
            today = LocalDate.of(2026, 12, 7),
            zone = shanghai,
        )
        assertEquals(listOf(2L, 1L), memories.map { it.entry.id })
        assertEquals("1 个月前的今天", memories.first().label)

        // 5. Milestone catalog selects earliest createdAt (eOlder), ignoring its higher updatedAt
        val rollItem = DevelopmentalMilestoneCatalog.ITEMS.first { it.diaryTag == "第一次翻身" }
        val achieved = DevelopmentalMilestoneCatalog.matchAchievedEntry(rollItem, listOf(eNewer, eOlder))
        assertEquals(1L, achieved?.id)

        // 6. Yearbook slot uses createdAt (4th month from 2026-07-25 is 2026-10-25..2026-11-25)
        val slots = YearbookMonthSlotPicker.buildSlots(
            birthDate = LocalDate.of(2026, 7, 25),
            today = LocalDate.of(2026, 12, 7),
            diaryWithPhotos = entriesDescByCreatedAt,
            zoneId = shanghai,
        )
        val month4 = slots.first { it.monthIndex == 4 }
        assertEquals("p1.webp", month4.photoPath) // eOlder is earliest createdAt in month 4
        assertEquals(null, slots.firstOrNull { it.monthIndex == 5 }?.photoPath)
    }

    @Test
    fun readableArchiveExporter_sortsAndFormatsDiaryStrictlyByCreatedAt() {
        val child = Child(id = 1L, name = "小宝", gender = "boy", birthDay = LocalDate.of(2026, 7, 25).toEpochDay(), syncId = "c1")
        val tEarly = epochMs(2026, 11, 1, 9, 0, 0)
        val tLate = epochMs(2026, 11, 20, 18, 30, 0)
        val payload = testPayload(
            children = listOf(child),
            diary = listOf(
                // Created later, updated earlier
                DiaryEntry(
                    id = 2L,
                    syncId = "d2",
                    childId = 1L,
                    time = epochMs(2025, 1, 1, 0, 0, 0),
                    createdAt = tLate,
                    updatedAt = epochMs(2026, 11, 21, 0, 0, 0),
                    content = "后创建",
                ),
                // Created earlier, updated much later (e.g. edited today)
                DiaryEntry(
                    id = 1L,
                    syncId = "d1",
                    childId = 1L,
                    time = epochMs(2025, 1, 1, 0, 0, 0),
                    createdAt = tEarly,
                    updatedAt = epochMs(2026, 12, 7, 23, 0, 0),
                    content = "先创建",
                ),
            ),
        )
        val baos = ByteArrayOutputStream()
        ReadableArchiveExporter.exportToStream(
            payload = payload,
            vaccineCatalog = null,
            photoReader = { null },
            output = baos,
            zoneId = shanghai,
        )
        var diaryCsv = ""
        ZipInputStream(ByteArrayInputStream(baos.toByteArray())).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                if (entry.name == "csv/diary_entries.csv") {
                    diaryCsv = zis.readBytes().toString(Charsets.UTF_8)
                    break
                }
            }
        }
        val lines = diaryCsv.trim().lines()
        assertEquals(3, lines.size)
        assertTrue(lines[1].contains("2026-11-01 09:00:00") && lines[1].contains("先创建"))
        assertTrue(lines[2].contains("2026-11-20 18:30:00") && lines[2].contains("后创建"))
    }

    @Test
    fun editDateRules_keepCreatedAtOnTextEditAndAllowExplicitDateChange() {
        val originalCreatedAt = epochMs(2026, 11, 7, 14, 25, 36)
        val originalDate = LocalDate.of(2026, 11, 7)

        // Keeping the same date during edit does NOT auto-modify createdAt
        val unchanged = Formatters.resolveDiaryTimeMillis(
            originalTimeMillis = originalCreatedAt,
            selectedDate = originalDate,
            zoneId = shanghai,
        )
        assertEquals(originalCreatedAt, unchanged)

        // Explicitly changing the date updates createdAt while preserving HH:mm:ss
        val movedDate = LocalDate.of(2026, 11, 10)
        val moved = Formatters.resolveDiaryTimeMillis(
            originalTimeMillis = originalCreatedAt,
            selectedDate = movedDate,
            zoneId = shanghai,
        )
        assertEquals(epochMs(2026, 11, 10, 14, 25, 36), moved)
    }

    @Test
    fun syncMerger_preservesCreatedAtOnTextEditPropagatesExplicitDateEditAndMatchesLegacySignature() {
        val child = Child(id = 1L, name = "小宝", gender = "boy", birthDay = LocalDate.of(2026, 7, 25).toEpochDay(), syncId = "c1", updatedAt = 100L)
        val origCreated = epochMs(2026, 11, 7, 10, 0, 0)
        val editedCreated = epochMs(2026, 11, 12, 10, 0, 0)

        // Case A: Remote edited text only (higher updatedAt, same createdAt) -> createdAt stays origCreated
        val localA = testPayload(
            children = listOf(child),
            diary = listOf(
                DiaryEntry(id = 1L, syncId = "d1", childId = 1L, time = origCreated, createdAt = origCreated, content = "初版", updatedAt = 1000L),
            ),
        )
        val remoteTextEdit = testPayload(
            children = listOf(child),
            diary = listOf(
                DiaryEntry(id = 9L, syncId = "d1", childId = 1L, time = origCreated, createdAt = origCreated, content = "改了文案", updatedAt = 5000L),
            ),
        )
        val mergedA = FamilySyncMerger.merge(localA, remoteTextEdit).merged.diary.single()
        assertEquals("改了文案", mergedA.content)
        assertEquals(origCreated, mergedA.createdAt)
        assertEquals(origCreated, mergedA.time)

        // Case B: Remote explicitly edited createdAt (higher updatedAt & createdAtUpdatedAt) -> new createdAt propagates and mirrors time
        val remoteDateEdit = testPayload(
            children = listOf(child),
            diary = listOf(
                DiaryEntry(
                    id = 9L,
                    syncId = "d1",
                    childId = 1L,
                    time = editedCreated,
                    createdAt = editedCreated,
                    createdAtUpdatedAt = 6000L,
                    content = "改了日期",
                    updatedAt = 6000L,
                ),
            ),
        )
        val mergedB = FamilySyncMerger.merge(localA, remoteDateEdit).merged.diary.single()
        assertEquals(editedCreated, mergedB.createdAt)
        assertEquals(editedCreated, mergedB.time)
        assertEquals(6000L, mergedB.createdAtUpdatedAt)
        assertNotEquals(
            FamilySyncMerger.semanticSignature(localA),
            FamilySyncMerger.semanticSignature(remoteDateEdit),
        )

        // Case C: Legacy remote payload (createdAt = 0L, time = origCreated) backfills createdAt and shares signature
        val legacyRemote = testPayload(
            children = listOf(child),
            diary = listOf(
                DiaryEntry(id = 9L, syncId = "d1", childId = 1L, time = origCreated, createdAt = 0L, content = "初版", updatedAt = 1000L),
            ),
        )
        assertEquals(
            FamilySyncMerger.semanticSignature(localA),
            FamilySyncMerger.semanticSignature(legacyRemote),
        )
        val mergedC = FamilySyncMerger.merge(legacyRemote, legacyRemote).merged.diary.single()
        assertEquals(origCreated, mergedC.createdAt)
        assertEquals(origCreated, mergedC.time)
        assertFalse(mergedC.createdAt <= 0L)
    }

    @Test
    fun repositorySavePreservesSyncedCreatedAtOnTextOnlyEditAndAdvancesTimestampOnExplicitDateEdit() {
        val staleEditorDate = epochMs(2026, 11, 7, 10, 0, 0)
        val syncedDbDate = epochMs(2026, 11, 12, 10, 0, 0)
        val userPickedDate = epochMs(2026, 11, 15, 10, 0, 0)

        // While editor stays open with stale Nov 7 snapshot, sync updates DB to Nov 12 (createdAtUpdatedAt=5000).
        // Saving a text-only edit (createdAtExplicitlyChanged = false) MUST keep DB's Nov 12 and 5000.
        val (keptCreatedAt, keptTs) = BabyRepository.resolveDiaryCreatedAtOnSave(
            isEdit = true,
            submittedCreatedAt = staleEditorDate,
            submittedTime = staleEditorDate,
            existingCreatedAt = syncedDbDate,
            existingCreatedAtUpdatedAt = 5000L,
            createdAtExplicitlyChanged = false,
            now = 9000L,
        )
        assertEquals(syncedDbDate, keptCreatedAt)
        assertEquals(5000L, keptTs)

        // Explicitly changing date in editor adopts new date and advances createdAtUpdatedAt monotonically.
        val (editedCreatedAt, editedTs) = BabyRepository.resolveDiaryCreatedAtOnSave(
            isEdit = true,
            submittedCreatedAt = userPickedDate,
            submittedTime = userPickedDate,
            existingCreatedAt = syncedDbDate,
            existingCreatedAtUpdatedAt = 9500L,
            createdAtExplicitlyChanged = true,
            now = 9000L,
        )
        assertEquals(userPickedDate, editedCreatedAt)
        assertEquals(9501L, editedTs)

        // Creating a new diary uses submitted date with createdAtUpdatedAt = 0L.
        val (newCreatedAt, newTs) = BabyRepository.resolveDiaryCreatedAtOnSave(
            isEdit = false,
            submittedCreatedAt = userPickedDate,
            submittedTime = userPickedDate,
            existingCreatedAt = null,
            existingCreatedAtUpdatedAt = 0L,
            createdAtExplicitlyChanged = false,
            now = 9000L,
        )
        assertEquals(userPickedDate, newCreatedAt)
        assertEquals(0L, newTs)

        // Text-only edit on an existing epoch/pre-1970 diary MUST preserve stored timestamp instead of moving to now.
        val (preservedZero, preservedZeroTs) = BabyRepository.resolveDiaryCreatedAtOnSave(
            isEdit = true,
            submittedCreatedAt = 0L,
            submittedTime = 0L,
            existingCreatedAt = 0L,
            existingCreatedAtUpdatedAt = 0L,
            createdAtExplicitlyChanged = false,
            now = 9000L,
        )
        assertEquals(0L, preservedZero)
        assertEquals(0L, preservedZeroTs)

        val (preservedNeg, _) = BabyRepository.resolveDiaryCreatedAtOnSave(
            isEdit = true,
            submittedCreatedAt = -86_400_000L,
            submittedTime = -86_400_000L,
            existingCreatedAt = -86_400_000L,
            existingCreatedAtUpdatedAt = 0L,
            createdAtExplicitlyChanged = false,
            now = 9000L,
        )
        assertEquals(-86_400_000L, preservedNeg)
    }

    @Test
    fun syncMerger_concurrentDateEditAndLaterTextOnlyEditPreservesBothCommutatively() {
        val child = Child(id = 1L, name = "小宝", gender = "boy", birthDay = LocalDate.of(2026, 7, 25).toEpochDay(), syncId = "c1", updatedAt = 100L)
        val origCreated = epochMs(2026, 11, 7, 10, 0, 0)
        val movedCreated = epochMs(2026, 11, 12, 10, 0, 0)

        val deviceADateEdit = testPayload(
            children = listOf(child),
            diary = listOf(
                DiaryEntry(
                    id = 1L,
                    syncId = "d1",
                    childId = 1L,
                    time = movedCreated,
                    createdAt = movedCreated,
                    createdAtUpdatedAt = 10_000L,
                    content = "旧正文",
                    updatedAt = 10_000L,
                ),
            ),
        )
        val deviceBTextEdit = testPayload(
            children = listOf(child),
            diary = listOf(
                DiaryEntry(
                    id = 2L,
                    syncId = "d1",
                    childId = 1L,
                    time = origCreated,
                    createdAt = origCreated,
                    createdAtUpdatedAt = 0L,
                    content = "较晚修改的新正文",
                    updatedAt = 11_000L,
                ),
            ),
        )

        val mergedAB = FamilySyncMerger.merge(deviceADateEdit, deviceBTextEdit).merged.diary.single()
        val mergedBA = FamilySyncMerger.merge(deviceBTextEdit, deviceADateEdit).merged.diary.single()

        for (merged in listOf(mergedAB, mergedBA)) {
            assertEquals("较晚修改的新正文", merged.content)
            assertEquals(movedCreated, merged.createdAt)
            assertEquals(movedCreated, merged.time)
            assertEquals(10_000L, merged.createdAtUpdatedAt)
        }
    }

    @Test
    fun syncMerger_createdAtFormsAssociativeCommutativeSemilatticeAcrossMixedVersions() {
        val child = Child(id = 1L, name = "小宝", gender = "boy", birthDay = LocalDate.of(2026, 7, 25).toEpochDay(), syncId = "c1", updatedAt = 100L)
        val origDate = epochMs(2026, 11, 7, 10, 0, 0)
        val v528Date = epochMs(2026, 11, 12, 10, 0, 0)
        val v527Date = epochMs(2026, 11, 15, 10, 0, 0)

        // 1. v5.27 text-only edit (higher updatedAt, still carrying origDate) MUST NOT revert v5.28 explicit date edit.
        val v528DateEdit = testPayload(
            children = listOf(child),
            diary = listOf(
                DiaryEntry(
                    id = 1L,
                    syncId = "d1",
                    childId = 1L,
                    time = v528Date,
                    createdAt = v528Date,
                    createdAtUpdatedAt = 10_000L,
                    content = "旧正文",
                    updatedAt = 10_000L,
                ),
            ),
        )
        val v527TextEdit = testPayload(
            children = listOf(child),
            diary = listOf(
                DiaryEntry(
                    id = 2L,
                    syncId = "d1",
                    childId = 1L,
                    time = origDate,
                    createdAt = 0L,
                    createdAtUpdatedAt = 0L,
                    content = "旧版端较晚修改的正文",
                    updatedAt = 20_000L,
                ),
            ),
        )
        val v527StaleSnapshot = testPayload(
            children = listOf(child),
            diary = listOf(
                DiaryEntry(
                    id = 3L,
                    syncId = "d1",
                    childId = 1L,
                    time = v527Date,
                    createdAt = 0L,
                    createdAtUpdatedAt = 0L,
                    content = "旧快照",
                    updatedAt = 15_000L,
                ),
            ),
        )

        // Verify commutativity AND 3-way WebDAV associativity across ALL merge orderings:
        // merge(merge(A, B), C) == merge(A, merge(B, C)) == merge(merge(B, C), A)
        val order1 = FamilySyncMerger.merge(
            FamilySyncMerger.merge(v528DateEdit, v527TextEdit).merged,
            v527StaleSnapshot,
        ).merged.diary.single()
        val order2 = FamilySyncMerger.merge(
            v528DateEdit,
            FamilySyncMerger.merge(v527TextEdit, v527StaleSnapshot).merged,
        ).merged.diary.single()
        val order3 = FamilySyncMerger.merge(
            FamilySyncMerger.merge(v527TextEdit, v527StaleSnapshot).merged,
            v528DateEdit,
        ).merged.diary.single()

        for (merged in listOf(order1, order2, order3)) {
            assertEquals("旧版端较晚修改的正文", merged.content)
            assertEquals(v528Date, merged.createdAt)
            assertEquals(v528Date, merged.time)
            assertEquals(10_000L, merged.createdAtUpdatedAt)
        }

        // 2. When no v5.28 explicit date edit exists (createdAtUpdatedAt == 0), a newer v5.27 date edit wins cleanly
        //    and does NOT stamp a spurious createdAtUpdatedAt.
        val v528Unedited = testPayload(
            children = listOf(child),
            diary = listOf(
                DiaryEntry(
                    id = 1L,
                    syncId = "d1",
                    childId = 1L,
                    time = origDate,
                    createdAt = origDate,
                    createdAtUpdatedAt = 0L,
                    content = "初版",
                    updatedAt = 10_000L,
                ),
            ),
        )
        val v527DateEdit = testPayload(
            children = listOf(child),
            diary = listOf(
                DiaryEntry(
                    id = 2L,
                    syncId = "d1",
                    childId = 1L,
                    time = v527Date,
                    createdAt = 0L,
                    createdAtUpdatedAt = 0L,
                    content = "旧版改日期",
                    updatedAt = 20_000L,
                ),
            ),
        )
        val mergedLegacyWins = FamilySyncMerger.merge(v528Unedited, v527DateEdit).merged.diary.single()
        val mergedLegacyWinsRev = FamilySyncMerger.merge(v527DateEdit, v528Unedited).merged.diary.single()
        for (merged in listOf(mergedLegacyWins, mergedLegacyWinsRev)) {
            assertEquals(v527Date, merged.createdAt)
            assertEquals(v527Date, merged.time)
            assertEquals(0L, merged.createdAtUpdatedAt)
        }

        // 3. Explicit date edit triggers required per-device WebDAV head write even without other v5.1 family data.
        assertTrue(v528DateEdit.hasV51FamilyData())
        assertFalse(v528Unedited.hasV51FamilyData())

        // 4. Negative clocks from malformed payloads normalize to 0L and stay associative/commutative.
        val negA = testPayload(
            children = listOf(child),
            diary = listOf(
                DiaryEntry(id = 1L, syncId = "d1", childId = 1L, time = origDate, createdAt = origDate, createdAtUpdatedAt = -5L, updatedAt = 100L),
            ),
        )
        val negB = testPayload(
            children = listOf(child),
            diary = listOf(
                DiaryEntry(id = 2L, syncId = "d1", childId = 1L, time = v527Date, createdAt = v527Date, createdAtUpdatedAt = -5L, updatedAt = 200L),
            ),
        )
        val negMergedAB = FamilySyncMerger.merge(negA, negB).merged.diary.single()
        val negMergedBA = FamilySyncMerger.merge(negB, negA).merged.diary.single()
        for (merged in listOf(negMergedAB, negMergedBA)) {
            assertEquals(v527Date, merged.createdAt)
            assertEquals(0L, merged.createdAtUpdatedAt)
        }
        val singleNeg = FamilySyncMerger.merge(negA, testPayload(listOf(child), emptyList())).merged.diary.single()
        assertEquals(0L, singleNeg.createdAtUpdatedAt)
    }
}
