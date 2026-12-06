package com.family.babygrowth

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.family.babygrowth.data.AppPrefs
import com.family.babygrowth.data.ThemeMode
import com.family.babygrowth.data.audio.BoundSleepTarget
import com.family.babygrowth.data.audio.WhiteNoiseService
import com.family.babygrowth.data.db.Child
import com.family.babygrowth.data.sync.SyncResult
import com.family.babygrowth.data.sync.WebDavSyncPolicy
import com.family.babygrowth.data.update.AppUpdateManager
import com.family.babygrowth.ui.audio.WhiteNoiseMiniBar
import com.family.babygrowth.ui.audio.WhiteNoiseSheet
import com.family.babygrowth.ui.care.CareScreen
import com.family.babygrowth.ui.care.SolidFoodLedgerScreen
import com.family.babygrowth.ui.child.OnboardingScreen
import com.family.babygrowth.ui.components.AppIcons
import com.family.babygrowth.ui.components.DockTabItem
import com.family.babygrowth.ui.components.KeepsakeFloatingDock
import com.family.babygrowth.ui.components.LocalFloatingDockPadding
import com.family.babygrowth.ui.diary.DiaryScreen
import com.family.babygrowth.ui.growth.GrowthScreen
import com.family.babygrowth.ui.home.HomeScreen
import com.family.babygrowth.ui.medical.CheckupSummaryScreen
import com.family.babygrowth.ui.medical.MedicalScreen
import com.family.babygrowth.ui.settings.MeScreen
import com.family.babygrowth.ui.settings.WebDavConfigSheet
import com.family.babygrowth.ui.share.ShareCardSheet
import com.family.babygrowth.ui.share.YearbookPosterSheet
import com.family.babygrowth.ui.theme.BabyGrowthTheme
import com.family.babygrowth.ui.health.HealthHubScreen
import com.family.babygrowth.ui.health.HealthSubTab
import com.family.babygrowth.ui.update.AppUpdateDialogHost
import com.family.babygrowth.work.FamilyUpdateNotifications
import com.family.babygrowth.work.VaccineNotifications
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

enum class NotificationDestination {
    HEALTH_VACCINE,
    DIARY,
    CARE,
    GROWTH,
}

data class NotificationDeepLink(
    val subTab: HealthSubTab = HealthSubTab.VACCINE,
    val childId: Long? = null,
    val destination: NotificationDestination = NotificationDestination.HEALTH_VACCINE,
)

object NotificationDeepLinkParser {
    fun parse(navTarget: String?, childId: Long): NotificationDeepLink? {
        val cid = childId.takeIf { it > 0L }
        return when (navTarget) {
            VaccineNotifications.NAV_TARGET_HEALTH_VACCINE -> NotificationDeepLink(
                subTab = HealthSubTab.VACCINE,
                childId = cid,
                destination = NotificationDestination.HEALTH_VACCINE,
            )
            FamilyUpdateNotifications.NAV_TARGET_DIARY -> NotificationDeepLink(
                subTab = HealthSubTab.VACCINE,
                childId = cid,
                destination = NotificationDestination.DIARY,
            )
            FamilyUpdateNotifications.NAV_TARGET_CARE -> NotificationDeepLink(
                subTab = HealthSubTab.VACCINE,
                childId = cid,
                destination = NotificationDestination.CARE,
            )
            FamilyUpdateNotifications.NAV_TARGET_GROWTH -> NotificationDeepLink(
                subTab = HealthSubTab.VACCINE,
                childId = cid,
                destination = NotificationDestination.GROWTH,
            )
            FamilyUpdateNotifications.NAV_TARGET_HEALTH_MEDICAL -> NotificationDeepLink(
                subTab = HealthSubTab.MEDICAL,
                childId = cid,
                destination = NotificationDestination.HEALTH_VACCINE,
            )
            else -> null
        }
    }
}

class MainActivity : ComponentActivity() {
    private val pendingDeepLinkFlow = MutableStateFlow<NotificationDeepLink?>(null)
    private val pendingWhiteNoiseOpenFlow = MutableStateFlow(false)

