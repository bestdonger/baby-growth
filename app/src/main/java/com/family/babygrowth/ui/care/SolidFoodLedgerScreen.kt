package com.family.babygrowth.ui.care

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import com.family.babygrowth.AppContainer
import com.family.babygrowth.data.BabyRepository
import com.family.babygrowth.data.CareKind
import com.family.babygrowth.data.Formatters
import com.family.babygrowth.data.SolidFoodLedger
import com.family.babygrowth.data.SolidFoodSummary
import com.family.babygrowth.data.SolidLedgerFilter
import com.family.babygrowth.data.SolidLedgerSnapshot
import com.family.babygrowth.data.SolidReaction
import com.family.babygrowth.data.db.CareLog
import com.family.babygrowth.data.db.Child
import com.family.babygrowth.ui.components.AmbientTopWash
import com.family.babygrowth.ui.components.EmptyPlaceholder
import com.family.babygrowth.ui.components.KeepsakeSurfaceCard
import com.family.babygrowth.ui.components.StatusBadge
import com.family.babygrowth.ui.theme.AppTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private val LedgerExpandEnter = expandVertically(
    expandFrom = Alignment.Top,
    clip = true,
    animationSpec = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMediumLow,
        visibilityThreshold = IntSize(1, 1),
    ),
) + fadeIn(animationSpec = tween(durationMillis = 140))

private val LedgerCollapseExit = shrinkVertically(
    shrinkTowards = Alignment.Top,
    clip = true,
    animationSpec = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMediumLow,
        visibilityThreshold = IntSize(1, 1),
    ),
) + fadeOut(animationSpec = tween(durationMillis = 100))

