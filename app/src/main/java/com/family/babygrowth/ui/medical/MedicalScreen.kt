package com.family.babygrowth.ui.medical

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.repeatOnLifecycle
import com.family.babygrowth.data.CheckupGrowthLinkMode
import com.family.babygrowth.data.db.GrowthRecord
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.family.babygrowth.AppContainer
import com.family.babygrowth.data.BabyRepository
import com.family.babygrowth.data.FamilyRole
import com.family.babygrowth.data.Formatters
import com.family.babygrowth.data.IllnessHelper
import com.family.babygrowth.data.IllnessPreset
import com.family.babygrowth.data.MeasureSite
import com.family.babygrowth.data.PhotoStore
import com.family.babygrowth.data.db.Child
import com.family.babygrowth.data.db.MedicalRecord
import com.family.babygrowth.data.db.Photo
import com.family.babygrowth.ui.components.DatePickerField
import com.family.babygrowth.ui.components.EmptyPlaceholder
import com.family.babygrowth.ui.components.FullscreenPhotoDialog
import com.family.babygrowth.ui.components.KeepsakePrimaryFab
import com.family.babygrowth.ui.components.KeepsakeSurfaceCard
import com.family.babygrowth.ui.components.PhotoStrip
import com.family.babygrowth.ui.components.StatusBadge
import com.family.babygrowth.ui.diary.PhotoLibraryPermissionHelper
import com.family.babygrowth.ui.diary.SlideSelectPhotoSheet
import com.family.babygrowth.ui.theme.AppTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MedicalScreen(
    container: AppContainer,
    child: Child,
    onBack: () -> Unit = {},
    onOpenCheckupSummary: () -> Unit = {},
    initialFilterIllness: Boolean = false,
    initialOpenIllnessEditor: Boolean = false,
    onInitialRequestConsumed: () -> Unit = {},
    embeddedInHub: Boolean = false,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val records by remember(child.id) { container.repo.medicalWithPhotos(child.id) }.collectAsState(initial = emptyList())
    val growthRecords by remember(child.id) { container.repo.growth(child.id) }.collectAsState(initial = emptyList())
    val familyMembers by container.repo.familyMembers.collectAsState(initial = emptyList())
    val membersBySyncId = remember(familyMembers) { familyMembers.associateBy { it.syncId } }

    var filterKind by rememberSaveable(child.id) { mutableStateOf<String?>(null) }
    var rangeHours by rememberSaveable(child.id) { mutableIntStateOf(72) }
    var editing by remember(child.id) { mutableStateOf<Pair<MedicalRecord, List<Photo>>?>(null) }
    var showEditor by remember(child.id) { mutableStateOf(false) }

    var editingIllness by remember(child.id) { mutableStateOf<MedicalRecord?>(null) }
    var showIllnessEditor by remember(child.id) { mutableStateOf(false) }
    var illnessEditorFocusMed by remember(child.id) { mutableStateOf(false) }
    var isSavingIllness by remember { mutableStateOf(false) }
    var illnessSaveError by remember { mutableStateOf<String?>(null) }

    var previewPhoto by remember { mutableStateOf<String?>(null) }
    var deletingRecord by remember(child.id) { mutableStateOf<Pair<MedicalRecord, List<Photo>>?>(null) }
    var previewDoctorSummary by remember(child.id) { mutableStateOf<String?>(null) }

    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            while (true) {
                nowMillis = System.currentTimeMillis()
                delay(30_000L)
            }
        }
    }

    LaunchedEffect(initialFilterIllness, initialOpenIllnessEditor) {
        if (initialFilterIllness || initialOpenIllnessEditor) {
            filterKind = MedicalRecord.ILLNESS
            if (initialOpenIllnessEditor) {
                editingIllness = null
                illnessEditorFocusMed = false
                illnessSaveError = null
                showIllnessEditor = true
            }
            onInitialRequestConsumed()
        }
    }

    val allMedicalRecords = remember(records) { records.map { it.first } }
    val hasActiveIllness = remember(allMedicalRecords, nowMillis) {
        IllnessHelper.activeHandoverSummary(allMedicalRecords, nowMillis) != null
    }
    val latestWeightKg = remember(growthRecords) { growthRecords.firstOrNull { it.weightKg != null }?.weightKg }
    val latestMedHint = remember(allMedicalRecords, membersBySyncId, nowMillis) {
        val cutoff = nowMillis - 24L * 3_600_000L
        val latestMedRec = allMedicalRecords
            .filter { rec ->
                val d = rec.illnessDetails
                d != null && !d.medName.isNullOrBlank() && IllnessHelper.effectiveEventTime(rec) in cutoff..nowMillis
            }
            .maxByOrNull { IllnessHelper.effectiveEventTime(it) }
        latestMedRec?.let { rec ->
            val d = rec.illnessDetails!!
            val timeStr = Formatters.time(IllnessHelper.effectiveEventTime(rec))
            val dosePart = d.medDose?.takeIf { it.isNotBlank() }?.let { " $it" } ?: ""
            val recLabel = if (d.hasMedAttribution) {
                FamilyRole.resolveDisplayName(
                    member = d.medRecordedBySyncId?.let(membersBySyncId::get),
                    snapshotLabel = d.medRecordedBySnapshot,
                )
            } else if (d.tempC == null) {
                FamilyRole.resolveDisplayName(
                    member = (rec.recordedBySyncId ?: d.recordedBySyncId)?.let(membersBySyncId::get),
                    snapshotLabel = rec.recordedBySnapshot.ifBlank { d.recordedBySnapshot },
                )
            } else ""
            val whoPart = if (recLabel.isNotBlank()) "（${recLabel}记）" else ""
            "最近给药：$timeStr ${d.medName}$dosePart$whoPart"
        }
    }

    val filtered = remember(records, filterKind) {
        val list = when (filterKind) {
            null -> records
            MedicalRecord.ILLNESS -> records.filter { IllnessHelper.isIllnessRecord(it.first) }
            else -> records.filter { it.first.kind == filterKind }
        }
        list.sortedWith(
            compareByDescending<Pair<MedicalRecord, List<Photo>>> { IllnessHelper.effectiveEventTime(it.first) }
                .thenByDescending { it.first.id }
        )
    }

    val cardBorder = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
    val chipBorder = FilterChipDefaults.filterChipBorder(
        enabled = true,
        selected = false,
        borderColor = MaterialTheme.colorScheme.outline,
        selectedBorderColor = MaterialTheme.colorScheme.primary,
    )

    fun openDoctorSummaryPreview() {
        previewDoctorSummary = IllnessHelper.buildDoctorVisitSummary(
            child = child,
            latestWeightKg = latestWeightKg,
            records = allMedicalRecords,
            nowMillis = System.currentTimeMillis(),
            rangeHours = rangeHours,
        )
    }

    val dockPadding = com.family.babygrowth.ui.components.LocalFloatingDockPadding.current

    Scaffold(
        containerColor = if (embeddedInHub) Color.Transparent else MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState, modifier = Modifier.padding(bottom = dockPadding)) },
        contentWindowInsets = if (embeddedInHub) {
            androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0)
        } else {
            androidx.compose.material3.ScaffoldDefaults.contentWindowInsets
        },
        topBar = {
            if (!embeddedInHub) {
                TopAppBar(
                    title = {
                        Text(
                            text = "健康与就医",
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                        }
                    },
                    actions = {
                        TextButton(onClick = onOpenCheckupSummary) {
                            Text("体检总览", fontWeight = FontWeight.SemiBold)
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                )
            }
        },
        floatingActionButton = {
            KeepsakePrimaryFab(
                onClick = {
                    if (filterKind == MedicalRecord.ILLNESS) {
                        editingIllness = null
                        illnessEditorFocusMed = false
                        illnessSaveError = null
                        showIllnessEditor = true
                    } else {
                        editing = null
                        showEditor = true
                    }
                },
                contentDescription = if (filterKind == MedicalRecord.ILLNESS) "新增病程记录" else "新增体检或就医记录",
                modifier = Modifier.padding(bottom = dockPadding),
            )
        },
    ) { innerPadding ->
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 88.dp + dockPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize().padding(innerPadding),
        ) {
            item(key = "filter") {
                val filterOptions = listOf(
                    null to "全部",
                    MedicalRecord.ILLNESS to "病程",
                    MedicalRecord.CHECKUP to "儿保体检",
                    MedicalRecord.VISIT to "就医记录",
                )
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    items(filterOptions, key = { it.second }) { (kindVal, label) ->
                        val selected = filterKind == kindVal
                        FilterChip(
                            selected = selected,
                            onClick = { filterKind = kindVal },
                            border = chipBorder,
                            leadingIcon = null,
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            ),
                            label = {
                                Text(
                                    text = label,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                )
                            },
                        )
                    }
                }
            }

            if (filterKind == MedicalRecord.ILLNESS || (filterKind == null && hasActiveIllness)) {
                item(key = "illness_curve") {
                    TemperatureCurveCard(
                        records = allMedicalRecords,
                        nowMillis = nowMillis,
                        rangeHours = rangeHours,
                        onRangeHoursChange = { rangeHours = it },
                        onQuickAddTemp = {
                            editingIllness = null
                            illnessEditorFocusMed = false
                            illnessSaveError = null
                            showIllnessEditor = true
                        },
                        onQuickAddMed = {
                            editingIllness = null
                            illnessEditorFocusMed = true
                            illnessSaveError = null
                            showIllnessEditor = true
                        },
                        onCopySummary = ::openDoctorSummaryPreview,
                    )
                }
            }

            if (filtered.isEmpty()) {
                item(key = "empty") {
                    EmptyPlaceholder(
                        title = if (filterKind == MedicalRecord.ILLNESS) "暂无发烧或病程记录" else "还没有体检或就医记录",
                        subtitle = if (filterKind == MedicalRecord.ILLNESS) {
                            "发烧生病时可在此记录每次体温、症状与实际给药时间，并一键复制就诊摘要发给医生。"
                        } else {
                            "可以拍照保存化验单、体检报告和医生医嘱，或切换到「发烧 / 病程」追踪体温与给药。"
                        },
                    )
                }
            } else {
                items(filtered, key = { it.first.id }) { (rec, photos) ->
                    val sem = AppTheme.colors
                    val illness = rec.illnessDetails
                    val isIllness = IllnessHelper.isIllnessRecord(rec)
                    val isCheckup = rec.kind == MedicalRecord.CHECKUP
                    val recAccentWash = when {
                        isIllness && (illness?.tempC ?: 0.0) >= IllnessPreset.HIGH_FEVER_REF_C -> sem.statusOverdueBg
                        isIllness && (illness?.tempC ?: 0.0) >= IllnessPreset.FEVER_THRESHOLD_C -> sem.statusSoonBg
                        else -> null
                    }
                    KeepsakeSurfaceCard(
                        onClick = {
                            if (isIllness) {
                                editingIllness = rec
                                illnessEditorFocusMed = illness?.tempC == null && !illness?.medName.isNullOrBlank()
                                illnessSaveError = null
                                showIllnessEditor = true
                            } else {
                                editing = rec to photos
                                showEditor = true
                            }
                        },
                        shape = RoundedCornerShape(18.dp),
                        accentWash = recAccentWash,
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                    itemVerticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    when {
                                        isIllness -> {
                                            val temp = illness?.tempC
                                            val (fg, bg) = when {
                                                temp != null && temp >= IllnessPreset.HIGH_FEVER_REF_C -> sem.statusOverdue to sem.statusOverdueBg
                                                temp != null && temp >= IllnessPreset.FEVER_THRESHOLD_C -> sem.statusSoon to sem.statusSoonBg
                                                else -> sem.brandText to sem.brandContainer
                                            }
                                            StatusBadge(text = "病程", fg = fg, bg = bg)
                                            val timeText = if (illness != null && illness.eventTime > 0L) {
                                                Formatters.dateTime(illness.eventTime)
                                            } else {
                                                Formatters.date(rec.day)
                                            }
                                            Text(timeText, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                        }
                                        isCheckup -> {
                                            StatusBadge(text = "儿保体检", fg = sem.statusDone, bg = sem.statusDoneBg)
                                            Text(Formatters.date(rec.day), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                        }
                                        else -> {
                                            StatusBadge(text = "就医", fg = sem.statusSoon, bg = sem.statusSoonBg)
                                            Text(Formatters.date(rec.day), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                    val recorderLabel = FamilyRole.resolveDisplayName(
                                        member = (rec.recordedBySyncId ?: illness?.recordedBySyncId)?.let(membersBySyncId::get),
                                        snapshotLabel = rec.recordedBySnapshot.ifBlank { illness?.recordedBySnapshot.orEmpty() },
                                    )
                                    if (recorderLabel.isNotBlank()) {
                                        Text(
                                            text = "· ${recorderLabel}记",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                IconButton(onClick = { deletingRecord = rec to photos }) {
                                    Icon(Icons.Default.Delete, contentDescription = "删除", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }

                            if (isIllness && illness != null) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    illness.tempC?.let { t ->
                                        val site = MeasureSite.label(illness.measureSite)
                                        val tLabel = "${"%.1f".format(t)}℃${if (site.isNotEmpty()) " · $site" else ""}"
                                        val (fg, bg) = when {
                                            t >= IllnessPreset.HIGH_FEVER_REF_C -> sem.statusOverdue to sem.statusOverdueBg
                                            t >= IllnessPreset.FEVER_THRESHOLD_C -> sem.statusSoon to sem.statusSoonBg
                                            else -> sem.statusDone to sem.statusDoneBg
                                        }
                                        StatusBadge(text = tLabel, fg = fg, bg = bg)
                                    }
                                    illness.medName?.takeIf { it.isNotBlank() }?.let { mName ->
                                        val mLabel = if (!illness.medDose.isNullOrBlank()) "$mName ${illness.medDose}" else mName
                                        StatusBadge(text = "用药：$mLabel", fg = sem.brandText, bg = sem.brandContainer)
                                    }
                                    illness.symptoms.forEach { sym ->
                                        StatusBadge(text = sym, fg = sem.statusUpcoming, bg = sem.statusUpcomingBg)
                                    }
                                }
                            } else if (rec.title.isNotBlank()) {
                                Text(rec.title, style = MaterialTheme.typography.titleMedium)
                            }

                            if (rec.hospital.isNotBlank()) {
                                Text("医院：${rec.hospital}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            val linkedGrowth = if (rec.kind == MedicalRecord.CHECKUP && !rec.linkedGrowthSyncId.isNullOrBlank()) {
                                growthRecords.firstOrNull { it.syncId == rec.linkedGrowthSyncId }
                            } else {
                                null
                            }
                            if (linkedGrowth != null) {
                                val parts = buildList {
                                    linkedGrowth.weightKg?.let { add("体重 ${"%.2f".format(java.util.Locale.US, it).trimEnd('0').trimEnd('.')}kg") }
                                    linkedGrowth.heightCm?.let { add("身长 ${"%.1f".format(java.util.Locale.US, it).trimEnd('0').trimEnd('.')}cm") }
                                    linkedGrowth.headCm?.let { add("头围 ${"%.1f".format(java.util.Locale.US, it).trimEnd('0').trimEnd('.')}cm") }
                                }
                                if (parts.isNotEmpty()) {
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text(
                                            text = "已同步生长曲线：${parts.joinToString(" · ")}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        )
                                    }
                                }
                            }
                            if (rec.note.isNotBlank()) {
                                Text(rec.note, style = MaterialTheme.typography.bodyMedium)
                            }
                            if (photos.isNotEmpty()) {
                                PhotoStrip(
                                    paths = photos.map { it.path },
                                    photoStore = container.photoStore,
                                    onPhotoClick = { previewPhoto = it },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    deletingRecord?.let { (rec, photos) ->
        val kindLabel = when {
            IllnessHelper.isIllnessRecord(rec) -> "病程/体温用药记录"
            rec.kind == MedicalRecord.CHECKUP -> "儿保体检记录"
            else -> "就医记录"
        }
        val photoHint = if (photos.isNotEmpty()) "及其关联的 ${photos.size} 张照片" else ""
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { deletingRecord = null },
            title = { Text("删除这条$kindLabel？") },
            text = { Text("将删除 ${Formatters.date(rec.day)} 的$kindLabel$photoHint，删除后无法恢复（如已开启家庭云同步将一并同步）。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        val id = rec.id
                        deletingRecord = null
                        scope.launch { container.repo.deleteMedical(id) }
                    },
                    colors = androidx.compose.material3.ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) { Text("确认删除") }
            },
            dismissButton = {
                TextButton(onClick = { deletingRecord = null }) { Text("取消") }
            },
        )
    }

    if (showIllnessEditor) {
        IllnessEventEditorSheet(
            childId = child.id,
            initial = editingIllness,
            initialFocusMed = illnessEditorFocusMed,
            latestMedHint = latestMedHint,
            isSaving = isSavingIllness,
            saveErrorText = illnessSaveError,
            onDismiss = { showIllnessEditor = false },
            onSave = { rec, expSyncId, expUpdatedAt, expRevisedAt ->
                if (isSavingIllness) return@IllnessEventEditorSheet
                scope.launch {
                    isSavingIllness = true
                    illnessSaveError = null
                    val code = try {
                        container.repo.saveIllnessMedical(
                            record = rec,
                            expectedSyncId = expSyncId,
                            expectedUpdatedAt = expUpdatedAt,
                            expectedRevisedAt = expRevisedAt,
                        )
                    } catch (e: CancellationException) {
                        isSavingIllness = false
                        throw e
                    } catch (t: Throwable) {
                        isSavingIllness = false
                        illnessSaveError = "保存失败，请重试：${t.message ?: "未知错误"}"
                        return@launch
                    }
                    isSavingIllness = false
                    when (code) {
                        BabyRepository.SAVE_OK -> {
                            showIllnessEditor = false
                            editingIllness = null
                        }
                        BabyRepository.SAVE_CONFLICT -> {
                            illnessSaveError = "该记录刚被家人同步更新，请先关闭后重新打开查看最新内容再修改"
                        }
                        BabyRepository.SAVE_FUTURE_TIME -> {
                            illnessSaveError = "记录时间不能晚于当前时间，请调整后再保存"
                        }
                        else -> {
                            showIllnessEditor = false
                            editingIllness = null
                            snackbarHostState.showSnackbar("该记录已被同步删除")
                        }
                    }
                }
            },
        )
    }

    if (showEditor) {
        MedicalEditorSheet(
            childId = child.id,
            initial = editing,
            existingGrowthRecords = growthRecords,
            photoStore = container.photoStore,
            onCleanupDraftPhotos = container.repo::scheduleCleanupUnreferencedPhotos,
            onDismiss = { showEditor = false },
            onSave = { rec, paths, w, h, hc, mode ->
                container.repo.saveCheckupWithGrowth(
                    rec, paths, w, h, hc, mode,
                    originalPhotoPaths = editing?.second?.map { it.path },
                )
            },
            onSavedSuccess = { showEditor = false },
        )
    }

    previewDoctorSummary?.let { frozenText ->
        SummaryPreviewSheet(
            title = "近 ${rangeHours} 小时就诊摘要预览",
            subtitle = "核对内容后可一键复制或转发给家人/医生",
            summaryText = frozenText,
            clipLabel = "${child.name}儿科就诊摘要",
            onDismiss = { previewDoctorSummary = null },
            onCopied = {
                scope.launch {
                    snackbarHostState.currentSnackbarData?.dismiss()
                    snackbarHostState.showSnackbar("已复制近 ${rangeHours} 小时就诊摘要")
                }
            },
        )
    }

    previewPhoto?.let {
        FullscreenPhotoDialog(path = it, photoStore = container.photoStore, onDismiss = { previewPhoto = null })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MedicalEditorSheet(
    childId: Long,
    initial: Pair<MedicalRecord, List<Photo>>?,
    existingGrowthRecords: List<GrowthRecord>,
    photoStore: PhotoStore,
    onCleanupDraftPhotos: (Collection<String>) -> Unit,
    onDismiss: () -> Unit,
    onSave: suspend (MedicalRecord, List<String>, Double?, Double?, Double?, CheckupGrowthLinkMode) -> Boolean,
    onSavedSuccess: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var kind by remember(initial) {
        mutableStateOf(
            initial?.first?.kind?.takeIf { it == MedicalRecord.CHECKUP || it == MedicalRecord.VISIT }
                ?: MedicalRecord.CHECKUP
        )
    }
    var date by remember(initial) { mutableStateOf(initial?.first?.day?.let(LocalDate::ofEpochDay) ?: LocalDate.now()) }
    var hospital by remember(initial) { mutableStateOf(initial?.first?.hospital ?: "") }
    var title by remember(initial) { mutableStateOf(initial?.first?.title ?: "") }
    var note by remember(initial) { mutableStateOf(initial?.first?.note ?: "") }
    val initialLinkedGrowth = remember(initial) {
        val sid = initial?.first?.linkedGrowthSyncId
        if (sid.isNullOrBlank()) null else existingGrowthRecords.firstOrNull { it.syncId == sid }
    }
    val initWeightText = remember(initial) { initialLinkedGrowth?.weightKg?.toString() ?: "" }
    val initHeightText = remember(initial) { initialLinkedGrowth?.heightCm?.toString() ?: "" }
    val initHeadText = remember(initial) { initialLinkedGrowth?.headCm?.toString() ?: "" }
    var weightText by remember(initial) { mutableStateOf(initWeightText) }
    var heightText by remember(initial) { mutableStateOf(initHeightText) }
    var headText by remember(initial) { mutableStateOf(initHeadText) }
    var selectedMergeTargetSyncId by remember(initial, date) {
        mutableStateOf(
            if (initialLinkedGrowth != null && initialLinkedGrowth.day == date.toEpochDay()) {
                initialLinkedGrowth.syncId
            } else {
                existingGrowthRecords.firstOrNull { it.day == date.toEpochDay() && it.syncId.isNotBlank() }?.syncId
            }
        )
    }
    var createSeparateGrowth by remember(initial, date) { mutableStateOf(false) }
    var photoPaths by remember(initial) { mutableStateOf(initial?.second?.map { it.path } ?: emptyList()) }
    val draftAdded = remember(initial) { mutableSetOf<String>() }
    val editorScope = rememberCoroutineScope()
    var importingPhotos by remember(initial) { mutableStateOf(false) }
    var isSaving by remember(initial) { mutableStateOf(false) }
    var savedSuccessfully by remember(initial) { mutableStateOf(false) }
    var importNotice by remember(initial) { mutableStateOf<String?>(null) }
    var saveError by remember(initial) { mutableStateOf<String?>(null) }

    fun scheduleDraftCleanup() {
        val snapshot = draftAdded.toList()
        draftAdded.clear()
        if (snapshot.isNotEmpty()) {
            onCleanupDraftPhotos(snapshot)
        }
    }

    fun cleanupAndDismiss() {
        if (isSaving) return
        scheduleDraftCleanup()
        onDismiss()
    }

    androidx.compose.runtime.DisposableEffect(initial) {
        onDispose {
            if (!savedSuccessfully && !isSaving) {
                scheduleDraftCleanup()
            }
        }
    }

    val editorContext = LocalContext.current
    var showSlidePhotoSheet by remember(initial) { mutableStateOf(false) }

    fun importMedicalUris(uris: List<android.net.Uri>) {
        if (uris.isEmpty()) return
        val maxBatch = 9
        val skippedExtra = (uris.size - maxBatch).coerceAtLeast(0)
        val capped = if (skippedExtra > 0) uris.take(maxBatch) else uris
        editorScope.launch {
            importingPhotos = true
            importNotice = null
            saveError = null
            val imported = mutableListOf<String>()
            var failedCount = 0
            var committedBatch = false
            try {
                for (uri in capped) {
                    val path = photoStore.importFromUri(uri)
                    if (path == null) failedCount++ else imported.add(path)
                }
                if (isActive) {
                    draftAdded.addAll(imported)
                    photoPaths = photoPaths + imported
                    committedBatch = true
                    val extraNote = if (skippedExtra > 0) "（单次最多导入 $maxBatch 张，已忽略多余 $skippedExtra 张）" else ""
                    importNotice = when {
                        failedCount > 0 && imported.isNotEmpty() ->
                            "已添加 ${imported.size} 张，${failedCount} 张读取失败$extraNote"
                        failedCount > 0 ->
                            "所选 ${failedCount} 张照片无法读取，可改用系统相册重试$extraNote"
                        skippedExtra > 0 ->
                            "已添加 ${imported.size} 张$extraNote"
                        else -> null
                    }
                }
            } finally {
                if (!committedBatch && imported.isNotEmpty()) {
                    val leftover = imported.toList()
                    imported.clear()
                    withContext(NonCancellable) {
                        onCleanupDraftPhotos(leftover)
                    }
                }
                importingPhotos = false
            }
        }
    }

    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 9),
    ) { uris ->
        importMedicalUris(uris)
    }

    val photoPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        if (PhotoLibraryPermissionHelper.hasAnyReadAccess(editorContext)) {
            showSlidePhotoSheet = true
        } else {
            picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
    }

    ModalBottomSheet(onDismissRequest = ::cleanupAndDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(if (initial == null) "新增体检 / 就医记录" else "编辑记录", style = MaterialTheme.typography.titleLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = kind == MedicalRecord.CHECKUP, onClick = { kind = MedicalRecord.CHECKUP }, label = { Text("儿保体检") })
                FilterChip(selected = kind == MedicalRecord.VISIT, onClick = { kind = MedicalRecord.VISIT }, label = { Text("就医记录") })
            }
            DatePickerField(label = "日期", date = date, onDateChange = { date = it })
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = {
                    Text(
                        text = if (kind == MedicalRecord.CHECKUP) "体检项目 / 月龄" else "症状 / 诊断",
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                },
                placeholder = {
                    Text(
                        text = if (kind == MedicalRecord.CHECKUP) "如：42天体检、6月龄儿保" else "如：感冒咳嗽、常规复查",
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = hospital,
                onValueChange = { hospital = it },
                label = { Text("医院 / 社区中心（可选）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text("医嘱 / 结论 / 用药记录") },
                minLines = 3,
                modifier = Modifier.fillMaxWidth(),
            )
            val parsedWeight = weightText.trim().let { if (it.isEmpty()) null else it.toDoubleOrNull()?.takeIf { v -> v.isFinite() && v > 0.0 } }
            val parsedHeight = heightText.trim().let { if (it.isEmpty()) null else it.toDoubleOrNull()?.takeIf { v -> v.isFinite() && v > 0.0 } }
            val parsedHead = headText.trim().let { if (it.isEmpty()) null else it.toDoubleOrNull()?.takeIf { v -> v.isFinite() && v > 0.0 } }
            val weightInvalid = weightText.trim().isNotEmpty() && parsedWeight == null
            val heightInvalid = heightText.trim().isNotEmpty() && parsedHeight == null
            val headInvalid = headText.trim().isNotEmpty() && parsedHead == null
            val anyMetricInvalid = kind == MedicalRecord.CHECKUP && (weightInvalid || heightInvalid || headInvalid)
            val hasAnyMetric = kind == MedicalRecord.CHECKUP && (parsedWeight != null || parsedHeight != null || parsedHead != null)
            val sameDayGrowths = remember(initial, date) {
                existingGrowthRecords.filter { it.day == date.toEpochDay() && it.syncId.isNotBlank() }
            }

            if (kind == MedicalRecord.CHECKUP) {
                Text(
                    text = "同步记录生长曲线（可选，保存体检时自动写入生长页）",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = weightText,
                        onValueChange = { weightText = it },
                        label = { Text("体重 (kg)", maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
                        isError = weightInvalid,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = heightText,
                        onValueChange = { heightText = it },
                        label = { Text("身长 (cm)", maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
                        isError = heightInvalid,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = headText,
                        onValueChange = { headText = it },
                        label = { Text("头围 (cm)", maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
                        isError = headInvalid,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                if (anyMetricInvalid) {
                    Text(
                        text = "体重、身长、头围请输入大于 0 的数字",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (hasAnyMetric && sameDayGrowths.isNotEmpty()) {
                    val target = sameDayGrowths.firstOrNull { it.syncId == selectedMergeTargetSyncId } ?: sameDayGrowths.first()
                    val existingSummary = listOfNotNull(
                        target.weightKg?.let { "重${it}kg" },
                        target.heightCm?.let { "长${it}cm" },
                        target.headCm?.let { "头${it}cm" },
                    ).joinToString(" ")
                    Text(
                        text = "当天已有生长记录（${existingSummary.ifBlank { "已记录" }}）：",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = !createSeparateGrowth,
                            onClick = {
                                createSeparateGrowth = false
                                selectedMergeTargetSyncId = target.syncId
                            },
                            label = { Text("合并更新当天记录", maxLines = 1) },
                        )
                        FilterChip(
                            selected = createSeparateGrowth,
                            onClick = { createSeparateGrowth = true },
                            label = { Text("另存为新测量", maxLines = 1) },
                        )
                    }
                }
            }
            Text(
                if (importingPhotos) "报告 / 病历照片（正在导入…）" else "报告 / 病历照片（${photoPaths.size}张）",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            PhotoStrip(
                paths = photoPaths,
                photoStore = photoStore,
                onRemove = { p ->
                    photoPaths = photoPaths - p
                    if (draftAdded.remove(p)) onCleanupDraftPhotos(listOf(p))
                },
                onAddClick = {
                    if (!importingPhotos) {
                        if (PhotoLibraryPermissionHelper.hasAnyReadAccess(editorContext)) {
                            showSlidePhotoSheet = true
                        } else {
                            photoPermLauncher.launch(PhotoLibraryPermissionHelper.requiredPermissions())
                        }
                    }
                },
            )
            importNotice?.let { notice ->
                Text(notice, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            saveError?.let { err ->
                Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            Button(
                onClick = {
                    if (isSaving || importingPhotos) return@Button
                    isSaving = true
                    saveError = null
                    val record = MedicalRecord(
                        id = initial?.first?.id ?: 0,
                        childId = childId,
                        day = date.toEpochDay(),
                        kind = kind,
                        hospital = hospital.trim(),
                        title = title.trim(),
                        note = note.trim(),
                        syncId = initial?.first?.syncId ?: "",
                        updatedAt = initial?.first?.updatedAt ?: 0L,
                        linkedGrowthSyncId = if (kind == MedicalRecord.CHECKUP) initial?.first?.linkedGrowthSyncId else null,
                    )
                    val hadInitialLink = !initial?.first?.linkedGrowthSyncId.isNullOrBlank()
                    val growthInputsChanged = weightText.trim() != initWeightText ||
                        heightText.trim() != initHeightText ||
                        headText.trim() != initHeadText ||
                        createSeparateGrowth ||
                        (initialLinkedGrowth != null && selectedMergeTargetSyncId != initialLinkedGrowth.syncId) ||
                        (initial != null && date.toEpochDay() != initial.first.day)
                    val shouldSubmitGrowth = kind == MedicalRecord.CHECKUP &&
                        hasAnyMetric &&
                        (initial == null || (!hadInitialLink && initialLinkedGrowth == null) || growthInputsChanged)
                    val submitWeight = if (shouldSubmitGrowth) parsedWeight else null
                    val submitHeight = if (shouldSubmitGrowth) parsedHeight else null
                    val submitHead = if (shouldSubmitGrowth) parsedHead else null
                    val linkMode = when {
                        !shouldSubmitGrowth -> CheckupGrowthLinkMode.None
                        !createSeparateGrowth && initialLinkedGrowth != null &&
                            initialLinkedGrowth.day == date.toEpochDay() && selectedMergeTargetSyncId == initialLinkedGrowth.syncId ->
                            CheckupGrowthLinkMode.UpdateExisting(initialLinkedGrowth.syncId, original = initialLinkedGrowth)
                        !createSeparateGrowth && sameDayGrowths.isNotEmpty() -> {
                            val target = sameDayGrowths.firstOrNull { it.syncId == selectedMergeTargetSyncId }
                                ?: sameDayGrowths.first()
                            CheckupGrowthLinkMode.UpdateExisting(target.syncId, original = target)
                        }
                        else -> CheckupGrowthLinkMode.CreateNew
                    }
                    val pathsSnapshot = photoPaths
                    editorScope.launch {
                        val ok = try {
                            onSave(record, pathsSnapshot, submitWeight, submitHeight, submitHead, linkMode)
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (t: Throwable) {
                            saveError = "保存失败，请重试：${t.message ?: "未知错误"}"
                            return@launch
                        } finally {
                            isSaving = false
                        }
                        if (ok) {
                            savedSuccessfully = true
                            draftAdded.clear()
                            onSavedSuccess()
                        } else {
                            saveError = "病历或生长记录已被修改或删除，请重新打开核对。关闭后将清理未保存的草稿照片。"
                        }
                    }
                },
                enabled = !isSaving && !importingPhotos && !anyMetricInvalid && (title.isNotBlank() || note.isNotBlank() || photoPaths.isNotEmpty() || hasAnyMetric),
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(12.dp),
            ) { Text(if (isSaving) "保存中…" else "保存") }
            Spacer(Modifier.height(20.dp))
        }
    }

    if (showSlidePhotoSheet) {
        SlideSelectPhotoSheet(
            maxSelection = 9,
            onConfirm = { uris ->
                showSlidePhotoSheet = false
                importMedicalUris(uris)
            },
            onOpenSystemPicker = {
                showSlidePhotoSheet = false
                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },
            onDismiss = { showSlidePhotoSheet = false },
        )
    }
}
