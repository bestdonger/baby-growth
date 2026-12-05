package com.family.babygrowth.ui.health

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.family.babygrowth.ui.components.AmbientTopWash
import com.family.babygrowth.ui.components.KeepsakeSegmentedTabs
import com.family.babygrowth.ui.components.LocalFloatingDockPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.family.babygrowth.AppContainer
import com.family.babygrowth.data.db.Child
import com.family.babygrowth.ui.components.ChildSwitcherChip
import com.family.babygrowth.ui.medical.CheckupSummaryScreen
import com.family.babygrowth.ui.medical.MedicalScreen
import com.family.babygrowth.ui.settings.ReminderSettingsSheet
import com.family.babygrowth.ui.vaccine.VaccineScreen
import com.family.babygrowth.work.VaccineNotifications
import kotlinx.coroutines.launch

enum class HealthSubTab(val index: Int, val label: String) {
    VACCINE(0, "疫苗接种"),
    MEDICAL(1, "体检就医"),
    CHECKUP(2, "儿保总览");

    companion object {
        fun fromIndex(index: Int): HealthSubTab = entries.firstOrNull { it.index == index } ?: VACCINE
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HealthHubScreen(
    container: AppContainer,
    child: Child,
    allChildren: List<Child>,
    onSelectChild: (Long) -> Unit,
    requestedSubTab: HealthSubTab? = null,
    onRequestedSubTabConsumed: () -> Unit = {},
    openBatchBackfillImmediately: Boolean = false,
    onBatchBackfillConsumed: () -> Unit = {},
    initialFilterIllness: Boolean = false,
    initialOpenIllnessEditor: Boolean = false,
    onInitialMedicalRequestConsumed: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { HealthSubTab.entries.size })

    val reminderEnabled by container.prefs.reminderEnabled.collectAsState()
    val reminderDays by container.prefs.reminderDaysBefore.collectAsState()
    var showReminderSheet by remember { mutableStateOf(false) }

    LaunchedEffect(requestedSubTab) {
        val target = requestedSubTab ?: return@LaunchedEffect
        onRequestedSubTabConsumed()
        if (pagerState.currentPage != target.index) {
            pagerState.animateScrollToPage(target.index)
        }
    }

    val dockPadding = LocalFloatingDockPadding.current

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        AmbientTopWash(height = 180.dp)

        Scaffold(
            containerColor = Color.Transparent,
            contentWindowInsets = if (dockPadding > 0.dp) {
                ScaffoldDefaults.contentWindowInsets.exclude(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))
            } else {
                ScaffoldDefaults.contentWindowInsets
            },
            snackbarHost = { SnackbarHost(snackbar, modifier = Modifier.padding(bottom = dockPadding)) },
            topBar = {
                TopAppBar(
                    title = {
                        ChildSwitcherChip(
                            activeChild = child,
                            allChildren = allChildren,
                            onSelect = onSelectChild,
                            photoStore = container.photoStore,
                        )
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                )
            },
        ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            KeepsakeSegmentedTabs(
                labels = HealthSubTab.entries.map { it.label },
                selectedIndex = pagerState.currentPage,
                onSelect = { idx -> scope.launch { pagerState.animateScrollToPage(idx) } },
                pagerProgress = { pagerState.currentPage + pagerState.currentPageOffsetFraction },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )

            HorizontalPager(
                state = pagerState,
                beyondViewportPageCount = 0,
                modifier = Modifier
                    .fillMaxSize()
                    .weight(1f),
            ) { page ->
                androidx.compose.runtime.key(child.id) {
                    when (HealthSubTab.fromIndex(page)) {
                        HealthSubTab.VACCINE -> VaccineScreen(
                            container = container,
                            child = child,
                            allChildren = allChildren,
                            onSelectChild = onSelectChild,
                            openBatchBackfillImmediately = openBatchBackfillImmediately && pagerState.currentPage == HealthSubTab.VACCINE.index,
                            onBatchBackfillConsumed = onBatchBackfillConsumed,
                            embeddedInHub = true,
                            onOpenReminderSettings = { showReminderSheet = true },
                        )

                        HealthSubTab.MEDICAL -> MedicalScreen(
                            container = container,
                            child = child,
                            onOpenCheckupSummary = {
                                scope.launch { pagerState.animateScrollToPage(HealthSubTab.CHECKUP.index) }
                            },
                            initialFilterIllness = initialFilterIllness && pagerState.currentPage == HealthSubTab.MEDICAL.index,
                            initialOpenIllnessEditor = initialOpenIllnessEditor && pagerState.currentPage == HealthSubTab.MEDICAL.index,
                            onInitialRequestConsumed = onInitialMedicalRequestConsumed,
                            embeddedInHub = true,
                        )

                        HealthSubTab.CHECKUP -> CheckupSummaryScreen(
                            container = container,
                            child = child,
                            embeddedInHub = true,
                        )
                    }
                }
            }
        }
    }
    }

    if (showReminderSheet) {
        ReminderSettingsSheet(
            enabled = reminderEnabled,
            daysBefore = reminderDays,
            onToggleEnabled = { container.prefs.setReminderEnabled(it) },
            onSelectDays = { container.prefs.setReminderDaysBefore(it) },
            onTestNotification = {
                val ok = VaccineNotifications.notifyUser(
                    context = context,
                    id = 9999,
                    title = "疫苗提醒测试",
                    content = "这是一条测试通知：宝宝成长记已准备好按期提醒接种。",
                    childId = child.id,
                )
                scope.launch {
                    snackbar.showSnackbar(
                        if (ok) "已发送测试通知，点开通知可直接回到疫苗页"
                        else "通知未发送，请检查系统通知权限是否已开启",
                    )
                }
            },
            onDismiss = { showReminderSheet = false },
        )
    }
}
