package com.family.babygrowth.ui.child

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.family.babygrowth.data.db.Child
import com.family.babygrowth.ui.components.AmbientTopWash
import com.family.babygrowth.ui.components.DatePickerField
import com.family.babygrowth.ui.components.KeepsakeSurfaceCard
import java.time.LocalDate

internal data class BirthMetricParse(
    val value: Double?,
    val isInvalid: Boolean,
)

internal fun parseOptionalBirthMetric(raw: String): BirthMetricParse {
    val t = raw.trim()
    if (t.isEmpty()) return BirthMetricParse(null, false)
    val v = t.toDoubleOrNull()
    return if (v != null && v.isFinite() && v > 0.0) {
        BirthMetricParse(v, false)
    } else {
        BirthMetricParse(null, true)
    }
}

@Composable
fun OnboardingScreen(
    onSave: (name: String, gender: String, birthDay: Long, birthWeightKg: Double?, birthHeightCm: Double?) -> Unit,
    onOpenCloudSync: () -> Unit = {},
    onRestoreBackup: () -> Unit = {},
    restoreBusy: Boolean = false,
    restoreStatus: String? = null,
) {
    var name by remember { mutableStateOf("") }
    var gender by remember { mutableStateOf("F") }
    var birthDate by remember { mutableStateOf(LocalDate.now()) }
    var weightText by remember { mutableStateOf("") }
    var heightText by remember { mutableStateOf("") }

    val wParse = parseOptionalBirthMetric(weightText)
    val hParse = parseOptionalBirthMetric(heightText)
    val hasMetricError = wParse.isInvalid || hParse.isInvalid

    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Box(modifier = Modifier.fillMaxSize()) {
            AmbientTopWash(height = 200.dp)
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 40.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
            Text(
                text = "欢迎来到宝宝成长记",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = "先为宝宝建立一份档案，系统会自动生成国家免疫规划疫苗时间线和 WHO 生长曲线。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(Modifier.height(4.dp))

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("宝宝小名") },
                placeholder = { Text("例如：小糖果、小核桃") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
            )

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("性别（用于匹配 WHO 曲线和 HPV 免疫规划）", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    FilterChip(
                        selected = gender == "F",
                        onClick = { gender = "F" },
                        label = { Text("女宝宝") },
                    )
                    FilterChip(
                        selected = gender == "M",
                        onClick = { gender = "M" },
                        label = { Text("男宝宝") },
                    )
                }
            }

            DatePickerField(
                label = "出生日期",
                date = birthDate,
                onDateChange = { birthDate = it },
            )

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = weightText,
                    onValueChange = { weightText = it },
                    label = { Text("出生体重 (kg)") },
                    placeholder = { Text("可选，如 3.2") },
                    isError = wParse.isInvalid,
                    supportingText = if (wParse.isInvalid) ({ Text("请输入大于 0 的有效数字") }) else null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                )
                OutlinedTextField(
                    value = heightText,
                    onValueChange = { heightText = it },
                    label = { Text("出生身长 (cm)") },
                    placeholder = { Text("可选，如 50") },
                    isError = hParse.isInvalid,
                    supportingText = if (hParse.isInvalid) ({ Text("请输入大于 0 的有效数字") }) else null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                )
            }

            Spacer(Modifier.height(4.dp))

            com.family.babygrowth.ui.components.KeepsakePrimaryButton(
                onClick = {
                    if (hasMetricError) return@KeepsakePrimaryButton
                    val trimmed = name.trim().ifEmpty { "小宝贝" }
                    onSave(
                        trimmed,
                        gender,
                        birthDate.toEpochDay(),
                        wParse.value,
                        hParse.value,
                    )
                },
                enabled = !hasMetricError && !restoreBusy,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text("开始记录成长", fontWeight = FontWeight.SemiBold)
            }

            // 已有家人云端记录或本地备份时，免新建假档案直接恢复
            KeepsakeSurfaceCard(
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "已有家人记录或本地备份？",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "无需新建宝宝档案，直接连接家庭云同步或导入 .zip 备份即可拉取完整记录与照片。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (!restoreStatus.isNullOrBlank()) {
                        Text(
                            text = restoreStatus,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = onOpenCloudSync,
                            enabled = !restoreBusy,
                            modifier = Modifier.weight(1f),
                        ) { Text("连接云同步") }
                        OutlinedButton(
                            onClick = onRestoreBackup,
                            enabled = !restoreBusy,
                            modifier = Modifier.weight(1f),
                        ) { Text("导入备份") }
                    }
                }
            }
        }
        }
    }
}

@Composable
fun ChildFormDialogContent(
    initial: Child?,
    onDismiss: () -> Unit,
    onSave: (Child, Double?, Double?) -> Unit,
) {
    var name by remember(initial) { mutableStateOf(initial?.name ?: "") }
    var gender by remember(initial) { mutableStateOf(initial?.gender ?: "F") }
    var birthDate by remember(initial) {
        mutableStateOf(initial?.birthDay?.let(LocalDate::ofEpochDay) ?: LocalDate.now())
    }
    var weightText by remember { mutableStateOf("") }
    var heightText by remember { mutableStateOf("") }

    val wParse = if (initial == null) parseOptionalBirthMetric(weightText) else BirthMetricParse(null, false)
    val hParse = if (initial == null) parseOptionalBirthMetric(heightText) else BirthMetricParse(null, false)
    val hasMetricError = wParse.isInvalid || hParse.isInvalid

    Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
        Text(
            text = if (initial == null) "添加宝宝" else "编辑宝宝信息",
            style = MaterialTheme.typography.titleLarge,
        )
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text("宝宝小名") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            FilterChip(selected = gender == "F", onClick = { gender = "F" }, label = { Text("女宝宝") })
            FilterChip(selected = gender == "M", onClick = { gender = "M" }, label = { Text("男宝宝") })
        }
        DatePickerField(label = "出生日期", date = birthDate, onDateChange = { birthDate = it })
        if (initial == null) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = weightText,
                    onValueChange = { weightText = it },
                    label = { Text("出生体重(kg)") },
                    isError = wParse.isInvalid,
                    supportingText = if (wParse.isInvalid) ({ Text("需大于 0") }) else null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = heightText,
                    onValueChange = { heightText = it },
                    label = { Text("出生身长(cm)") },
                    isError = hParse.isInvalid,
                    supportingText = if (hParse.isInvalid) ({ Text("需大于 0") }) else null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) { Text("取消") }
            com.family.babygrowth.ui.components.KeepsakePrimaryButton(
                onClick = {
                    if (hasMetricError) return@KeepsakePrimaryButton
                    val trimmed = name.trim().ifEmpty { "小宝贝" }
                    onSave(
                        Child(
                            id = initial?.id ?: 0,
                            name = trimmed,
                            gender = gender,
                            birthDay = birthDate.toEpochDay(),
                            avatarPath = initial?.avatarPath,
                            syncId = initial?.syncId ?: "",
                        ),
                        wParse.value,
                        hParse.value,
                    )
                },
                enabled = !hasMetricError,
                modifier = Modifier.weight(1f),
            ) { Text("保存") }
        }
    }
}
