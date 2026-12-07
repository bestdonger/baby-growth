package com.family.babygrowth.ui.medical

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.family.babygrowth.AppContainer
import com.family.babygrowth.data.AppPrefs
import com.family.babygrowth.data.CheckupQuestion
import com.family.babygrowth.data.CheckupSummaryBuilder
import com.family.babygrowth.data.FamilyRole
import com.family.babygrowth.data.Formatters
import com.family.babygrowth.data.ToothCatalog
import com.family.babygrowth.data.db.Child
import com.family.babygrowth.data.growth.GrowthMetric
import com.family.babygrowth.ui.components.AppRadius
import com.family.babygrowth.ui.components.KeepsakePrimaryButton
import com.family.babygrowth.ui.components.specularTopRim
import com.family.babygrowth.ui.theme.AppTheme
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CheckupSummaryScreen(
    container: AppContainer,
    child: Child,
    onBack: () -> Unit = {},
    embeddedInHub: Boolean = false,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val growthFlow = remember(child.id) { container.repo.growth(child.id) }
    val vacFlow = remember(child.id) { container.repo.vaccinations(child.id) }
    val optFlow = remember(child.id) { container.repo.vaccineOptions(child.id) }
    val teethFlow = remember(child.id) { container.repo.teeth(child.id) }
    val solidFlow = remember(child.id) { container.repo.allSolidLogs(child.id) }
    val medFlow = remember(child.id) { container.repo.medical(child.id) }

    val growthRecords by growthFlow.collectAsState(initial = null)
    val vaccinations by vacFlow.collectAsState(initial = null)
    val enabledOptions by optFlow.collectAsState(initial = null)
    val teeth by teethFlow.collectAsState(initial = null)
    val solidLogs by solidFlow.collectAsState(initial = null)
    val medicalRecords by medFlow.collectAsState(initial = null)

    val isLoaded = growthRecords != null &&
        vaccinations != null &&
        enabledOptions != null &&
        teeth != null &&
        solidLogs != null &&
        medicalRecords != null

    val whoTables = remember(container) {
        mapOf(
            GrowthMetric.WEIGHT to runCatching { container.whoLms.table(GrowthMetric.WEIGHT) }.getOrNull(),
            GrowthMetric.HEIGHT to runCatching { container.whoLms.table(GrowthMetric.HEIGHT) }.getOrNull(),
            GrowthMetric.HEAD to runCatching { container.whoLms.table(GrowthMetric.HEAD) }.getOrNull(),
        )
    }

    val summary = remember(isLoaded, child, growthRecords, vaccinations, enabledOptions, teeth, solidLogs, medicalRecords) {
        if (!isLoaded) null else CheckupSummaryBuilder.build(
            child = child,
            growthRecords = growthRecords!!,
            whoTables = whoTables,
            vaccineCatalog = container.vaccineCatalog,
            vaccinationRecords = vaccinations!!,
            enabledVaccineOptions = enabledOptions!!,
            teeth = teeth!!,
            solidLogs = solidLogs!!,
            medicalRecords = medicalRecords!!,
        )
    }

    val dbQuestionsFlow = remember(child.id) { container.repo.checkupQuestions(child.id) }
    val rawDbQuestions by dbQuestionsFlow.collectAsState(initial = emptyList())
    val familyMembers by container.repo.familyMembers.collectAsState(initial = emptyList())
    val membersBySyncId = remember(familyMembers) { familyMembers.associateBy { it.syncId } }
    val questions = remember(rawDbQuestions, child.id, membersBySyncId) {
        rawDbQuestions
            .filter { it.childId == child.id }
            .map {
                CheckupQuestion(
                    id = it.syncId,
                    text = it.text,
                    checked = it.checked,
                    askedBySyncId = it.askedBySyncId,
                    askedByLabel = FamilyRole.resolveDisplayName(
                        member = it.askedBySyncId?.let(membersBySyncId::get),
                        snapshotLabel = it.askedBySnapshot,
                    ),
                )
            }
    }
    var draftQuestion by remember(child.id) { mutableStateOf("") }
    var isAddingQuestion by remember(child.id) { mutableStateOf(false) }
    var previewSummaryText by remember(child.id) { mutableStateOf<String?>(null) }

    fun tryAddQuestion(rawText: String): Boolean {
        if (isAddingQuestion) return false
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) return false
        if (questions.size >= AppPrefs.MAX_CHECKUP_QUESTIONS) {
            scope.launch {
                snackbarHostState.currentSnackbarData?.dismiss()
                snackbarHostState.showSnackbar("最多保存 ${AppPrefs.MAX_CHECKUP_QUESTIONS} 条待问问题，请先删除或清理已勾选项")
            }
            return false
        }
        isAddingQuestion = true
        scope.launch {
            val added = try {
                container.repo.addCheckupQuestion(child.id, trimmed)
            } finally {
                isAddingQuestion = false
            }
            if (!added) {
                snackbarHostState.currentSnackbarData?.dismiss()
                snackbarHostState.showSnackbar("最多保存 ${AppPrefs.MAX_CHECKUP_QUESTIONS} 条待问问题，请先删除或清理已勾选项")
            }
        }
        return true
    }

    fun openSummaryPreview() {
        val ready = summary ?: return
        previewSummaryText = CheckupSummaryBuilder.formatPlainText(ready, questions)
    }

    val sem = AppTheme.colors
    val cardBorder = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
    val dockPadding = com.family.babygrowth.ui.components.LocalFloatingDockPadding.current
    Scaffold(
        containerColor = if (embeddedInHub) androidx.compose.ui.graphics.Color.Transparent else MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState, modifier = Modifier.padding(bottom = dockPadding)) },
        contentWindowInsets = if (embeddedInHub) {
            androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0)
        } else {
            androidx.compose.material3.ScaffoldDefaults.contentWindowInsets
        },
        topBar = {
            if (!embeddedInHub) {
                TopAppBar(
                    title = { Text("儿保体检一页总览", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                        }
                    },
                    actions = {
                        TextButton(onClick = ::openSummaryPreview, enabled = summary != null) {
                            Text("预览 / 转发", fontWeight = FontWeight.SemiBold, maxLines = 1)
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                    ),
                )
            }
        },
    ) { padding ->
        val readySummary = summary
        if (readySummary == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator()
            }
            return@Scaffold
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp + dockPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (embeddedInHub) {
                item(key = "hub_copy_bar") {
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "儿保体检一页总览（待问清单支持云同步）",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = ::openSummaryPreview) {
                            Text("预览 / 转发", fontWeight = FontWeight.SemiBold, maxLines = 1)
                        }
                    }
                }
            }
            // 1. 顶部总览 Hero 卡（与首页宝宝卡片统一微光渐变、高光顶边与对比度语义）
            item(key = "hero") {
                Surface(
                    shape = RoundedCornerShape(AppRadius.Hero),
                    color = sem.heroGradientStart,
                    border = BorderStroke(
                        0.8.dp,
                        sem.specular.copy(alpha = if (sem.isDark) 0.24f else 0.48f),
                    ),
                    shadowElevation = if (sem.isDark) 8.dp else 5.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Brush.linearGradient(listOf(sem.heroGradientStart, sem.heroGradientEnd)))
                            .specularTopRim(sem.specular, alpha = 0.44f, insetHorizontal = 16.dp)
                            .padding(18.dp),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                "${readySummary.childName} · ${readySummary.genderLabel}",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = sem.heroOnBg,
                            )
                            Text(
                                "${readySummary.ageText}（第 ${readySummary.daysOld} 天） · 出生 ${readySummary.birthDate}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = sem.heroMuted,
                            )
                            Spacer(Modifier.height(6.dp))
                            KeepsakePrimaryButton(
                                onClick = ::openSummaryPreview,
                                modifier = Modifier.heightIn(min = 48.dp),
                                shape = RoundedCornerShape(14.dp),
                            ) {
                                Text("一键复制纯文本体检单", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }

            // 2. 体格发育 WHO 趋势
            item(key = "growth") {
                CheckupSectionCard(title = "一、体格发育（WHO 参考）") {
                    readySummary.growthTrends.forEachIndexed { idx, item ->
                        if (idx > 0) HorizontalDivider(color = cardBorder)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    item.metric.label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                val sub = listOfNotNull(
                                    item.deltaFromPrevText,
                                    item.latestDay?.let { Formatters.date(it) },
                                ).joinToString(" · ")
                                if (sub.isNotEmpty()) {
                                    Text(
                                        sub,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            if (item.latestValue != null) {
                                val fmt = if (item.metric == GrowthMetric.WEIGHT) "%.2f" else "%.1f"
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        "${String.format(Locale.US, fmt, item.latestValue)} ${item.metric.unit}",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                    item.percentileLabel?.let { pct ->
                                        Text(
                                            "WHO $pct",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            } else {
                                Text(
                                    "暂无记录",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            // 3. 疫苗进度
            item(key = "vaccine") {
                CheckupSectionCard(title = "二、疫苗接种进度") {
                    Text(
                        "已接种 ${readySummary.vaccineDoneCount} / ${readySummary.vaccineActiveTotal} 剂",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    if (readySummary.overdueDoses.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "待补种（${readySummary.overdueDoses.size} 剂）：" +
                                readySummary.overdueDoses.take(5).joinToString("、") { "${it.vaccine.name}第${it.dose.n}剂" },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    if (readySummary.dueSoonDoses.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "14 天内应种（${readySummary.dueSoonDoses.size} 剂）：" +
                                readySummary.dueSoonDoses.take(5).joinToString("、") { "${it.vaccine.name}第${it.dose.n}剂(${it.plannedDate})" },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (readySummary.overdueDoses.isEmpty() && readySummary.dueSoonDoses.isEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "近期暂无待补种或 14 天内到期剂次。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // 4. 乳牙与辅食排敏
            item(key = "teeth_solid") {
                CheckupSectionCard(title = "三、乳牙与辅食排敏") {
                    Text(
                        "已萌出乳牙：${readySummary.eruptedToothCount} / ${ToothCatalog.ALL.size} 颗",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    readySummary.latestToothText?.let {
                        Text(
                            "最近一颗：$it",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    HorizontalDivider(color = cardBorder)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "辅食已尝食材：${readySummary.solidTriedCount} 种",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (readySummary.solidReactionFoods.isEmpty()) {
                        Text(
                            "暂未标记过疑似过敏/不适反应食材。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Text(
                            "曾标记疑似反应：${readySummary.solidReactionFoods.joinToString("、")}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }

            // 5. 近 30 天就医与发烧
            item(key = "medical") {
                CheckupSectionCard(title = "四、近 30 天就医与发热") {
                    Text(
                        "就医/病程记录：${readySummary.recentMedicalCount30d} 条",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    val tempText = readySummary.recentFeverMaxTemp30d?.let {
                        "近 30 天最高记录体温：${String.format(Locale.US, "%.1f", it)}℃"
                    } ?: "近 30 天无发热体温记录。"
                    Text(
                        tempText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // 6. 家长待问儿保医生问题清单
            item(key = "questions") {
                CheckupSectionCard(title = "五、待问儿保医生清单（${questions.size}/${AppPrefs.MAX_CHECKUP_QUESTIONS}）") {
                    Text(
                        "提前记下想问医生的问题（支持多手机云同步，家人可共同补充与勾选），会自动附在儿保摘要里。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        CheckupSummaryBuilder.QUICK_QUESTIONS.forEach { preset ->
                            val exists = questions.any { it.text == preset }
                            FilterChip(
                                selected = exists,
                                onClick = {
                                    if (!exists) {
                                        tryAddQuestion(preset)
                                    }
                                },
                                label = { Text(preset, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = draftQuestion,
                            onValueChange = { if (it.length <= 80) draftQuestion = it },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            placeholder = {
                                Text(
                                    text = "添加待问医生的问题",
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                )
                            },
                        )
                        Spacer(Modifier.width(8.dp))
                        Surface(
                            onClick = {
                                if (tryAddQuestion(draftQuestion)) {
                                    draftQuestion = ""
                                }
                            },
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Box(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    Icons.Default.Add,
                                    contentDescription = "添加待问医生问题",
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                )
                            }
                        }
                    }

                    if (questions.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        questions.forEach { item ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .toggleable(
                                            value = item.checked,
                                            role = Role.Checkbox,
                                            onValueChange = { checked ->
                                                scope.launch {
                                                    container.repo.setCheckupQuestionChecked(item.id, checked)
                                                }
                                            },
                                        ),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Checkbox(
                                        checked = item.checked,
                                        onCheckedChange = null,
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = item.text,
                                            style = MaterialTheme.typography.bodyMedium,
                                            textDecoration = if (item.checked) TextDecoration.LineThrough else TextDecoration.None,
                                            color = if (item.checked) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                                        )
                                        if (item.askedByLabel.isNotBlank()) {
                                            Text(
                                                text = "· ${item.askedByLabel}问",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                                IconButton(
                                    onClick = {
                                        scope.launch {
                                            container.repo.deleteCheckupQuestion(item.id)
                                        }
                                    },
                                ) {
                                    Icon(
                                        Icons.Default.Delete,
                                        contentDescription = "删除问题：${item.text}",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                        if (questions.any { it.checked }) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                TextButton(onClick = { scope.launch { container.repo.clearCheckedQuestions(child.id) } }) {
                                    Text("清除已勾选")
                                }
                            }
                        }
                    }
                }
            }

            item(key = "bottom_spacer") { Spacer(Modifier.height(16.dp)) }
        }
    }

    previewSummaryText?.let { frozenText ->
        SummaryPreviewSheet(
            title = "儿保体检摘要预览",
            subtitle = "核对内容后可一键复制或转发给家人/医生",
            summaryText = frozenText,
            clipLabel = "${child.name}儿保体检摘要",
            onDismiss = { previewSummaryText = null },
            onCopied = {
                scope.launch {
                    snackbarHostState.currentSnackbarData?.dismiss()
                    snackbarHostState.showSnackbar("已复制儿保体检摘要")
                }
            },
        )
    }
}

@Composable
private fun CheckupSectionCard(
    title: String,
    content: @Composable () -> Unit,
) {
    com.family.babygrowth.ui.components.KeepsakeSurfaceCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
        ) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.semantics { heading() },
            )
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
}
