package com.family.babygrowth.ui.audio

import android.os.SystemClock
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.family.babygrowth.data.audio.BoundSleepTarget
import com.family.babygrowth.data.audio.WhiteNoiseController
import com.family.babygrowth.data.audio.WhiteNoisePauseReason
import com.family.babygrowth.data.audio.WhiteNoisePlaybackStatus
import com.family.babygrowth.data.audio.WhiteNoiseSound
import com.family.babygrowth.data.audio.WhiteNoiseTimerMode
import com.family.babygrowth.data.audio.WhiteNoiseTimerPolicy
import com.family.babygrowth.ui.components.AppIcons
import com.family.babygrowth.ui.components.AppRadius
import com.family.babygrowth.ui.theme.AppTheme
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * 睡眠白噪声底部控制面板：
 * - 精选 8 种无缝实时合成音色（单选一步即播，播放中切换 0.4s 平滑交叉淡化）；
 * - 仅定时模式（15/30/45/60 分钟 + 随睡眠结束，硬上限 2 小时，支持 +15 分钟延长）；
 * - 柔和音量滑杆（数字增益软上限保护）与科学儿科护耳提示。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun WhiteNoiseSheet(
    controller: WhiteNoiseController,
    activeSleepTarget: BoundSleepTarget?,
    onDismiss: () -> Unit,
) {
    val sem = AppTheme.colors
    val lifecycleOwner = LocalLifecycleOwner.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val state by controller.state.collectAsState()

    var nowElapsed by remember(state.sessionId, state.status, state.deadlineElapsedMs) {
        mutableLongStateOf(SystemClock.elapsedRealtime())
    }
    LaunchedEffect(lifecycleOwner, state.sessionId, state.status, state.deadlineElapsedMs) {
        if (state.status == WhiteNoisePlaybackStatus.STOPPED) {
            return@LaunchedEffect
        }
        val tickMs = if (state.status == WhiteNoisePlaybackStatus.PAUSED_BY_USER) 15_000L else 1_000L
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                nowElapsed = SystemClock.elapsedRealtime()
                delay(tickMs)
            }
        }
    }

    val remText = WhiteNoiseTimerPolicy.formatRemainingCompact(state.remainingMillisAt(nowElapsed))
    val isPlayingOrStarting = state.status == WhiteNoisePlaybackStatus.PLAYING ||
        state.status == WhiteNoisePlaybackStatus.STARTING
    val isFadingOut = state.status == WhiteNoisePlaybackStatus.FADING_OUT
    val currentBound = state.boundSleep
    val boundMatchesCurrentChildSleep = currentBound != null && currentBound.isSameTarget(activeSleepTarget)
    val boundToOtherSleep = state.timerMode == WhiteNoiseTimerMode.FOLLOW_SLEEP &&
        currentBound != null &&
        !boundMatchesCurrentChildSleep
    val effectiveFollowTarget = activeSleepTarget ?: currentBound

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .navigationBarsPadding()
                .padding(bottom = 18.dp),
        ) {
            // 1. 顶部标题与状态摘要
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(sem.accentSleepBg),
                    ) {
                        Icon(
                            imageVector = AppIcons.SoundWave,
                            contentDescription = null,
                            tint = sem.accentSleep,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "睡眠白噪声",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        val statusLine = when {
                            isFadingOut -> "正在 4 秒温和渐弱停止…"
                            state.pauseReason == WhiteNoisePauseReason.BECOMING_NOISY ->
                                "外接耳机/音箱已断开，已自动暂停"
                            state.status == WhiteNoisePlaybackStatus.PAUSED_BY_USER ->
                                "已暂停 · 剩余 $remText"
                            state.status == WhiteNoisePlaybackStatus.PAUSED_TRANSIENT ->
                                "暂避通话或视频 · 剩余 $remText"
                            isPlayingOrStarting && state.timerMode == WhiteNoiseTimerMode.FOLLOW_SLEEP -> {
                                val who = currentBound?.childName?.takeIf { it.isNotBlank() }.orEmpty()
                                val targetLabel = if (who.isNotEmpty()) "随${who}睡眠结束" else "随睡眠结束"
                                "${state.sound.label} · $targetLabel（兜底 $remText）"
                            }
                            isPlayingOrStarting ->
                                "${state.sound.label} · 定时剩余 $remText"
                            else ->
                                "本地实时合成 · 熄屏可继续播放"
                        }
                        Text(
                            text = statusLine,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (state.pauseReason == WhiteNoisePauseReason.BECOMING_NOISY) {
                                sem.statusSoon
                            } else if (isPlayingOrStarting || isFadingOut) {
                                sem.accentSleep
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "关闭白噪声面板")
                }
            }

            if (state.lastError != null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = sem.statusOverdueBg,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = state.lastError!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = sem.statusOverdue,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }

            // 2. 8 种精选音色 2×4 卡片网格
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "选择助眠音色",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                WhiteNoiseSound.entries.chunked(2).forEach { rowSounds ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        rowSounds.forEach { sound ->
                            val selected = state.sound == sound
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (selected) sem.accentSleepBg else MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(
                                    width = if (selected) 1.2.dp else 0.7.dp,
                                    color = if (selected) {
                                        sem.accentSleep.copy(alpha = if (sem.isDark) 0.72f else 0.55f)
                                    } else {
                                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                                    },
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable(role = Role.RadioButton) {
                                        controller.selectSound(sound)
                                    }
                                    .semantics {
                                        role = Role.RadioButton
                                        contentDescription = "${sound.label}，${sound.subtitle}"
                                    },
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(9.dp),
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .size(32.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (selected) {
                                                    sem.accentSleep.copy(alpha = if (sem.isDark) 0.30f else 0.16f)
                                                } else {
                                                    MaterialTheme.colorScheme.surface.copy(alpha = 0.75f)
                                                },
                                            ),
                                    ) {
                                        Icon(
                                            imageVector = iconForWhiteNoiseSound(sound),
                                            contentDescription = null,
                                            tint = if (selected) sem.accentSleep else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(17.dp),
                                        )
                                    }
                                    Column(
                                        verticalArrangement = Arrangement.spacedBy(1.dp),
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Text(
                                            text = sound.label,
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            color = if (selected) sem.accentSleep else MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = sound.subtitle,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 3. 柔和音量滑杆（应用内数字增益软上限，拖动期间 40ms 节流避免高频 Binder/通知风暴）
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                var sliderVolume by remember { mutableFloatStateOf(state.volume) }
                var isDraggingVolume by remember { mutableStateOf(false) }
                var pendingCommittedVolume by remember { mutableStateOf<Float?>(null) }
                var lastDispatchedAt by remember { mutableLongStateOf(0L) }
                LaunchedEffect(state.volume, isDraggingVolume, pendingCommittedVolume) {
                    if (isDraggingVolume) return@LaunchedEffect
                    val committed = pendingCommittedVolume
                    if (committed != null) {
                        if (kotlin.math.abs(state.volume - committed) <= 0.015f) {
                            pendingCommittedVolume = null
                            sliderVolume = state.volume
                        } else {
                            // 等待 Service 异步 IPC 回推追平，避免松手瞬间被旧 state.volume 拉回造成回跳；超时兜底回归真实状态
                            delay(350L)
                            pendingCommittedVolume = null
                            sliderVolume = state.volume
                        }
                    } else {
                        sliderVolume = state.volume
                    }
                }
                val volPercent = (sliderVolume * 100f).roundToInt().coerceIn(5, 100)
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "助眠音量",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "$volPercent%${if (volPercent <= 55) " · 柔和区间" else ""}",
                        style = MaterialTheme.typography.labelMedium,
                        color = sem.accentSleep,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Slider(
                    value = sliderVolume,
                    onValueChange = { next ->
                        isDraggingVolume = true
                        pendingCommittedVolume = null
                        sliderVolume = next
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastDispatchedAt >= 40L) {
                            lastDispatchedAt = now
                            controller.setVolume(next)
                        }
                    },
                    onValueChangeFinished = {
                        isDraggingVolume = false
                        pendingCommittedVolume = sliderVolume
                        lastDispatchedAt = SystemClock.elapsedRealtime()
                        controller.setVolume(sliderVolume)
                    },
                    valueRange = 0.05f..1.0f,
                    colors = SliderDefaults.colors(
                        thumbColor = sem.accentSleep,
                        activeTrackColor = sem.accentSleep,
                        inactiveTrackColor = sem.accentSleepBg,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            // 4. 定时关闭胶囊（15/30/45/60分 + 随睡眠结束，硬上限 2 小时）
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "定时关闭（最长 2 小时）",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (state.canExtend15Minutes(nowElapsed)) {
                        Surface(
                            onClick = { controller.extend15Minutes() },
                            shape = RoundedCornerShape(AppRadius.Pill),
                            color = sem.accentSleepBg,
                            border = BorderStroke(0.8.dp, sem.accentSleep.copy(alpha = 0.35f)),
                        ) {
                            Text(
                                text = "+15 分钟",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = sem.accentSleep,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    WhiteNoiseTimerPolicy.FIXED_PRESET_MINUTES.forEach { mins ->
                        val selected = state.timerMode == WhiteNoiseTimerMode.FIXED_MINUTES &&
                            state.selectedFixedMinutes == mins
                        FilterChip(
                            selected = selected,
                            onClick = { controller.selectFixedTimer(mins) },
                            label = { Text("${mins}分钟", maxLines = 1) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = sem.accentSleepBg,
                                selectedLabelColor = sem.accentSleep,
                            ),
                        )
                    }
                    if (boundToOtherSleep && currentBound != null) {
                        val otherName = currentBound.childName.takeIf { it.isNotBlank() }?.let { "随${it}睡眠结束" } ?: "随原睡眠结束"
                        FilterChip(
                            selected = true,
                            onClick = { /* 保持当前绑定宝宝 */ },
                            label = { Text(otherName, maxLines = 1) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = sem.accentSleepBg,
                                selectedLabelColor = sem.accentSleep,
                            ),
                        )
                    }
                    if (activeSleepTarget != null) {
                        val selected = state.timerMode == WhiteNoiseTimerMode.FOLLOW_SLEEP && boundMatchesCurrentChildSleep
                        val followLabel = if (boundToOtherSleep && activeSleepTarget.childName.isNotBlank()) {
                            "改随${activeSleepTarget.childName}睡眠结束"
                        } else {
                            "随睡眠结束"
                        }
                        FilterChip(
                            selected = selected,
                            onClick = { controller.selectFollowSleep(activeSleepTarget) },
                            label = { Text(followLabel, maxLines = 1) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = sem.accentSleepBg,
                                selectedLabelColor = sem.accentSleep,
                            ),
                        )
                    }
                }
            }

            // 5. 主播放控制按钮
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Button(
                    onClick = {
                        controller.clearError()
                        if (state.status == WhiteNoisePlaybackStatus.STOPPED) {
                            controller.play(
                                sound = state.sound,
                                volume = state.volume,
                                timerMode = if (state.timerMode == WhiteNoiseTimerMode.FOLLOW_SLEEP && effectiveFollowTarget != null) {
                                    WhiteNoiseTimerMode.FOLLOW_SLEEP
                                } else {
                                    WhiteNoiseTimerMode.FIXED_MINUTES
                                },
                                fixedMinutes = state.selectedFixedMinutes,
                                boundSleep = if (state.timerMode == WhiteNoiseTimerMode.FOLLOW_SLEEP) effectiveFollowTarget else null,
                            )
                        } else {
                            controller.togglePlayPause()
                        }
                    },
                    enabled = !isFadingOut,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = sem.accentSleep,
                        contentColor = sem.onAccentSleep,
                    ),
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(vertical = 13.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = if (isPlayingOrStarting) AppIcons.PauseBars else Icons.Default.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = when {
                            isFadingOut -> "正在渐弱…"
                            isPlayingOrStarting -> "暂停"
                            state.status == WhiteNoisePlaybackStatus.PAUSED_BY_USER -> "继续播放"
                            else -> "开始播放"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                if (state.status != WhiteNoisePlaybackStatus.STOPPED) {
                    OutlinedButton(
                        onClick = { controller.stopGracefully() },
                        enabled = !isFadingOut,
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 13.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Icon(
                            imageVector = AppIcons.StopSquare,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(5.dp))
                        Text("停止", style = MaterialTheme.typography.titleSmall)
                    }
                }
            }

            // 6. 科学护耳提示（贴合 AAP 儿科指南，避免过度承诺）
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "护耳小贴士：建议将手机放远、远离宝宝头部，调至柔和低音量并开启定时关闭。正常停止或定时结束前 4 秒会自动渐弱，减少突然静音惊醒宝宝。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                )
            }
            Spacer(Modifier.height(2.dp))
        }
    }
}

internal fun iconForWhiteNoiseSound(sound: WhiteNoiseSound): ImageVector = when (sound) {
    WhiteNoiseSound.PINK -> AppIcons.SoundWave
    WhiteNoiseSound.BROWN -> AppIcons.SleepMoon
    WhiteNoiseSound.WOMB -> AppIcons.WombHeart
    WhiteNoiseSound.SHUSH -> AppIcons.ShushWave
    WhiteNoiseSound.HAIRDRYER -> AppIcons.HairDryer
    WhiteNoiseSound.RAIN -> AppIcons.RainDrop
    WhiteNoiseSound.OCEAN -> AppIcons.OceanWave
    WhiteNoiseSound.SOFT_WHITE -> AppIcons.SoftWind
}
