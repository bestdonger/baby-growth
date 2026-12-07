package com.family.babygrowth.ui.vaccine

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.family.babygrowth.AppContainer
import com.family.babygrowth.data.Formatters
import com.family.babygrowth.data.PhotoStore
import com.family.babygrowth.data.db.Child
import com.family.babygrowth.data.db.Photo
import com.family.babygrowth.data.vaccine.DosePlan
import com.family.babygrowth.data.vaccine.DoseStatus
import com.family.babygrowth.data.vaccine.VaccineCatalog
import com.family.babygrowth.data.vaccine.VaccineScheduler
import com.family.babygrowth.ui.components.ChildSwitcherChip
import com.family.babygrowth.ui.components.DatePickerField
import com.family.babygrowth.ui.components.FullscreenPhotoDialog
import com.family.babygrowth.ui.components.KeepsakePrimaryButton
import com.family.babygrowth.ui.components.KeepsakeSurfaceCard
import com.family.babygrowth.ui.components.PhotoStrip
import com.family.babygrowth.ui.components.StatusBadge
import com.family.babygrowth.ui.components.rememberCurrentDate
import com.family.babygrowth.ui.diary.PhotoLibraryPermissionHelper
import com.family.babygrowth.ui.diary.SlideSelectPhotoSheet
import com.family.babygrowth.ui.theme.AppTheme
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

