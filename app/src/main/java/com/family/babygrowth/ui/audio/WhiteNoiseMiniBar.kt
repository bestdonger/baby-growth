package com.family.babygrowth.ui.audio

import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.family.babygrowth.data.audio.WhiteNoisePauseReason
import com.family.babygrowth.data.audio.WhiteNoisePlaybackStatus
import com.family.babygrowth.data.audio.WhiteNoiseState
import com.family.babygrowth.data.audio.WhiteNoiseTimerMode
import com.family.babygrowth.data.audio.WhiteNoiseTimerPolicy
import com.family.babygrowth.ui.components.AppIcons
import com.family.babygrowth.ui.components.AppRadius
import com.family.babygrowth.ui.components.specularTopRim
import com.family.babygrowth.ui.theme.AppTheme
import kotlinx.coroutines.delay

/**
 * 全局悬浮白噪声迷你条：
 * - 仅在播放中 / 暂避 / 暂停保留倒计时 / 渐出时出现，贴合 Keepsake 睡眠语义色；
 * - 实时上报自身高度给宿主布局，避免与底部悬浮 Dock、列表底栏或日记「回到顶部」按钮冲突。
 */
@Composable
fun WhiteNoiseMiniBar(
    state: WhiteNoiseState,
    onOpenSheet: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sem = AppTheme.colors
    val visible = state.status.shouldShowMiniBar
    val lifecycleOwner = LocalLifecycleOwner.current

    var nowElapsed by remember(state.sessionId, state.deadlineElapsedMs, state.status) {
        mutableLongStateOf(SystemClock.elapsedRealtime())
    }
    LaunchedEffect(lifecycleOwner, visible, state.sessionId, state.status, state.deadlineElapsedMs) {
        if (!visible || state.status == WhiteNoisePlaybackStatus.PAUSED_BY_USER) return@LaunchedEffect
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                nowElapsed = SystemClock.elapsedRealtime()
                delay(1_000L)
            }
        }
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + slideInVertically { it / 2 },
        exit = fadeOut() + slideOutVertically { it / 2 },
        modifier = modifier,
    ) {
        val remText = WhiteNoiseTimerPolicy.formatRemainingCompact(state.remainingMillisAt(nowElapsed))
        val subtitle = when {
            state.status == WhiteNoisePlaybackStatus.FADING_OUT -> "正在温和渐弱停止…"
            state.pauseReason == WhiteNoisePauseReason.BECOMING_NOISY -> "外接设备已断开 · 已暂停"
            state.status == WhiteNoisePlaybackStatus.PAUSED_BY_USER -> if (remText.isNotEmpty()) "已暂停 · 剩余 $remText" else "已暂停"
            state.status == WhiteNoisePlaybackStatus.PAUSED_TRANSIENT -> "暂避其他音频 · 剩余 $remText"
            state.timerMode == WhiteNoiseTimerMode.FOLLOW_SLEEP -> "随睡眠结束 · $remText"
            remText.isNotEmpty() -> "剩余 $remText"
            else -> "播放中"
        }
        val isActive = state.status == WhiteNoisePlaybackStatus.PLAYING ||
            state.status == WhiteNoisePlaybackStatus.STARTING
        val isFading = state.status == WhiteNoisePlaybackStatus.FADING_OUT
        val isStopped = state.status == WhiteNoisePlaybackStatus.STOPPED

        Surface(
            shape = RoundedCornerShape(AppRadius.Pill),
            color = MaterialTheme.colorScheme.surface.copy(alpha = if (sem.isDark) 0.94f else 0.96f),
            border = BorderStroke(0.9.dp, sem.accentSleep.copy(alpha = if (sem.isDark) 0.45f else 0.34f)),
            shadowElevation = if (sem.isDark) 8.dp else 6.dp,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(AppRadius.Pill))
                .clickable(enabled = !isStopped, role = Role.Button, onClick = onOpenSheet)
                .semantics {
                    role = Role.Button
                    contentDescription = "睡眠白噪声，${state.sound.label}，$subtitle，点击展开控制面板"
                },
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                sem.accentSleepBg.copy(alpha = if (sem.isDark) 0.55f else 0.72f),
                                MaterialTheme.colorScheme.surface.copy(alpha = if (sem.isDark) 0.85f else 0.92f),
                            ),
                        ),
                    )
                    .specularTopRim(sem.specular, alpha = 0.25f, insetHorizontal = 16.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(sem.accentSleep.copy(alpha = if (sem.isDark) 0.28f else 0.16f)),
                    ) {
                        Icon(
                            imageVector = AppIcons.SoundWave,
                            contentDescription = null,
                            tint = sem.accentSleep,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Column(
                        verticalArrangement = Arrangement.spacedBy(1.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            text = state.sound.label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (state.pauseReason == WhiteNoisePauseReason.BECOMING_NOISY) {
                                sem.statusSoon
                            } else {
                                sem.accentSleep
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(
                        onClick = onTogglePlayPause,
                        enabled = !isFading && !isStopped,
                        modifier = Modifier.size(40.dp),
                    ) {
                        Icon(
                            imageVector = if (isActive || isFading) AppIcons.PauseBars else Icons.Default.PlayArrow,
                            contentDescription = if (isActive || isFading) "暂停白噪声" else "继续播放白噪声",
                            tint = if (isFading || isStopped) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f) else sem.accentSleep,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    IconButton(
                        onClick = onStop,
                        enabled = !isStopped,
                        modifier = Modifier.size(40.dp),
                    ) {
                        Icon(
                            imageVector = AppIcons.StopSquare,
                            contentDescription = "停止白噪声",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}
