package com.family.babygrowth.ui.medical

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.family.babygrowth.AppContainer
import com.family.babygrowth.data.Formatters
import com.family.babygrowth.data.PhotoStore
import com.family.babygrowth.data.db.Child
import com.family.babygrowth.data.db.MedicalRecord
import com.family.babygrowth.data.db.Photo
import com.family.babygrowth.ui.components.DatePickerField
import com.family.babygrowth.ui.components.EmptyPlaceholder
import com.family.babygrowth.ui.components.FullscreenPhotoDialog
import com.family.babygrowth.ui.components.PhotoStrip
import com.family.babygrowth.ui.components.StatusBadge
import com.family.babygrowth.ui.theme.AppTheme
import kotlinx.coroutines.launch
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MedicalScreen(
    container: AppContainer,
    child: Child,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val records by container.repo.medicalWithPhotos(child.id).collectAsState(initial = emptyList())
    var filterKind by remember { mutableStateOf<String?>(null) }
    var editing by remember(child.id) { mutableStateOf<Pair<MedicalRecord, List<Photo>>?>(null) }
    var showEditor by remember(child.id) { mutableStateOf(false) }
    var previewPhoto by remember { mutableStateOf<String?>(null) }

    val filtered = remember(records, filterKind) {
        if (filterKind == null) records else records.filter { it.first.kind == filterKind }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("${child.name}的体检与就医") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    editing = null
                    showEditor = true
                },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ) {
                Icon(Icons.Default.Add, contentDescription = "新增记录")
            }
        },
    ) { innerPadding ->
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 88.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize().padding(innerPadding),
        ) {
            item(key = "filter") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = filterKind == null, onClick = { filterKind = null }, label = { Text("全部") })
                    FilterChip(selected = filterKind == MedicalRecord.CHECKUP, onClick = { filterKind = MedicalRecord.CHECKUP }, label = { Text("儿保体检") })
                    FilterChip(selected = filterKind == MedicalRecord.VISIT, onClick = { filterKind = MedicalRecord.VISIT }, label = { Text("就医记录") })
                }
            }

            if (filtered.isEmpty()) {
                item(key = "empty") {
                    EmptyPlaceholder(
                        title = "还没有体检或就医记录",
                        subtitle = "可以拍照保存化验单、体检报告和医生医嘱，方便复诊查看。",
                    )
                }
            } else {
                items(filtered, key = { it.first.id }) { (rec, photos) ->
                    val isCheckup = rec.kind == MedicalRecord.CHECKUP
                    Card(
                        onClick = {
                            editing = rec to photos
                            showEditor = true
                        },
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    val sem = AppTheme.colors
                                    StatusBadge(
                                        text = if (isCheckup) "儿保体检" else "就医",
                                        fg = if (isCheckup) sem.statusDone else sem.statusSoon,
                                        bg = if (isCheckup) sem.statusDoneBg else sem.statusSoonBg,
                                    )
                                    Text(Formatters.date(rec.day), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                }
                                IconButton(onClick = { scope.launch { container.repo.deleteMedical(rec.id) } }) {
                                    Icon(Icons.Default.Delete, contentDescription = "删除", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            if (rec.title.isNotBlank()) {
                                Text(rec.title, style = MaterialTheme.typography.titleMedium)
                            }
                            if (rec.hospital.isNotBlank()) {
                                Text("医院：${rec.hospital}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (rec.note.isNotBlank()) {
                                Text(rec.note, style = MaterialTheme.typography.bodyMedium)
                            }
                            if (photos.isNotEmpty()) {
                                PhotoStrip(
                                    paths = photos.map { it.path },
                                    photoStore = container.photoStore,
                                    onPhotoClick = { previewPhoto = it },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showEditor) {
        MedicalEditorSheet(
            childId = child.id,
            initial = editing,
            photoStore = container.photoStore,
            onDismiss = { showEditor = false },
            onSave = { rec, paths ->
                scope.launch {
                    container.repo.saveMedical(rec, paths)
                    showEditor = false
                }
            },
        )
    }

    previewPhoto?.let {
        FullscreenPhotoDialog(path = it, photoStore = container.photoStore, onDismiss = { previewPhoto = null })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MedicalEditorSheet(
    childId: Long,
    initial: Pair<MedicalRecord, List<Photo>>?,
    photoStore: PhotoStore,
    onDismiss: () -> Unit,
    onSave: (MedicalRecord, List<String>) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var kind by remember(initial) { mutableStateOf(initial?.first?.kind ?: MedicalRecord.CHECKUP) }
    var date by remember(initial) { mutableStateOf(initial?.first?.day?.let(LocalDate::ofEpochDay) ?: LocalDate.now()) }
    var hospital by remember(initial) { mutableStateOf(initial?.first?.hospital ?: "") }
    var title by remember(initial) { mutableStateOf(initial?.first?.title ?: "") }
    var note by remember(initial) { mutableStateOf(initial?.first?.note ?: "") }
    var photoPaths by remember(initial) { mutableStateOf(initial?.second?.map { it.path } ?: emptyList()) }
    val draftAdded = remember(initial) { mutableSetOf<String>() }
    val editorScope = rememberCoroutineScope()
    var importingPhotos by remember { mutableStateOf(false) }

    fun cleanupAndDismiss() {
        draftAdded.toList().forEach { photoStore.delete(it) }
        draftAdded.clear()
        onDismiss()
    }

    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 9),
    ) { uris ->
        if (uris.isNotEmpty()) {
            editorScope.launch {
                importingPhotos = true
                val imported = uris.mapNotNull { photoStore.importFromUri(it) }
                draftAdded.addAll(imported)
                photoPaths = photoPaths + imported
                importingPhotos = false
            }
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
            Text(if (initial == null) "新增体检 / 就医记录" else "编辑记录", style = MaterialTheme.typography.titleLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = kind == MedicalRecord.CHECKUP, onClick = { kind = MedicalRecord.CHECKUP }, label = { Text("儿保体检") })
                FilterChip(selected = kind == MedicalRecord.VISIT, onClick = { kind = MedicalRecord.VISIT }, label = { Text("就医记录") })
            }
            DatePickerField(label = "日期", date = date, onDateChange = { date = it })
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text(if (kind == MedicalRecord.CHECKUP) "项目/月龄（如：42天体检、6月龄儿保）" else "症状/诊断") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = hospital,
                onValueChange = { hospital = it },
                label = { Text("医院 / 社区中心（可选）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text("医嘱 / 结论 / 用药记录") },
                minLines = 3,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                if (importingPhotos) "报告 / 病历照片（正在导入…）" else "报告 / 病历照片（${photoPaths.size}张）",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            PhotoStrip(
                paths = photoPaths,
                photoStore = photoStore,
                onRemove = { p ->
                    photoPaths = photoPaths - p
                    if (draftAdded.remove(p)) photoStore.delete(p)
                },
                onAddClick = {
                    if (!importingPhotos) {
                        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }
                },
            )
            Button(
                onClick = {
                    draftAdded.clear()
                    onSave(
                        MedicalRecord(
                            id = initial?.first?.id ?: 0,
                            childId = childId,
                            day = date.toEpochDay(),
                            kind = kind,
                            hospital = hospital.trim(),
                            title = title.trim(),
                            note = note.trim(),
                            syncId = initial?.first?.syncId ?: "",
                        ),
                        photoPaths,
                    )
                },
                enabled = !importingPhotos && (title.isNotBlank() || note.isNotBlank() || photoPaths.isNotEmpty()),
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(12.dp),
            ) { Text("保存") }
            Spacer(Modifier.height(20.dp))
        }
    }
}
