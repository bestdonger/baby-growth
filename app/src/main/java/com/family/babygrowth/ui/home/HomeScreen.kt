package com.family.babygrowth.ui.home

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import coil3.compose.AsyncImage
import com.family.babygrowth.AppContainer
import com.family.babygrowth.data.BabyRepository
import com.family.babygrowth.data.CareKind
import com.family.babygrowth.data.CareQuickHelper
import com.family.babygrowth.data.CareTimeHelper
import com.family.babygrowth.data.Formatters
import com.family.babygrowth.data.IllnessHandoverSummary
import com.family.babygrowth.data.IllnessHelper
import com.family.babygrowth.data.IllnessPreset
import com.family.babygrowth.data.MeasureSite
import com.family.babygrowth.data.SolidFoodLedger
import com.family.babygrowth.data.audio.BoundSleepTarget
import com.family.babygrowth.data.audio.WhiteNoisePlaybackStatus
import com.family.babygrowth.data.audio.WhiteNoiseState
import com.family.babygrowth.data.audio.WhiteNoiseTimerMode
import com.family.babygrowth.data.db.CareLog
import com.family.babygrowth.data.db.Child
import com.family.babygrowth.data.growth.GrowthMetric
import com.family.babygrowth.data.sync.SyncFreshnessDisplay
import com.family.babygrowth.data.sync.SyncFreshnessPolicy
import com.family.babygrowth.data.sync.SyncFreshnessTone
import com.family.babygrowth.data.update.ReadyAppUpdate
import com.family.babygrowth.data.vaccine.DoseStatus
import com.family.babygrowth.data.vaccine.VaccineScheduler
import com.family.babygrowth.ui.care.CareAddSheet
import com.family.babygrowth.ui.components.AmbientTopWash
import com.family.babygrowth.ui.components.AppIcons
import com.family.babygrowth.ui.components.AppRadius
import com.family.babygrowth.ui.components.BabyAvatar
import com.family.babygrowth.ui.components.rememberExistingMediaFile
import com.family.babygrowth.ui.components.FamilyIdentityPickerSheet
import com.family.babygrowth.ui.components.FamilyIdentitySwitcherChip
import com.family.babygrowth.ui.components.JournalIcons
import com.family.babygrowth.ui.components.KeepsakeSurfaceCard
import com.family.babygrowth.ui.components.LiveElapsedDurationText
import com.family.babygrowth.ui.components.LocalFloatingDockPadding
import com.family.babygrowth.ui.components.StatusBadge
import com.family.babygrowth.ui.components.specularTopRim
import com.family.babygrowth.ui.components.startOfDayMillis
import com.family.babygrowth.ui.theme.AppTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.temporal.ChronoUnit

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    container: AppContainer,
    child: Child,
    allChildren: List<Child>,
    isDarkTheme: Boolean,
    readyUpdate: ReadyAppUpdate? = null,
    onInstallReadyUpdate: (ReadyAppUpdate) -> Unit = {},
    onToggleTheme: () -> Unit,
    onOpenCloudSync: () -> Unit,
    onSelectChild: (Long) -> Unit,
    onOpenVaccine: (openBatchBackfill: Boolean) -> Unit,
    onOpenGrowth: () -> Unit,
    onOpenDiary: (Boolean) -> Unit,
    onOpenCare: (String?) -> Unit,
    onOpenSolidLedger: () -> Unit,
    onOpenMedical: () -> Unit,
    onOpenIllness: (openEditor: Boolean) -> Unit,
    onOpenShareCard: () -> Unit,
    onOpenWhiteNoise: () -> Unit = {},
) {
    val sem = AppTheme.colors
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val snackbarHostState = remember { SnackbarHostState() }
    var careNowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val today = remember(careNowMillis) {
        java.time.Instant.ofEpochMilli(careNowMillis).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
    }
    val todayStart = remember(today) { today.startOfDayMillis() }
    val todayEnd = remember(today) { today.plusDays(1).startOfDayMillis() }

    // 缓存 Flow 实例，首页使用 LIMIT 1 定向轻量流，避免重历史档案加载全量日记/生长/跨宝宝照片
    val vacRecordsFlow = remember(child.id) { container.repo.vaccinations(child.id) }
    val vacOptionsFlow = remember(child.id) { container.repo.vaccineOptions(child.id) }
    val latestWeightFlow = remember(child.id) { container.repo.latestWeight(child.id) }
    val latestHeightFlow = remember(child.id) { container.repo.latestHeight(child.id) }
    val todayCareFlow = remember(child.id, todayStart) { container.repo.careSince(child.id, todayStart) }
    val activeSleepFlow = remember(child.id) { container.repo.activeSleepLogs(child.id) }
    val latestCompletedSleepFlow = remember(child.id) { container.repo.latestCompletedSleep(child.id) }
    val latestDiaperFlow = remember(child.id) { container.repo.latestDiaper(child.id) }
    val recentMilkFlow = remember(child.id) { container.repo.recentMilk(child.id, 30) }
    val allSolidFlow = remember(child.id) { container.repo.allSolidLogs(child.id) }
    val medicalFlow = remember(child.id) { container.repo.medical(child.id) }
    val latestDiaryFlow = remember(child.id) { container.repo.latestDiaryWithMedia(child.id) }

    val vacRecords by vacRecordsFlow.collectAsState(initial = emptyList())
    val vacOptions by vacOptionsFlow.collectAsState(initial = emptySet())
    val rawLatestWeight by latestWeightFlow.collectAsState(initial = null)
    val rawLatestHeight by latestHeightFlow.collectAsState(initial = null)
    val rawTodayCare by todayCareFlow.collectAsState(initial = emptyList())
    // 按 child.id 显式重置为 null，确保切换宝宝瞬间先进入 Loading 态，直到当前宝宝的首帧 activeSleepLogs 到达
    val rawActiveSleeps by produceState<List<CareLog>?>(
        initialValue = null,
        key1 = child.id,
        key2 = lifecycleOwner,
    ) {
        value = null
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            activeSleepFlow.collect { value = it }
        }
    }
    val rawRecentMilk by recentMilkFlow.collectAsState(initial = emptyList())
    val rawLatestCompletedSleep by latestCompletedSleepFlow.collectAsState(initial = null)
    val rawLatestDiaper by latestDiaperFlow.collectAsState(initial = null)
    val rawAllSolid by allSolidFlow.collectAsState(initial = emptyList())
    val rawMedical by medicalFlow.collectAsState(initial = emptyList())
    val rawLatestDiary by latestDiaryFlow.collectAsState(initial = null)
    val latestDiary = remember(rawLatestDiary, child.id) {
        rawLatestDiary?.takeIf { it.first.childId == child.id }
    }

    // 切换宝宝时立即按当前 child.id 过滤，防止短暂残留上一位宝宝的计时器或喂奶状态
    val todayCare = remember(rawTodayCare, child.id) { rawTodayCare.filter { it.childId == child.id } }
    val recentMilk = remember(rawRecentMilk, child.id) { rawRecentMilk.filter { it.childId == child.id } }
    val latestCompletedSleep = remember(rawLatestCompletedSleep, child.id) {
        rawLatestCompletedSleep?.takeIf { it.childId == child.id }
    }
    val latestDiaper = remember(rawLatestDiaper, child.id) {
        rawLatestDiaper?.takeIf { it.childId == child.id }
    }
    val childSolidLogs = remember(rawAllSolid, child.id) { rawAllSolid.filter { it.childId == child.id && it.kind == CareKind.SOLID } }
    val childMedical = remember(rawMedical, child.id) { rawMedical.filter { it.childId == child.id } }
    val solidFoodCount = remember(childSolidLogs) { SolidFoodLedger.build(childSolidLogs).foods.size }

    val latestMilk = recentMilk.firstOrNull()
    val topMilkAmounts = remember(recentMilk) { CareQuickHelper.topThreeMilkAmounts(recentMilk) }
    val nextBreastSide = remember(recentMilk) { CareQuickHelper.nextBreastSide(recentMilk) }
    val hasBreastHistory = remember(recentMilk) { recentMilk.any { it.kind == CareKind.BREAST } }

    // 同步新鲜度状态（O(1) 持久化变更代次判定，每次记账 0 次全表扫描）
    val syncStatus by container.webDavSync.syncStatus.collectAsState()
    val whiteNoiseState by container.whiteNoiseController.state.collectAsState()
    val autoPlayWhiteNoiseOnSleep by container.prefs.whiteNoiseAutoPlayOnSleep.collectAsState()
    val localMutationGen by container.prefs.localMutationGeneration.collectAsState()
    val verifiedMutationGen by container.webDavSync.verifiedMutationGeneration.collectAsState()
    var resumeTick by remember { mutableIntStateOf(0) }
    var freshnessNowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val now = System.currentTimeMillis()
                freshnessNowMillis = now
                careNowMillis = now
                resumeTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 独立于睡眠秒级计时器的精准进位时钟：
    // - 顶部同步新鲜度按自然分钟刷新；
    // - 今日照护（睡眠累计并集、已睡/已清醒、上次奶、上次尿布）按 CareQuickHelper.nextHomeCareTickDelayMs 精确进位，0 秒滞后。
    LaunchedEffect(lifecycleOwner, syncStatus.lastVerifiedSyncAt, resumeTick) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val now = System.currentTimeMillis()
                freshnessNowMillis = now
                val nextMinuteWait = (60_000L - (now % 60_000L)).coerceAtLeast(1_000L)
                delay(nextMinuteWait)
            }
        }
    }

    val activeSleepsForChild = remember(rawActiveSleeps, child.id) {
        rawActiveSleeps.orEmpty().filter { it.childId == child.id && it.end == null }
    }
    LaunchedEffect(
        lifecycleOwner,
        child.id,
        todayStart,
        todayEnd,
        todayCare,
        activeSleepsForChild,
        latestCompletedSleep,
        latestMilk,
        latestDiaper,
        resumeTick,
    ) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val now = System.currentTimeMillis()
                careNowMillis = now
                val waitMs = CareQuickHelper.nextHomeCareTickDelayMs(
                    todaySleepLogs = todayCare,
                    activeSleeps = activeSleepsForChild,
                    latestCompletedSleep = latestCompletedSleep,
                    latestMilk = latestMilk,
                    latestDiaper = latestDiaper,
                    dayStart = todayStart,
                    dayEnd = todayEnd,
                    nowMillis = now,
                )
                delay(waitMs)
            }
        }
    }

    val effectiveLocalFingerprint = remember(syncStatus.isConfigured, syncStatus.lastVerifiedFingerprint, localMutationGen, verifiedMutationGen) {
        when {
            !syncStatus.isConfigured -> null
            verifiedMutationGen >= 0L && localMutationGen == verifiedMutationGen -> syncStatus.lastVerifiedFingerprint
            else -> "dirty_gen_$localMutationGen"
        }
    }

    val syncFreshness = remember(syncStatus, effectiveLocalFingerprint, freshnessNowMillis) {
        SyncFreshnessPolicy.resolve(syncStatus, effectiveLocalFingerprint, freshnessNowMillis)
    }

    val nowMillis = careNowMillis
    val sleepPresentation = remember(child.id, rawActiveSleeps) {
        ActiveSleepPresentation.resolve(
            expectedChildId = child.id,
            activeTimers = rawActiveSleeps,
        )
    }
    val illnessHandover = remember(childMedical, nowMillis) {
        IllnessHelper.activeHandoverSummary(childMedical, nowMillis)
    }

    var quickCareSheetKind by remember(child.id) { mutableStateOf<String?>(null) }
    var editingCareLog by remember(child.id) { mutableStateOf<CareLog?>(null) }
    var isSavingCare by remember(child.id) { mutableStateOf(false) }
    var inspectingHandoverLog by remember(child.id) { mutableStateOf<Pair<String, CareLog>?>(null) }
    var lastQuickTapAt by remember { mutableLongStateOf(0L) }

    // 一键直记 + 触感反馈 + 3秒防误触撤销 Snackbar
    fun quickLogCare(log: CareLog, toastLabel: String) {
        val now = System.currentTimeMillis()
        if (now - lastQuickTapAt < 350L) return
        lastQuickTapAt = now
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        scope.launch {
            val savedId = try {
                container.repo.saveCare(log)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (t: Throwable) {
                snackbarHostState.currentSnackbarData?.dismiss()
                snackbarHostState.showSnackbar("保存失败，请重试：${t.message ?: "未知错误"}")
                return@launch
            }
            if (savedId <= 0L) {
                snackbarHostState.currentSnackbarData?.dismiss()
                snackbarHostState.showSnackbar("该记录已被同步删除")
                return@launch
            }
            val persisted = log.copy(id = savedId)
            snackbarHostState.currentSnackbarData?.dismiss()
            val res = snackbarHostState.showSnackbar(
                message = "已记录：$toastLabel",
                actionLabel = "撤销",
                duration = SnackbarDuration.Short,
            )
            if (res == SnackbarResult.ActionPerformed) {
                container.repo.deleteCare(persisted)
            }
        }
    }

    val avatarPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val path = container.photoStore.importFromUri(uri)
                if (path != null) container.repo.updateChildAvatar(child, path)
            }
        }
    }

    val vaccineCatalog by produceState<com.family.babygrowth.data.vaccine.VaccineCatalog?>(initialValue = null) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { container.vaccineCatalog }
    }
    val vaccinePlans = remember(child, vacRecords, vacOptions, today, vaccineCatalog) {
        val cat = vaccineCatalog ?: return@remember emptyList()
        VaccineScheduler.planFor(child, cat, vacRecords, vacOptions, today)
    }
    val nextDue = remember(vaccinePlans) { VaccineScheduler.nextDue(vaccinePlans) }
    val overdueCount = vaccinePlans.count { it.status == DoseStatus.OVERDUE }
    val doneVacCount = vaccinePlans.count { it.status == DoseStatus.DONE }
    val totalVacCount = vaccinePlans.count { it.status != DoseStatus.SKIPPED && it.status != DoseStatus.EXPIRED }.coerceAtLeast(1)

    val daysOld = ChronoUnit.DAYS.between(LocalDate.ofEpochDay(child.birthDay), today).coerceAtLeast(0)
    val latestWeight = remember(rawLatestWeight, child.id) { rawLatestWeight?.takeIf { it.childId == child.id } }
    val latestHeight = remember(rawLatestHeight, child.id) { rawLatestHeight?.takeIf { it.childId == child.id } }
    val weightTable by produceState<com.family.babygrowth.data.growth.WhoLmsTable?>(initialValue = null) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { container.whoLms.table(GrowthMetric.WEIGHT) }
    }
    val heightTable by produceState<com.family.babygrowth.data.growth.WhoLmsTable?>(initialValue = null) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { container.whoLms.table(GrowthMetric.HEIGHT) }
    }

    val todayMilks = remember(todayCare, todayStart, todayEnd) {
        todayCare.filter { CareKind.isMilk(it.kind) && it.start in todayStart until todayEnd }
    }
    val milkCount = todayMilks.size
    val breastCount = todayMilks.count { it.kind == CareKind.BREAST }
    val milkMl = todayMilks.sumOf { it.amountMl ?: 0 }
    val sleepSummary = remember(todayCare, todayStart, todayEnd, nowMillis) {
        CareQuickHelper.todaySleepSummary(todayCare, todayStart, todayEnd, nowMillis)
    }
    val sleepMins = sleepSummary.minutes
    val sleepSessionCount = sleepSummary.sessionCount
    val todayDiapers = todayCare.filter { it.kind == CareKind.DIAPER && it.start in todayStart until todayEnd }
    val wetCount = todayDiapers.count { it.diaper == "WET" || it.diaper == "BOTH" }
    val dirtyCount = todayDiapers.count { it.diaper == "DIRTY" || it.diaper == "BOTH" }

    val familyMembers by container.repo.familyMembers.collectAsState(initial = emptyList())
    val activeMember by container.repo.activeFamilyMember.collectAsState(initial = null)
    var showIdentityPicker by remember { mutableStateOf(false) }

    val dockPadding = LocalFloatingDockPadding.current
    val homeCfg = LocalConfiguration.current
    val homeDensity = LocalDensity.current
    val homeWindowWidthDp = with(homeDensity) { LocalWindowInfo.current.containerSize.width.toDp().value }
    val ultraCompactHeader = homeWindowWidthDp < 360f || homeCfg.fontScale >= 1.4f

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        AmbientTopWash()

        LazyColumn(
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 24.dp + dockPadding),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
        ) {
            item(key = "top_identity_bar") {
                val syncChipClick: () -> Unit = {
                    when {
                        syncFreshness.opensConfig -> onOpenCloudSync()
                        syncFreshness.canTapPause -> {
                            container.webDavSync.pauseSync()
                            scope.launch {
                                snackbarHostState.currentSnackbarData?.dismiss()
                                snackbarHostState.showSnackbar("已暂停同步，下次将按文件断点继续")
                            }
                        }
                        syncFreshness.canTapRefresh -> {
                            scope.launch {
                                container.webDavSync.resumeSync()
                            }
                        }
                    }
                }
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        HomeTitleWithSyncStatus(
                            display = syncFreshness,
                            onClick = syncChipClick,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(8.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                    .clickable(onClick = onToggleTheme),
                            ) {
                                Icon(
                                    imageVector = if (isDarkTheme) AppIcons.Sun else AppIcons.SleepMoon,
                                    contentDescription = if (isDarkTheme) "切换浅色模式" else "切换深色模式",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                    .clickable(onClick = onOpenShareCard),
                            ) {
                                Icon(
                                    imageVector = AppIcons.ShareCard,
                                    contentDescription = "生成纪念卡",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                            if (!ultraCompactHeader) {
                                FamilyIdentitySwitcherChip(
                                    activeMember = activeMember,
                                    photoStore = container.photoStore,
                                    onClick = { showIdentityPicker = true },
                                )
                            }
                        }
                    }
                    if (readyUpdate != null || ultraCompactHeader) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            readyUpdate?.let { ready ->
                                UpdateReadyHeaderChip(
                                    ready = ready,
                                    onClick = { onInstallReadyUpdate(ready) },
                                )
                            }
                            if (ultraCompactHeader) {
                                FamilyIdentitySwitcherChip(
                                    activeMember = activeMember,
                                    photoStore = container.photoStore,
                                    onClick = { showIdentityPicker = true },
                                )
                            }
                        }
                    }
                }
            }

            // 1. 紧凑流光画册封面（T1 主琉璃材质）
            item(key = "hero") {
                BabyHeroCard(
                    child = child,
                    allChildren = allChildren,
                    daysOld = daysOld,
                    photoStore = container.photoStore,
                    weightText = latestWeight?.weightKg?.let { w ->
                        val p = weightTable?.assess(child.gender, (latestWeight.day - child.birthDay).toInt(), w)?.shortLabel()
                        "${"%.2f".format(w)} kg" + (p?.let { " · $it" } ?: "")
                    } ?: "点击记录",
                    weightDateLabel = latestWeight?.let { measureDateTag(it.day, child.birthDay) } ?: "未测量",
                    heightText = latestHeight?.heightCm?.let { h ->
                        val p = heightTable?.assess(child.gender, (latestHeight.day - child.birthDay).toInt(), h)?.shortLabel()
                        "${"%.1f".format(h)} cm" + (p?.let { " · $it" } ?: "")
                    } ?: "点击记录",
                    heightDateLabel = latestHeight?.let { measureDateTag(it.day, child.birthDay) } ?: "未测量",
                    onAvatarClick = {
                        avatarPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    onSelectChild = onSelectChild,
                    onOpenGrowth = onOpenGrowth,
                )
            }

            // 1.5 生病/发烧 24 小时交接条（健康期自动隐藏，零打扰）
            if (illnessHandover != null) {
                item(key = "illness_handover") {
                    IllnessHandoverCard(
                        summary = illnessHandover,
                        nowMillis = nowMillis,
                        onOpenTimeline = { onOpenIllness(false) },
                        onQuickRecord = { onOpenIllness(true) },
                    )
                }
            }

            // 2. 去卡片汤「今日照护」主舞台（紧凑三格大数字 + T3 唯一主按钮推荐侧）
            item(key = "care") {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "今日照护",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (sleepPresentation.mode !is HomeSleepBannerMode.SingleActive) {
                                val wnPlaying = whiteNoiseState.status == WhiteNoisePlaybackStatus.PLAYING ||
                                    whiteNoiseState.status == WhiteNoisePlaybackStatus.STARTING
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                                        .clip(RoundedCornerShape(AppRadius.Pill))
                                        .clickable(role = Role.Button, onClick = onOpenWhiteNoise)
                                        .semantics(mergeDescendants = true) {
                                            role = Role.Button
                                            contentDescription = if (wnPlaying) "白噪声播放中，点击调整" else "打开睡眠白噪声"
                                        },
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(AppRadius.Pill),
                                        color = if (wnPlaying) sem.accentSleepBg else MaterialTheme.colorScheme.surfaceContainerLow,
                                        border = BorderStroke(
                                            0.8.dp,
                                            sem.accentSleep.copy(alpha = if (wnPlaying) 0.48f else 0.24f),
                                        ),
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                        ) {
                                            Icon(
                                                imageVector = AppIcons.SoundWave,
                                                contentDescription = null,
                                                tint = sem.accentSleep,
                                                modifier = Modifier.size(15.dp),
                                            )
                                            Text(
                                                text = if (wnPlaying) whiteNoiseState.sound.label else "白噪声",
                                                style = MaterialTheme.typography.labelLarge,
                                                color = sem.accentSleep,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                                    .clip(RoundedCornerShape(AppRadius.Pill))
                                    .clickable(role = Role.Button, onClick = { onOpenCare(null) })
                                    .semantics(mergeDescendants = true) {
                                        role = Role.Button
                                        contentDescription = "打开完整照护手账"
                                    },
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(AppRadius.Pill),
                                    color = sem.brandContainer.copy(alpha = if (sem.isDark) 0.55f else 0.72f),
                                    border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.primary.copy(alpha = if (sem.isDark) 0.34f else 0.22f)),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                    ) {
                                        Text(
                                            text = "完整手账",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = sem.onBrandContainer,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                        Icon(
                                            imageVector = JournalIcons.ChevronRight,
                                            contentDescription = null,
                                            tint = sem.onBrandContainer,
                                            modifier = Modifier.size(15.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 睡眠进行中时保留显眼的结束计时条（内嵌入睡时刻与次级白噪声快捷胶囊）
                    when (val mode = sleepPresentation.mode) {
                        is HomeSleepBannerMode.SingleActive -> {
                            ActiveTimerBanner(
                                timer = mode.timer,
                                today = today,
                                whiteNoiseState = whiteNoiseState,
                                onOpenWhiteNoise = onOpenWhiteNoise,
                                onOpenCare = { onOpenCare(com.family.babygrowth.ui.care.CARE_ACTION_FILTER_SLEEP) },
                                onStop = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    val timerId = mode.timer.id
                                    scope.launch {
                                        val ended = container.repo.stopActiveSleepTimer(timerId, System.currentTimeMillis())
                                        if (ended?.end != null) {
                                            val mins = ((ended.end - ended.start) / 60_000L).coerceAtLeast(1)
                                            snackbarHostState.showSnackbar("宝宝醒啦，本次睡了 ${Formatters.durationMinutes(mins)}")
                                        } else {
                                            snackbarHostState.showSnackbar("该计时已更新")
                                        }
                                    }
                                },
                            )
                        }
                        is HomeSleepBannerMode.MultipleActive -> {
                            MultipleActiveTimersBanner(
                                count = mode.count,
                                onOpenCare = { onOpenCare(com.family.babygrowth.ui.care.CARE_ACTION_FILTER_SLEEP) },
                            )
                        }
                        HomeSleepBannerMode.Loading, HomeSleepBannerMode.LastFeed -> Unit
                    }

                    val handover = remember(latestMilk, activeSleepsForChild, latestCompletedSleep, latestDiaper, nowMillis) {
                        CareQuickHelper.buildHomeHandover(
                            latestMilk = latestMilk,
                            activeSleeps = activeSleepsForChild,
                            latestCompletedSleep = latestCompletedSleep,
                            latestDiaper = latestDiaper,
                            nowMillis = nowMillis,
                        )
                    }

                    // 紧凑比例三格今日总结（T4 纯净哑光语义浅底，聚焦今日明细不截断）
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                    ) {
                        val milkSub = listOfNotNull(
                            if (breastCount > 0) "母乳${breastCount}次" else null,
                            if (milkMl > 0) "${milkMl}ml" else null,
                        ).joinToString(" · ").ifBlank { "今日累计" }
                        val sleepSub = CareQuickHelper.formatSleepCaption(sleepSessionCount)
                        val diaperSub = if (todayDiapers.isEmpty()) "今日累计" else "嘘$wetCount · 便$dirtyCount"

                        CareMetricTile(
                            icon = AppIcons.MilkBottle,
                            label = "喂奶",
                            value = "${milkCount}次",
                            caption = milkSub,
                            accent = sem.accentMilk,
                            containerBg = sem.accentMilkBg,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            onClick = {
                                editingCareLog = null
                                quickCareSheetKind = CareKind.FORMULA
                            },
                        )
                        CareMetricTile(
                            icon = AppIcons.SleepMoon,
                            label = "睡眠",
                            value = Formatters.durationMinutes(sleepMins),
                            caption = sleepSub,
                            accent = sem.accentSleep,
                            containerBg = sem.accentSleepBg,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            onClick = {
                                editingCareLog = null
                                quickCareSheetKind = CareKind.SLEEP
                            },
                        )
                        CareMetricTile(
                            icon = AppIcons.Diaper,
                            label = "尿布",
                            value = "${todayDiapers.size}次",
                            caption = diaperSub,
                            accent = sem.accentDiaper,
                            containerBg = sem.accentDiaperBg,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            onClick = {
                                editingCareLog = null
                                quickCareSheetKind = CareKind.DIAPER
                            },
                        )
                    }

                    // 轻量单行交接微胶囊（有进行中睡眠时顶部已集中展示秒级计时，此处隐藏睡眠胶囊避免重复；清醒态恢复「已清醒」）
                    val wakeHandoverLog = if (sleepPresentation.mode is HomeSleepBannerMode.LastFeed) latestCompletedSleep else null
                    if (latestMilk != null || wakeHandoverLog != null || latestDiaper != null) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            latestMilk?.let { milkLog ->
                                val detailPart = handover.milkDetail.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
                                HandoverQuickPill(
                                    label = "上次奶 ${handover.milkElapsed}$detailPart",
                                    accent = sem.accentMilk,
                                    onClick = { inspectingHandoverLog = "最近一次喂奶" to milkLog },
                                )
                            }
                            wakeHandoverLog?.let { sleepLog ->
                                HandoverQuickPill(
                                    label = "${handover.wakeLabel} ${handover.wakeElapsed}",
                                    accent = sem.accentSleep,
                                    onClick = { inspectingHandoverLog = "最近一次睡眠" to sleepLog },
                                )
                            }
                            latestDiaper?.let { diaperLog ->
                                val detailPart = handover.diaperDetail.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
                                HandoverQuickPill(
                                    label = "上次尿布 ${handover.diaperElapsed}$detailPart",
                                    accent = sem.accentDiaper,
                                    onClick = { inspectingHandoverLog = "最近一次尿布" to diaperLog },
                                )
                            }
                        }
                    }

                    // 快捷母乳左 / 母乳右（轻盈柔光微渐变胶囊 + 独立 48dp 触控热区，通透不沉重）
                    val stackRecommendLabel = homeCfg.fontScale >= 1.25f || homeWindowWidthDp < 360f
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        listOf("L" to "母乳左", "R" to "母乳右").forEach { (sideCode, baseLabel) ->
                            val isRecommended = hasBreastHistory && nextBreastSide == sideCode
                            val pillShape = RoundedCornerShape(AppRadius.Pill)
                            val topGrad = if (isRecommended) {
                                sem.accentMilk.copy(alpha = if (sem.isDark) 0.30f else 0.20f)
                            } else {
                                MaterialTheme.colorScheme.surface
                            }
                            val bottomGrad = if (isRecommended) {
                                sem.accentMilkBg
                            } else {
                                sem.accentMilkBg.copy(alpha = if (sem.isDark) 0.55f else 0.72f)
                            }
                            val borderColor = if (isRecommended) {
                                sem.accentMilk.copy(alpha = if (sem.isDark) 0.55f else 0.45f)
                            } else {
                                sem.accentMilk.copy(alpha = if (sem.isDark) 0.24f else 0.18f)
                            }
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .weight(1f)
                                    .sizeIn(minHeight = 48.dp)
                                    .clip(pillShape)
                                    .clickable(role = Role.Button) {
                                        val now = System.currentTimeMillis()
                                        quickLogCare(
                                            log = CareLog(
                                                childId = child.id,
                                                kind = CareKind.BREAST,
                                                start = now,
                                                end = now,
                                                side = sideCode,
                                            ),
                                            toastLabel = "$baseLabel（${Formatters.time(now)}）",
                                        )
                                    }
                                    .semantics(mergeDescendants = true) {
                                        role = Role.Button
                                        contentDescription = if (isRecommended) "$baseLabel，推荐这一侧" else baseLabel
                                    },
                            ) {
                                Surface(
                                    shape = pillShape,
                                    color = sem.accentMilkBg,
                                    border = BorderStroke(if (isRecommended) 1.0.dp else 0.8.dp, borderColor),
                                    shadowElevation = if (isRecommended) (if (sem.isDark) 3.dp else 2.dp) else 0.dp,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(Brush.verticalGradient(listOf(topGrad, bottomGrad)))
                                            .specularTopRim(
                                                sem.specular,
                                                alpha = if (isRecommended) 0.36f else 0.22f,
                                                insetHorizontal = 14.dp,
                                            ),
                                    ) {
                                        Row(
                                            horizontalArrangement = Arrangement.Center,
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 8.dp, horizontal = 10.dp),
                                        ) {
                                            Icon(
                                                imageVector = AppIcons.MilkBottle,
                                                contentDescription = null,
                                                tint = sem.accentMilk,
                                                modifier = Modifier.size(14.dp),
                                            )
                                            Spacer(Modifier.width(5.dp))
                                            if (isRecommended && stackRecommendLabel) {
                                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                    Text(
                                                        text = baseLabel,
                                                        style = MaterialTheme.typography.labelLarge,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = sem.accentMilk,
                                                        textAlign = TextAlign.Center,
                                                        maxLines = 1,
                                                    )
                                                    Text(
                                                        text = "推荐",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = sem.accentMilk.copy(alpha = 0.85f),
                                                        textAlign = TextAlign.Center,
                                                        maxLines = 1,
                                                    )
                                                }
                                            } else {
                                                Text(
                                                    text = baseLabel,
                                                    style = MaterialTheme.typography.labelLarge,
                                                    fontWeight = if (isRecommended) FontWeight.Bold else FontWeight.SemiBold,
                                                    color = sem.accentMilk,
                                                    textAlign = TextAlign.Center,
                                                    maxLines = 1,
                                                )
                                                if (isRecommended) {
                                                    Spacer(Modifier.width(5.dp))
                                                    Surface(
                                                        shape = RoundedCornerShape(AppRadius.Pill),
                                                        color = sem.accentMilk.copy(alpha = if (sem.isDark) 0.28f else 0.16f),
                                                    ) {
                                                        Text(
                                                            text = "推荐",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            fontWeight = FontWeight.SemiBold,
                                                            color = sem.accentMilk,
                                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 3. 「下一针疫苗」精致悬浮卡片（回归卡片式层次 + 顶部克制状态微晕）
            item(key = "vaccine") {
                val vaccineAccentWash = when {
                    overdueCount > 0 -> sem.statusOverdueBg
                    nextDue != null && nextDue.status == DoseStatus.DUE_SOON -> sem.statusSoonBg
                    else -> null
                }
                KeepsakeSurfaceCard(
                    onClick = { onOpenVaccine(false) },
                    accentWash = vaccineAccentWash,
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(15.dp),
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = "下一针疫苗 · $doneVacCount/$totalVacCount",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    when {
                                        overdueCount > 0 -> StatusBadge("待补录/补种 ${overdueCount} 剂", sem.statusOverdue, sem.statusOverdueBg)
                                        nextDue != null && nextDue.status == DoseStatus.DUE_SOON -> StatusBadge("即将到期", sem.statusSoon, sem.statusSoonBg)
                                        else -> StatusBadge("进度良好", sem.statusDone, sem.statusDoneBg)
                                    }
                                }
                                if (nextDue != null) {
                                    Text(
                                        text = "${nextDue.vaccine.name}（第${nextDue.dose.n}/${nextDue.totalDoses}剂）",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onBackground,
                                    )
                                    val dueDesc = when {
                                        nextDue.daysUntilDue < 0 -> "计划 ${Formatters.date(nextDue.plannedDate)}（已过 ${-nextDue.daysUntilDue} 天）"
                                        nextDue.daysUntilDue == 0L -> "计划今天接种（${Formatters.date(nextDue.plannedDate)}）"
                                        else -> "计划 ${Formatters.date(nextDue.plannedDate)}（还有 ${nextDue.daysUntilDue} 天）"
                                    }
                                    Text(
                                        text = dueDesc,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (nextDue.daysUntilDue < 0) sem.statusOverdue else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                } else {
                                    Text("当前计划内的疫苗均已完成！", style = MaterialTheme.typography.bodyMedium, color = sem.statusDone)
                                }
                            }
                            Icon(
                                imageVector = JournalIcons.ChevronRight,
                                contentDescription = "查看疫苗时间线",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp),
                            )
                        }

                        if (overdueCount >= 2) {
                            Surface(
                                onClick = { onOpenVaccine(true) },
                                shape = RoundedCornerShape(AppRadius.Control),
                                color = sem.brandContainer,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                ) {
                                    Text(
                                        "前面几月龄的疫苗已经打过了？",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = sem.onBrandContainer,
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        Text(
                                            "一键批量补录",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = sem.brandText,
                                        )
                                        Icon(
                                            imageVector = JournalIcons.ChevronRight,
                                            contentDescription = null,
                                            tint = sem.brandText,
                                            modifier = Modifier.size(13.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 4. 最新成长手记（明信片装裱画框，矢量图标零 Emoji）
            item(key = "recent_diary") {
                val latest = latestDiary
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "最新手记",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Surface(
                            onClick = { onOpenDiary(true) },
                            shape = RoundedCornerShape(AppRadius.Pill),
                            color = sem.brandContainer,
                        ) {
                            Text(
                                text = "+ 写手记",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = sem.brandText,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
                            )
                        }
                    }

                    KeepsakeSurfaceCard(
                        onClick = { onOpenDiary(false) },
                    ) {
                        Box(modifier = Modifier.padding(14.dp)) {
                            if (latest == null) {
                                Text(
                                    "还没有记录，点右上角「+ 写手记」记录${child.name}的成长瞬间吧。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            } else {
                                val (entry, photos, videos) = latest
                                val leadThumbPath = photos.firstOrNull()?.path ?: videos.firstOrNull()?.posterPath?.takeIf { it.isNotBlank() }
                                val isLeadVideo = photos.isEmpty() && videos.isNotEmpty()
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    leadThumbPath?.let { p ->
                                        val thumbFile = rememberExistingMediaFile(container.photoStore, p)
                                        Box(
                                            modifier = Modifier
                                                .size(66.dp)
                                                .clip(RoundedCornerShape(AppRadius.Control))
                                                .background(
                                                    if (isLeadVideo) Color(0xFF1F242D) else MaterialTheme.colorScheme.surfaceContainerLow,
                                                ),
                                        ) {
                                            if (thumbFile != null) {
                                                AsyncImage(
                                                    model = thumbFile,
                                                    contentDescription = if (isLeadVideo) "视频封面" else "日记缩略图",
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier.fillMaxSize(),
                                                )
                                            }
                                            if (isLeadVideo) {
                                                Box(
                                                    contentAlignment = Alignment.Center,
                                                    modifier = Modifier
                                                        .fillMaxSize()
                                                        .background(Color.Black.copy(alpha = 0.30f)),
                                                ) {
                                                    Icon(
                                                        imageVector = JournalIcons.PlayFilled,
                                                        contentDescription = null,
                                                        tint = Color.White,
                                                        modifier = Modifier.size(18.dp),
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp),
                                            itemVerticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = Formatters.dateTimeWithSeconds(entry.effectiveCreatedAt()),
                                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                            )
                                            if (!entry.milestone.isNullOrBlank()) {
                                                Surface(
                                                    shape = RoundedCornerShape(AppRadius.Pill),
                                                    color = sem.stampBg,
                                                ) {
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                                    ) {
                                                        Icon(
                                                            imageVector = JournalIcons.MilestoneStar,
                                                            contentDescription = null,
                                                            tint = sem.stamp,
                                                            modifier = Modifier.size(10.dp),
                                                        )
                                                        Text(
                                                            text = entry.milestone,
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = sem.stamp,
                                                            fontWeight = FontWeight.SemiBold,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                        val fallbackLabel = when {
                                            photos.isNotEmpty() && videos.isNotEmpty() -> "共 ${photos.size} 张照片 · ${videos.size} 段视频"
                                            videos.isNotEmpty() -> "共 ${videos.size} 段高清视频"
                                            else -> "共 ${photos.size} 张照片"
                                        }
                                        Text(
                                            text = entry.title.ifBlank { entry.content.ifBlank { fallbackLabel } },
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (entry.title.isNotBlank() && entry.content.isNotBlank()) {
                                            Text(
                                                text = entry.content,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 悬浮撤销提示条（自动抬高到悬浮 Dock 上方）
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(start = 14.dp, end = 14.dp, bottom = dockPadding + 6.dp),
        )
    }

    inspectingHandoverLog?.let { (headerTitle, log) ->
        val timeText = Formatters.dateTime(log.start)
        val detailLine = when {
            CareKind.isMilk(log.kind) -> buildString {
                append(CareKind.label(log.kind))
                log.side?.let { append(" · ${CareKind.sideLabel(it)}") }
                log.amountMl?.let { append(" · ${it} ml") }
            }
            log.kind == CareKind.SLEEP -> {
                val mins = log.end?.let { ((it - log.start) / 60_000L).coerceAtLeast(1L) } ?: 0L
                val endPart = log.end?.let { " – ${Formatters.time(it)}" }.orEmpty()
                "睡眠${if (mins > 0L) " ${Formatters.durationMinutes(mins)}" else ""}$endPart"
            }
            log.kind == CareKind.DIAPER -> "换尿布 · ${CareKind.diaperLabel(log.diaper)}"
            else -> CareKind.label(log.kind)
        }
        val targetKind = if (log.kind == CareKind.BOTTLE) CareKind.FORMULA else log.kind
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { inspectingHandoverLog = null },
            title = { Text(headerTitle, style = MaterialTheme.typography.titleMedium) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(detailLine, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    Text("记录时间：$timeText", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (log.note.isNotBlank()) {
                        Text("备注：${log.note}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            },
            confirmButton = {
                androidx.compose.material3.TextButton(
                    onClick = {
                        inspectingHandoverLog = null
                        editingCareLog = null
                        quickCareSheetKind = targetKind
                    },
                ) { Text("再记一笔") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(
                    onClick = {
                        inspectingHandoverLog = null
                        editingCareLog = log
                        quickCareSheetKind = targetKind
                    },
                ) { Text("编辑此条") }
            },
        )
    }

    quickCareSheetKind?.let { kind ->
        var careSaveError by remember(kind, editingCareLog?.id) { mutableStateOf<String?>(null) }
        CareAddSheet(
            childId = child.id,
            kind = kind,
            editing = editingCareLog,
            suggestedMilkAmounts = topMilkAmounts,
            defaultBreastSide = nextBreastSide,
            hasActiveSleepTimer = !sleepPresentation.canStartInstantSleep,
            existingSolidLogs = childSolidLogs,
            solidHistoryLoaded = true,
            isSaving = isSavingCare,
            saveErrorText = careSaveError,
            autoPlayWhiteNoiseOnSleep = autoPlayWhiteNoiseOnSleep,
            onAutoPlayWhiteNoiseOnSleepChanged = { enabled ->
                container.prefs.setWhiteNoiseAutoPlayOnSleep(enabled)
            },
            onStartSleepTimer = { log, playWhiteNoise ->
                if (isSavingCare) return@CareAddSheet
                scope.launch {
                    isSavingCare = true
                    careSaveError = null
                    var failedMsg: String? = null
                    val saved = try {
                        container.repo.startActiveSleepIfNone(
                            childId = log.childId,
                            startMillis = log.start,
                            note = log.note,
                        )
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (t: Throwable) {
                        failedMsg = "保存失败，请重试：${t.message ?: "未知错误"}"
                        null
                    } finally {
                        isSavingCare = false
                    }
                    if (failedMsg != null) {
                        careSaveError = failedMsg
                        return@launch
                    }
                    quickCareSheetKind = null
                    editingCareLog = null
                    if (saved == null) {
                        snackbarHostState.showSnackbar("已有进行中的睡眠计时")
                    } else if (playWhiteNoise && lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                        val ok = container.whiteNoiseController.play(
                            timerMode = WhiteNoiseTimerMode.FOLLOW_SLEEP,
                            boundSleep = BoundSleepTarget(
                                childId = saved.childId,
                                careLogId = saved.id,
                                careLogSyncId = saved.syncId,
                                childName = child.name,
                            ),
                        )
                        if (!ok) {
                            snackbarHostState.showSnackbar("睡眠已记录，白噪声未能播放")
                        }
                    }
                }
            },
            onDismiss = {
                careSaveError = null
                quickCareSheetKind = null
                editingCareLog = null
            },
            onQuickSave = { log, label ->
                careSaveError = null
                quickCareSheetKind = null
                editingCareLog = null
                quickLogCare(log, label)
            },
            onSave = { log ->
                if (isSavingCare) return@CareAddSheet
                scope.launch {
                    isSavingCare = true
                    careSaveError = null
                    var failedMsg: String? = null
                    val savedId = try {
                        container.repo.saveCare(log)
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (t: Throwable) {
                        failedMsg = "保存失败，请重试：${t.message ?: "未知错误"}"
                        0L
                    } finally {
                        isSavingCare = false
                    }
                    if (failedMsg != null) {
                        careSaveError = failedMsg
                        return@launch
                    }
                    if (savedId == BabyRepository.SAVE_CARE_CONFLICT) {
                        careSaveError = "该记录已被修改，请重新打开核对后再保存"
                        return@launch
                    }
                    if (log.id > 0L && savedId <= 0L) {
                        snackbarHostState.showSnackbar("该记录已被家人同步删除，无法保存修改")
                    }
                    quickCareSheetKind = null
                    editingCareLog = null
                }
            },
        )
    }

    if (showIdentityPicker) {
        FamilyIdentityPickerSheet(
            members = familyMembers,
            activeMemberSyncId = activeMember?.syncId,
            photoStore = container.photoStore,
            onSelectExisting = { m ->
                container.repo.selectLocalMember(m.syncId)
                showIdentityPicker = false
            },
            onSelectPresetRole = { role ->
                showIdentityPicker = false
                scope.launch { container.repo.selectOrEnsureRole(role) }
            },
            onCreateCustomRole = { role, customName ->
                showIdentityPicker = false
                scope.launch { container.repo.selectOrEnsureRole(role, customName) }
            },
            onClearIdentity = {
                container.repo.selectLocalMember(null)
                showIdentityPicker = false
            },
            onDismiss = { showIdentityPicker = false },
        )
    }
}

private fun measureDateTag(measureDay: Long, birthDay: Long): String {
    val d = LocalDate.ofEpochDay(measureDay)
    val md = "%02d/%02d".format(d.monthValue, d.dayOfMonth)
    return if (measureDay == birthDay) "出生 $md" else md
}

@Composable
private fun BabyHeroCard(
    child: Child,
    allChildren: List<Child>,
    daysOld: Long,
    photoStore: com.family.babygrowth.data.PhotoStore,
    weightText: String,
    weightDateLabel: String,
    heightText: String,
    heightDateLabel: String,
    onAvatarClick: () -> Unit,
    onSelectChild: (Long) -> Unit,
    onOpenGrowth: () -> Unit,
) {
    var switcherExpanded by remember { mutableStateOf(false) }
    val sem = AppTheme.colors
    val cfg = LocalConfiguration.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    val windowWidthDp = with(density) { androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width.toDp().value }
    val compactHero = cfg.fontScale >= 1.25f || windowWidthDp < 360f
    val gradient = Brush.linearGradient(
        colors = listOf(
            sem.heroGradientStart,
            sem.heroGradientEnd,
        ),
    )
    val heroShape = RoundedCornerShape(AppRadius.Hero)

    Surface(
        shape = heroShape,
        color = sem.heroGradientStart,
        border = BorderStroke(0.8.dp, sem.specular.copy(alpha = if (sem.isDark) 0.24f else 0.48f)),
        shadowElevation = if (sem.isDark) 8.dp else 5.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(gradient)
                .specularTopRim(sem.specular, alpha = 0.44f, insetHorizontal = 16.dp),
        ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(62.dp)
                        .clip(CircleShape)
                        .background(sem.specular.copy(alpha = 0.52f))
                        .padding(2.5.dp),
                ) {
                    BabyAvatar(
                        child = child,
                        photoStore = photoStore,
                        sizeDp = 57,
                        showCameraBadge = true,
                        onClick = onAvatarClick,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Box {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(enabled = allChildren.size > 1) { switcherExpanded = true },
                        ) {
                            Text(
                                text = child.name,
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                color = sem.heroOnBg,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            if (allChildren.size > 1) {
                                Icon(
                                    Icons.Default.KeyboardArrowDown,
                                    contentDescription = "切换宝宝",
                                    tint = sem.heroMuted,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                        DropdownMenu(expanded = switcherExpanded, onDismissRequest = { switcherExpanded = false }) {
                            allChildren.forEach { c ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            "${c.name}（${Formatters.ageText(c.birthDay)}）",
                                            fontWeight = if (c.id == child.id) FontWeight.Bold else FontWeight.Normal,
                                        )
                                    },
                                    onClick = {
                                        switcherExpanded = false
                                        onSelectChild(c.id)
                                    },
                                )
                            }
                        }
                    }
                    Text(
                        text = "第 ${daysOld + 1} 天 · ${Formatters.ageText(child.birthDay)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = sem.heroMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // 经 12 组 sRGB 对比度实测的半透明玻璃指标条（使用不透明 heroOnBg / heroMuted，对比 >= 6.06:1）
            Surface(
                onClick = onOpenGrowth,
                shape = RoundedCornerShape(14.dp),
                color = sem.heroGlassBg,
                border = BorderStroke(0.8.dp, sem.specular.copy(alpha = if (sem.isDark) 0.22f else 0.36f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (compactHero) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("体重 · $weightDateLabel", style = MaterialTheme.typography.labelSmall, color = sem.heroMuted, maxLines = 1)
                            Text(weightText, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = sem.heroOnBg, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("身长 · $heightDateLabel", style = MaterialTheme.typography.labelSmall, color = sem.heroMuted, maxLines = 1)
                            Text(heightText, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = sem.heroOnBg, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                } else {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min)
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                text = "体重 · $weightDateLabel",
                                style = MaterialTheme.typography.labelSmall,
                                color = sem.heroMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = weightText,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = sem.heroOnBg,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .padding(horizontal = 10.dp)
                                .width(0.8.dp)
                                .fillMaxHeight()
                                .background(sem.heroMuted.copy(alpha = 0.28f)),
                        )
                        Column(
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                text = "身长 · $heightDateLabel",
                                style = MaterialTheme.typography.labelSmall,
                                color = sem.heroMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = heightText,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = sem.heroOnBg,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Icon(
                            imageVector = JournalIcons.ChevronRight,
                            contentDescription = "查看生长曲线",
                            tint = sem.heroMuted,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
            }
        }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun IllnessHandoverCard(
    summary: IllnessHandoverSummary,
    nowMillis: Long,
    onOpenTimeline: () -> Unit,
    onQuickRecord: () -> Unit,
) {
    val sem = AppTheme.colors
    val isHighFever = (summary.latestTempC ?: 0.0) >= IllnessPreset.HIGH_FEVER_REF_C
    val accentFg = if (isHighFever) sem.statusOverdue else sem.statusSoon
    val accentBg = if (isHighFever) sem.statusOverdueBg else sem.statusSoonBg

    KeepsakeSurfaceCard(
        onClick = onOpenTimeline,
        shape = RoundedCornerShape(18.dp),
        accentWash = accentBg,
        borderColor = accentFg.copy(alpha = 0.55f),
        borderWidth = 1.2.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FlowRow(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(6.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                StatusBadge(text = "发烧 / 用药交接（近24h）", fg = accentFg, bg = accentBg)
                Text(
                    text = "病程与摘要 ›",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            summary.latestMedName?.let { medName ->
                val elapsedMin = summary.elapsedMedMinutes(nowMillis) ?: 0L
                val doseSuffix = summary.latestMedDose?.let { " $it" } ?: ""
                val recSuffix = summary.latestMedRecordedBy.takeIf { it.isNotBlank() }?.let { " · ${it}记" }.orEmpty()
                Text(
                    text = "距上次用药（$medName$doseSuffix）已过 ${Formatters.durationMinutes(elapsedMin)}$recSuffix",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            summary.latestTempC?.let { temp ->
                val elapsedMin = summary.elapsedTempMinutes(nowMillis) ?: 0L
                val site = MeasureSite.label(summary.latestTempSite)
                val siteSuffix = if (site.isNotEmpty()) "（$site）" else ""
                val agoText = if (elapsedMin == 0L) "刚刚" else "${Formatters.durationMinutes(elapsedMin)}前"
                val recSuffix = summary.latestTempRecordedBy.takeIf { it.isNotBlank() }?.let { " · ${it}记" }.orEmpty()
                Text(
                    text = "最近体温 ${"%.1f".format(temp)}℃$siteSuffix · $agoText$recSuffix",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Surface(
                    onClick = onQuickRecord,
                    shape = RoundedCornerShape(10.dp),
                    color = sem.brandContainer,
                ) {
                    Text(
                        text = "+ 记体温 / 用药",
                        style = MaterialTheme.typography.labelMedium,
                        color = sem.onBrandContainer,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    )
                }
                Text(
                    text = "近24小时已记 ${summary.eventCount24h} 条",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun HomeTitleWithSyncStatus(
    display: SyncFreshnessDisplay,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sem = AppTheme.colors
    val fg = when (display.tone) {
        SyncFreshnessTone.FRESH -> sem.statusDone
        SyncFreshnessTone.PENDING, SyncFreshnessTone.PAUSED -> sem.statusSoon
        SyncFreshnessTone.ERROR -> sem.statusOverdue
        SyncFreshnessTone.SYNCING -> MaterialTheme.colorScheme.primary
        SyncFreshnessTone.UNCONFIGURED, SyncFreshnessTone.NEVER_SYNCED -> sem.statusUpcoming
    }
    val clickable = display.opensConfig || display.canTapRefresh || display.canTapPause
    val talkBackDesc = when {
        display.canTapPause -> "宝宝成长记，${display.label}，点击暂停同步"
        display.isPaused -> "宝宝成长记，${display.label}，点击继续同步"
        display.opensConfig -> "宝宝成长记，${display.label}，点击打开云同步设置"
        clickable -> "宝宝成长记，${display.label}，点击立即同步"
        else -> "宝宝成长记，${display.label}"
    }
    Column(
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
        modifier = modifier
            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = clickable, role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) {
                if (clickable) role = Role.Button
                contentDescription = talkBackDesc
            }
            .padding(end = 4.dp),
    ) {
        Text(
            text = "宝宝成长记",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (display.tone == SyncFreshnessTone.SYNCING) {
                CircularProgressIndicator(
                    color = fg,
                    strokeWidth = 1.5.dp,
                    modifier = Modifier.size(10.dp),
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(fg),
                )
            }
            Text(
                text = display.label,
                style = MaterialTheme.typography.labelSmall,
                color = fg,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (display.canTapRefresh) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = null,
                    tint = fg,
                    modifier = Modifier.size(12.dp),
                )
            }
        }
    }
}

@Composable
private fun UpdateReadyHeaderChip(
    ready: ReadyAppUpdate,
    onClick: () -> Unit,
) {
    val sem = AppTheme.colors
    val versionLabel = ready.manifest.versionName.trim().removePrefix("v").removePrefix("V")
    Box(
        contentAlignment = Alignment.CenterStart,
        modifier = Modifier
            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .clip(RoundedCornerShape(999.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = "新版本 v$versionLabel 已下载就绪，点击开始安装"
            },
    ) {
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = sem.primaryTop,
            shadowElevation = if (sem.isDark) 4.dp else 2.dp,
        ) {
            Box(
                modifier = Modifier
                    .background(Brush.verticalGradient(listOf(sem.primaryTop, sem.primaryBottom)))
                    .specularTopRim(sem.specular, alpha = 0.26f, insetHorizontal = 8.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                ) {
                    Icon(
                        imageVector = AppIcons.UpdateInstall,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(12.dp),
                    )
                    Text(
                        text = "安装 v$versionLabel",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimary,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun ActiveTimerBanner(
    timer: CareLog,
    today: LocalDate,
    whiteNoiseState: WhiteNoiseState = WhiteNoiseState(),
    onOpenWhiteNoise: () -> Unit = {},
    onOpenCare: () -> Unit = {},
    onStop: () -> Unit,
) {
    val sem = AppTheme.colors
    val cfg = LocalConfiguration.current
    val isSleep = timer.kind == CareKind.SLEEP
    val accent = if (isSleep) sem.accentSleep else sem.accentMilk
    val onAccent = if (isSleep) sem.onAccentSleep else sem.onAccentMilk
    val containerBg = if (isSleep) sem.accentSleepBg else sem.accentMilkBg
    val headerText = if (isSleep) {
        "睡眠进行中"
    } else {
        "${CareKind.label(timer.kind)}${timer.side?.let { "（${CareKind.sideLabel(it)}）" } ?: ""} 进行中"
    }
    val startCaption = if (isSleep) "${CareTimeHelper.formatSleepStartShort(timer.start, today)}入睡" else null
    val wnActive = isSleep && (
        whiteNoiseState.status == WhiteNoisePlaybackStatus.PLAYING ||
            whiteNoiseState.status == WhiteNoisePlaybackStatus.STARTING
        )
    val boundToThisSleep = isSleep &&
        whiteNoiseState.timerMode == WhiteNoiseTimerMode.FOLLOW_SLEEP &&
        whiteNoiseState.boundSleep?.matches(timer) == true
    val whiteNoiseLabel = when {
        wnActive && boundToThisSleep -> "${whiteNoiseState.sound.label}·随睡"
        wnActive -> whiteNoiseState.sound.label
        else -> "白噪声"
    }

    @Composable
    fun TimerInfoRow(modifier: Modifier = Modifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = modifier
                .clip(RoundedCornerShape(10.dp))
                .clickable(onClick = onOpenCare)
                .padding(vertical = 1.dp),
        ) {
            Icon(
                imageVector = if (isSleep) AppIcons.SleepMoon else AppIcons.MilkBottle,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(19.dp),
            )
            Column(
                verticalArrangement = Arrangement.spacedBy(1.dp),
                modifier = Modifier.weight(1f, fill = false),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Text(
                        text = headerText,
                        style = MaterialTheme.typography.labelMedium,
                        color = accent,
                        maxLines = 1,
                    )
                    if (startCaption != null) {
                        Text(
                            text = startCaption,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                LiveElapsedDurationText(
                    startMs = timer.start,
                    style = MaterialTheme.typography.titleMedium,
                    color = accent,
                )
            }
        }
    }

    @Composable
    fun WhiteNoiseActionPill(modifier: Modifier = Modifier) {
        if (!isSleep) return
        Surface(
            onClick = onOpenWhiteNoise,
            shape = RoundedCornerShape(999.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = if (sem.isDark) 0.72f else 0.86f),
            border = BorderStroke(0.8.dp, accent.copy(alpha = if (boundToThisSleep || wnActive) 0.55f else 0.28f)),
            modifier = modifier,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
            ) {
                Icon(
                    imageVector = AppIcons.SoundWave,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = whiteNoiseLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = accent,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }

    @Composable
    fun StopSleepActionButton() {
        Button(
            onClick = onStop,
            colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
            contentPadding = PaddingValues(horizontal = 13.dp, vertical = 0.dp),
            shape = RoundedCornerShape(999.dp),
            modifier = Modifier.height(34.dp),
        ) {
            Text(
                text = "结束",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }
    }

    @Composable
    fun TimerActionsRow(
        stacked: Boolean,
        modifier: Modifier = Modifier,
    ) {
        if (stacked) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
                modifier = modifier.fillMaxWidth(),
            ) {
                WhiteNoiseActionPill()
                StopSleepActionButton()
            }
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = modifier,
            ) {
                WhiteNoiseActionPill(modifier = Modifier.widthIn(max = 112.dp))
                StopSleepActionButton()
            }
        }
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = containerBg,
        border = BorderStroke(0.8.dp, accent.copy(alpha = if (sem.isDark) 0.42f else 0.30f)),
        shadowElevation = if (sem.isDark) 3.dp else 2.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            containerBg,
                            MaterialTheme.colorScheme.surface.copy(alpha = if (sem.isDark) 0.25f else 0.35f),
                        ),
                    ),
                )
                .specularTopRim(sem.specular, alpha = 0.24f, insetHorizontal = 12.dp),
        ) {
            val stackActions = cfg.fontScale >= 1.35f || maxWidth < 290.dp
            if (stackActions) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                ) {
                    TimerInfoRow(modifier = Modifier.fillMaxWidth())
                    TimerActionsRow(stacked = true, modifier = Modifier.align(Alignment.End))
                }
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                ) {
                    TimerInfoRow(modifier = Modifier.weight(1f))
                    TimerActionsRow(stacked = false)
                }
            }
        }
    }
}

@Composable
private fun MultipleActiveTimersBanner(
    count: Int,
    onOpenCare: () -> Unit,
) {
    val sem = AppTheme.colors
    Surface(
        onClick = onOpenCare,
        shape = RoundedCornerShape(14.dp),
        color = sem.accentSleepBg,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    imageVector = AppIcons.SleepMoon,
                    contentDescription = null,
                    tint = sem.accentSleep,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = "$count 条睡眠计时中 · 查看",
                    style = MaterialTheme.typography.titleSmall,
                    color = sem.accentSleep,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = "去处理 ›",
                style = MaterialTheme.typography.labelMedium,
                color = sem.accentSleep,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun HandoverQuickPill(
    label: String,
    accent: Color,
    onClick: () -> Unit,
) {
    val sem = AppTheme.colors
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .sizeIn(minWidth = 44.dp, minHeight = 42.dp)
            .clip(RoundedCornerShape(AppRadius.Pill))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) {
                role = Role.Button
            },
    ) {
        Surface(
            shape = RoundedCornerShape(AppRadius.Pill),
            color = accent.copy(alpha = if (sem.isDark) 0.16f else 0.09f),
            border = BorderStroke(0.8.dp, accent.copy(alpha = if (sem.isDark) 0.34f else 0.24f)),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(accent),
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun CareMetricTile(
    icon: ImageVector,
    label: String,
    value: String,
    accent: Color,
    containerBg: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    caption: String = "",
) {
    val sem = AppTheme.colors
    val tileShape = RoundedCornerShape(AppRadius.Card)
    val tileGradient = Brush.verticalGradient(
        colors = listOf(
            containerBg,
            containerBg.copy(alpha = if (sem.isDark) 0.78f else 0.58f),
        ),
    )
    // 较长数值（如「3小时22分」）自适应字号，保证单行完整显示不把孤字「分」折到第二行
    val valueFontSize = when {
        value.length >= 5 -> 16.sp
        value.length >= 4 -> 18.sp
        else -> 20.sp
    }

    Surface(
        onClick = onClick,
        shape = tileShape,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(0.8.dp, accent.copy(alpha = if (sem.isDark) 0.28f else 0.18f)),
        shadowElevation = if (sem.isDark) 3.dp else 1.5.dp,
        modifier = modifier,
    ) {
        Column(
            horizontalAlignment = Alignment.Start,
            verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
            modifier = Modifier
                .fillMaxSize()
                .background(tileGradient)
                .padding(horizontal = 11.dp, vertical = 10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = accent,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(14.dp),
                )
            }
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = valueFontSize,
                    lineHeight = valueFontSize * 1.2f,
                ),
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                softWrap = true,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = caption,
                style = MaterialTheme.typography.labelSmall,
                color = accent,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                softWrap = true,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