private enum class VaccineFilter(val label: String) {
    ALL("全部"),
    PENDING("待接种"),
    DONE("已接种"),
    PAID("自费"),
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun VaccineScreen(
    container: AppContainer,
    child: Child,
    allChildren: List<Child>,
    onSelectChild: (Long) -> Unit,
    openBatchBackfillImmediately: Boolean = false,
    onBatchBackfillConsumed: () -> Unit = {},
    embeddedInHub: Boolean = false,
    onOpenReminderSettings: (() -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val snackbarHostState = remember { SnackbarHostState() }
    val records by remember(child.id) { container.repo.vaccinations(child.id) }.collectAsState(initial = emptyList())
    val photosByDoseKey by remember(child.id) { container.repo.vaccinePhotosByDoseKey(child.id) }.collectAsState(initial = emptyMap())
    val enabledOptions by remember(child.id) { container.repo.vaccineOptions(child.id) }.collectAsState(initial = emptySet())
    val today = rememberCurrentDate()

    val allPlans = remember(child, records, enabledOptions, today) {
        VaccineScheduler.planFor(child, container.vaccineCatalog, records, enabledOptions, today)
    }

    var filter by remember { mutableStateOf(VaccineFilter.ALL) }
    var selectedPlan by remember(child.id) { mutableStateOf<DosePlan?>(null) }
    var showOptionsSheet by remember(child.id) { mutableStateOf(false) }
    var showBatchSheet by remember(child.id, openBatchBackfillImmediately) { mutableStateOf(openBatchBackfillImmediately) }
    var previewPhoto by remember { mutableStateOf<String?>(null) }

    val filteredPlans = remember(allPlans, filter) {
        when (filter) {
            VaccineFilter.ALL -> allPlans
            VaccineFilter.PENDING -> allPlans.filter { it.status == DoseStatus.OVERDUE || it.status == DoseStatus.DUE_SOON || it.status == DoseStatus.UPCOMING }
            VaccineFilter.DONE -> allPlans.filter { it.status == DoseStatus.DONE }
            VaccineFilter.PAID -> allPlans.filter { !it.vaccine.free }
        }
    }

    val grouped = remember(filteredPlans) {
        filteredPlans.groupBy { it.dose.ageMonths }.entries.toList()
    }

    val doneCount = allPlans.count { it.status == DoseStatus.DONE }
    val activeTotal = allPlans.count { it.status != DoseStatus.SKIPPED && it.status != DoseStatus.EXPIRED }.coerceAtLeast(1)
    val nextDue = remember(allPlans) { VaccineScheduler.nextDue(allPlans) }
    val backfillCandidates = remember(allPlans, today) {
        allPlans.filter {
            (it.status == DoseStatus.OVERDUE || it.status == DoseStatus.DUE_SOON) && !it.plannedDate.isAfter(today)
        }
    }

    val listState = rememberLazyListState()
    LaunchedEffect(child.id, filter) {
        if (filter == VaccineFilter.ALL && nextDue != null) {
            val targetIdx = grouped.indexOfFirst { it.key == nextDue.dose.ageMonths }
            if (targetIdx > 0) {
                val headerItems = if (embeddedInHub) 2 else 1
                listState.scrollToItem((targetIdx + headerItems).coerceAtLeast(0))
            }
        }
    }

    val dockPadding = if (embeddedInHub) com.family.babygrowth.ui.components.LocalFloatingDockPadding.current else 0.dp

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
                        ChildSwitcherChip(
                            activeChild = child,
                            allChildren = allChildren,
                            onSelect = onSelectChild,
                            photoStore = container.photoStore,
                        )
                    },
                    actions = {
                        if (backfillCandidates.isNotEmpty()) {
                            TextButton(onClick = { showBatchSheet = true }) {
                                Text("批量补录")
                            }
                        }
                        TextButton(onClick = { showOptionsSheet = true }) {
                            Icon(Icons.Default.Settings, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(3.dp))
                            Text("自费疫苗")
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                )
            }
        },
    ) { innerPadding ->
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = if (embeddedInHub) 12.dp else 0.dp, bottom = 28.dp + dockPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize().padding(innerPadding),
        ) {
            item(key = "summary") {
                VaccineSummaryCard(
                    doneCount = doneCount,
                    totalCount = activeTotal,
                    nextDue = nextDue,
                    overdueCount = allPlans.count { it.status == DoseStatus.OVERDUE },
                    onTapNext = { if (nextDue != null) selectedPlan = nextDue },
                    onOpenBatch = { showBatchSheet = true },
                )
            }

            if (embeddedInHub) {
                item(key = "vaccine_config_strip") {
                    val reminderEnabled by container.prefs.reminderEnabled.collectAsState()
                    val reminderDays by container.prefs.reminderDaysBefore.collectAsState()
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        item(key = "cfg_paid") {
                            androidx.compose.material3.AssistChip(
                                onClick = { showOptionsSheet = true },
                                label = {
                                    Text(
                                        text = "自费 ${enabledOptions.size} 项",
                                        style = MaterialTheme.typography.labelMedium,
                                        maxLines = 1,
                                    )
                                },
                            )
                        }
                        if (onOpenReminderSettings != null) {
                            item(key = "cfg_reminder") {
                                val reminderContext = androidx.compose.ui.platform.LocalContext.current
                                val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
                                var canDeliver by remember(reminderEnabled) {
                                    mutableStateOf(!reminderEnabled || com.family.babygrowth.work.VaccineNotifications.canPost(reminderContext))
                                }
                                androidx.compose.runtime.DisposableEffect(lifecycleOwner, reminderEnabled) {
                                    val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                                        if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                                            canDeliver = !reminderEnabled || com.family.babygrowth.work.VaccineNotifications.canPost(reminderContext)
                                        }
                                    }
                                    lifecycleOwner.lifecycle.addObserver(observer)
                                    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                                }
                                androidx.compose.material3.AssistChip(
                                    onClick = onOpenReminderSettings,
                                    label = {
                                        Text(
                                            text = when {
                                                !reminderEnabled -> "提醒已关"
                                                !canDeliver -> "提醒受限 · 去开启"
                                                else -> "提醒 · 提前${reminderDays}天"
                                            },
                                            style = MaterialTheme.typography.labelMedium,
                                            maxLines = 1,
                                        )
                                    },
                                )
                            }
                        }
                        if (backfillCandidates.isNotEmpty()) {
                            item(key = "cfg_backfill") {
                                androidx.compose.material3.AssistChip(
                                    onClick = { showBatchSheet = true },
                                    label = {
                                        Text(
                                            text = "补录 ${backfillCandidates.size} 针",
                                            style = MaterialTheme.typography.labelMedium,
                                            maxLines = 1,
                                        )
                                    },
                                )
                            }
                        }
                    }
                }
            }

            item(key = "filter") {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    VaccineFilter.entries.forEach { f ->
                        FilterChip(
                            selected = filter == f,
                            onClick = { filter = f },
                            label = { Text(f.label) },
                        )
                    }
                }
            }

            if (grouped.isEmpty() && filter == VaccineFilter.PAID) {
                item(key = "paid_empty") {
                    Surface(
                        onClick = { showOptionsSheet = true },
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("暂未勾选任何自费疫苗", style = MaterialTheme.typography.titleSmall)
                            Text("点此勾选五联、13价肺炎、轮状、EV71、水痘、流感等自费计划 ›", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }

            items(grouped, key = { "age_${it.key}" }) { (ageMonths, doses) ->
                AgeTimelineGroup(
                    ageMonths = ageMonths,
                    doses = doses,
                    photosByDoseKey = photosByDoseKey,
                    photoStore = container.photoStore,
                    onDoseClick = { selectedPlan = it },
                    onQuickCheck = { plan ->
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        val targetChildId = child.id
                        val prevRecord = plan.record
                        val prevPhotos = (photosByDoseKey[plan.key] ?: emptyList()).map { it.path }
                        scope.launch {
                            container.repo.markVaccinated(
                                childId = targetChildId,
                                doseKey = plan.key,
                                doneDay = today.toEpochDay(),
                                location = prevRecord?.location ?: "",
                                batchNo = prevRecord?.batchNo ?: "",
                                note = prevRecord?.note ?: "",
                                photoPaths = prevPhotos,
                            )
                            snackbarHostState.currentSnackbarData?.dismiss()
                            val res = snackbarHostState.showSnackbar(
                                message = "已打卡：${plan.vaccine.name}（第${plan.dose.n}剂）",
                                actionLabel = "撤销",
                                duration = SnackbarDuration.Short,
                            )
                            if (res == SnackbarResult.ActionPerformed) {
                                if (prevRecord != null) {
                                    container.repo.restoreVaccination(prevRecord, prevPhotos)
                                } else {
                                    container.repo.resetDose(targetChildId, plan.key)
                                }
                            }
                        }
                    },
                    onPhotoClick = { previewPhoto = it },
                )
            }

            item(key = "disclaimer") {
                val doneCount = allPlans.count { it.status == DoseStatus.DONE }
                val freeCount = allPlans.count { it.vaccine.free && it.status != DoseStatus.SKIPPED && it.status != DoseStatus.EXPIRED }
                val paidCount = allPlans.count { !it.vaccine.free && it.status != DoseStatus.SKIPPED && it.status != DoseStatus.EXPIRED }
                KeepsakeSurfaceCard(
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.padding(top = 6.dp, bottom = 12.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            itemVerticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = "疫苗目录说明",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            StatusBadge(
                                text = "目录 v${container.vaccineCatalog.version}",
                                fg = AppTheme.colors.brandText,
                                bg = AppTheme.colors.brandContainer,
                            )
                        }
                        Text(
                            text = "当前计划：免费 ${freeCount} 剂 · 自费 ${paidCount} 剂 · 已完成 ${doneCount} 剂",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = container.vaccineCatalog.note,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = "提示：点击任意剂次均可调整计划日期、补录批号/接种照片或设为跳过。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }

    selectedPlan?.let { plan ->
        val boundChildId = child.id
        DoseActionSheet(
            plan = plan,
            initialPhotos = photosByDoseKey[plan.key] ?: emptyList(),
            photoStore = container.photoStore,
            onCleanupDraftPhotos = container.repo::scheduleCleanupUnreferencedPhotos,
            onDismiss = { selectedPlan = null },
            onMarkDone = { doneDay, loc, batch, note, photos ->
                scope.launch {
                    container.repo.markVaccinated(boundChildId, plan.key, doneDay, loc, batch, note, photos)
                    selectedPlan = null
                }
            },
            onReschedule = { plannedDay, note ->
                scope.launch {
                    container.repo.rescheduleDose(boundChildId, plan.key, plannedDay, note)
                    selectedPlan = null
                }
            },
            onSkip = { note ->
                scope.launch {
                    container.repo.skipDose(boundChildId, plan.key, note)
                    selectedPlan = null
                }
            },
            onReset = {
                scope.launch {
                    container.repo.resetDose(boundChildId, plan.key)
                    selectedPlan = null
                }
            },
            onPhotoClick = { previewPhoto = it },
        )
    }

    if (showBatchSheet) {
        BatchBackfillSheet(
            candidates = backfillCandidates,
            onDismiss = {
                showBatchSheet = false
                onBatchBackfillConsumed()
            },
            onConfirm = { selected ->
                scope.launch {
                    container.repo.batchMarkVaccinated(
                        childId = child.id,
                        items = selected.map { it.key to it.plannedDate.toEpochDay() },
                    )
                    showBatchSheet = false
                    onBatchBackfillConsumed()
                }
            },
        )
    }

    if (showOptionsSheet) {
        VaccineOptionsSheet(
            catalog = container.vaccineCatalog,
            enabledOptions = enabledOptions,
            onToggle = { key, enabled ->
                scope.launch { container.repo.setVaccineOption(child.id, key, enabled) }
            },
            onDismiss = { showOptionsSheet = false },
        )
    }

    previewPhoto?.let { path ->
        FullscreenPhotoDialog(path = path, photoStore = container.photoStore, onDismiss = { previewPhoto = null })
    }
}

@Composable
private fun VaccineSummaryCard(
    doneCount: Int,
    totalCount: Int,
    nextDue: DosePlan?,
    overdueCount: Int,
    onTapNext: () -> Unit,
    onOpenBatch: () -> Unit,
) {
    KeepsakeSurfaceCard(
        onClick = if (nextDue != null) onTapNext else null,
        accentWash = MaterialTheme.colorScheme.primaryContainer,
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("接种进度", style = MaterialTheme.typography.titleMedium)
                Text(
                    "$doneCount / $totalCount 剂已完成",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                )
            }
            LinearProgressIndicator(
                progress = { doneCount.toFloat() / totalCount.toFloat() },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(999.dp)),
            )
            if (nextDue != null) {
                val hint = when {
                    nextDue.daysUntilDue < 0 -> "已过 ${-nextDue.daysUntilDue} 天（如已接种可直接勾选）"
                    nextDue.daysUntilDue == 0L -> "今天计划接种"
                    else -> "还有 ${nextDue.daysUntilDue} 天（${Formatters.date(nextDue.plannedDate)}）"
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(12.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("下一针", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                "${nextDue.vaccine.name} · 第${nextDue.dose.n}/${nextDue.totalDoses}剂",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                hint,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (nextDue.daysUntilDue < 0) AppTheme.colors.statusOverdue else MaterialTheme.colorScheme.primary,
                            )
                        }
                        Text("去打卡 ›", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    }
                }
            } else {
                Text("当前计划内所有疫苗均已完成！", style = MaterialTheme.typography.bodyMedium, color = AppTheme.colors.statusDone)
            }
            if (overdueCount >= 2) {
                Surface(
                    onClick = onOpenBatch,
                    shape = RoundedCornerShape(10.dp),
                    color = AppTheme.colors.brandContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "有 $overdueCount 剂历史剂次未勾选 · 点此一键批量补录 ›",
                        style = MaterialTheme.typography.labelMedium,
                        color = AppTheme.colors.brandText,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun AgeTimelineGroup(
    ageMonths: Int,
    doses: List<DosePlan>,
    photosByDoseKey: Map<String, List<Photo>>,
    photoStore: PhotoStore,
    onDoseClick: (DosePlan) -> Unit,
    onQuickCheck: (DosePlan) -> Unit,
    onPhotoClick: (String) -> Unit,
) {
    val sem = AppTheme.colors
    val allDone = doses.all { it.status == DoseStatus.DONE || it.status == DoseStatus.SKIPPED || it.status == DoseStatus.EXPIRED }
    val hasOverdue = doses.any { it.status == DoseStatus.OVERDUE }
    val hasSoon = doses.any { it.status == DoseStatus.DUE_SOON }
    val nodeColor = when {
        hasOverdue -> sem.statusOverdue
        hasSoon -> sem.statusSoon
        allDone -> sem.statusDone
        else -> sem.statusUpcoming
    }

    Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.width(28.dp).fillMaxHeight(),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .padding(top = 4.dp)
                    .size(16.dp)
                    .clip(CircleShape)
                    .background(nodeColor),
            ) {
                if (allDone) {
                    Icon(Icons.Default.Check, contentDescription = null, tint = sem.onStatusDone, modifier = Modifier.size(11.dp))
                }
            }
            Box(
                modifier = Modifier
                    .width(2.dp)
                    .weight(1f)
                    .padding(vertical = 4.dp)
                    .background(MaterialTheme.colorScheme.outlineVariant),
            )
        }

        Spacer(Modifier.width(8.dp))

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = VaccineScheduler.ageGroupLabel(ageMonths),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = Formatters.date(doses.first().plannedDate),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            doses.forEach { plan ->
                DoseCard(
                    plan = plan,
                    photos = photosByDoseKey[plan.key] ?: emptyList(),
                    photoStore = photoStore,
                    onClick = { onDoseClick(plan) },
                    onQuickCheck = { onQuickCheck(plan) },
                    onPhotoClick = onPhotoClick,
                )
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}

@Composable
private fun DoseCard(
    plan: DosePlan,
    photos: List<Photo>,
    photoStore: PhotoStore,
    onClick: () -> Unit,
    onQuickCheck: () -> Unit,
    onPhotoClick: (String) -> Unit,
) {
    val sem = AppTheme.colors
    val canQuickCheck = plan.status == DoseStatus.OVERDUE || plan.status == DoseStatus.DUE_SOON || plan.status == DoseStatus.UPCOMING
    val (statusText, statusFg, statusBg) = when (plan.status) {
        DoseStatus.DONE -> Triple("已接种", sem.statusDone, sem.statusDoneBg)
        DoseStatus.OVERDUE -> Triple("待补种", sem.statusOverdue, sem.statusOverdueBg)
        DoseStatus.DUE_SOON -> Triple(
            if (plan.daysUntilDue == 0L) "今天到期" else "${plan.daysUntilDue}天后",
            sem.statusSoon, sem.statusSoonBg,
        )
        DoseStatus.EXPIRED -> Triple("超龄停种", sem.statusUpcoming, sem.statusUpcomingBg)
        DoseStatus.UPCOMING -> Triple("未到期", sem.statusUpcoming, sem.statusUpcomingBg)
        DoseStatus.SKIPPED -> Triple("已跳过", sem.statusUpcoming, sem.statusUpcomingBg)
    }

    val doseWash = when (plan.status) {
        DoseStatus.OVERDUE -> sem.statusOverdueBg
        DoseStatus.DUE_SOON -> sem.statusSoonBg
        else -> null
    }
    KeepsakeSurfaceCard(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        accentWash = doseWash,
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = plan.vaccine.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatusBadge(text = statusText, fg = statusFg, bg = statusBg)
                    if (canQuickCheck) {
                        // 右侧圆圈快捷打卡按钮（1 秒按今天打卡，点卡片本体可填地点/批号/照片）
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .border(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.7f), CircleShape)
                                .clickable(onClick = onQuickCheck),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = "快捷打卡",
                                tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.75f),
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                StatusBadge(
                    text = if (plan.vaccine.free) "免费" else "自费",
                    fg = if (plan.vaccine.free) sem.accentFree else sem.accentPaid,
                    bg = if (plan.vaccine.free) sem.accentFreeBg else sem.accentPaidBg,
                )
                val dateLabel = if (plan.status == DoseStatus.DONE && plan.record?.doneDay != null) {
                    "第${plan.dose.n}/${plan.totalDoses}剂 · 实种 ${Formatters.date(plan.record.doneDay)}"
                } else {
                    "第${plan.dose.n}/${plan.totalDoses}剂 · 计划 ${Formatters.date(plan.plannedDate)}${if (plan.isManuallyScheduled) " (已调期)" else ""}"
                }
                Text(
                    text = dateLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            }

            if (plan.vaccine.prevents.isNotBlank()) {
                Text(
                    text = "预防：${plan.vaccine.prevents}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            val extra = listOfNotNull(
                plan.record?.location?.takeIf { it.isNotBlank() }?.let { "地点：$it" },
                plan.record?.batchNo?.takeIf { it.isNotBlank() }?.let { "批号：$it" },
                plan.record?.note?.takeIf { it.isNotBlank() }?.let { "备注：$it" },
            ).joinToString(" · ")
            if (extra.isNotBlank()) {
                Text(extra, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }

            if (photos.isNotEmpty()) {
                PhotoStrip(
                    paths = photos.map { it.path },
                    photoStore = photoStore,
                    onPhotoClick = onPhotoClick,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BatchBackfillSheet(
    candidates: List<DosePlan>,
    onDismiss: () -> Unit,
    onConfirm: (List<DosePlan>) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedKeys by remember(candidates) {
        mutableStateOf(emptySet<String>())
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("批量补录既往已种疫苗", style = MaterialTheme.typography.titleLarge)
                TextButton(onClick = {
                    selectedKeys = if (selectedKeys.size == candidates.size) emptySet()
                    else candidates.map { it.key }.toSet()
                }) {
                    Text(if (selectedKeys.size == candidates.size) "全不选" else "全选")
                }
            }
            Text(
                "勾选宝宝已经按期打完的剂次，系统会按各自计划日期批量打卡（后续随时可点单条修改实种日期、批号和贴纸照片）。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (candidates.isEmpty()) {
                Text("没有需要补录的历史剂次。", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 12.dp))
            } else {
                candidates.forEach { plan ->
                    val checked = plan.key in selectedKeys
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                selectedKeys = if (checked) selectedKeys - plan.key else selectedKeys + plan.key
                            }
                            .padding(vertical = 6.dp),
                    ) {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = { c ->
                                selectedKeys = if (c) selectedKeys + plan.key else selectedKeys - plan.key
                            },
                        )
                        Spacer(Modifier.width(6.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "${VaccineScheduler.ageGroupLabel(plan.dose.ageMonths)} · ${plan.vaccine.name}（第${plan.dose.n}剂）",
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                "计划日期：${Formatters.date(plan.plannedDate)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            KeepsakePrimaryButton(
                onClick = { onConfirm(candidates.filter { it.key in selectedKeys }) },
                enabled = selectedKeys.isNotEmpty(),
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text("确认补录 ${selectedKeys.size} 剂", maxLines = 1)
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DoseActionSheet(
    plan: DosePlan,
    initialPhotos: List<Photo>,
    photoStore: PhotoStore,
    onCleanupDraftPhotos: (Collection<String>) -> Unit,
    onDismiss: () -> Unit,
    onMarkDone: (doneDay: Long, location: String, batchNo: String, note: String, photoPaths: List<String>) -> Unit,
    onReschedule: (plannedDay: Long, note: String) -> Unit,
    onSkip: (note: String) -> Unit,
    onReset: () -> Unit,
    onPhotoClick: (String) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var mode by remember(plan) { androidx.compose.runtime.mutableIntStateOf(0) }
    var doneDate by remember(plan) {
        mutableStateOf(plan.record?.doneDay?.let(LocalDate::ofEpochDay) ?: LocalDate.now())
    }
    var plannedDate by remember(plan) { mutableStateOf(plan.plannedDate) }
    var location by remember(plan) { mutableStateOf(plan.record?.location ?: "") }
    var batchNo by remember(plan) { mutableStateOf(plan.record?.batchNo ?: "") }
    var note by remember(plan) { mutableStateOf(plan.record?.note ?: "") }
    var photoPaths by remember(plan, initialPhotos) { mutableStateOf(initialPhotos.map { it.path }) }

    val draftAdded = remember(plan) { mutableSetOf<String>() }
    val editorScope = rememberCoroutineScope()
    var importingPhotos by remember(plan) { mutableStateOf(false) }
    var committedAction by remember(plan) { mutableStateOf(false) }
    var importNotice by remember(plan) { mutableStateOf<String?>(null) }

    fun scheduleDraftCleanup() {
        val snapshot = draftAdded.toList()
        draftAdded.clear()
        if (snapshot.isNotEmpty()) {
            onCleanupDraftPhotos(snapshot)
        }
    }

    fun cleanupAndDismiss() {
        scheduleDraftCleanup()
        onDismiss()
    }

    androidx.compose.runtime.DisposableEffect(plan) {
        onDispose {
            if (!committedAction) {
                scheduleDraftCleanup()
            }
        }
    }

    val editorContext = androidx.compose.ui.platform.LocalContext.current
    var showSlidePhotoSheet by remember(plan) { mutableStateOf(false) }

    fun importVaccineUris(uris: List<android.net.Uri>) {
        if (uris.isEmpty()) return
        val maxBatch = 6
        val skippedExtra = (uris.size - maxBatch).coerceAtLeast(0)
        val capped = if (skippedExtra > 0) uris.take(maxBatch) else uris
        editorScope.launch {
            importingPhotos = true
            importNotice = null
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
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 6),
    ) { uris ->
        importVaccineUris(uris)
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
            Text(
                "${plan.vaccine.name}（第${plan.dose.n}/${plan.totalDoses}剂）",
                style = MaterialTheme.typography.titleLarge,
            )
            if (plan.vaccine.tips.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = plan.vaccine.tips,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

            if (plan.status == DoseStatus.EXPIRED) {
                val sem = AppTheme.colors
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = sem.statusOverdueBg,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "宝宝已超过该剂次的适用年龄上限，通常不再建议补种（如既往已在适龄期接种过，仍可在下方补录实种日期）。",
                        style = MaterialTheme.typography.bodySmall,
                        color = sem.statusOverdue,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = mode == 0,
                    onClick = { mode = 0 },
                    label = { Text(if (plan.status == DoseStatus.DONE) "修改已接种信息" else "打卡已接种") },
                )
                if (plan.status != DoseStatus.DONE) {
                    FilterChip(selected = mode == 1, onClick = { mode = 1 }, label = { Text("调整计划日期") })
                }
            }

            if (mode == 0) {
                val today = rememberCurrentDate()
                val isFutureDoneDate = doneDate.isAfter(today)
                DatePickerField(label = "实际接种日期", date = doneDate, onDateChange = { doneDate = it })
                if (isFutureDoneDate) {
                    Text(
                        text = "实际接种日期不能晚于今天；如需预约未来日期，请切换到「调整计划日期」。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                OutlinedTextField(
                    value = location,
                    onValueChange = { location = it },
                    label = { Text("接种地点（可选）") },
                    placeholder = { Text("如：XX社区卫生服务中心") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = batchNo,
                    onValueChange = { batchNo = it },
                    label = { Text("疫苗批号 / 厂家（可选）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("备注（如接种后反应）") },
                    modifier = Modifier.fillMaxWidth(),
                )

                Text(
                    if (importingPhotos) "接种证 / 贴纸照片（正在导入…）" else "接种证 / 贴纸照片（${photoPaths.size}张）",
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
                    onPhotoClick = onPhotoClick,
                )

                importNotice?.let { notice ->
                    Text(notice, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }

                KeepsakePrimaryButton(
                    onClick = {
                        if (isFutureDoneDate || committedAction) return@KeepsakePrimaryButton
                        committedAction = true
                        draftAdded.clear()
                        onMarkDone(doneDate.toEpochDay(), location, batchNo, note, photoPaths)
                    },
                    enabled = !importingPhotos && !isFutureDoneDate && !committedAction,
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Text("保存为已接种")
                }
            } else {
                DatePickerField(label = "新计划日期", date = plannedDate, onDateChange = { plannedDate = it })
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("改期原因（可选）", maxLines = 1) },
                    placeholder = {
                        Text(
                            text = "如：感冒推迟一周",
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                KeepsakePrimaryButton(
                    onClick = {
                        if (committedAction) return@KeepsakePrimaryButton
                        committedAction = true
                        val toClean = draftAdded.toList()
                        draftAdded.clear()
                        if (toClean.isNotEmpty()) onCleanupDraftPhotos(toClean)
                        onReschedule(plannedDate.toEpochDay(), note)
                    },
                    enabled = !committedAction,
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Text("保存新计划日期")
                }
            }

            HorizontalDivider()
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                if (plan.status != DoseStatus.SKIPPED && plan.status != DoseStatus.DONE) {
                    OutlinedButton(
                        onClick = {
                            if (committedAction) return@OutlinedButton
                            committedAction = true
                            val toClean = draftAdded.toList()
                            draftAdded.clear()
                            if (toClean.isNotEmpty()) onCleanupDraftPhotos(toClean)
                            onSkip(note)
                        },
                        enabled = !committedAction,
                        modifier = Modifier.weight(1f),
                    ) { Text("跳过此剂") }
                }
                if (plan.record != null) {
                    OutlinedButton(
                        onClick = {
                            if (committedAction) return@OutlinedButton
                            committedAction = true
                            val toClean = draftAdded.toList()
                            draftAdded.clear()
                            if (toClean.isNotEmpty()) onCleanupDraftPhotos(toClean)
                            onReset()
                        },
                        enabled = !committedAction,
                        modifier = Modifier.weight(1f),
                    ) { Text("撤销记录") }
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }

    if (showSlidePhotoSheet) {
        SlideSelectPhotoSheet(
            maxSelection = 6,
            onConfirm = { uris ->
                showSlidePhotoSheet = false
                importVaccineUris(uris)
            },
            onOpenSystemPicker = {
                showSlidePhotoSheet = false
                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },
            onDismiss = { showSlidePhotoSheet = false },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VaccineOptionsSheet(
    catalog: VaccineCatalog,
    enabledOptions: Set<String>,
    onToggle: (String, Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("自费疫苗与替代方案", style = MaterialTheme.typography.titleLarge)
            Text(
                "勾选计划接种的自费疫苗，时间线会自动加入对应剂次并隐藏未接种的被替代免费剂次（已打完的历史记录会保留）。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            catalog.options.forEach { opt ->
                val checked = opt.key in enabledOptions
                Row(
                    verticalAlignment = Alignment.Top,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onToggle(opt.key, !checked) }
                        .padding(vertical = 8.dp, horizontal = 4.dp),
                ) {
                    Checkbox(checked = checked, onCheckedChange = { onToggle(opt.key, it) })
                    Spacer(Modifier.width(6.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(opt.name, style = MaterialTheme.typography.titleSmall)
                        if (opt.desc.isNotBlank()) {
                            Text(opt.desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