    private fun extractDeepLink(intent: android.content.Intent?) {
        if (intent == null) return
        if (intent.getBooleanExtra(WhiteNoiseService.EXTRA_OPEN_WHITE_NOISE, false)) {
            pendingWhiteNoiseOpenFlow.value = true
        }
        val target = intent.getStringExtra(VaccineNotifications.EXTRA_NAV_TARGET)
        val cid = intent.getLongExtra(VaccineNotifications.EXTRA_CHILD_ID, -1L)
        val parsed = NotificationDeepLinkParser.parse(target, cid) ?: return
        pendingDeepLinkFlow.value = parsed
    }

    private fun clearDeepLinkExtras() {
        intent?.removeExtra(VaccineNotifications.EXTRA_NAV_TARGET)
        intent?.removeExtra(VaccineNotifications.EXTRA_CHILD_ID)
    }

    private fun clearWhiteNoiseExtra() {
        intent?.removeExtra(WhiteNoiseService.EXTRA_OPEN_WHITE_NOISE)
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractDeepLink(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        extractDeepLink(intent)
        val container = (application as BabyApp).container
        setContent {
            val themeMode by container.prefs.themeMode.collectAsState()
            val themePalette by container.prefs.themePalette.collectAsState()
            val pendingDeepLink by pendingDeepLinkFlow.collectAsState()
            val pendingWhiteNoiseOpen by pendingWhiteNoiseOpenFlow.collectAsState()
            val isDarkTheme = themeMode.resolveDark(isSystemInDarkTheme())
            SideEffect {
                WindowInsetsControllerCompat(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !isDarkTheme
                    isAppearanceLightNavigationBars = !isDarkTheme
                }
            }
            BabyGrowthTheme(darkTheme = isDarkTheme, palette = themePalette) {
                Surface(
                    color = MaterialTheme.colorScheme.background,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    BabyGrowthAppRoot(
                        container = container,
                        isDarkTheme = isDarkTheme,
                        pendingDeepLink = pendingDeepLink,
                        onDeepLinkConsumed = {
                            pendingDeepLinkFlow.value = null
                            clearDeepLinkExtras()
                        },
                        pendingWhiteNoiseOpen = pendingWhiteNoiseOpen,
                        onWhiteNoiseOpenConsumed = {
                            pendingWhiteNoiseOpenFlow.value = false
                            clearWhiteNoiseExtra()
                        },
                        onToggleTheme = {
                            container.prefs.setThemeMode(ThemeMode.toggledFromEffective(isDarkTheme))
                        },
                    )
                }
            }
        }
    }
}

private enum class TopTab(val route: String, val label: String) {
    HOME("home", "首页"),
    VACCINE("vaccine", "健康"),
    GROWTH("growth", "成长"),
    DIARY("diary", "日记"),
    ME("me", "我的");

