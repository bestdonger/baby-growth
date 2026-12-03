package com.family.babygrowth

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import com.family.babygrowth.data.ThemeMode
import com.family.babygrowth.data.db.Child
import com.family.babygrowth.data.sync.SyncResult
import com.family.babygrowth.ui.care.CareScreen
import com.family.babygrowth.ui.care.SolidFoodLedgerScreen
import com.family.babygrowth.ui.child.OnboardingScreen
import com.family.babygrowth.ui.components.AppIcons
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
import com.family.babygrowth.work.VaccineNotifications
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

data class NotificationDeepLink(
    val subTab: HealthSubTab,
    val childId: Long?,
)

object NotificationDeepLinkParser {
    fun parse(navTarget: String?, childId: Long): NotificationDeepLink? {
        if (navTarget != VaccineNotifications.NAV_TARGET_HEALTH_VACCINE) return null
        return NotificationDeepLink(
            subTab = HealthSubTab.VACCINE,
            childId = childId.takeIf { it > 0L },
        )
    }
}

class MainActivity : ComponentActivity() {
    private val pendingDeepLinkFlow = MutableStateFlow<NotificationDeepLink?>(null)

    private fun extractDeepLink(intent: android.content.Intent?) {
        if (intent == null) return
        val target = intent.getStringExtra(VaccineNotifications.EXTRA_NAV_TARGET)
        val cid = intent.getLongExtra(VaccineNotifications.EXTRA_CHILD_ID, -1L)
        val parsed = NotificationDeepLinkParser.parse(target, cid) ?: return
        pendingDeepLinkFlow.value = parsed
    }

    private fun clearDeepLinkExtras() {
        intent?.removeExtra(VaccineNotifications.EXTRA_NAV_TARGET)
        intent?.removeExtra(VaccineNotifications.EXTRA_CHILD_ID)
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractDeepLink(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        extractDeepLink(intent)
        val container = (application as BabyApp).container
        setContent {
            val themeMode by container.prefs.themeMode.collectAsState()
            val themePalette by container.prefs.themePalette.collectAsState()
            val pendingDeepLink by pendingDeepLinkFlow.collectAsState()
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
    onToggleTheme: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val notifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ -> }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    // 多家人轻量增量双向同步引擎 + 按自然日更新检测：
    // 1. 按用户自定义间隔（默认 30 分钟）定时前台同步；
    // 2. 切回前台且距上次同步 >= 5 分钟时自动拉取合并；跨自然日切回前台自动检查 1 次新版本；
    // 3. 本地每次记录后防抖 30 秒自动合并上传（只传 ~15KB 压缩状态 + 新增照片）。
    val syncConfig by container.webDavConfigStore.configFlow.collectAsState()
    val latestAvailableUpdate by container.appUpdateManager.latestAvailable.collectAsState()
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner, syncConfig.isConfigured, syncConfig.autoSyncEnabled) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                if (syncConfig.isConfigured && syncConfig.autoSyncEnabled) {
                    val elapsed = System.currentTimeMillis() - container.webDavConfigStore.load().lastSyncAt
                    if (elapsed >= 5L * 60_000L) {
                        scope.launch { container.webDavSync.syncNow(isBackgroundAuto = true) }
                    }
                }
                scope.launch { container.appUpdateManager.checkForUpdate(manual = false) }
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

    LaunchedEffect(syncConfig.isConfigured, syncConfig.autoSyncEnabled) {
        if (!syncConfig.isConfigured || !syncConfig.autoSyncEnabled) return@LaunchedEffect
        container.repo.localMutations.collectLatest {
            delay(30_000L)
            container.webDavSync.syncNow(isBackgroundAuto = true)
        }
    }

    // 启动后静默检查一次新版本（受自然日天级别节流控制，不阻塞首屏渲染）
    LaunchedEffect(syncConfig.isConfigured, syncConfig.provider, syncConfig.s3Bucket) {
        delay(3_000L)
        container.appUpdateManager.checkForUpdate(manual = false)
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
        pendingHealthSubTab = link.subTab
        navigateToTab(TopTab.VACCINE)
        onDeepLinkConsumed()
    }

    Scaffold(
        bottomBar = {
            if (showBottomBar) {
                Column {
                    HorizontalDivider(
                        thickness = 0.8.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                    )
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                        TopTab.entries.forEach { tab ->
                            NavigationBarItem(
                                selected = currentRoute == tab.route,
                                onClick = { navigateToTab(tab) },
                                icon = {
                                    if (tab == TopTab.ME && latestAvailableUpdate != null) {
                                        BadgedBox(
                                            badge = {
                                                Badge(containerColor = MaterialTheme.colorScheme.error)
                                            },
                                        ) {
                                            Icon(
                                                imageVector = tab.icon(),
                                                contentDescription = "${tab.label}（有新版本）",
                                                modifier = Modifier.size(22.dp),
                                            )
                                        }
                                    } else {
                                        Icon(
                                            imageVector = tab.icon(),
                                            contentDescription = tab.label,
                                            modifier = Modifier.size(22.dp),
                                        )
                                    }
                                },
                                label = {
                                    val isSelected = currentRoute == tab.route
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        Text(
                                            text = tab.label,
                                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                        )
                                        Box(
                                            modifier = Modifier
                                                .width(20.dp)
                                                .height(2.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent
                                                ),
                                        )
                                    }
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
                            )
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        Box(modifier = Modifier.fillMaxSize().padding(bottom = innerPadding.calculateBottomPadding())) {
            NavHost(
                navController = navController,
                startDestination = TopTab.HOME.route,
            ) {
                composable(TopTab.HOME.route) {
                    HomeScreen(
                        container = container,
                        child = child,
                        allChildren = loadedChildren,
                        isDarkTheme = isDarkTheme,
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
