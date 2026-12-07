package com.family.babygrowth.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.family.babygrowth.data.FamilyRole
import com.family.babygrowth.data.PhotoStore
import com.family.babygrowth.data.db.FamilyMember
import com.family.babygrowth.ui.theme.AppTheme

private data class RolePalette(val bg: Color, val fg: Color)

private fun paletteForRole(
    roleCode: String?,
    displayName: String?,
    isDark: Boolean = false,
): RolePalette = if (!isDark) {
    when (FamilyRole.byCode(roleCode)) {
        FamilyRole.MOM -> RolePalette(Color(0xFFFDE4E1), Color(0xFFA8392F))
        FamilyRole.DAD -> RolePalette(Color(0xFFDDF0EE), Color(0xFF1F6E68))
        FamilyRole.PATERNAL_GRANDMA -> RolePalette(Color(0xFFFEF0D4), Color(0xFF9C5E14))
        FamilyRole.PATERNAL_GRANDPA -> RolePalette(Color(0xFFE3EFE2), Color(0xFF33683B))
        FamilyRole.MATERNAL_GRANDMA -> RolePalette(Color(0xFFFCE4EE), Color(0xFFA63B6C))
        FamilyRole.MATERNAL_GRANDPA -> RolePalette(Color(0xFFE2ECF7), Color(0xFF2D5B8A))
        FamilyRole.AUNT_PATERNAL, FamilyRole.AUNT_MATERNAL -> RolePalette(Color(0xFFEDE6FA), Color(0xFF5D3FA3))
        FamilyRole.UNCLE_PATERNAL, FamilyRole.UNCLE_MATERNAL -> RolePalette(Color(0xFFE1EFF4), Color(0xFF2B6578))
        FamilyRole.NANNY -> RolePalette(Color(0xFFF7EAD9), Color(0xFF8C5624))
        FamilyRole.CUSTOM -> {
            val hash = (displayName?.hashCode() ?: 0) and 0x7fffffff
            val presets = listOf(
                RolePalette(Color(0xFFFDE8DC), Color(0xFFA84C24)),
                RolePalette(Color(0xFFE4F0E8), Color(0xFF2E6B47)),
                RolePalette(Color(0xFFE6ECFA), Color(0xFF34569C)),
                RolePalette(Color(0xFFF6E7F5), Color(0xFF853C80)),
            )
            presets[hash % presets.size]
        }
    }
} else {
    when (FamilyRole.byCode(roleCode)) {
        FamilyRole.MOM -> RolePalette(Color(0xFF4E2624), Color(0xFFFABAB4))
        FamilyRole.DAD -> RolePalette(Color(0xFF1D3D3A), Color(0xFF98E2DB))
        FamilyRole.PATERNAL_GRANDMA -> RolePalette(Color(0xFF49351A), Color(0xFFF7D094))
        FamilyRole.PATERNAL_GRANDPA -> RolePalette(Color(0xFF223D27), Color(0xFFA6DFAC))
        FamilyRole.MATERNAL_GRANDMA -> RolePalette(Color(0xFF4D2437), Color(0xFFF9B6D5))
        FamilyRole.MATERNAL_GRANDPA -> RolePalette(Color(0xFF20364D), Color(0xFFA6CEF7))
        FamilyRole.AUNT_PATERNAL, FamilyRole.AUNT_MATERNAL -> RolePalette(Color(0xFF352852), Color(0xFFCDBDFB))
        FamilyRole.UNCLE_PATERNAL, FamilyRole.UNCLE_MATERNAL -> RolePalette(Color(0xFF1E3A44), Color(0xFF9ADAF0))
        FamilyRole.NANNY -> RolePalette(Color(0xFF45311D), Color(0xFFF2C89B))
        FamilyRole.CUSTOM -> {
            val hash = (displayName?.hashCode() ?: 0) and 0x7fffffff
            val presets = listOf(
                RolePalette(Color(0xFF4A2B1D), Color(0xFFF8BE9E)),
                RolePalette(Color(0xFF213C2B), Color(0xFFA2DFB9)),
                RolePalette(Color(0xFF233252), Color(0xFFAECCFA)),
                RolePalette(Color(0xFF452444), Color(0xFFF0B4ED)),
            )
            presets[hash % presets.size]
        }
    }
}

internal fun roleAvatarColorsForTest(role: FamilyRole, isDark: Boolean): Pair<Color, Color> {
    val p = paletteForRole(role.code, role.defaultLabel, isDark = isDark)
    return p.fg to p.bg
}

