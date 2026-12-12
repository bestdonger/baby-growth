package com.family.babygrowth.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.family.babygrowth.data.IllnessDetails
import com.family.babygrowth.data.SolidDetails
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable

// 约定：日期字段 *Day = LocalDate.toEpochDay()；时间字段 = epoch 毫秒。
// syncId + updatedAt + SyncTombstone 用于多家人手机之间的无冲突双向合并同步。

@OptIn(ExperimentalSerializationApi::class)
@Serializable
@Entity(tableName = "child")
data class Child(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val gender: String, // "M" / "F"
    val birthDay: Long,
    val avatarPath: String? = null,
    val syncId: String = "",
    val updatedAt: Long = 0L,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val avatarUpdatedAt: Long? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    @ColumnInfo(defaultValue = "0") val avatarTimeEstimated: Boolean = false,
) {
    fun avatarTime(): Long = avatarUpdatedAt ?: if (avatarPath == null) -1L else updatedAt
}

@Serializable
@Entity(
    tableName = "growth",
    foreignKeys = [ForeignKey(Child::class, ["id"], ["childId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["childId", "day", "id"])],
)
data class GrowthRecord(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val childId: Long,
    val day: Long,
    val heightCm: Double? = null,
    val weightKg: Double? = null,
    val headCm: Double? = null,
    val note: String = "",
    val syncId: String = "",
    val updatedAt: Long = 0L,
)

@Serializable
@Entity(
    tableName = "vaccination",
    foreignKeys = [ForeignKey(Child::class, ["id"], ["childId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["childId", "doseKey"], unique = true)],
)
data class VaccinationRecord(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val childId: Long,
    val doseKey: String, // 如 "DTaP#3"
    val status: String = PLANNED, // PLANNED（仅改期）/ DONE / SKIPPED
    val doneDay: Long? = null,
    val plannedDay: Long? = null, // 手动改期，覆盖自动计算
    val location: String = "",
    val batchNo: String = "",
    val note: String = "",
    val syncId: String = "",
    val updatedAt: Long = 0L,
) {
    companion object {
        const val PLANNED = "PLANNED"
        const val DONE = "DONE"
        const val SKIPPED = "SKIPPED"
    }
}

@Serializable
@Entity(
    tableName = "vaccine_option",
    primaryKeys = ["childId", "optionKey"],
    foreignKeys = [ForeignKey(Child::class, ["id"], ["childId"], onDelete = ForeignKey.CASCADE)],
)
data class ChildVaccineOption(
    val childId: Long,
    val optionKey: String,
    val updatedAt: Long = 0L,
)

@Serializable
@Entity(
    tableName = "diary",
    foreignKeys = [ForeignKey(Child::class, ["id"], ["childId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["childId", "createdAt", "syncId", "id"])],
)
data class DiaryEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val childId: Long,
    val time: Long,
    val createdAt: Long = 0L,
    val createdAtUpdatedAt: Long = 0L,
    val title: String = "",
    val content: String = "",
    val milestone: String? = null,
    val syncId: String = "",
    val updatedAt: Long = 0L,
    val authorMemberSyncId: String? = null,
    val authorLabelSnapshot: String = "",
    val authorUpdatedAt: Long = 0L,
) {
    /**
     * 有效创建时间（排序与展示的唯一时间源）：
     * 允许用户主动在编辑页改日期，但任何编辑/同步/评论绝不自动修改；兼容旧数据 createdAt=0 时回退至 time。
     * updatedAt 保留仅供云同步 LWW 冲突裁决，绝不参与排序与展示。
     */
    fun effectiveCreatedAt(): Long = if (createdAt > 0L) createdAt else time
}

@Serializable
@Entity(
    tableName = "care_log",
    foreignKeys = [ForeignKey(Child::class, ["id"], ["childId"], onDelete = ForeignKey.CASCADE)],
    indices = [
        Index(value = ["childId", "start", "id"]),
        Index(value = ["childId", "kind", "start", "id"]),
        Index("start"),
    ],
)
data class CareLog(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val childId: Long,
    val kind: String, // 见 CareKind
    val start: Long,
    val end: Long? = null, // 睡眠计时进行中为 null
    val amountMl: Int? = null,
    val side: String? = null, // 母乳：L / R
    val diaper: String? = null, // WET / DIRTY / BOTH
    val note: String = "",
    val syncId: String = "",
    val updatedAt: Long = 0L,
    val solidDetails: SolidDetails? = null,
)

@Serializable
@Entity(
    tableName = "medical",
    foreignKeys = [ForeignKey(Child::class, ["id"], ["childId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["childId", "day", "id"])],
)
data class MedicalRecord(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val childId: Long,
    val day: Long,
    val kind: String = CHECKUP, // CHECKUP / VISIT / ILLNESS
    val hospital: String = "",
    val title: String = "",
    val note: String = "",
    val syncId: String = "",
    val updatedAt: Long = 0L,
    val illnessDetails: IllnessDetails? = null,
    val linkedGrowthSyncId: String? = null,
    val recordedBySyncId: String? = null,
    val recordedBySnapshot: String = "",
    val recordedByUpdatedAt: Long = 0L,
) {
    companion object {
        const val CHECKUP = "CHECKUP"
        const val VISIT = "VISIT"
        const val ILLNESS = "ILLNESS"
    }
}

/** 20 颗乳牙萌出记录（天然唯一键：childId + toothKey，toothKey 采用标准 FDI 编号 51..85） */
@Serializable
@Entity(
    tableName = "tooth_record",
    foreignKeys = [ForeignKey(Child::class, ["id"], ["childId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["childId", "toothKey"], unique = true)],
)
data class ToothRecord(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val childId: Long,
    val toothKey: String,
    val eruptedDay: Long,
    val note: String = "",
    val syncId: String = "",
    val updatedAt: Long = 0L,
)

@OptIn(ExperimentalSerializationApi::class)
@Serializable
@Entity(tableName = "photo", indices = [Index(value = ["ownerType", "ownerId"])])
data class Photo(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ownerType: String, // DIARY / MEDICAL / VACCINE
    val ownerId: Long,
    val path: String, // 相对 filesDir，如 "photos/xxx.jpg"
    val sort: Int = 0,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val capturedAt: Long? = null,
    @ColumnInfo(defaultValue = "0")
    @EncodeDefault(EncodeDefault.Mode.NEVER) val captureSource: Int = 0, // 0 未知，1 系统相册，2 原始媒体
) {
    companion object {
        const val DIARY = "DIARY"
        const val MEDICAL = "MEDICAL"
        const val VACCINE = "VACCINE"
    }
}

/** 儿保待问医生问题（跨手机云同步，按 syncId 合并，createdAt 保持勾选前后顺序稳定） */
@Serializable
@Entity(
    tableName = "checkup_question",
    foreignKeys = [ForeignKey(Child::class, ["id"], ["childId"], onDelete = ForeignKey.CASCADE)],
    indices = [
        Index("childId"),
        Index(value = ["syncId"], unique = true),
    ],
)
data class CheckupQuestionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val childId: Long,
    val syncId: String,
    val text: String,
    val checked: Boolean = false,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val askedBySyncId: String? = null,
    val askedBySnapshot: String = "",
    val askedByUpdatedAt: Long = 0L,
)

/** 日记高清短视频附件（通过 diarySyncId 独立关联与合并，避免旧版 v4.9 同步覆盖日记时误删视频） */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
@Entity(
    tableName = "diary_video",
    foreignKeys = [ForeignKey(Child::class, ["id"], ["childId"], onDelete = ForeignKey.CASCADE)],
    indices = [
        Index("childId"),
        Index(value = ["diarySyncId", "sort", "id"]),
        Index(value = ["syncId"], unique = true),
    ],
)
data class DiaryVideo(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val childId: Long,
    val diarySyncId: String,
    val syncId: String,
    val videoPath: String, // 相对 filesDir，如 "videos/<uuid>.mp4"
    val posterPath: String = "", // 相对 filesDir，如 "videos/<uuid>_poster.jpg"
    val durationMs: Long = 0L,
    val sizeBytes: Long = 0L,
    val sha256: String = "",
    val mimeType: String = "video/mp4",
    val sort: Int = 0,
    val updatedAt: Long = 0L,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val capturedAt: Long? = null,
    @ColumnInfo(defaultValue = "0")
    @EncodeDefault(EncodeDefault.Mode.NEVER) val captureSource: Int = 0, // 0 未知，1 系统相册，2 原始媒体
)

/** 家庭成员档案（全家庭多宝共享，核心角色采用确定性 syncId 防跨机重复；自定义头像存放在独立 avatars/ 目录防旧端 GC） */
@Serializable
@Entity(tableName = "family_member")
data class FamilyMember(
    @PrimaryKey val syncId: String,
    val roleCode: String,
    val displayName: String,
    val avatarPath: String? = null, // 相对 filesDir，如 "avatars/<uuid>.jpg"
    val avatarUpdatedAt: Long = 0L, // 独立追踪头像上传时间，与改名/停用 updatedAt 彻底解耦
    val avatarClearedAt: Long = 0L, // 显式重置回内置头像的时间戳，防同步旧照片复活
    val archived: Boolean = false,
    val sort: Int = 0,
    val updatedAt: Long = 0L,
)

/** 日记家庭评论（按 diarySyncId 独立关联与合并，单层回复，删除写入 DIARY_COMMENT 墓碑） */
@Serializable
@Entity(
    tableName = "diary_comment",
    foreignKeys = [ForeignKey(Child::class, ["id"], ["childId"], onDelete = ForeignKey.CASCADE)],
    indices = [
        Index("childId"),
        Index(value = ["childId", "diarySyncId", "createdAt", "id"]),
        Index(value = ["syncId"], unique = true),
    ],
)
data class DiaryComment(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val childId: Long,
    val diarySyncId: String,
    val syncId: String,
    val authorMemberSyncId: String? = null,
    val authorLabelSnapshot: String = "",
    val body: String,
    val replyToSyncId: String? = null,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
)

/** 软删除墓碑表：保证某位家人删除的记录同步到其他家人手机时不会“复活” */
@Serializable
@Entity(tableName = "sync_tombstone", primaryKeys = ["entityType", "syncKey"])
data class SyncTombstone(
    val entityType: String,
    val syncKey: String,
    val deletedAt: Long,
) {
    companion object {
        const val CHILD = "CHILD"
        const val GROWTH = "GROWTH"
        const val VACCINATION = "VACCINATION"
        const val OPTION = "OPTION"
        const val DIARY = "DIARY"
        const val CARE = "CARE"
        const val MEDICAL = "MEDICAL"
        const val TOOTH = "TOOTH"
        const val CHECKUP_QUESTION = "CHECKUP_QUESTION"
        const val DIARY_VIDEO = "DIARY_VIDEO"
        const val FAMILY_MEMBER = "FAMILY_MEMBER"
        const val DIARY_COMMENT = "DIARY_COMMENT"
    }
}
