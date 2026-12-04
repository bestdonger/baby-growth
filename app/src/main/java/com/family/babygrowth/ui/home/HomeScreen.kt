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
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import coil3.compose.AsyncImage
import com.family.babygrowth.AppContainer
import com.family.babygrowth.data.CareKind
import com.family.babygrowth.data.CareQuickHelper
import com.family.babygrowth.data.Formatters
import com.family.babygrowth.data.IllnessHandoverSummary
import com.family.babygrowth.data.IllnessHelper
import com.family.babygrowth.data.IllnessPreset
import com.family.babygrowth.data.MeasureSite
import com.family.babygrowth.data.SolidFoodLedger
import com.family.babygrowth.data.db.CareLog
import com.family.babygrowth.data.db.Child
import com.family.babygrowth.data.growth.GrowthMetric
import com.family.babygrowth.data.sync.SyncFreshnessDisplay
import com.family.babygrowth.data.sync.SyncFreshnessPolicy
import com.family.babygrowth.data.sync.SyncFreshnessTone
import com.family.babygrowth.data.vaccine.DoseStatus
import com.family.babygrowth.data.vaccine.VaccineScheduler
import com.family.babygrowth.ui.care.CareAddSheet
import com.family.babygrowth.ui.components.AppIcons
import com.family.babygrowth.ui.components.BabyAvatar
import com.family.babygrowth.ui.components.FamilyIdentityPickerSheet
import com.family.babygrowth.ui.components.FamilyIdentitySwitcherChip
import com.family.babygrowth.ui.components.StatusBadge
import com.family.babygrowth.ui.components.rememberCurrentDate
import com.family.babygrowth.ui.components.startOfDayMillis
import com.family.babygrowth.ui.theme.AppTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.temporal.ChronoUnit