/**
 * 家庭成员双层头像：
 * 1. 若本地存在自定义照片头像（avatars/<uuid>.jpg），按视口尺寸加载清晰圆头像；
 * 2. 否则自动渲染柔和暖色角色圆标（妈/爸/奶/爷/外婆/外公等），零配置即可清晰辨认。
 */
@Composable
fun FamilyMemberAvatar(
    member: FamilyMember?,
    photoStore: PhotoStore,
    modifier: Modifier = Modifier,
    fallbackLabel: String = "",
    size: Dp = 28.dp,
    decorative: Boolean = false,
) {
    val ctx = LocalContext.current
    val density = LocalDensity.current
    val fontScale = LocalConfiguration.current.fontScale
    val decodePx = with(density) { (size * 2.5f).roundToPx().coerceIn(72, 256) }
    val avatarRefreshEpoch by photoStore.avatarRefreshEpoch.collectAsState()
    val rawAvatarPath = member?.avatarPath?.takeIf { it.isNotBlank() }
    var avatarFile by remember(photoStore, rawAvatarPath, avatarRefreshEpoch) {
        mutableStateOf(rawAvatarPath?.let { photoStore.existingFileOrNull(it) })
    }
    if (rawAvatarPath != null && avatarFile == null) {
        LaunchedEffect(photoStore, rawAvatarPath, avatarRefreshEpoch) {
            avatarFile = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                photoStore.existingFileOrNull(rawAvatarPath)
            }
        }
    }
    var imageLoadFailed by remember(avatarFile, avatarRefreshEpoch) { mutableStateOf(false) }
    val label = FamilyRole.resolveDisplayName(member, fallbackLabel)
    val rawBadgeText = FamilyRole.resolveBadgeText(member?.roleCode, label)
    val badgeGraphemes = FamilyRole.countGraphemes(rawBadgeText)
    // 系统大字号下双字圆标自动降级为单字素；极小头像叠加超大字号时回退为人物图标，避免裁切
    val showPersonFallback = fontScale >= 1.75f && size <= 20.dp
    val displayBadge = when {
        showPersonFallback -> ""
        badgeGraphemes >= 2 && (fontScale >= 1.25f || (size <= 20.dp && fontScale >= 1.15f)) ->
            FamilyRole.takeGraphemes(rawBadgeText, 1)
        else -> rawBadgeText
    }
    val displayGraphemes = FamilyRole.countGraphemes(displayBadge)
    val pal = paletteForRole(member?.roleCode, label, isDark = AppTheme.colors.isDark)

    val boxModifier = modifier
        .size(size)
        .clip(CircleShape)
        .background(pal.bg)
        .border(0.6.dp, pal.fg.copy(alpha = 0.22f), CircleShape)
        .let { if (decorative) it.clearAndSetSemantics {} else it }

    Box(
        contentAlignment = Alignment.Center,
        modifier = boxModifier,
    ) {
            val currentAvatar = avatarFile
            if (currentAvatar != null && !imageLoadFailed) {
                AsyncImage(
                    model = remember(currentAvatar, decodePx, avatarRefreshEpoch) {
                        val cacheKey = "${currentAvatar.absolutePath}:$avatarRefreshEpoch"
                        ImageRequest.Builder(ctx)
                            .data(currentAvatar)
                            .size(decodePx)
                            .memoryCacheKey(cacheKey)
                            .diskCacheKey(cacheKey)
                            .build()
                    },
                    contentDescription = if (decorative) null else label.ifBlank { "家庭成员头像" },
                    contentScale = ContentScale.Crop,
                    onError = { imageLoadFailed = true },
                    modifier = Modifier.fillMaxSize(),
                )
        } else if (displayBadge.isNotBlank()) {
            val fontSizeSp = when {
                size <= 20.dp -> if (displayGraphemes >= 2) 8.sp else 10.sp
                size <= 26.dp -> if (displayGraphemes >= 2) 9.5.sp else 12.sp
                size <= 36.dp -> if (displayGraphemes >= 2) 11.sp else 14.sp
                else -> if (displayGraphemes >= 2) 13.sp else 17.sp
            }
            Text(
                text = displayBadge,
                style = TextStyle(
                    fontSize = fontSizeSp,
                    lineHeight = fontSizeSp,
                    fontWeight = FontWeight.Bold,
                    color = pal.fg,
                    textAlign = TextAlign.Center,
                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                    lineHeightStyle = LineHeightStyle(
                        alignment = LineHeightStyle.Alignment.Center,
                        trim = LineHeightStyle.Trim.Both,
                    ),
                ),
                maxLines = 1,
                softWrap = false,
            )
        } else {
            Icon(
                imageVector = Icons.Default.Person,
                contentDescription = null,
                tint = pal.fg,
                modifier = Modifier.size(size * 0.58f),
            )
        }
    }
}