private data class SolidLedgerEmission(
    val childId: Long,
    val rawLogs: List<CareLog>,
    val snapshot: SolidLedgerSnapshot,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SolidFoodLedgerScreen(
    container: AppContainer,
    child: Child,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val sem = AppTheme.colors

    var query by rememberSaveable(child.id) { mutableStateOf("") }
    var filter by rememberSaveable(child.id) { mutableStateOf(SolidLedgerFilter.ALL) }
    var expandedFoodKey by rememberSaveable(child.id) { mutableStateOf<String?>(null) }
    var showAllMealsForKey by rememberSaveable(child.id) { mutableStateOf<String?>(null) }
    var showEditor by rememberSaveable(child.id) { mutableStateOf(false) }
    var editingMealId by rememberSaveable(child.id) { mutableStateOf<Long?>(null) }
    var editingSnapshot by remember(child.id) { mutableStateOf<CareLog?>(null) }
    var isSaving by remember(child.id) { mutableStateOf(false) }
    var saveErrorText by remember(child.id) { mutableStateOf<String?>(null) }

    val ledgerFlow = remember(child.id) {
        container.repo.allSolidLogs(child.id)
            .map { raw ->
                val childLogs = raw.filter { it.childId == child.id && it.kind == CareKind.SOLID }
                SolidLedgerEmission(
                    childId = child.id,
                    rawLogs = childLogs,
                    snapshot = SolidFoodLedger.build(childLogs),
                )
            }
            .flowOn(Dispatchers.Default)
    }
    val emission by ledgerFlow.collectAsState(initial = null)
    val loaded = emission?.childId == child.id
    val allSolidLogs = if (loaded) emission!!.rawLogs else emptyList()
    val snapshot = if (loaded) emission!!.snapshot else SolidLedgerSnapshot(emptyList(), emptyList(), 0, 0)

    // 旋转/配置变更重建后若 editingSnapshot 丢失但 editingMealId 仍在，自动按 ID 恢复原始目标行
    val resolvedEditingMeal: CareLog? = editingSnapshot ?: editingMealId?.let { id ->
        allSolidLogs.firstOrNull { it.id == id }
    }

    val searchRes = remember(snapshot, query, filter) {
        SolidFoodLedger.filterAndSearch(snapshot, query, filter)
    }
    val hasActiveFilterOrQuery = query.isNotBlank() || filter != SolidLedgerFilter.ALL

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        AmbientTopWash(height = 180.dp)
        Scaffold(
            containerColor = Color.Transparent,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = { Text("辅食台账") },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                        }
                    },
                    actions = {
                        TextButton(
                            onClick = {
                                editingMealId = null
                                editingSnapshot = null
                                saveErrorText = null
                                showEditor = true
                            },
                        ) {
                            Text("+ 记辅食", fontWeight = FontWeight.SemiBold)
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                )
            },
        ) { innerPadding ->
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .imePadding(),
        ) {
            item(key = "ledger_subtitle") {
                val reactionSummary = if (snapshot.adverseMealCount > 0) {
                    " · ${snapshot.adverseMealCount} 餐有反应"
                } else ""
                Text(
                    text = "${child.name} · ${snapshot.foods.size} 种食材 · 共 ${snapshot.totalSolidMeals} 餐$reactionSummary（客观记录，非医疗诊断）",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            item(key = "ledger_search") {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = {
                        Text(
                            text = "搜索食材",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    placeholder = {
                        Text(
                            text = "如：蛋黄、南瓜",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = null,
                        )
                    },
                    singleLine = true,
                    trailingIcon = if (query.isNotBlank()) {
                        {
                            IconButton(onClick = { query = "" }) {
                                Icon(
                                    imageVector = Icons.Default.Clear,
                                    contentDescription = "清空搜索",
                                )
                            }
                        }
                    } else null,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            item(key = "ledger_filters") {
                val showUntaggedChip = snapshot.untaggedLegacyLogs.isNotEmpty() || filter == SolidLedgerFilter.UNTAGGED
                val orderedFilters = remember(showUntaggedChip) {
                    buildList {
                        add(SolidLedgerFilter.ALL)
                        add(SolidLedgerFilter.WITH_REACTION)
                        add(SolidLedgerFilter.FIRST_TRY)
                        if (showUntaggedChip) add(SolidLedgerFilter.UNTAGGED)
                    }
                }
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    items(orderedFilters, key = { it.name }) { f ->
                        val isSelected = filter == f
                        val chipLabel = when (f) {
                            SolidLedgerFilter.ALL -> "全部"
                            SolidLedgerFilter.WITH_REACTION -> "有反应"
                            SolidLedgerFilter.FIRST_TRY -> "首次标记"
                            SolidLedgerFilter.UNTAGGED -> "未标注"
                        }
                        FilterChip(
                            selected = isSelected,
                            onClick = { filter = f },
                            leadingIcon = null,
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = isSelected,
                                borderColor = MaterialTheme.colorScheme.outlineVariant,
                            ),
                            label = {
                                Text(
                                    text = chipLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                        )
                    }
                }
            }

            if (!loaded) {
                item(key = "ledger_loading") {
                    Text(
                        text = "正在整理辅食台账…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                    )
                }
            } else if (searchRes.foods.isEmpty() && searchRes.untaggedLegacyLogs.isEmpty()) {
                item(key = "ledger_empty") {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        val isAllUnfiltered = filter == SolidLedgerFilter.ALL
                        EmptyPlaceholder(
                            title = when {
                                !isAllUnfiltered -> "当前筛选下暂无匹配记录"
                                query.isNotBlank() -> "已标注记录中未见「${query.trim()}」"
                                else -> "还没有辅食记录"
                            },
                            subtitle = when {
                                !isAllUnfiltered -> "可点击下方「清除筛选」查看全部食材记录。"
                                query.isNotBlank() -> "可检查拼写，或点击右上角「+ 记辅食」为${child.name}记录首次尝试。"
                                else -> "记录辅食时点选食材与观察到的反应，即可在此自动生成排敏台账。"
                            },
                        )
                        if (hasActiveFilterOrQuery) {
                            OutlinedButton(
                                onClick = {
                                    query = ""
                                    filter = SolidLedgerFilter.ALL
                                },
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Text("清除筛选")
                            }
                        }
                    }
                }
            } else {
                if (filter == SolidLedgerFilter.ALL && query.isNotBlank() && searchRes.foods.isEmpty() && searchRes.untaggedLegacyLogs.isNotEmpty()) {
                    item(key = "untagged_only_hint") {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = "已标注记录中未见「${query.trim()}」，以下未标注旧备注中提到了它：",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(12.dp),
                            )
                        }
                    }
                }

                items(searchRes.foods, key = { "food_${it.key}" }) { summary ->
                    val isExpanded = expandedFoodKey == summary.key
                    val showAllMeals = showAllMealsForKey == summary.key
                    Column(modifier = Modifier.fillMaxWidth()) {
                        SolidFoodSummaryHeaderCard(
                            summary = summary,
                            expanded = isExpanded,
                            onToggleExpand = {
                                if (isExpanded) {
                                    // 收起时保留当前展示行数，避免退出动画中途内容跳变
                                    expandedFoodKey = null
                                } else {
                                    showAllMealsForKey = null
                                    expandedFoodKey = summary.key
                                }
                            },
                        )
                        AnimatedVisibility(
                            visible = isExpanded,
                            enter = LedgerExpandEnter,
                            exit = LedgerCollapseExit,
                        ) {
                            val visibleMeals = if (showAllMeals || summary.meals.size <= 5) {
                                summary.meals
                            } else {
                                summary.meals.take(5)
                            }
                            Column(
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 6.dp),
                            ) {
                                visibleMeals.forEach { meal ->
                                    SolidFoodExpandedMealRow(
                                        meal = meal,
                                        onEdit = {
                                            editingMealId = meal.id
                                            editingSnapshot = meal
                                            saveErrorText = null
                                            showEditor = true
                                        },
                                    )
                                }
                                if (summary.meals.size > 5 && !showAllMeals) {
                                    TextButton(
                                        onClick = { showAllMealsForKey = summary.key },
                                        modifier = Modifier.align(Alignment.End),
                                    ) {
                                        Text(
                                            text = "查看全部 ${summary.meals.size} 餐记录",
                                            style = MaterialTheme.typography.labelMedium,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (searchRes.untaggedLegacyLogs.isNotEmpty()) {
                    item(key = "untagged_header") {
                        Text(
                            text = "未标注旧记录 · ${searchRes.untaggedLegacyLogs.size} 条（点击补标）",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                    items(searchRes.untaggedLegacyLogs, key = { "legacy_${it.id}" }) { log ->
                        val legacyReaction = SolidReaction.normalize(log.solidDetails?.reaction)
                        KeepsakeSurfaceCard(
                            onClick = {
                                editingMealId = log.id
                                editingSnapshot = log
                                saveErrorText = null
                                showEditor = true
                            },
                            shape = RoundedCornerShape(14.dp),
                            accentWash = sem.accentSolidBg,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    if (legacyReaction != null) {
                                        val isAdverse = SolidReaction.isAdverse(legacyReaction)
                                        StatusBadge(
                                            text = "餐次记录：${SolidReaction.label(legacyReaction)}",
                                            fg = if (isAdverse) sem.statusOverdue else sem.statusDone,
                                            bg = if (isAdverse) sem.statusOverdueBg else sem.statusDoneBg,
                                        )
                                    }
                                    Text(
                                        text = log.note.ifBlank { if (legacyReaction != null) "未标注具体食材" else "（无备注）" },
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                    Text(
                                        text = Formatters.dateTime(log.start),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Text(
                                    text = "去补标 ›",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = sem.accentSolid,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                }
            }

            item(key = "ledger_bottom_spacer") { Spacer(Modifier.height(16.dp)) }
        }
        }
    }

    if (showEditor && (editingMealId == null || resolvedEditingMeal != null)) {
        CareAddSheet(
            childId = child.id,
            kind = CareKind.SOLID,
            editing = resolvedEditingMeal,
            existingSolidLogs = allSolidLogs,
            solidHistoryLoaded = loaded,
            isSaving = isSaving,
            saveErrorText = saveErrorText,
            onDismiss = {
                if (!isSaving) {
                    showEditor = false
                    editingMealId = null
                    editingSnapshot = null
                    saveErrorText = null
                }
            },
            onSave = { log ->
                if (isSaving) return@CareAddSheet
                scope.launch {
                    isSaving = true
                    saveErrorText = null
                    val savedId = try {
                        container.repo.saveCare(log)
                    } catch (e: CancellationException) {
                        isSaving = false
                        throw e
                    } catch (t: Throwable) {
                        isSaving = false
                        saveErrorText = "保存失败，请重试：${t.message ?: "未知错误"}"
                        return@launch
                    }
                    isSaving = false
                    if (savedId == BabyRepository.SAVE_CARE_CONFLICT) {
                        saveErrorText = "该记录已被修改，请重新打开核对后再保存"
                        return@launch
                    }
                    showEditor = false
                    editingMealId = null
                    editingSnapshot = null
                    if (savedId <= 0L) {
                        snackbarHostState.showSnackbar("该记录已被同步删除，台账已自动更新")
                    }
                }
            },
            onSaveSolid = { log, structureEdited, expectedSolidRevisedAt, baseFieldsEdited, expectedBaseUpdatedAt ->
                if (isSaving) return@CareAddSheet
                scope.launch {
                    isSaving = true
                    saveErrorText = null
                    val savedId = try {
                        container.repo.saveCare(
                            log = log,
                            solidStructureEdited = structureEdited,
                            expectedSolidRevisedAt = expectedSolidRevisedAt,
                            baseFieldsEdited = baseFieldsEdited,
                            expectedBaseUpdatedAt = expectedBaseUpdatedAt,
                        )
                    } catch (e: CancellationException) {
                        isSaving = false
                        throw e
                    } catch (t: Throwable) {
                        isSaving = false
                        saveErrorText = "保存失败，请重试：${t.message ?: "未知错误"}"
                        return@launch
                    }
                    isSaving = false
                    showEditor = false
                    editingMealId = null
                    editingSnapshot = null
                    when {
                        savedId == BabyRepository.SAVE_CARE_CONFLICT -> {
                            snackbarHostState.showSnackbar("该辅食记录刚被家人同步更新，请重新打开查看后再修改")
                        }
                        savedId <= 0L -> {
                            snackbarHostState.showSnackbar("该记录已被同步删除，台账已自动更新")
                        }
                        hasActiveFilterOrQuery -> {
                            val action = snackbarHostState.showSnackbar(
                                message = "已保存辅食记录",
                                actionLabel = "清除筛选",
                                duration = SnackbarDuration.Short,
                            )
                            if (action == SnackbarResult.ActionPerformed) {
                                query = ""
                                filter = SolidLedgerFilter.ALL
                            }
                        }
                    }
                }
            },
        )
    }
}

@Composable
private fun SolidFoodSummaryHeaderCard(
    summary: SolidFoodSummary,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
) {
    val sem = AppTheme.colors
    val firstDate = remember(summary.firstTriedAt) { formatCompactSolidDate(summary.firstTriedAt) }
    val lastDate = remember(summary.lastTriedAt) { formatCompactSolidDate(summary.lastTriedAt) }
    KeepsakeSurfaceCard(
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .semantics {
                stateDescription = if (expanded) "已展开" else "已收起"
            }
            .clickable(
                onClickLabel = if (expanded) "收起${summary.displayName}餐次明细" else "展开${summary.displayName}餐次明细",
                onClick = onToggleExpand,
            ),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = summary.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StatusBadge(
                        text = "${summary.mealCount} 餐",
                        fg = sem.accentSolid,
                        bg = sem.accentSolidBg,
                    )
                    Text(
                        text = if (expanded) "▴" else "▾",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            when {
                summary.directReactions.isNotEmpty() -> {
                    val labels = summary.directReactions.map { SolidReaction.label(it.reaction) }.distinct().joinToString("/")
                    StatusBadge(text = "餐次记录：$labels", fg = sem.statusOverdue, bg = sem.statusOverdueBg)
                }
                summary.sharedMealReactions.isNotEmpty() -> {
                    StatusBadge(text = "同餐记录过反应", fg = sem.statusSoon, bg = sem.statusSoonBg)
                }
                summary.explicitNoneMealCount > 0 -> {
                    StatusBadge(
                        text = "${summary.explicitNoneMealCount} 餐未观察到反应",
                        fg = sem.statusDone,
                        bg = sem.statusDoneBg,
                    )
                }
            }

            Text(
                text = if (firstDate == lastDate) "首次记录 $firstDate" else "首次 $firstDate · 最近 $lastDate",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun formatCompactSolidDate(epochMillis: Long): String {
    val date = Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).toLocalDate()
    return if (date.year == LocalDate.now().year) {
        Formatters.dateShort(date)
    } else {
        Formatters.date(date)
    }
}

@Composable
private fun SolidFoodExpandedMealRow(
    meal: CareLog,
    onEdit: () -> Unit,
) {
    val sem = AppTheme.colors
    val reactionCode = SolidReaction.normalize(meal.solidDetails?.reaction)
    val mealItems = meal.solidDetails?.items.orEmpty().map { it.name }
    val multiMeal = mealItems.size > 1

    Surface(
        onClick = onEdit,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 12.dp),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(Formatters.dateTime(meal.start), style = MaterialTheme.typography.labelMedium)
                if (reactionCode != null) {
                    val prefix = if (multiMeal && SolidReaction.isAdverse(reactionCode)) "同餐记录：" else "餐次记录："
                    val fg = if (SolidReaction.isAdverse(reactionCode)) sem.statusOverdue else sem.statusDone
                    val bg = if (SolidReaction.isAdverse(reactionCode)) sem.statusOverdueBg else sem.statusDoneBg
                    StatusBadge(text = "$prefix${SolidReaction.label(reactionCode)}", fg = fg, bg = bg)
                } else {
                    Text(
                        text = "未记录反应",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (multiMeal) {
                Text(
                    text = "同餐食材：${mealItems.joinToString(" + ")}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (meal.note.isNotBlank()) {
                Text(
                    text = meal.note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
