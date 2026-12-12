package com.family.babygrowth.ui.settings

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.family.babygrowth.AppContainer
import com.family.babygrowth.BuildConfig
import com.family.babygrowth.data.CareKind
import com.family.babygrowth.data.Formatters
import com.family.babygrowth.data.SolidFoodLedger
import com.family.babygrowth.data.SolidReaction
import com.family.babygrowth.data.ThemeMode
import com.family.babygrowth.data.ThemePalette
import com.family.babygrowth.data.db.Child
import com.family.babygrowth.data.db.FamilyMember
import com.family.babygrowth.data.sync.QiniuPresets
import com.family.babygrowth.data.sync.SyncProvider
import com.family.babygrowth.data.sync.SyncResult
import com.family.babygrowth.data.sync.WebDavConfig
import com.family.babygrowth.data.sync.WebDavConfigStore
import com.family.babygrowth.data.sync.WebDavSyncPolicy
import com.family.babygrowth.data.update.AppUpdateCheckOutcome
import com.family.babygrowth.data.update.AppUpdateState
import com.family.babygrowth.ui.child.ChildFormDialogContent
import com.family.babygrowth.ui.components.AmbientTopWash
import com.family.babygrowth.ui.components.BabyAvatar
import com.family.babygrowth.ui.components.FamilyIdentityPickerSheet
import com.family.babygrowth.ui.components.FamilyMemberAvatar
import com.family.babygrowth.ui.components.KeepsakePrimaryButton
import com.family.babygrowth.ui.components.KeepsakeSurfaceCard
import com.family.babygrowth.ui.components.LocalFloatingDockPadding
import com.family.babygrowth.ui.theme.AppTheme
import com.family.babygrowth.ui.theme.ThemePalettes
import com.family.babygrowth.ui.vaccine.VaccineOptionsSheet
import com.family.babygrowth.data.backup.BackupPayload
import com.family.babygrowth.data.backup.BackupPreviewInfo
import com.family.babygrowth.work.FamilyNotifyChannelState
import com.family.babygrowth.work.FamilyUpdateNotifications
import com.family.babygrowth.work.VaccineChannelState
import com.family.babygrowth.work.VaccineNotifications
import kotlinx.coroutines.launch
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MeScreen(
    container: AppContainer,
    activeChild: Child,
    allChildren: List<Child>,
    isDarkTheme: Boolean,
    onSelectChild: (Long) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    val themeMode by container.prefs.themeMode.collectAsState()
    val themePalette by container.prefs.themePalette.collectAsState()
    val webDavConfig by container.webDavConfigStore.configFlow.collectAsState()
    val isSyncing by container.webDavSync.isSyncing.collectAsState()
    val syncStatus by container.webDavSync.syncStatus.collectAsState()
    val updateState by container.appUpdateManager.state.collectAsState()
    val latestAvailableUpdate by container.appUpdateManager.latestAvailable.collectAsState()
    val familyMembers by container.repo.familyMembers.collectAsState(initial = emptyList())
    val activeMember by container.repo.activeFamilyMember.collectAsState(initial = null)
    val activeFamilyMembers = remember(familyMembers) { familyMembers.filter { !it.archived } }
    val familyNotifyEnabled by container.prefs.familyNotifyEnabled.collectAsState()
    val familyNotifyIncludeCare by container.prefs.familyNotifyIncludeCare.collectAsState()

    var editingChild by remember { mutableStateOf<Child?>(null) }
    var editingAvatarPath by remember { mutableStateOf<String?>(null) }
    var showChildSheet by remember { mutableStateOf(false) }
    var deletingChild by remember { mutableStateOf<Child?>(null) }
    var avatarPickingChildId by rememberSaveable { mutableStateOf<Long?>(null) }
    var avatarPickingMemberSyncId by rememberSaveable { mutableStateOf<String?>(null) }
    var showFamilyPickerSheet by remember { mutableStateOf(false) }
    var editingMember by remember { mutableStateOf<FamilyMember?>(null) }
    var showWebDavSheet by remember { mutableStateOf(false) }
    var showFamilyNotifySheet by remember { mutableStateOf(false) }
    var showAppearanceSheet by remember { mutableStateOf(false) }
    var showLocalBackupSheet by remember { mutableStateOf(false) }
    var pendingExportIncludePhotos by rememberSaveable { mutableStateOf(true) }
    var pendingBackupPreview by remember { mutableStateOf<BackupPreviewInfo?>(null) }
    var preparingPreview by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    val latestUnclaimedPreviewToken = androidx.compose.runtime.rememberUpdatedState(pendingBackupPreview?.previewToken)
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose {
            latestUnclaimedPreviewToken.value?.let { token ->
                container.backupManager.cancelRestorePreviewSync(token)
            }
        }
    }

    val avatarPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        val targetId = avatarPickingChildId
        avatarPickingChildId = null
        val target = targetId?.let { id -> allChildren.firstOrNull { it.id == id } }
        if (uri != null && target != null) {
            scope.launch {
                val path = container.photoStore.importFromUri(uri)
                if (path != null) {
                    val ok = container.repo.updateChildAvatar(target, path)
                    if (ok) {
                        if (editingChild?.id == target.id) {
                            editingAvatarPath = path
                        }
                        snackbar.showSnackbar("已更新「${target.name}」的头像")
                    } else {
                        container.repo.scheduleCleanupUnreferencedPhotos(listOf(path))
                        snackbar.showSnackbar("该宝宝档案已被删除，无法更新头像")
                    }
                } else {
                    snackbar.showSnackbar("读取图片失败，请换一张重试")
                }
            }
        }
    }

    val memberAvatarPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        val targetSyncId = avatarPickingMemberSyncId
        avatarPickingMemberSyncId = null
        if (uri != null && !targetSyncId.isNullOrBlank()) {
            scope.launch {
                val path = container.photoStore.importAvatarFromUri(uri)
                if (path != null) {
                    val ok = container.repo.updateFamilyMemberProfile(syncId = targetSyncId, newAvatarPath = path)
                    if (ok) {
                        editingMember = editingMember?.takeIf { it.syncId == targetSyncId }?.copy(avatarPath = path)
                        snackbar.showSnackbar("已更新成员头像")
                    } else {
                        container.repo.scheduleCleanupUnreferencedPhotos(listOf(path))
                    }
                } else {
                    snackbar.showSnackbar("读取头像图片失败，请换一张重试")
                }
            }
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri ->
        if (uri != null) {
            val includePhotos = pendingExportIncludePhotos
            scope.launch {
                busy = true
                val res = container.backupManager.exportToUri(uri, includePhotos = includePhotos)
                busy = false
                snackbar.showSnackbar(res.getOrElse { "导出失败：${it.message}" })
            }
        }
    }

    val readableArchiveLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                busy = true
                val res = container.backupManager.exportReadableArchiveToUri(uri, container.vaccineCatalog)
                busy = false
                snackbar.showSnackbar(res.getOrElse { "导出失败：${it.message}" })
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                pendingBackupPreview?.let { old ->
                    container.backupManager.cancelRestorePreview(old.previewToken)
                    pendingBackupPreview = null
                }
                preparingPreview = true
                val res = container.backupManager.prepareRestorePreviewFromUri(uri)
                preparingPreview = false
                res.onSuccess { info ->
                    pendingBackupPreview = info
                }.onFailure { err ->
                    snackbar.showSnackbar("备份包校验失败：${err.message ?: "格式无效"}")
                }
            }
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
                    title = { Text("我的") },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                )
            },
        ) { innerPadding ->
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp + dockPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize().padding(innerPadding),
        ) {
            // 1. 宝宝管理
            item(key = "children") {
                SectionCard(title = "宝宝管理") {
                    allChildren.forEachIndexed { idx, c ->
                        if (idx > 0) HorizontalDivider()
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectChild(c.id) }
                                .padding(vertical = 8.dp),
                        ) {
                            BabyAvatar(child = c, photoStore = container.photoStore, sizeDp = 42)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(c.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                    if (c.id == activeChild.id) {
                                        Text("当前", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                    }
                                }
                                Text(
                                    "${if (c.gender == "F") "女宝" else "男宝"} · 生日 ${Formatters.date(c.birthDay)} · ${Formatters.ageText(c.birthDay)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(onClick = {
                                editingChild = c
                                editingAvatarPath = c.avatarPath
                                showChildSheet = true
                            }) {
                                Icon(Icons.Default.Edit, contentDescription = "编辑宝宝档案")
                            }
                        }
                    }
                    HorizontalDivider()
                    TextButton(
                        onClick = {
                            editingChild = null
                            editingAvatarPath = null
                            showChildSheet = true
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Text(" 添加一位宝宝")
                    }
                }
            }

            // 1.5 家庭成员与本机身份
            item(key = "family_members") {
                SectionCard(title = "家庭成员与我的身份") {
                    Text(
                        text = if (activeMember != null) {
                            "本机当前身份：${activeMember!!.displayName}（用于日记署名、评论、退烧药与儿保待问）"
                        } else {
                            "尚未设置本机身份（点下方角色即可设为本机身份，不影响喂奶/睡眠快速记录）"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (activeFamilyMembers.isNotEmpty()) {
                        activeFamilyMembers.forEachIndexed { idx, m ->
                            if (idx > 0) HorizontalDivider()
                            val isCurrent = activeMember?.syncId == m.syncId
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        container.repo.selectLocalMember(m.syncId)
                                        scope.launch { snackbar.showSnackbar("已将本机身份切换为「${m.displayName}」") }
                                    }
                                    .padding(vertical = 6.dp),
                            ) {
                                FamilyMemberAvatar(
                                    member = m,
                                    photoStore = container.photoStore,
                                    size = 38.dp,
                                    modifier = Modifier.clickable {
                                        avatarPickingMemberSyncId = m.syncId
                                        memberAvatarPickerLauncher.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    },
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (isCurrent) "${m.displayName}（本机当前）" else m.displayName,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        text = if (m.avatarPath.isNullOrBlank()) "内置暖色头像 · 点头像可换照片" else "已设照片头像 · 点头像可更换",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                IconButton(onClick = { editingMember = m }) {
                                    Icon(Icons.Default.Edit, contentDescription = "编辑成员资料")
                                }
                            }
                        }
                    }
                    HorizontalDivider()
                    TextButton(
                        onClick = { showFamilyPickerSheet = true },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Text(if (activeFamilyMembers.isEmpty()) " 选择或添加家庭身份" else " 切换 / 添加家庭成员")
                    }
                }
            }

            // 2. 家庭与数据（云同步、本地备份与永久可读档案）
            item(key = "family_and_data") {
                SectionCard(title = "家庭与数据") {
                    FamilySyncStatusStrip(
                        config = webDavConfig,
                        isSyncing = isSyncing,
                        isPaused = syncStatus.isPaused,
                        enabled = !busy,
                        onOpenSettings = { showWebDavSheet = true },
                        onSyncNow = {
                            scope.launch {
                                val msg = when (val res = container.webDavSync.resumeSync()) {
                                    is SyncResult.Success -> res.message
                                    is SyncResult.Skipped -> res.reason
                                    is SyncResult.Error -> "同步失败：${res.message}"
                                }
                                snackbar.showSnackbar(msg)
                            }
                        },
                        onPauseSync = {
                            container.webDavSync.pauseSync()
                            scope.launch { snackbar.showSnackbar("已暂停同步，下次将按文件断点继续") }
                        },
                    )
                    HorizontalDivider()
                    val familyNotifySubtitle = when {
                        !familyNotifyEnabled -> "已关闭 · 仅保留底部标签新动态红点"
                        familyNotifyIncludeCare -> "已开启 · 日记、照片、评论与照护健康记录"
                        else -> "已开启 · 仅提醒新日记、照片视频与评论"
                    }
                    MenuRow(
                        title = "家人新动态通知",
                        subtitle = familyNotifySubtitle,
                        onClick = { showFamilyNotifySheet = true },
                    )
                    HorizontalDivider()
                    MenuRow(
                        title = "本地备份与恢复",
                        subtitle = "完整备份（含照片）/ 轻量文字备份，或从备份 ZIP 覆盖恢复全家庭数据",
                        onClick = { showLocalBackupSheet = true },
                    )
                    HorizontalDivider()
                    MenuRow(
                        title = "导出永久可读档案（CSV + 照片）",
                        subtitle = "全家庭数据按表与月份打包，离开本 App 也能用 Excel 和相册永久查看",
                        onClick = {
                            if (!busy) {
                                readableArchiveLauncher.launch("baby-growth-readable-${LocalDate.now()}.zip")
                            }
                        },
                    )
                }
            }

            // 3. 本机设置
            item(key = "device_settings") {
                SectionCard(title = "本机设置") {
                    MenuRow(
                        title = "外观与配色",
                        subtitle = "${themeMode.label} · ${themePalette.label}（仅对当前手机生效）",
                        onClick = { showAppearanceSheet = true },
                    )
                }
            }

            // 4. 关于与更新
            item(key = "about_and_update") {
                SectionCard(title = "关于") {
                    val updateSubtitle = when {
                        updateState is AppUpdateState.Checking -> "正在检查最新版本…"
                        latestAvailableUpdate != null -> "发现新版本 v${latestAvailableUpdate!!.versionName}，点此立即更新"
                        else -> "当前版本 v${BuildConfig.VERSION_NAME} · 自动从 GitHub 检测并更新"
                    }
                    MenuRow(
                        title = "检查软件更新",
                        subtitle = updateSubtitle,
                        onClick = {
                            if (updateState !is AppUpdateState.Checking) {
                                scope.launch {
                                    when (val res = container.appUpdateManager.checkForUpdate(manual = true)) {
                                        is AppUpdateCheckOutcome.UpdateAvailable -> Unit
                                        AppUpdateCheckOutcome.UpToDate ->
                                            snackbar.showSnackbar("当前已是最新版本 (v${BuildConfig.VERSION_NAME})")
                                        AppUpdateCheckOutcome.NotConfigured ->
                                            snackbar.showSnackbar("未配置可用的更新源")
                                        is AppUpdateCheckOutcome.Error ->
                                            snackbar.showSnackbar("检查更新失败：${res.message}")
                                    }
                                }
                            }
                        },
                    )
                }
            }

            item(key = "about_footer") {
                Text(
                    text = "宝宝成长记 v${BuildConfig.VERSION_NAME} · 纯本地优先存储 · 开源透明",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        }
    }
    }

    if (showChildSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val currentEditing = editingChild
        var isSavingChild by remember(currentEditing?.id) { mutableStateOf(false) }
        ModalBottomSheet(onDismissRequest = { if (!isSavingChild) showChildSheet = false }, sheetState = sheetState) {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .imePadding()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
            ) {
                if (currentEditing != null) {
                    val displayChild = currentEditing.copy(avatarPath = editingAvatarPath ?: currentEditing.avatarPath)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        BabyAvatar(child = displayChild, photoStore = container.photoStore, sizeDp = 52)
                        OutlinedButton(
                            onClick = {
                                avatarPickingChildId = currentEditing.id
                                avatarPickerLauncher.launch(
                                    androidx.activity.result.PickVisualMediaRequest(
                                        ActivityResultContracts.PickVisualMedia.ImageOnly,
                                    )
                                )
                            },
                        ) {
                            Text("更换头像")
                        }
                    }
                }
                ChildFormDialogContent(
                    initial = currentEditing,
                    onDismiss = { if (!isSavingChild) showChildSheet = false },
                    onSave = { child, w, h ->
                        if (isSavingChild) return@ChildFormDialogContent
                        val isNewChild = currentEditing == null
                        val merged = if (isNewChild) child else child.copy(avatarPath = editingAvatarPath ?: child.avatarPath)
                        isSavingChild = true
                        scope.launch {
                            try {
                                if (container.repo.saveChild(merged, w, h, selectAfterSave = isNewChild) > 0L) {
                                    showChildSheet = false
                                } else {
                                    snackbar.showSnackbar("档案已变更，请重新打开后核对")
                                }
                            } finally {
                                isSavingChild = false
                            }
                        }
                    },
                )
                if (currentEditing != null && allChildren.size > 1) {
                    HorizontalDivider()
                    TextButton(
                        onClick = {
                            showChildSheet = false
                            deletingChild = currentEditing
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("删除宝宝档案", color = MaterialTheme.colorScheme.error, maxLines = 1)
                    }
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }

    if (showFamilyNotifySheet) {
        FamilyNotifySettingsSheet(
            enabled = familyNotifyEnabled,
            includeCare = familyNotifyIncludeCare,
            onToggleEnabled = { container.prefs.setFamilyNotifyEnabled(it) },
            onToggleIncludeCare = { container.prefs.setFamilyNotifyIncludeCare(it) },
            onDismiss = { showFamilyNotifySheet = false },
        )
    }

    if (showAppearanceSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(onDismissRequest = { showAppearanceSheet = false }, sheetState = sheetState) {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
            ) {
                Text("外观与配色", style = MaterialTheme.typography.titleLarge)
                Text(
                    "仅对当前手机生效，夜间喂奶推荐护眼深色模式",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    ThemeMode.entries.forEach { mode ->
                        FilterChip(
                            selected = themeMode == mode,
                            onClick = { container.prefs.setThemeMode(mode) },
                            label = { Text(mode.label, style = MaterialTheme.typography.labelMedium) },
                        )
                    }
                }
                Text(
                    "主题配色",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectableGroup(),
                ) {
                    items(ThemePalette.entries, key = { it.id }) { palette ->
                        ThemePaletteSwatchCard(
                            palette = palette,
                            isDarkTheme = isDarkTheme,
                            selected = themePalette == palette,
                            onClick = { container.prefs.setThemePalette(palette) },
                        )
                    }
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }

    if (showWebDavSheet) {
        WebDavConfigSheet(
            initial = webDavConfig,
            onTest = { cfg -> container.webDavSync.testConnection(cfg) },
            onSave = { cfg ->
                container.webDavConfigStore.save(cfg).onSuccess {
                    container.webDavSync.rescheduleAutoSync(cfg)
                    showWebDavSheet = false
                    scope.launch {
                        val hint = if (cfg.autoSyncEnabled) {
                            "云同步配置已加密保存（每 ${cfg.syncIntervalMinutes} 分钟自动双向同步）"
                        } else {
                            "云同步配置已加密保存（自动同步已关闭，可随时点击立即同步）"
                        }
                        snackbar.showSnackbar(hint)
                    }
                }
            },
            onDismiss = { showWebDavSheet = false },
        )
    }

    deletingChild?.let { target ->
        AlertDialog(
            onDismissRequest = { deletingChild = null },
            title = { Text("删除「${target.name}」的档案？") },
            text = { Text("该宝宝的所有疫苗、生长、日记、照片和日常记录都会被删除，且无法撤销。") },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        container.repo.deleteChild(target.id)
                        deletingChild = null
                    }
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { deletingChild = null }) { Text("取消") }
            },
        )
    }

    if (preparingPreview) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("正在校验备份包…") },
            text = { Text("正在流式解析数据与校验照片完整性，请稍候。") },
            confirmButton = {},
        )
    }

    pendingBackupPreview?.let { preview ->
        val isTextOnly = preview.mediaMode == BackupPayload.MEDIA_MODE_TEXT_ONLY
        val modeLabel = if (isTextOnly) "仅文字轻量备份（保留本机已有照片）" else "完整备份（含照片）"
        val exportedText = if (preview.exportedAt > 0L) Formatters.dateTime(preview.exportedAt) else "未知"
        val babiesText = if (preview.childNames.isEmpty()) "0 位" else "${preview.childCount} 位（${preview.childNames.joinToString("、")}）"
        val photoLine = when {
            isTextOnly -> "照片：将保留本机现有照片（命中 ${preview.preservedLocalPhotoCount} 张，缺失 ${preview.missingPhotoCount} 张）"
            preview.hasPhotoChecksums -> buildString {
                append("照片：含 ${preview.extractedPhotoCount} 张（SHA-256 校验通过 ${preview.verifiedPhotoCount} 张")
                if (preview.corruptedPhotoCount > 0) append("，异常 ${preview.corruptedPhotoCount} 张")
                append("）")
            }
            else -> "照片：含 ${preview.extractedPhotoCount} 张（旧版格式，无校验和）"
        }
        val extraHint = buildList {
            if (!isTextOnly && preview.preservedLocalPhotoCount > 0) {
                add("将自动保留本机已有的 ${preview.preservedLocalPhotoCount} 张归档外照片")
            }
            if (preview.preservedLocalQuestionCount > 0) {
                add("旧版备份不含待问清单，将保留本机匹配的 ${preview.preservedLocalQuestionCount} 条待问问题")
            }
        }.joinToString("；")

        AlertDialog(
            onDismissRequest = {
                val token = preview.previewToken
                pendingBackupPreview = null
                scope.launch { container.backupManager.cancelRestorePreview(token) }
            },
            title = { Text("确认恢复此备份？") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("导出时间：$exportedText", style = MaterialTheme.typography.bodySmall)
                    Text("备份类型：$modeLabel", style = MaterialTheme.typography.bodySmall)
                    Text("宝宝档案：$babiesText", style = MaterialTheme.typography.bodySmall)
                    val videoPart = if (preview.videoCount > 0) " · 视频 ${preview.videoCount}" else ""
                    val memberPart = if (preview.memberCount > 0) " · 成员 ${preview.memberCount}" else ""
                    val commentPart = if (preview.commentCount > 0) " · 评论 ${preview.commentCount}" else ""
                    Text(
                        text = "包含记录：照护 ${preview.careCount} · 日记 ${preview.diaryCount} · 生长 ${preview.growthCount} · 疫苗 ${preview.vaccineCount} · 就医 ${preview.medicalCount} · 乳牙 ${preview.toothCount} · 待问 ${preview.questionCount}$videoPart$memberPart$commentPart",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(photoLine, style = MaterialTheme.typography.bodySmall)
                    if (extraHint.isNotBlank()) {
                        Text(extraHint, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                    Text(
                        text = "确认后将覆盖当前手机上的全部宝宝记录，请核对无误后再继续。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val token = preview.previewToken
                    pendingBackupPreview = null
                    scope.launch {
                        busy = true
                        val res = try {
                            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                                container.webDavSync.confirmPreparedLocalRestore(token)
                            }
                        } finally {
                            busy = false
                        }
                        snackbar.showSnackbar(res.fold(onSuccess = { it.summary }, onFailure = { "恢复失败：${it.message}" }))
                    }
                }) { Text("确认覆盖恢复", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = {
                    val token = preview.previewToken
                    pendingBackupPreview = null
                    scope.launch { container.backupManager.cancelRestorePreview(token) }
                }) { Text("取消") }
            },
        )
    }

    if (showLocalBackupSheet) {
        LocalBackupSheet(
            busy = busy,
            onExportFull = {
                showLocalBackupSheet = false
                pendingExportIncludePhotos = true
                val fileName = "baby-growth-full-${LocalDate.now()}.zip"
                exportLauncher.launch(fileName)
            },
            onExportTextOnly = {
                showLocalBackupSheet = false
                pendingExportIncludePhotos = false
                val fileName = "baby-growth-text-${LocalDate.now()}.zip"
                exportLauncher.launch(fileName)
            },
            onExportReadableArchive = {
                showLocalBackupSheet = false
                val fileName = "baby-growth-archive-${LocalDate.now()}.zip"
                readableArchiveLauncher.launch(fileName)
            },
            onImport = {
                showLocalBackupSheet = false
                importLauncher.launch(arrayOf("application/zip", "application/octet-stream"))
            },
            onDismiss = { showLocalBackupSheet = false },
        )
    }

    if (showFamilyPickerSheet) {
        FamilyIdentityPickerSheet(
            members = familyMembers,
            activeMemberSyncId = activeMember?.syncId,
            photoStore = container.photoStore,
            onSelectExisting = { m ->
                container.repo.selectLocalMember(m.syncId)
                showFamilyPickerSheet = false
                scope.launch { snackbar.showSnackbar("已切换为「${m.displayName}」") }
            },
            onSelectPresetRole = { role ->
                showFamilyPickerSheet = false
                scope.launch {
                    val m = container.repo.selectOrEnsureRole(role)
                    snackbar.showSnackbar("已设置本机身份为「${m.displayName}」")
                }
            },
            onCreateCustomRole = { role, customName ->
                showFamilyPickerSheet = false
                scope.launch {
                    val m = container.repo.selectOrEnsureRole(role, customName)
                    snackbar.showSnackbar("已添加并切换为「${m.displayName}」")
                }
            },
            onClearIdentity = {
                container.repo.selectLocalMember(null)
                showFamilyPickerSheet = false
            },
            onDismiss = { showFamilyPickerSheet = false },
        )
    }

    editingMember?.let { target ->
        var nameInput by remember(target.syncId) { mutableStateOf(target.displayName) }
        AlertDialog(
            onDismissRequest = { editingMember = null },
            title = { Text("编辑家庭成员") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        FamilyMemberAvatar(member = target, photoStore = container.photoStore, size = 48.dp)
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(
                                onClick = {
                                    avatarPickingMemberSyncId = target.syncId
                                    memberAvatarPickerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                            ) {
                                Text("从相册换头像")
                            }
                            if (!target.avatarPath.isNullOrBlank()) {
                                TextButton(
                                    onClick = {
                                        val sid = target.syncId
                                        scope.launch {
                                            val ok = container.repo.updateFamilyMemberProfile(syncId = sid, clearAvatar = true)
                                            if (ok) {
                                                editingMember = editingMember?.copy(avatarPath = null)
                                                snackbar.showSnackbar("已恢复内置暖色头像")
                                            } else {
                                                editingMember = null
                                                snackbar.showSnackbar("操作未生效：该家庭成员可能已被停用")
                                            }
                                        }
                                    },
                                ) {
                                    Text("恢复默认头像", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                    OutlinedTextField(
                        value = nameInput,
                        onValueChange = { if (it.length <= 16) nameInput = it },
                        label = { Text("称呼") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TextButton(
                        onClick = {
                            val sid = target.syncId
                            editingMember = null
                            scope.launch {
                                container.repo.archiveFamilyMember(sid)
                                snackbar.showSnackbar("已停用「${target.displayName}」，历史署名仍会保留")
                            }
                        },
                    ) {
                        Text("停用此成员（保留历史署名）", color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = nameInput.trim().isNotEmpty(),
                    onClick = {
                        val sid = target.syncId
                        val newName = nameInput.trim()
                        editingMember = null
                        scope.launch {
                            val ok = container.repo.updateFamilyMemberProfile(syncId = sid, newDisplayName = newName)
                            snackbar.showSnackbar(if (ok) "已保存「$newName」" else "保存未生效：该家庭成员可能已被停用")
                        }
                    },
                ) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { editingMember = null }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun ThemePaletteSwatchCard(
    palette: ThemePalette,
    isDarkTheme: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val resolved = remember(palette, isDarkTheme) {
        ThemePalettes.resolve(palette = palette, darkTheme = isDarkTheme)
    }
    val preview = resolved.colorScheme
    val previewSem = resolved.semantic
    val borderColor = if (selected) preview.primary else MaterialTheme.colorScheme.outlineVariant
    val borderWidth = if (selected) 2.dp else 1.dp
    val cardBg = if (selected) preview.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow
    val titleColor = if (selected) preview.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
    val subColor = if (selected) preview.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = cardBg,
        shadowElevation = if (selected) (if (isDarkTheme) 5.dp else 3.dp) else 0.dp,
        modifier = Modifier
            .widthIn(min = 104.dp)
            .border(borderWidth, borderColor, RoundedCornerShape(16.dp))
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                onClick = onClick,
            )
            .semantics(mergeDescendants = true) {
                contentDescription = "${palette.label}，${palette.subtitle}，${palette.description}"
            },
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(7.dp),
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 9.dp),
        ) {
            // 迷你页面缩略预览：还原画布底色 + Hero 双色头图 + 内容卡 + 四大照护色点
            Column(
                verticalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier
                    .width(86.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(preview.background)
                    .border(0.8.dp, preview.outlineVariant, RoundedCornerShape(10.dp))
                    .padding(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(20.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(
                            Brush.horizontalGradient(
                                listOf(previewSem.heroGradientStart, previewSem.heroGradientEnd)
                            )
                        )
                        .padding(horizontal = 5.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .width(24.dp)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(previewSem.heroOnBg.copy(alpha = 0.7f)),
                    )
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .size(14.dp)
                            .clip(CircleShape)
                            .background(preview.primary),
                    ) {
                        if (selected) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                tint = preview.onPrimary,
                                modifier = Modifier.size(10.dp),
                            )
                        }
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(18.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(preview.surface)
                        .border(1.dp, preview.outline, RoundedCornerShape(6.dp))
                        .padding(horizontal = 4.dp),
                ) {
                    listOf(
                        previewSem.accentMilk,
                        previewSem.accentSleep,
                        previewSem.accentDiaper,
                        previewSem.accentSolid,
                    ).forEach { dot ->
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(dot),
                        )
                    }
                }
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                Text(
                    text = palette.label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = titleColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = palette.subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = subColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun FamilySyncStatusStrip(
    config: WebDavConfig,
    isSyncing: Boolean,
    isPaused: Boolean,
    enabled: Boolean,
    onOpenSettings: () -> Unit,
    onSyncNow: () -> Unit,
    onPauseSync: () -> Unit,
) {
    val sem = AppTheme.colors
    val dotColor = when {
        isSyncing -> MaterialTheme.colorScheme.primary
        isPaused -> sem.statusSoon
        config.isConfigured -> sem.statusDone
        else -> MaterialTheme.colorScheme.outline
    }
    val headline = when {
        isSyncing -> "家庭云同步 · 正在合并…"
        isPaused -> "家庭云同步 · 已暂停"
        !config.isConfigured -> "家庭云同步 · 未配置"
        else -> {
            val interval = if (config.autoSyncEnabled) "每${config.syncIntervalMinutes}分钟" else "手动"
            "${config.summaryTarget()} · $interval"
        }
    }
    val subline = when {
        isSyncing -> "正在与家人设备双向合并最新记录（可随时暂停）"
        isPaused -> "已暂停自动与手动同步，点右侧「继续」按文件续传"
        !config.isConfigured -> "配置七牛云或 WebDAV，多部手机自动无冲突同步"
        config.lastSyncAt > 0L -> "上次同步 ${Formatters.time(config.lastSyncAt)} · 点此调整配置"
        else -> "已就绪 · 点右侧立即同步，或点此调整配置"
    }

    Surface(
        onClick = onOpenSettings,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = headline,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subline,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (config.isConfigured) {
                if (isSyncing) {
                    OutlinedButton(
                        onClick = onPauseSync,
                        enabled = enabled,
                        shape = RoundedCornerShape(50),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        modifier = Modifier.sizeIn(minHeight = 48.dp),
                    ) {
                        Text("暂停", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    }
                } else {
                    KeepsakePrimaryButton(
                        onClick = onSyncNow,
                        enabled = enabled,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        modifier = Modifier.sizeIn(minHeight = 48.dp),
                    ) {
                        Text(if (isPaused) "继续" else "同步", style = MaterialTheme.typography.labelMedium)
                    }
                }
            } else {
                OutlinedButton(
                    onClick = onOpenSettings,
                    enabled = enabled,
                    shape = RoundedCornerShape(50),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                    modifier = Modifier.height(34.dp),
                ) {
                    Text("去配置", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReminderSettingsSheet(
    enabled: Boolean,
    daysBefore: Int,
    onToggleEnabled: (Boolean) -> Unit,
    onSelectDays: (Int) -> Unit,
    onTestNotification: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val context = androidx.compose.ui.platform.LocalContext.current
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    var channelState by remember { mutableStateOf(VaccineNotifications.inspectChannelState(context)) }
    var askedRuntimePermission by remember { mutableStateOf(false) }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ ->
        askedRuntimePermission = true
        channelState = VaccineNotifications.inspectChannelState(context)
    }
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                channelState = VaccineNotifications.inspectChannelState(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun openSystemNotificationSettings(openChannel: Boolean) {
        val intent = if (openChannel) {
            Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                putExtra(Settings.EXTRA_CHANNEL_ID, VaccineNotifications.CHANNEL_ID)
            }
        } else {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            }
        }
        runCatching { context.startActivity(intent) }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("疫苗到期提醒设置", style = MaterialTheme.typography.titleLarge)
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("每日自动检查并通知", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "每天约上午 9:00 检查到期与待补种疫苗",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = enabled,
                    onCheckedChange = { on ->
                        onToggleEnabled(on)
                        if (on) {
                            VaccineNotifications.ensureChannel(context)
                            VaccineNotifications.scheduleDaily(context)
                            channelState = VaccineNotifications.inspectChannelState(context)
                            if (Build.VERSION.SDK_INT >= 33 && channelState == VaccineChannelState.PERMISSION_DENIED) {
                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        } else {
                            VaccineNotifications.cancelDaily(context)
                        }
                    },
                )
            }
            if (enabled) {
                if (channelState != VaccineChannelState.READY) {
                    val isBlocked = channelState != VaccineChannelState.CHANNEL_SILENT
                    val warnText = when (channelState) {
                        VaccineChannelState.PERMISSION_DENIED -> "系统尚未授予通知权限，到期提醒将无法弹出。"
                        VaccineChannelState.APP_NOTIFICATIONS_DISABLED -> "本应用系统通知总开关已关闭，提醒将无法弹出。"
                        VaccineChannelState.CHANNEL_BLOCKED -> "「疫苗接种提醒」通知渠道已在系统设置中被关闭，提醒将无法送达。"
                        VaccineChannelState.CHANNEL_SILENT -> "「疫苗接种提醒」渠道当前为静音/低优先级，可能会被折叠在通知栏底部。"
                        VaccineChannelState.READY -> ""
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (isBlocked) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(12.dp),
                        ) {
                            Text(
                                text = warnText,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isBlocked) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                            TextButton(
                                onClick = {
                                    if (Build.VERSION.SDK_INT >= 33 &&
                                        channelState == VaccineChannelState.PERMISSION_DENIED &&
                                        !askedRuntimePermission
                                    ) {
                                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    } else {
                                        openSystemNotificationSettings(
                                            openChannel = channelState == VaccineChannelState.CHANNEL_BLOCKED ||
                                                channelState == VaccineChannelState.CHANNEL_SILENT
                                        )
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                            ) {
                                Text(
                                    text = when {
                                        Build.VERSION.SDK_INT >= 33 &&
                                            channelState == VaccineChannelState.PERMISSION_DENIED &&
                                            !askedRuntimePermission -> "立即授予通知权限 ›"
                                        channelState == VaccineChannelState.CHANNEL_BLOCKED ||
                                            channelState == VaccineChannelState.CHANNEL_SILENT -> "去开启疫苗通知渠道 ›"
                                        else -> "去开启系统通知 ›"
                                    },
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
                Text("提前提醒天数", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1, 3, 7).forEach { d ->
                        FilterChip(
                            selected = daysBefore == d,
                            onClick = { onSelectDays(d) },
                            label = { Text("提前${d}天") },
                        )
                    }
                }
                OutlinedButton(
                    onClick = onTestNotification,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("发送一条测试通知")
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LocalBackupSheet(
    busy: Boolean,
    onExportFull: () -> Unit,
    onExportTextOnly: () -> Unit,
    onExportReadableArchive: () -> Unit,
    onImport: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("本地文件备份与恢复", style = MaterialTheme.typography.titleLarge)
            Text(
                "完整备份包含全部记录、照片与 SHA-256 校验和；永久可读档案导出标准 CSV 表格与按月照片文件夹，10 年后换机或脱离本 App 也能直接用电脑打开。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            KeepsakePrimaryButton(
                onClick = onExportFull,
                enabled = !busy,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().sizeIn(minHeight = 48.dp),
            ) {
                Text(
                    text = "导出完整备份（含照片）",
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            }
            OutlinedButton(
                onClick = onExportTextOnly,
                enabled = !busy,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().sizeIn(minHeight = 48.dp),
            ) {
                Text(
                    text = "导出文字备份（轻量）",
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            }
            OutlinedButton(
                onClick = onExportReadableArchive,
                enabled = !busy,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().sizeIn(minHeight = 48.dp),
            ) {
                Text(
                    text = "导出可读档案（CSV + 照片）",
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            }
            OutlinedButton(
                onClick = onImport,
                enabled = !busy,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().sizeIn(minHeight = 48.dp),
            ) {
                Text(
                    text = "从备份恢复（覆盖当前数据）",
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun WebDavConfigSheet(
    initial: WebDavConfig,
    onTest: suspend (WebDavConfig) -> Result<String>,
    onSave: (WebDavConfig) -> Result<Unit>,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    // 表单草稿仅在弹窗首次打开时初始化，避免后台同步更新 lastSyncAt 冲掉用户正在填写的内容
    var provider by remember { mutableStateOf(initial.provider) }
    var url by remember { mutableStateOf(initial.serverUrl) }
    var username by remember { mutableStateOf(initial.username) }
    var password by remember { mutableStateOf(initial.password) }
    var s3Region by remember { mutableStateOf(initial.s3Region) }
    var s3Bucket by remember { mutableStateOf(initial.s3Bucket) }
    var s3Prefix by remember { mutableStateOf(initial.s3Prefix) }
    var allowLanHttp by remember { mutableStateOf(initial.allowLanHttp) }
    var autoSyncEnabled by remember { mutableStateOf(initial.autoSyncEnabled) }
    var intervalText by remember { mutableStateOf(initial.syncIntervalMinutes.toString()) }
    var syncOnlyWifi by remember { mutableStateOf(initial.syncOnlyWifi) }
    var testResult by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }

    fun parsedInterval(): Int = WebDavSyncPolicy.clampIntervalMinutes(
        intervalText.toIntOrNull() ?: WebDavConfig.DEFAULT_INTERVAL_MINUTES
    )

    fun buildDraft() = initial.copy(
        provider = provider,
        serverUrl = url.trim(),
        username = username.trim(),
        password = password,
        s3Region = s3Region.trim(),
        s3Bucket = s3Bucket.trim(),
        s3Prefix = s3Prefix.trim().trim('/'),
        allowLanHttp = allowLanHttp,
        autoSyncEnabled = autoSyncEnabled,
        syncIntervalMinutes = parsedInterval(),
        syncOnlyWifi = syncOnlyWifi,
    )

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("家庭云端同步设置", style = MaterialTheme.typography.titleLarge)

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                SyncProvider.entries.forEach { p ->
                    FilterChip(
                        selected = provider == p,
                        onClick = {
                            provider = p
                            testResult = null
                        },
                        label = { Text(p.label) },
                    )
                }
            }

            when (provider) {
                SyncProvider.QINIU_S3 -> {
                    Text(
                        "七牛云 Kodo 原生 S3 兼容接口（免自建中转）：选择空间所在区域，填空间名与控制台 AccessKey / SecretKey。全家手机填同一配置即可自动双向合并。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text("存储区域（自动填充官方节点）", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        QiniuPresets.REGIONS.forEach { r ->
                            FilterChip(
                                selected = s3Region == r.id,
                                onClick = { s3Region = r.id },
                                label = { Text(r.label) },
                            )
                        }
                    }
                    Text(
                        "节点：${QiniuPresets.byId(s3Region).endpoint}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    OutlinedTextField(
                        value = s3Bucket,
                        onValueChange = { s3Bucket = it },
                        label = { Text("空间名（Bucket）") },
                        placeholder = { Text("例如：baby-growth") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = s3Prefix,
                        onValueChange = { s3Prefix = it },
                        label = { Text("目录前缀（可选）") },
                        placeholder = { Text("baby-growth") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = username,
                        onValueChange = { username = it },
                        label = { Text("AccessKey (AK)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("SecretKey (SK，加密保存在本机)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                SyncProvider.WEBDAV -> {
                    Text(
                        "支持坚果云（需在网页端生成第三方应用密码）或群晖 / Alist 等 WebDAV 服务。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = url == WebDavConfigStore.JIANGUOYUN_PRESET,
                            onClick = {
                                url = WebDavConfigStore.JIANGUOYUN_PRESET
                                allowLanHttp = false
                            },
                            label = { Text("填入坚果云地址") },
                        )
                    }
                    OutlinedTextField(
                        value = url,
                        onValueChange = { url = it },
                        label = { Text("WebDAV 服务器地址", maxLines = 1) },
                        placeholder = {
                            Text(
                                text = "https://dav.jianguoyun.com/dav/BabyGrowth/",
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            )
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = username,
                        onValueChange = { username = it },
                        label = { Text("账号 / 邮箱") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("应用密码（加密保存在本机）") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { allowLanHttp = !allowLanHttp }) {
                        Checkbox(checked = allowLanHttp, onCheckedChange = { allowLanHttp = it })
                        Text("允许局域网 HTTP（仅限家庭 NAS 内网地址）", style = MaterialTheme.typography.bodySmall)
                    }
                }

                SyncProvider.CUSTOM_S3 -> {
                    Text(
                        "支持 Cloudflare R2、MinIO、阿里云 OSS 等标准 S3 兼容对象存储。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = url,
                        onValueChange = { url = it },
                        label = { Text("S3 Endpoint 地址") },
                        placeholder = { Text("https://s3.example.com") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(
                            value = s3Region,
                            onValueChange = { s3Region = it },
                            label = { Text("Region") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = s3Bucket,
                            onValueChange = { s3Bucket = it },
                            label = { Text("Bucket") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    OutlinedTextField(
                        value = s3Prefix,
                        onValueChange = { s3Prefix = it },
                        label = { Text("目录前缀（可选）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = username,
                        onValueChange = { username = it },
                        label = { Text("AccessKey (AK)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("SecretKey (SK)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { allowLanHttp = !allowLanHttp }) {
                        Checkbox(checked = allowLanHttp, onCheckedChange = { allowLanHttp = it })
                        Text("允许局域网 HTTP（如自建内网 MinIO）", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            HorizontalDivider()

            // 自动双向同步间隔（默认 30 分钟，支持自定义）
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("自动双向同步（多家人实时合并）", style = MaterialTheme.typography.titleSmall)
                    Text("记录后 15 秒自动同步，打开 App 与定时自动拉取家人新记录", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = autoSyncEnabled, onCheckedChange = { autoSyncEnabled = it })
            }

            if (autoSyncEnabled) {
                Text("同步间隔（分钟，默认 ${WebDavConfig.DEFAULT_INTERVAL_MINUTES} 分钟）", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    WebDavConfig.INTERVAL_PRESETS.forEach { m ->
                        FilterChip(
                            selected = intervalText == m.toString(),
                            onClick = { intervalText = m.toString() },
                            label = { Text("${m}分钟") },
                        )
                    }
                }
                OutlinedTextField(
                    value = intervalText,
                    onValueChange = { intervalText = it.filter { ch -> ch.isDigit() } },
                    label = { Text("自定义间隔（1~1440 分钟）") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { syncOnlyWifi = !syncOnlyWifi }) {
                    Checkbox(checked = syncOnlyWifi, onCheckedChange = { syncOnlyWifi = it })
                    Text("仅在 Wi-Fi 下自动同步（关闭则 4G/5G 也同步）", style = MaterialTheme.typography.bodySmall)
                }
            }

            testResult?.let { msg ->
                Text(msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }

            val draft = buildDraft()
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            testing = true
                            testResult = "正在测试连接…"
                            val res = onTest(draft)
                            testing = false
                            testResult = res.getOrElse { "失败：${it.message}" }
                        }
                    },
                    enabled = !testing && draft.isConfigured,
                    modifier = Modifier.weight(1f),
                ) { Text("测试连接") }

                KeepsakePrimaryButton(
                    onClick = {
                        onSave(draft).onFailure { err ->
                            testResult = err.message ?: "保存配置失败"
                        }
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("保存配置") }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FamilyNotifySettingsSheet(
    enabled: Boolean,
    includeCare: Boolean,
    onToggleEnabled: (Boolean) -> Unit,
    onToggleIncludeCare: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    var channelState by remember { mutableStateOf(FamilyUpdateNotifications.inspectChannelState(context)) }
    var askedRuntimePermission by remember { mutableStateOf(false) }

    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                channelState = FamilyUpdateNotifications.inspectChannelState(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        askedRuntimePermission = true
        channelState = FamilyUpdateNotifications.inspectChannelState(context)
    }

    fun openSystemNotificationSettings(openChannel: Boolean) {
        val intent = if (openChannel) {
            Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                putExtra(Settings.EXTRA_CHANNEL_ID, FamilyUpdateNotifications.CHANNEL_ID)
            }
        } else {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            }
        }
        runCatching { context.startActivity(intent) }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("家人新动态通知", style = MaterialTheme.typography.titleLarge)
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("对方上传新内容时通知我", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "同步到爸爸或妈妈的新日记、照片视频或评论时发出系统通知",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = enabled,
                    onCheckedChange = { on ->
                        onToggleEnabled(on)
                        if (on) {
                            FamilyUpdateNotifications.ensureChannel(context)
                            channelState = FamilyUpdateNotifications.inspectChannelState(context)
                            if (Build.VERSION.SDK_INT >= 33 && channelState == FamilyNotifyChannelState.PERMISSION_DENIED) {
                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        }
                    },
                )
            }
            if (enabled) {
                if (channelState != FamilyNotifyChannelState.READY) {
                    val isBlocked = channelState != FamilyNotifyChannelState.CHANNEL_SILENT
                    val warnText = when (channelState) {
                        FamilyNotifyChannelState.PERMISSION_DENIED -> "系统尚未授予通知权限，对方上传新内容时将无法弹出通知。"
                        FamilyNotifyChannelState.APP_NOTIFICATIONS_DISABLED -> "本应用系统通知总开关已关闭，动态通知将无法弹出。"
                        FamilyNotifyChannelState.CHANNEL_BLOCKED -> "「家人动态通知」渠道已在系统设置中被关闭，通知将无法送达。"
                        FamilyNotifyChannelState.CHANNEL_SILENT -> "「家人动态通知」渠道当前为静音/低优先级，可能会被折叠在通知栏底部。"
                        FamilyNotifyChannelState.READY -> ""
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (isBlocked) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(12.dp),
                        ) {
                            Text(
                                text = warnText,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isBlocked) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                            TextButton(
                                onClick = {
                                    if (Build.VERSION.SDK_INT >= 33 &&
                                        channelState == FamilyNotifyChannelState.PERMISSION_DENIED &&
                                        !askedRuntimePermission
                                    ) {
                                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    } else {
                                        openSystemNotificationSettings(
                                            openChannel = channelState == FamilyNotifyChannelState.CHANNEL_BLOCKED ||
                                                channelState == FamilyNotifyChannelState.CHANNEL_SILENT,
                                        )
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                            ) {
                                Text(
                                    text = when {
                                        Build.VERSION.SDK_INT >= 33 &&
                                            channelState == FamilyNotifyChannelState.PERMISSION_DENIED &&
                                            !askedRuntimePermission -> "立即授予通知权限 ›"
                                        channelState == FamilyNotifyChannelState.CHANNEL_BLOCKED ||
                                            channelState == FamilyNotifyChannelState.CHANNEL_SILENT -> "去开启家人动态通知渠道 ›"
                                        else -> "去系统设置开启通知 ›"
                                    },
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
                HorizontalDivider()
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("同时通知照护与健康记录", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "开启后，对方新增喂奶、睡眠、尿布、生长或疫苗记录也会提醒（默认关闭）",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = includeCare,
                        onCheckedChange = onToggleIncludeCare,
                    )
                }
            }
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "说明：系统后台定时同步最短约 15 分钟，且只提醒对方新上传的内容（不会给自己发通知）。打开应用时也会自动同步，并在底部对应标签亮起小红点。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                )
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    KeepsakeSurfaceCard {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}

@Composable
private fun MenuRow(title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text("›", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