@Composable
fun HomeScreen(
    container: AppContainer,
    child: Child,
    allChildren: List<Child>,
    isDarkTheme: Boolean,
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
) {
    val sem = AppTheme.colors
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val snackbarHostState = remember { SnackbarHostState() }
    val today = rememberCurrentDate()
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
    val localMutationGen by container.prefs.localMutationGeneration.collectAsState()
    val verifiedMutationGen by container.webDavSync.verifiedMutationGeneration.collectAsState()
    var resumeTick by remember { mutableIntStateOf(0) }
    var freshnessNowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                freshnessNowMillis = System.currentTimeMillis()
                resumeTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 独立于睡眠秒级计时器的分钟整点节拍，确保“刚刚同步 → 1 分钟前同步”与分钟级汇总准时更新，不触发每秒整页重组
    LaunchedEffect(syncStatus.lastVerifiedSyncAt, resumeTick) {
        while (true) {
            val now = System.currentTimeMillis()
            freshnessNowMillis = now
            val nextMinuteWait = (60_000L - (now % 60_000L)).coerceAtLeast(1_000L)
            delay(nextMinuteWait)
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

    val nowMillis = freshnessNowMillis
    val sleepPresentation = remember(child.id, rawActiveSleeps, nowMillis) {
        ActiveSleepPresentation.resolve(
            expectedChildId = child.id,
            activeTimers = rawActiveSleeps,
            nowMillis = nowMillis,
        )
    }
    val illnessHandover = remember(childMedical, nowMillis) {
        IllnessHelper.activeHandoverSummary(childMedical, nowMillis)
    }

    var quickCareSheetKind by remember(child.id) { mutableStateOf<String?>(null) }
    var editingCareLog by remember(child.id) { mutableStateOf<CareLog?>(null) }
    var inspectingHandoverLog by remember(child.id) { mutableStateOf<Pair<String, CareLog>?>(null) }
    var lastQuickTapAt by remember { mutableLongStateOf(0L) }

    // 一键直记 + 触感反馈 + 3秒防误触撤销 Snackbar
    fun quickLogCare(log: CareLog, toastLabel: String) {
        val now = System.currentTimeMillis()
        if (now - lastQuickTapAt < 350L) return
        lastQuickTapAt = now
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        scope.launch {
            val savedId = container.repo.saveCare(log)
            val persisted = log.copy(id = if (savedId > 0) savedId else log.id)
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

    val cardBorder = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding(),
    ) {
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item(key = "top_identity_bar") {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "宝宝成长记",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                    )
                    FamilyIdentitySwitcherChip(
                        activeMember = activeMember,
                        photoStore = container.photoStore,
                        onClick = { showIdentityPicker = true },
                    )
                }
            }

            // 1. 宝宝暖萌 Hero 卡片
            item(key = "hero") {
                BabyHeroCard(
                    child = child,
                    allChildren = allChildren,
                    daysOld = daysOld,
                    photoStore = container.photoStore,
                    isDarkTheme = isDarkTheme,
                    onToggleTheme = onToggleTheme,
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
                    onOpenShareCard = onOpenShareCard,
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

            // 2. 今日照护主舞台（同步新鲜度 + 统一睡眠计时 + 可点击三格今日总结 + 极简母乳左/右快记 + 底部直达完整明细）
            item(key = "care") {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = cardBorder,
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.5.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("今日照护", style = MaterialTheme.typography.titleMedium)
                            SyncFreshnessHeaderChip(
                                display = syncFreshness,
                                onClick = {
                                    when {
                                        syncFreshness.opensConfig -> onOpenCloudSync()
                                        syncFreshness.canTapRefresh -> {
                                            scope.launch {
                                                container.webDavSync.syncNow(isBackgroundAuto = false)
                                            }
                                        }
                                    }
                                },
                            )
                        }

                        // 睡眠进行中时保留显眼的结束计时条；下方始终展示全天候交接条（跨午夜、熟睡期均不遮挡上次喂奶与尿布）
                        when (val mode = sleepPresentation.mode) {
                            is HomeSleepBannerMode.SingleActive -> {
                                ActiveTimerBanner(
                                    timer = mode.timer,
                                    elapsedMillis = mode.elapsedMillis,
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

                        val activeSleepsForChild = remember(rawActiveSleeps, child.id) {
                            rawActiveSleeps.orEmpty().filter { it.childId == child.id && it.end == null }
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
                        HomeHandoverStrip(
                            snapshot = handover,
                            isSleeping = activeSleepsForChild.isNotEmpty(),
                            onClickMilk = {
                                if (latestMilk != null) {
                                    inspectingHandoverLog = "最近一次喂奶" to latestMilk
                                } else {
                                    editingCareLog = null
                                    quickCareSheetKind = CareKind.FORMULA
                                }
                            },
                            onClickSleep = {
                                if (activeSleepsForChild.isNotEmpty()) {
                                    onOpenCare(com.family.babygrowth.ui.care.CARE_ACTION_FILTER_SLEEP)
                                } else if (latestCompletedSleep != null) {
                                    inspectingHandoverLog = "最近一次睡眠" to latestCompletedSleep
                                } else {
                                    editingCareLog = null
                                    quickCareSheetKind = CareKind.SLEEP
                                }
                            },
                            onClickDiaper = {
                                if (latestDiaper != null) {
                                    inspectingHandoverLog = "最近一次换尿布" to latestDiaper
                                } else {
                                    editingCareLog = null
                                    quickCareSheetKind = CareKind.DIAPER
                                }
                            },
                        )

                        // 三格今日总结（喂奶 / 睡眠 / 尿布，均可点击弹出对应记录弹窗）
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                        ) {
                            CareMetricTile(
                                icon = AppIcons.MilkBottle,
                                label = "喂奶",
                                value = "${milkCount}次",
                                captionContent = { MilkMetricCaption(breastCount = breastCount, milkMl = milkMl) },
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
                                caption = CareQuickHelper.formatSleepCaption(sleepSessionCount),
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
                                caption = if (todayDiapers.isEmpty()) "今日累计" else "嘘${wetCount} · 便${dirtyCount}",
                                accent = sem.accentDiaper,
                                containerBg = sem.accentDiaperBg,
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                                onClick = {
                                    editingCareLog = null
                                    quickCareSheetKind = CareKind.DIAPER
                                },
                            )
                        }

                        // 快捷方式：仅保留母乳左 / 母乳右（自动高亮推荐侧）
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            listOf("L" to "母乳左", "R" to "母乳右").forEach { (sideCode, baseLabel) ->
                                val isRecommended = hasBreastHistory && nextBreastSide == sideCode
                                val bg = if (isRecommended) sem.accentMilk else sem.accentMilkBg
                                val fg = if (isRecommended) sem.onAccentMilk else sem.accentMilk
                                Surface(
                                    onClick = {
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
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                    color = bg,
                                    modifier = Modifier
                                        .weight(1f)
                                        .sizeIn(minHeight = 48.dp),
                                ) {
                                    Row(
                                        horizontalArrangement = Arrangement.Center,
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(vertical = 12.dp, horizontal = 10.dp),
                                    ) {
                                        Icon(
                                            imageVector = AppIcons.MilkBottle,
                                            contentDescription = null,
                                            tint = fg,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = if (isRecommended) "$baseLabel · 推荐" else baseLabel,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = fg,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }

                        // 底部整行直达完整明细（含 24h 节律、近 7 天趋势与全部历史记录）
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
                        Surface(
                            onClick = { onOpenCare(null) },
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(vertical = 9.dp),
                            ) {
                                Text(
                                    text = "查看完整明细 ›",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                    }
                }
            }

            // 3. 疫苗时间线摘要卡
            item(key = "vaccine") {
                Card(
                    onClick = { onOpenVaccine(false) },
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = cardBorder,
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.5.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(30.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primaryContainer),
                                ) {
                                    Icon(
                                        imageVector = AppIcons.VaccineShield,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(17.dp),
                                    )
                                }
                                Text("疫苗时间线", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "$doneVacCount/$totalVacCount",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            when {
                                overdueCount > 0 -> StatusBadge("待补录/补种 ${overdueCount} 剂", sem.statusOverdue, sem.statusOverdueBg)
                                nextDue != null && nextDue.status == DoseStatus.DUE_SOON -> StatusBadge("即将到期", sem.statusSoon, sem.statusSoonBg)
                                else -> StatusBadge("进度良好", sem.statusDone, sem.statusDoneBg)
                            }
                        }

                        if (nextDue != null) {
                            Text(
                                "${nextDue.vaccine.name}（第${nextDue.dose.n}/${nextDue.totalDoses}剂）",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            val dueDesc = when {
                                nextDue.daysUntilDue < 0 -> "计划 ${Formatters.date(nextDue.plannedDate)}（已过 ${-nextDue.daysUntilDue} 天）"
                                nextDue.daysUntilDue == 0L -> "计划今天接种（${Formatters.date(nextDue.plannedDate)}）"
                                else -> "计划 ${Formatters.date(nextDue.plannedDate)}（还有 ${nextDue.daysUntilDue} 天）"
                            }
                            Text(
                                dueDesc,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (nextDue.daysUntilDue < 0) sem.statusOverdue else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            Text("当前计划内的疫苗均已完成！", style = MaterialTheme.typography.bodyMedium, color = sem.statusDone)
                        }

                        if (overdueCount >= 2) {
                            Surface(
                                onClick = { onOpenVaccine(true) },
                                shape = RoundedCornerShape(12.dp),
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
                                    Text(
                                        "一键批量补录 ›",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = sem.brandText,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 4. 最近成长日记（右上角内置「+ 写日记」，避免首页出现两张重复日记入口）
            item(key = "recent_diary") {
                val latest = latestDiary
                Card(
                    onClick = { onOpenDiary(false) },
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(30.dp)
                                        .clip(CircleShape)
                                        .background(sem.brandContainer),
                                ) {
                                    Icon(
                                        imageVector = AppIcons.DiaryBook,
                                        contentDescription = null,
                                        tint = sem.brandText,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                                Text(
                                    text = "最近成长日记",
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Surface(
                                onClick = { onOpenDiary(true) },
                                shape = RoundedCornerShape(999.dp),
                                color = sem.brandContainer,
                            ) {
                                Text(
                                    text = "+ 写日记",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = sem.brandText,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                )
                            }
                        }
                        if (latest == null) {
                            Text(
                                "还没有记录，点右上角「+ 写日记」记录${child.name}的成长瞬间吧。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            val (entry, photos, videos) = latest
                            val leadThumbPath = photos.firstOrNull()?.path ?: videos.firstOrNull()?.posterPath?.takeIf { it.isNotBlank() }
                            val isLeadVideo = photos.isEmpty() && videos.isNotEmpty()
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    if (!entry.milestone.isNullOrBlank()) {
                                        StatusBadge("★ ${entry.milestone}", sem.brandText, sem.brandContainer)
                                    }
                                    val fallbackLabel = when {
                                        photos.isNotEmpty() && videos.isNotEmpty() -> "共 ${photos.size} 张照片 · ${videos.size} 段视频"
                                        videos.isNotEmpty() -> "共 ${videos.size} 段高清视频"
                                        else -> "共 ${photos.size} 张照片"
                                    }
                                    Text(
                                        entry.title.ifBlank { entry.content.ifBlank { fallbackLabel } },
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        Formatters.dateTime(entry.time),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                leadThumbPath?.let { p ->
                                    container.photoStore.fileOfOrNull(p)?.let { f ->
                                        Box(
                                            modifier = Modifier
                                                .size(58.dp)
                                                .clip(RoundedCornerShape(14.dp)),
                                        ) {
                                            AsyncImage(
                                                model = f,
                                                contentDescription = if (isLeadVideo) "视频封面" else "日记缩略图",
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                            if (isLeadVideo) {
                                                Box(
                                                    contentAlignment = Alignment.Center,
                                                    modifier = Modifier
                                                        .fillMaxSize()
                                                        .background(Color.Black.copy(alpha = 0.28f)),
                                                ) {
                                                    Text("▶", color = Color.White, style = MaterialTheme.typography.labelMedium)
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

        // 悬浮撤销提示条
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 12.dp, vertical = 6.dp),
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
        CareAddSheet(
            childId = child.id,
            kind = kind,
            editing = editingCareLog,
            suggestedMilkAmounts = topMilkAmounts,
            defaultBreastSide = nextBreastSide,
            hasActiveSleepTimer = !sleepPresentation.canStartInstantSleep,
            existingSolidLogs = childSolidLogs,
            solidHistoryLoaded = true,
            onDismiss = {
                quickCareSheetKind = null
                editingCareLog = null
            },
            onQuickSave = { log, label ->
                quickCareSheetKind = null
                editingCareLog = null
                quickLogCare(log, label)
            },
            onSave = { log ->
                scope.launch {
                    val savedId = container.repo.saveCare(log)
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
    isDarkTheme: Boolean,
    onToggleTheme: () -> Unit,
    weightText: String,
    weightDateLabel: String,
    heightText: String,
    heightDateLabel: String,
    onAvatarClick: () -> Unit,
    onSelectChild: (Long) -> Unit,
    onOpenGrowth: () -> Unit,
    onOpenShareCard: () -> Unit,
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
        )
    )

    val heroActions: @Composable () -> Unit = {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onToggleTheme),
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.size(34.dp),
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                        Icon(
                            imageVector = if (isDarkTheme) AppIcons.Sun else AppIcons.SleepMoon,
                            contentDescription = if (isDarkTheme) "切换浅色模式" else "切换深色模式",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                }
            }

            Surface(
                onClick = onOpenShareCard,
                shape = RoundedCornerShape(999.dp),
                color = MaterialTheme.colorScheme.surface,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                ) {
                    Icon(
                        imageVector = AppIcons.ShareCard,
                        contentDescription = "纪念卡",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        "纪念卡",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }

    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
        border = BorderStroke(0.9.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(gradient)
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.55f))
                        .padding(3.dp),
                ) {
                    BabyAvatar(
                        child = child,
                        photoStore = photoStore,
                        sizeDp = 66,
                        showCameraBadge = true,
                        onClick = onAvatarClick,
                    )
                }
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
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
                                color = sem.heroOnBg,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            if (allChildren.size > 1) {
                                Icon(
                                    Icons.Default.KeyboardArrowDown,
                                    contentDescription = "切换宝宝",
                                    tint = sem.heroOnBg,
                                    modifier = Modifier.size(20.dp),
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
                        text = "${Formatters.ageText(child.birthDay)} · 第 ${daysOld + 1} 天",
                        style = MaterialTheme.typography.bodySmall,
                        color = sem.heroOnBg,
                    )
                }

                if (!compactHero) {
                    heroActions()
                }
            }

            if (compactHero) {
                Row(
                    horizontalArrangement = Arrangement.End,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    heroActions()
                }
            }

            Surface(
                onClick = onOpenGrowth,
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.78f),
                border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("最新体重", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                            if (!compactHero) {
                                Text(weightDateLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f), maxLines = 1)
                            }
                        }
                        Text(
                            weightText,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 12.dp)
                            .width(0.8.dp)
                            .fillMaxHeight()
                            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                    )
                    Column(
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("最新身长", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                            if (!compactHero) {
                                Text(heightDateLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f), maxLines = 1)
                            }
                        }
                        Text(
                            heightText,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroStatPill(
    label: String,
    value: String,
    dateTag: String,
    modifier: Modifier = Modifier,
    stackDateLine: Boolean = false,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
        modifier = modifier,
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (stackDateLine) {
                Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                Text(
                    dateTag,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            } else {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    Text(
                        dateTag,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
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

    Card(
        onClick = onOpenTimeline,
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.2.dp, accentFg.copy(alpha = 0.65f)),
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
private fun SyncFreshnessHeaderChip(
    display: SyncFreshnessDisplay,
    onClick: () -> Unit,
) {
    val sem = AppTheme.colors
    val (fg, bg) = when (display.tone) {
        SyncFreshnessTone.FRESH -> sem.statusDone to sem.statusDoneBg
        SyncFreshnessTone.PENDING -> sem.statusSoon to sem.statusSoonBg
        SyncFreshnessTone.ERROR -> sem.statusOverdue to sem.statusOverdueBg
        SyncFreshnessTone.SYNCING ->
            MaterialTheme.colorScheme.onPrimaryContainer to MaterialTheme.colorScheme.primaryContainer
        SyncFreshnessTone.UNCONFIGURED, SyncFreshnessTone.NEVER_SYNCED ->
            sem.statusUpcoming to sem.statusUpcomingBg
    }
    val clickable = display.opensConfig || display.canTapRefresh
    Box(
        contentAlignment = Alignment.CenterEnd,
        modifier = Modifier
            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .clip(RoundedCornerShape(999.dp))
            .clickable(enabled = clickable, onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = if (clickable) "${display.label}，点击操作" else display.label
            },
    ) {
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = bg,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            ) {
                if (display.tone == SyncFreshnessTone.SYNCING) {
                    CircularProgressIndicator(
                        color = fg,
                        strokeWidth = 1.6.dp,
                        modifier = Modifier.size(11.dp),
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
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (display.canTapRefresh) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = null,
                        tint = fg,
                        modifier = Modifier.size(13.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ActiveTimerBanner(
    timer: CareLog,
    elapsedMillis: Long,
    onStop: () -> Unit,
) {
    val sem = AppTheme.colors
    val isSleep = timer.kind == CareKind.SLEEP
    val accent = if (isSleep) sem.accentSleep else sem.accentMilk
    val onAccent = if (isSleep) sem.onAccentSleep else sem.onAccentMilk
    val containerBg = if (isSleep) sem.accentSleepBg else sem.accentMilkBg
    // 独立 1 秒局部时钟：仅重绘计时数字，避免外层整个 HomeScreen 每秒重组（-98% 重组开销）
    var liveNowMillis by remember(timer.id, timer.start, elapsedMillis) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(timer.id, timer.start) {
        while (true) {
            liveNowMillis = System.currentTimeMillis()
            delay(1_000L)
        }
    }
    val sec = ((liveNowMillis - timer.start) / 1000L).coerceAtLeast(0L)
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = containerBg,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(
                    imageVector = if (isSleep) AppIcons.SleepMoon else AppIcons.MilkBottle,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(20.dp),
                )
                Column {
                    Text(
                        "${CareKind.label(timer.kind)}${timer.side?.let { "（${CareKind.sideLabel(it)}）" } ?: ""} 进行中",
                        style = MaterialTheme.typography.labelMedium,
                        color = accent,
                    )
                    Text(
                        Formatters.timerSeconds(sec),
                        style = MaterialTheme.typography.titleMedium,
                        color = accent,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            Button(
                onClick = onStop,
                colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                shape = RoundedCornerShape(999.dp),
            ) {
                Text("结束", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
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
private fun HomeHandoverStrip(
    snapshot: CareQuickHelper.HomeHandoverSnapshot,
    isSleeping: Boolean,
    onClickMilk: () -> Unit,
    onClickSleep: () -> Unit,
    onClickDiaper: () -> Unit,
) {
    val sem = AppTheme.colors
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        HomeHandoverCell(
            title = "上次喂奶",
            primary = snapshot.milkElapsed,
            detail = snapshot.milkDetail,
            accent = sem.accentMilk,
            onClick = onClickMilk,
            modifier = Modifier.weight(1f),
        )
        HomeHandoverCell(
            title = snapshot.wakeLabel,
            primary = snapshot.wakeElapsed,
            detail = snapshot.wakeDetail,
            accent = if (isSleeping) MaterialTheme.colorScheme.primary else sem.accentSleep,
            onClick = onClickSleep,
            modifier = Modifier.weight(1f),
        )
        HomeHandoverCell(
            title = "上次尿布",
            primary = snapshot.diaperElapsed,
            detail = snapshot.diaperDetail,
            accent = sem.accentDiaper,
            onClick = onClickDiaper,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun HomeHandoverCell(
    title: String,
    primary: String,
    detail: String,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier,
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 8.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall,
                color = accent,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = primary,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = detail,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * 两段式微图标排版：单行能放下时左右并排居中，放不下时自动上下居中堆叠。
 * 测量与固有高度计算共享同一像素判定，避免 FlowRow + IntrinsicSize.Max 下的 1px 折行丢行问题。
 */
@Composable
private fun TwoPartCaptionLayout(
    modifier: Modifier = Modifier,
    horizontalGap: Dp = 6.dp,
    verticalGap: Dp = 2.dp,
    content: @Composable () -> Unit,
) {
    val policy = remember(horizontalGap, verticalGap) {
        object : MeasurePolicy {
            override fun MeasureScope.measure(
                measurables: List<Measurable>,
                constraints: Constraints,
            ): MeasureResult {
                if (measurables.size < 2) {
                    val p = measurables.firstOrNull()?.measure(constraints.copy(minWidth = 0, minHeight = 0))
                    val w = (p?.width ?: 0).coerceIn(constraints.minWidth, constraints.maxWidth)
                    val h = (p?.height ?: 0).coerceIn(constraints.minHeight, constraints.maxHeight)
                    return layout(w, h) { p?.placeRelative((w - p.width) / 2, (h - p.height) / 2) }
                }
                val hGap = horizontalGap.roundToPx()
                val vGap = verticalGap.roundToPx()
                val w0 = measurables[0].maxIntrinsicWidth(Constraints.Infinity)
                val w1 = measurables[1].maxIntrinsicWidth(Constraints.Infinity)
                val childConstraints = constraints.copy(minWidth = 0, minHeight = 0)
                val singleRow = constraints.maxWidth == Constraints.Infinity || w0 + hGap + w1 <= constraints.maxWidth
                val p0 = measurables[0].measure(childConstraints)
                val p1 = measurables[1].measure(childConstraints)
                if (singleRow) {
                    val totalW = p0.width + hGap + p1.width
                    val totalH = maxOf(p0.height, p1.height)
                    val w = totalW.coerceIn(constraints.minWidth, constraints.maxWidth)
                    val h = totalH.coerceIn(constraints.minHeight, constraints.maxHeight)
                    val startX = ((w - totalW) / 2).coerceAtLeast(0)
                    return layout(w, h) {
                        p0.placeRelative(startX, (h - p0.height) / 2)
                        p1.placeRelative(startX + p0.width + hGap, (h - p1.height) / 2)
                    }
                } else {
                    val totalW = maxOf(p0.width, p1.width)
                    val totalH = p0.height + vGap + p1.height
                    val w = totalW.coerceIn(constraints.minWidth, constraints.maxWidth)
                    val h = totalH.coerceIn(constraints.minHeight, constraints.maxHeight)
                    val startY = ((h - totalH) / 2).coerceAtLeast(0)
                    return layout(w, h) {
                        p0.placeRelative(((w - p0.width) / 2).coerceAtLeast(0), startY)
                        p1.placeRelative(((w - p1.width) / 2).coerceAtLeast(0), startY + p0.height + vGap)
                    }
                }
            }

            override fun IntrinsicMeasureScope.minIntrinsicWidth(
                measurables: List<IntrinsicMeasurable>,
                height: Int,
            ): Int = measurables.maxOfOrNull { it.minIntrinsicWidth(height) } ?: 0

            override fun IntrinsicMeasureScope.maxIntrinsicWidth(
                measurables: List<IntrinsicMeasurable>,
                height: Int,
            ): Int {
                if (measurables.isEmpty()) return 0
                val hGap = horizontalGap.roundToPx()
                return measurables.sumOf { it.maxIntrinsicWidth(height) } + hGap * (measurables.size - 1)
            }

            private fun IntrinsicMeasureScope.intrinsicHeightFor(
                measurables: List<IntrinsicMeasurable>,
                width: Int,
                measureHeight: (IntrinsicMeasurable, Int) -> Int,
            ): Int {
                if (measurables.isEmpty()) return 0
                if (measurables.size == 1) return measureHeight(measurables[0], width)
                val hGap = horizontalGap.roundToPx()
                val vGap = verticalGap.roundToPx()
                val w0 = measurables[0].maxIntrinsicWidth(Constraints.Infinity)
                val w1 = measurables[1].maxIntrinsicWidth(Constraints.Infinity)
                return if (width == Constraints.Infinity || w0 + hGap + w1 <= width) {
                    maxOf(measureHeight(measurables[0], width), measureHeight(measurables[1], width))
                } else {
                    measureHeight(measurables[0], width) + vGap + measureHeight(measurables[1], width)
                }
            }

            override fun IntrinsicMeasureScope.minIntrinsicHeight(
                measurables: List<IntrinsicMeasurable>,
                width: Int,
            ): Int = intrinsicHeightFor(measurables, width) { m, w -> m.minIntrinsicHeight(w) }

            override fun IntrinsicMeasureScope.maxIntrinsicHeight(
                measurables: List<IntrinsicMeasurable>,
                width: Int,
            ): Int = intrinsicHeightFor(measurables, width) { m, w -> m.maxIntrinsicHeight(w) }
        }
    }
    Layout(content = content, modifier = modifier, measurePolicy = policy)
}

@Composable
private fun MilkMetricCaption(
    breastCount: Int,
    milkMl: Int,
) {
    val sem = AppTheme.colors
    val labelStyle = MaterialTheme.typography.labelSmall
    val textColor = MaterialTheme.colorScheme.onSurfaceVariant
    when {
        breastCount > 0 && milkMl > 0 -> {
            TwoPartCaptionLayout(
                horizontalGap = 6.dp,
                verticalGap = 2.dp,
                modifier = Modifier.semantics(mergeDescendants = true) {
                    contentDescription = "母乳${breastCount}次，奶粉${milkMl}毫升"
                },
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Icon(
                        imageVector = AppIcons.BreastFeed,
                        contentDescription = null,
                        tint = sem.accentMilk,
                        modifier = Modifier.size(12.dp),
                    )
                    Text(
                        text = "$breastCount",
                        style = labelStyle,
                        color = textColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Icon(
                        imageVector = AppIcons.MilkBottle,
                        contentDescription = null,
                        tint = sem.accentMilk,
                        modifier = Modifier.size(12.dp),
                    )
                    Text(
                        text = "${milkMl}ml",
                        style = labelStyle,
                        color = textColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        breastCount > 0 -> {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.semantics(mergeDescendants = true) {
                    contentDescription = "母乳${breastCount}次"
                },
            ) {
                Icon(
                    imageVector = AppIcons.BreastFeed,
                    contentDescription = null,
                    tint = sem.accentMilk,
                    modifier = Modifier.size(12.dp),
                )
                Text(
                    text = "母乳 ${breastCount}次",
                    style = labelStyle,
                    color = textColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        milkMl > 0 -> {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.semantics(mergeDescendants = true) {
                    contentDescription = "奶粉${milkMl}毫升"
                },
            ) {
                Icon(
                    imageVector = AppIcons.MilkBottle,
                    contentDescription = null,
                    tint = sem.accentMilk,
                    modifier = Modifier.size(12.dp),
                )
                Text(
                    text = "${milkMl}ml",
                    style = labelStyle,
                    color = textColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        else -> {
            Text(
                text = "今日累计",
                style = labelStyle,
                color = textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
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
    captionContent: (@Composable () -> Unit)? = null,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = containerBg,
        modifier = modifier,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 11.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(imageVector = icon, contentDescription = null, tint = accent, modifier = Modifier.size(16.dp))
                Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.SemiBold)
            }
            Text(
                text = value,
                style = if (value.length > 5) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (captionContent != null) {
                captionContent()
            } else {
                Text(
                    text = caption,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