/** 顶栏/卡片轻巧身份快切胶囊（支持公用设备一键切人，绝不折行） */
@Composable
fun FamilyIdentitySwitcherChip(
    activeMember: FamilyMember?,
    photoStore: PhotoStore,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(999.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
        border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
        modifier = modifier,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            modifier = Modifier.padding(start = 4.dp, end = 8.dp, top = 3.dp, bottom = 3.dp),
        ) {
            if (activeMember != null) {
                FamilyMemberAvatar(
                    member = activeMember,
                    photoStore = photoStore,
                    size = 22.dp,
                )
                Text(
                    text = activeMember.displayName,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 64.dp),
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Default.Person,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(14.dp),
                    )
                }
                Text(
                    text = "选身份",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                )
            }
            Icon(
                imageVector = Icons.Default.KeyboardArrowDown,
                contentDescription = "切换家庭身份",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

/** 轻量家庭身份选择/快切面板（点已有成员直接切换，点预设角色一键启用，支持自定义称呼） */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FamilyIdentityPickerSheet(
    title: String = "选择你的家庭身份",
    subtitle: String = "切换身份只影响本机后续记录与评论，不改历史署名。",
    members: List<FamilyMember>,
    activeMemberSyncId: String?,
    photoStore: PhotoStore,
    onSelectExisting: (FamilyMember) -> Unit,
    onSelectPresetRole: (FamilyRole) -> Unit,
    onCreateCustomRole: (FamilyRole, String) -> Unit,
    onClearIdentity: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val activeMembers = remember(members) { members.filter { !it.archived } }
    val existingSingletonIds = remember(activeMembers) { activeMembers.map { it.syncId }.toSet() }
    var showCustomInput by remember { mutableStateOf(false) }
    var customRole by remember { mutableStateOf(FamilyRole.CUSTOM) }
    var customName by remember { mutableStateOf("") }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (activeMembers.isNotEmpty()) {
                Text(
                    text = "已加入的家庭成员（点一下即切换）",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    activeMembers.forEach { member ->
                        val selected = member.syncId == activeMemberSyncId
                        Surface(
                            onClick = { onSelectExisting(member) },
                            shape = RoundedCornerShape(999.dp),
                            color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            border = BorderStroke(
                                width = if (selected) 1.2.dp else 0.7.dp,
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                            ),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(start = 5.dp, end = 12.dp, top = 5.dp, bottom = 5.dp),
                            ) {
                                FamilyMemberAvatar(member = member, photoStore = photoStore, size = 26.dp)
                                Text(
                                    text = member.displayName,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                )
                                if (selected) {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = "当前身份",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(15.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

            Text(
                text = "快速选择或添加角色",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                FamilyRole.QUICK_PRESETS.forEach { role ->
                    val alreadyAdded = role.singletonSyncId != null && role.singletonSyncId in existingSingletonIds
                    if (!alreadyAdded) {
                        FilterChip(
                            selected = false,
                            onClick = {
                                if (role.singletonSyncId != null) {
                                    onSelectPresetRole(role)
                                } else {
                                    customRole = role
                                    customName = role.defaultLabel
                                    showCustomInput = true
                                }
                            },
                            label = { Text("+ ${role.defaultLabel}", maxLines = 1) },
                        )
                    }
                }
                FilterChip(
                    selected = showCustomInput && customRole == FamilyRole.CUSTOM,
                    onClick = {
                        customRole = FamilyRole.CUSTOM
                        customName = ""
                        showCustomInput = true
                    },
                    label = { Text("+ 自定义称呼", maxLines = 1) },
                )
            }

            if (showCustomInput) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    OutlinedTextField(
                        value = customName,
                        onValueChange = { if (it.length <= 16) customName = it },
                        label = { Text("称呼（如：大姑、张阿姨）", maxLines = 1) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        enabled = customName.trim().isNotEmpty(),
                        onClick = {
                            val clean = customName.trim()
                            if (clean.isNotEmpty()) {
                                onCreateCustomRole(customRole, clean)
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text("确定")
                    }
                }
            }

            if (onClearIdentity != null) {
                Row(
                    horizontalArrangement = Arrangement.End,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    TextButton(onClick = onClearIdentity) {
                        Text("暂不署名", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