    fun icon(): ImageVector = when (this) {
        HOME -> AppIcons.HomeHeart
        VACCINE -> AppIcons.VaccineShield
        GROWTH -> AppIcons.GrowthTrend
        DIARY -> AppIcons.DiaryBook
        ME -> AppIcons.BabyFace
    }
}

@Composable
private fun BabyGrowthAppRoot(
    container: AppContainer,
    isDarkTheme: Boolean,
    pendingDeepLink: NotificationDeepLink?,
    onDeepLinkConsumed: () -> Unit,
    pendingWhiteNoiseOpen: Boolean,
    onWhiteNoiseOpenConsumed: () -> Unit,
    onToggleTheme: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    // 多家人轻量增量双向同步引擎 + 按 1 天周期静默自动更新检测（通知权限延后至开启提醒时再按需申请，避免首屏打扰）：
    // 1. 按用户自定义间隔（默认 30 分钟）定时前台同步；
    // 2. 切回前台且距上次同步 >= 5 分钟或本地存在未上传脏数据时自动同步；退后台瞬间自动将脏数据交由 WorkManager 立刻补传；
    // 3. 本地写操作的 3 秒短防抖与 WorkManager 一次性兜底已提升至 BabyApp 应用级，锁屏或切出界面不再中断上传。
    val syncConfig by container.webDavConfigStore.configFlow.collectAsState()
    val latestAvailableUpdate by container.appUpdateManager.latestAvailable.collectAsState()
    val readyUpdate by container.appUpdateManager.readyUpdate.collectAsState()
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner, syncConfig.isConfigured, syncConfig.autoSyncEnabled) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    val elapsed = System.currentTimeMillis() - container.webDavConfigStore.load().lastSyncAt
                    if (WebDavSyncPolicy.shouldAutoSyncOnResume(
                            isConfigured = syncConfig.isConfigured,
                            autoSyncEnabled = syncConfig.autoSyncEnabled,
                            isPaused = container.webDavConfigStore.isSyncPaused(),
                            elapsedSinceLastSyncMs = elapsed,
                            hasPendingLocalUpload = container.webDavSync.hasPendingLocalUpload(),
                        )
                    ) {
                        scope.launch { container.webDavSync.syncNow(isBackgroundAuto = true) }
                    }
                    scope.launch { container.appUpdateManager.checkAndAutoDownloadInBackground() }
                }
                Lifecycle.Event.ON_STOP -> {
                    container.webDavSync.flushPendingUploadToBackground()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(syncConfig.isConfigured, syncConfig.autoSyncEnabled, syncConfig.syncIntervalMinutes) {
        if (!syncConfig.isConfigured || !syncConfig.autoSyncEnabled) return@LaunchedEffect
        val intervalMs = syncConfig.syncIntervalMinutes.coerceAtLeast(1) * 60_000L
        while (true) {
            delay(intervalMs)
            container.webDavSync.syncNow(isBackgroundAuto = true)
        }
    }

    // 启动时立即恢复已校验的本地安装包缓存；3 秒后静默检查并后台自动下载新版本（不弹窗打扰）
    LaunchedEffect(Unit) {
        container.appUpdateManager.restoreReadyUpdateFromCache()
    }
    LaunchedEffect(syncConfig.isConfigured, syncConfig.provider, syncConfig.s3Bucket) {
        delay(3_000L)
        container.appUpdateManager.checkAndAutoDownloadInBackground()
    }

    val children by container.repo.children.collectAsState(initial = null)
    val activeChild by container.repo.activeChild.collectAsState(initial = null)
    val loadedChildren = children ?: return

    if (loadedChildren.isEmpty()) {
        var showOnboardingCloud by remember { mutableStateOf(false) }
        var onboardingBusy by remember { mutableStateOf(false) }
        var onboardingStatus by remember { mutableStateOf<String?>(null) }

        val onboardingImportLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocument(),
        ) { uri ->
            if (uri != null) {
                scope.launch {
                    onboardingBusy = true
                    onboardingStatus = "正在从备份恢复…"
                    val res = container.webDavSync.restoreLocalBackupFromUri(uri)
                    onboardingBusy = false
                    onboardingStatus = res.fold(onSuccess = { it.summary }, onFailure = { "恢复失败：${it.message}" })
                }
            }
        }

        OnboardingScreen(
            onSave = { name, gender, birthDay, w, h ->
                scope.launch {
                    container.repo.saveChild(
                        child = Child(name = name, gender = gender, birthDay = birthDay),
                        birthWeightKg = w,
                        birthHeightCm = h,
                        selectAfterSave = true,
                    )
                }
            },
            onOpenCloudSync = { showOnboardingCloud = true },
            onRestoreBackup = {
                onboardingImportLauncher.launch(arrayOf("application/zip", "application/octet-stream"))
            },
            restoreBusy = onboardingBusy,
            restoreStatus = onboardingStatus,
        )

        if (showOnboardingCloud) {
            WebDavConfigSheet(
                initial = syncConfig,
                onTest = { cfg -> container.webDavSync.testConnection(cfg) },
                onSave = { cfg ->
                    container.webDavConfigStore.save(cfg).onSuccess {
                        container.webDavSync.rescheduleAutoSync(cfg)
                        showOnboardingCloud = false
                        scope.launch {
                            onboardingBusy = true
                            onboardingStatus = "正在拉取家人云端记录…"
                            val msg = when (val res = container.webDavSync.syncNow(isBackgroundAuto = false)) {
                                is SyncResult.Success -> res.message
                                is SyncResult.Skipped -> res.reason
                                is SyncResult.Error -> "同步失败：${res.message}"
                            }
                            onboardingBusy = false
                            onboardingStatus = msg
                        }
                    }
                },
                onDismiss = { showOnboardingCloud = false },
            )
        }

        AppUpdateDialogHost(container.appUpdateManager)
        return
    }

    val child = activeChild ?: loadedChildren.first()
    val navController = rememberNavController()
    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route
    val showBottomBar = TopTab.entries.any { it.route == currentRoute }

    var pendingDiaryEditor by remember { mutableStateOf(false) }
    var pendingCareDialog by remember { mutableStateOf<String?>(null) }
    var pendingBatchBackfill by remember { mutableStateOf(false) }
    var pendingHealthSubTab by remember { mutableStateOf<HealthSubTab?>(null) }
    var pendingMedicalIllnessFilter by remember { mutableStateOf(false) }
    var pendingMedicalIllnessEditor by remember { mutableStateOf(false) }
    var showShareCardSheet by remember { mutableStateOf(false) }
    var showYearbookSheet by remember { mutableStateOf(false) }
    var showHomeCloudSheet by remember { mutableStateOf(false) }
    var showWhiteNoiseSheet by remember { mutableStateOf(false) }

    val whiteNoiseState by container.whiteNoiseController.state.collectAsState()
    val activeSleepForRoot by remember(child.id) { container.repo.activeSleepLogs(child.id) }
        .collectAsState(initial = emptyList())
    val singleActiveSleepTarget = remember(child.id, child.name, activeSleepForRoot) {
        val scoped = activeSleepForRoot.filter { it.childId == child.id && it.end == null }
        if (scoped.size == 1) {
            val t = scoped.first()
            BoundSleepTarget(
                childId = child.id,
                careLogId = t.id,
                careLogSyncId = t.syncId,
                childName = child.name,
            )
        } else {
            null
        }
    }

    LaunchedEffect(pendingWhiteNoiseOpen) {
        if (pendingWhiteNoiseOpen) {
            showWhiteNoiseSheet = true
            onWhiteNoiseOpenConsumed()
        }
    }

    fun navigateToTab(tab: TopTab) {
        navController.navigate(tab.route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    LaunchedEffect(pendingDeepLink, loadedChildren) {
        val link = pendingDeepLink ?: return@LaunchedEffect
        val targetChildId = link.childId
        if (targetChildId != null && loadedChildren.any { it.id == targetChildId }) {
            container.repo.selectChild(targetChildId)
        }
        when (link.destination) {
            NotificationDestination.HEALTH_VACCINE -> {
                pendingHealthSubTab = link.subTab
                navigateToTab(TopTab.VACCINE)
            }
            NotificationDestination.DIARY -> navigateToTab(TopTab.DIARY)
            NotificationDestination.GROWTH -> navigateToTab(TopTab.GROWTH)
            NotificationDestination.CARE -> navController.navigate("care") { launchSingleTop = true }
        }
        onDeepLinkConsumed()
    }

    val unreadFamilyTabs by container.prefs.unreadFamilyTabs.collectAsState()
    LaunchedEffect(currentRoute, unreadFamilyTabs) {
        when (currentRoute) {
            TopTab.DIARY.route -> if (AppPrefs.TAB_BADGE_DIARY in unreadFamilyTabs) {
                container.prefs.clearFamilyTabUnread(AppPrefs.TAB_BADGE_DIARY)
            }
            TopTab.GROWTH.route -> if (AppPrefs.TAB_BADGE_GROWTH in unreadFamilyTabs) {
                container.prefs.clearFamilyTabUnread(AppPrefs.TAB_BADGE_GROWTH)
            }
            TopTab.VACCINE.route -> if (AppPrefs.TAB_BADGE_HEALTH in unreadFamilyTabs) {
                container.prefs.clearFamilyTabUnread(AppPrefs.TAB_BADGE_HEALTH)
            }
        }
    }

    val rootDensity = LocalDensity.current
    var measuredBottomChromeHeight by remember { mutableStateOf(78.dp) }
    val effectiveDockPadding = if (measuredBottomChromeHeight > 0.dp) measuredBottomChromeHeight + 8.dp else 0.dp
    val selectedDockIndex = TopTab.entries.indexOfFirst { it.route == currentRoute }.coerceAtLeast(0)
    val hasAppUpdateBadge = latestAvailableUpdate != null || readyUpdate != null
    val dockItems = remember(hasAppUpdateBadge, unreadFamilyTabs) {
        TopTab.entries.map { tab ->
            val hasFamilyUnread = when (tab) {
                TopTab.DIARY -> AppPrefs.TAB_BADGE_DIARY in unreadFamilyTabs
                TopTab.GROWTH -> AppPrefs.TAB_BADGE_GROWTH in unreadFamilyTabs
                TopTab.VACCINE -> AppPrefs.TAB_BADGE_HEALTH in unreadFamilyTabs
                else -> false
            }
            val showBadge = (tab == TopTab.ME && hasAppUpdateBadge) || hasFamilyUnread
            DockTabItem(
                label = tab.label,
                icon = tab.icon(),
                showBadge = showBadge,
                contentDescription = when {
                    tab == TopTab.ME && hasAppUpdateBadge -> "${tab.label}（有新版本）"
                    hasFamilyUnread -> "${tab.label}（有家人新内容）"
                    else -> tab.label
                },
            )
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalFloatingDockPadding provides effectiveDockPadding) {
            NavHost(
                navController = navController,
                startDestination = TopTab.HOME.route,
                modifier = Modifier.fillMaxSize(),
            ) {
                composable(TopTab.HOME.route) {
                    HomeScreen(
                        container = container,
                        child = child,
                        allChildren = loadedChildren,
                        isDarkTheme = isDarkTheme,
                        readyUpdate = readyUpdate,
                        onInstallReadyUpdate = { ready ->
                            scope.launch {
                                val canInstall = AppUpdateManager.canInstallPackages(context)
                                val verifiedFile = container.appUpdateManager.prepareReadyInstall(
                                    ready = ready,
                                    showDialogIfReady = !canInstall,
                                )
                                if (verifiedFile != null && canInstall) {
                                    runCatching {
                                        context.startActivity(AppUpdateManager.buildInstallApkIntent(context, verifiedFile))
                                    }.onFailure {
                                        container.appUpdateManager.presentReadyInstall(ready)
                                    }
                                }
                            }
                        },
                        onToggleTheme = onToggleTheme,
                        onOpenCloudSync = { showHomeCloudSheet = true },
                        onSelectChild = container.repo::selectChild,
                        onOpenVaccine = { openBatch ->
                            pendingBatchBackfill = openBatch
                            pendingHealthSubTab = HealthSubTab.VACCINE
                            navigateToTab(TopTab.VACCINE)
                        },
                        onOpenGrowth = { navigateToTab(TopTab.GROWTH) },
                        onOpenDiary = { openEditor ->
                            pendingDiaryEditor = openEditor
                            navigateToTab(TopTab.DIARY)
                        },
                        onOpenCare = { kind ->
                            pendingCareDialog = kind
                            navController.navigate("care") { launchSingleTop = true }
                        },
                        onOpenSolidLedger = {
                            navController.navigate("solid_ledger") { launchSingleTop = true }
                        },
                        onOpenMedical = {
                            pendingMedicalIllnessFilter = false
                            pendingMedicalIllnessEditor = false
                            pendingHealthSubTab = HealthSubTab.MEDICAL
                            navigateToTab(TopTab.VACCINE)
                        },
                        onOpenIllness = { openEditor ->
                            pendingMedicalIllnessFilter = true
                            pendingMedicalIllnessEditor = openEditor
                            pendingHealthSubTab = HealthSubTab.MEDICAL
                            navigateToTab(TopTab.VACCINE)
                        },
                        onOpenShareCard = { showShareCardSheet = true },
                        onOpenWhiteNoise = { showWhiteNoiseSheet = true },
                    )
                }
                composable(TopTab.VACCINE.route) {
                    HealthHubScreen(
                        container = container,
                        child = child,
                        allChildren = loadedChildren,
                        onSelectChild = container.repo::selectChild,
                        requestedSubTab = pendingHealthSubTab,
                        onRequestedSubTabConsumed = { pendingHealthSubTab = null },
                        openBatchBackfillImmediately = pendingBatchBackfill,
                        onBatchBackfillConsumed = { pendingBatchBackfill = false },
                        initialFilterIllness = pendingMedicalIllnessFilter,
                        initialOpenIllnessEditor = pendingMedicalIllnessEditor,
                        onInitialMedicalRequestConsumed = {
                            pendingMedicalIllnessFilter = false
                            pendingMedicalIllnessEditor = false
                        },
                    )
                }
                composable(TopTab.GROWTH.route) {
                    GrowthScreen(
                        container = container,
                        child = child,
                        allChildren = loadedChildren,
                        onSelectChild = container.repo::selectChild,
                        onOpenCheckupSummary = {
                            pendingHealthSubTab = HealthSubTab.CHECKUP
                            navigateToTab(TopTab.VACCINE)
                        },
                    )
                }
                composable(TopTab.DIARY.route) {
                    DiaryScreen(
                        container = container,
                        child = child,
                        allChildren = loadedChildren,
                        onSelectChild = container.repo::selectChild,
                        openEditorImmediately = pendingDiaryEditor,
                        onEditorConsumed = { pendingDiaryEditor = false },
                        onOpenYearbook = { showYearbookSheet = true },
                        onOpenShareCard = { showShareCardSheet = true },
                    )
                }
                composable(TopTab.ME.route) {
                    MeScreen(
                        container = container,
                        activeChild = child,
                        allChildren = loadedChildren,
                        isDarkTheme = isDarkTheme,
                        onSelectChild = container.repo::selectChild,
                    )
                }
                composable("care") {
                    CareScreen(
                        container = container,
                        child = child,
                        initialDialog = pendingCareDialog,
                        onInitialDialogConsumed = { pendingCareDialog = null },
                        onOpenSolidLedger = {
                            navController.navigate("solid_ledger") { launchSingleTop = true }
                        },
                        onOpenWhiteNoise = { showWhiteNoiseSheet = true },
                        onBack = {
                            pendingCareDialog = null
                            navController.popBackStack()
                        },
                    )
                }
                composable("solid_ledger") {
                    SolidFoodLedgerScreen(
                        container = container,
                        child = child,
                        onBack = { navController.popBackStack() },
                    )
                }
                composable("medical") {
                    MedicalScreen(
                        container = container,
                        child = child,
                        onOpenCheckupSummary = { navController.navigate("checkup_summary") { launchSingleTop = true } },
                        initialFilterIllness = pendingMedicalIllnessFilter,
                        initialOpenIllnessEditor = pendingMedicalIllnessEditor,
                        onInitialRequestConsumed = {
                            pendingMedicalIllnessFilter = false
                            pendingMedicalIllnessEditor = false
                        },
                        onBack = {
                            pendingMedicalIllnessFilter = false
                            pendingMedicalIllnessEditor = false
                            navController.popBackStack()
                        },
                    )
                }
                composable("checkup_summary") {
                    key(child.id) {
                        CheckupSummaryScreen(
                            container = container,
                            child = child,
                            onBack = { navController.popBackStack() },
                        )
                    }
                }
            }
        }

        // 统一底部承载容器：将悬浮迷你条与 KeepsakeFloatingDock 置于同一测量列中，退场动画结束前不提前撤回占位，避免与回到顶部/Snackbar 重叠
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .onSizeChanged { sz ->
                    measuredBottomChromeHeight = with(rootDensity) { sz.height.toDp() }
                },
        ) {
            WhiteNoiseMiniBar(
                state = whiteNoiseState,
                onOpenSheet = { showWhiteNoiseSheet = true },
                onTogglePlayPause = { container.whiteNoiseController.togglePlayPause(allowStartNew = false) },
                onStop = { container.whiteNoiseController.stopGracefully() },
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (showBottomBar) {
                            Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
                        } else {
                            Modifier.navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 10.dp)
                        },
                    ),
            )

            if (showBottomBar) {
                KeepsakeFloatingDock(
                    items = dockItems,
                    selectedIndex = selectedDockIndex,
                    onSelect = { idx ->
                        TopTab.entries.getOrNull(idx)?.let(::navigateToTab)
                    },
                    onHeightMeasured = {},
                )
            }
        }
    }

    if (showWhiteNoiseSheet) {
        WhiteNoiseSheet(
            controller = container.whiteNoiseController,
            activeSleepTarget = singleActiveSleepTarget,
            onDismiss = { showWhiteNoiseSheet = false },
        )
    }

    if (showShareCardSheet) {
        ShareCardSheet(
            container = container,
            child = child,
            onDismiss = { showShareCardSheet = false },
        )
    }

    if (showYearbookSheet) {
        key(child.id) {
            YearbookPosterSheet(
                container = container,
                child = child,
                onDismiss = { showYearbookSheet = false },
            )
        }
    }

    if (showHomeCloudSheet) {
        WebDavConfigSheet(
            initial = syncConfig,
            onTest = { cfg -> container.webDavSync.testConnection(cfg) },
            onSave = { cfg ->
                container.webDavConfigStore.save(cfg).onSuccess {
                    container.webDavSync.rescheduleAutoSync(cfg)
                    showHomeCloudSheet = false
                }
            },
            onDismiss = { showHomeCloudSheet = false },
        )
    }

    AppUpdateDialogHost(container.appUpdateManager)
}
