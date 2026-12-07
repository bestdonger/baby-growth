package com.family.babygrowth.data.audio

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRouting
import android.media.AudioTrack
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import androidx.core.app.ServiceCompat
import com.family.babygrowth.BabyApp
import com.family.babygrowth.MainActivity
import com.family.babygrowth.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * 睡眠白噪声前台播放服务（foregroundServiceType="mediaPlayback"，START_NOT_STICKY）：
 * - 唯一播放状态写入者，按单调 sessionId + runnerGen 隔离全部异步回调（焦点/路由/渐出/定时/睡眠观察）；
 * - 绝对 2 小时会话硬上限贯穿暂停、恢复、切定时与 +15 分延长，绝不突破；
 * - 独立高优音频线程运行纯 Kotlin 实时 DSP 并写入单路 AudioTrack，含短写循环、序列化启停与蓝牙断连立刻静音。
 */
class WhiteNoiseService : Service() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val runnerGenSeq = AtomicLong(0L)

    private lateinit var controller: WhiteNoiseController
    private lateinit var audioManager: AudioManager
    private lateinit var notificationManager: NotificationManager
    private var mediaSession: MediaSession? = null
    private var wakeLock: PowerManager.WakeLock? = null

    private var currentState: WhiteNoiseState = WhiteNoiseState()
    private var lastStartId: Int = 0
    private val synthLock = Any()
    private var synthesizer: WhiteNoiseSynthesizer? = null
    private var audioRunner: AudioOutputRunner? = null
    private var activeRunnerGen: Long = 0L
    private var lastRunnerGenForSession: Long = 0L
    private val latchedRouteLossSessionId = AtomicLong(0L)
    private var audioFocusRequest: AudioFocusRequest? = null
    private var noisyReceiverRegistered = false
    private var isInForeground = false

    private var timerJob: Job? = null
    private var sleepObserverJob: Job? = null
    private var pausedIdleCleanupJob: Job? = null
    private var resumeValidationJob: Job? = null

    private val becomingNoisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                val sid = currentState.sessionId
                handleBecomingNoisy(sid)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        val app = application as BabyApp
        controller = app.container.whiteNoiseController
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        ensureNotificationChannel()
        initMediaSession()
        currentState = controller.state.value
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        val action = intent?.action
        val startedAsFgs = intent?.getBooleanExtra(EXTRA_STARTED_AS_FGS, false) == true
        val targetSessionId = intent?.getLongExtra(EXTRA_SESSION_ID, 0L) ?: 0L

        // 凡通过 startForegroundService 投递的命令，在任何提前返回或异步校验前必须先满足 FGS 提升契约
        if (startedAsFgs && !isInForeground) {
            val placeholder = if (currentState.status != WhiteNoisePlaybackStatus.STOPPED) {
                currentState
            } else {
                currentState.copy(status = WhiteNoisePlaybackStatus.STARTING)
            }
            if (!promoteToForeground(placeholder)) {
                stopImmediatelyAndReset(errorText = "系统限制了后台播放启动，请在应用内重试")
                return START_NOT_STICKY
            }
        }

        when (action) {
            ACTION_PLAY -> {
                val sound = WhiteNoiseSound.fromId(intent.getStringExtra(EXTRA_SOUND_ID))
                val volume = intent.getFloatExtra(EXTRA_VOLUME, WhiteNoiseSynthesizer.DEFAULT_VOLUME).coerceIn(0.05f, 1f)
                val timerMode = runCatching {
                    WhiteNoiseTimerMode.valueOf(intent.getStringExtra(EXTRA_TIMER_MODE) ?: WhiteNoiseTimerMode.FIXED_MINUTES.name)
                }.getOrDefault(WhiteNoiseTimerMode.FIXED_MINUTES)
                val fixedMinutes = WhiteNoiseTimerPolicy.sanitizeFixedMinutes(
                    intent.getIntExtra(EXTRA_FIXED_MINUTES, WhiteNoiseTimerPolicy.DEFAULT_TIMER_MINUTES),
                )
                val boundSleep = extractBoundSleep(intent, timerMode)
                startNewPlayback(
                    sound = sound,
                    volume = volume,
                    timerMode = if (boundSleep != null) WhiteNoiseTimerMode.FOLLOW_SLEEP else WhiteNoiseTimerMode.FIXED_MINUTES,
                    fixedMinutes = fixedMinutes,
                    boundSleep = boundSleep,
                )
            }

            ACTION_PAUSE -> {
                if (matchesActiveSession(targetSessionId) && currentState.status != WhiteNoisePlaybackStatus.STOPPED) {
                    pauseByUser()
                } else if (currentState.status == WhiteNoisePlaybackStatus.STOPPED) {
                    stopForegroundAndSelf(startId)
                }
            }

            ACTION_RESUME -> {
                // 仅恢复当前有效会话，拒绝陈旧通知触发意外的新开播，也绝不因过期会话误杀正在 STARTING 的新会话
                if (matchesActiveSession(targetSessionId) &&
                    (currentState.status == WhiteNoisePlaybackStatus.PAUSED_BY_USER ||
                        currentState.status == WhiteNoisePlaybackStatus.PAUSED_TRANSIENT)
                ) {
                    resumeFromPaused()
                } else if (currentState.status == WhiteNoisePlaybackStatus.STOPPED) {
                    stopImmediatelyAndReset()
                }
            }

            ACTION_STOP_GRACEFUL -> {
                if (!matchesActiveSession(targetSessionId)) {
                    if (currentState.status == WhiteNoisePlaybackStatus.STOPPED) stopForegroundAndSelf(startId)
                } else if (currentState.status == WhiteNoisePlaybackStatus.PLAYING || currentState.status == WhiteNoisePlaybackStatus.STARTING) {
                    beginGracefulFadeOut(currentState.sessionId)
                } else {
                    stopImmediatelyAndReset()
                }
            }

            ACTION_STOP_IMMEDIATE -> {
                if (matchesActiveSession(targetSessionId) || currentState.status == WhiteNoisePlaybackStatus.STOPPED) {
                    stopImmediatelyAndReset()
                }
            }

            ACTION_SELECT_SOUND -> {
                if (matchesActiveSession(targetSessionId) && currentState.status != WhiteNoisePlaybackStatus.STOPPED) {
                    val sound = WhiteNoiseSound.fromId(intent.getStringExtra(EXTRA_SOUND_ID))
                    handleSelectSound(sound)
                } else if (currentState.status == WhiteNoisePlaybackStatus.STOPPED) {
                    stopForegroundAndSelf(startId)
                }
            }

            ACTION_SET_VOLUME -> {
                if (matchesActiveSession(targetSessionId) && currentState.status != WhiteNoisePlaybackStatus.STOPPED) {
                    val volume = intent.getFloatExtra(EXTRA_VOLUME, currentState.volume).coerceIn(0.05f, 1f)
                    handleSetVolume(volume)
                } else if (currentState.status == WhiteNoisePlaybackStatus.STOPPED) {
                    stopForegroundAndSelf(startId)
                }
            }

            ACTION_SET_TIMER -> {
                if (matchesActiveSession(targetSessionId) && currentState.status != WhiteNoisePlaybackStatus.STOPPED) {
                    val timerMode = runCatching {
                        WhiteNoiseTimerMode.valueOf(intent.getStringExtra(EXTRA_TIMER_MODE) ?: WhiteNoiseTimerMode.FIXED_MINUTES.name)
                    }.getOrDefault(WhiteNoiseTimerMode.FIXED_MINUTES)
                    val fixedMinutes = WhiteNoiseTimerPolicy.sanitizeFixedMinutes(
                        intent.getIntExtra(EXTRA_FIXED_MINUTES, currentState.selectedFixedMinutes),
                    )
                    val boundSleep = extractBoundSleep(intent, timerMode)
                    handleSetTimer(
                        timerMode = if (boundSleep != null) WhiteNoiseTimerMode.FOLLOW_SLEEP else WhiteNoiseTimerMode.FIXED_MINUTES,
                        fixedMinutes = fixedMinutes,
                        boundSleep = boundSleep,
                    )
                } else if (currentState.status == WhiteNoisePlaybackStatus.STOPPED) {
                    stopForegroundAndSelf(startId)
                }
            }

            ACTION_EXTEND_15 -> {
                if (matchesActiveSession(targetSessionId) && currentState.status != WhiteNoisePlaybackStatus.STOPPED) {
                    handleExtend15Minutes()
                } else if (currentState.status == WhiteNoisePlaybackStatus.STOPPED) {
                    stopForegroundAndSelf(startId)
                }
            }

            else -> {
                if (currentState.status == WhiteNoisePlaybackStatus.STOPPED) {
                    stopForegroundAndSelf(startId)
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        stopAudioRunnerImmediate()
        abandonAudioFocus()
        unregisterNoisyReceiver()
        releaseWakeLock()
        timerJob?.cancel()
        sleepObserverJob?.cancel()
        pausedIdleCleanupJob?.cancel()
        resumeValidationJob?.cancel()
        serviceScope.cancel()
        mediaSession?.isActive = false
        mediaSession?.release()
        mediaSession = null
        publishState(
            currentState.copy(
                sessionId = 0L,
                status = WhiteNoisePlaybackStatus.STOPPED,
                deadlineElapsedMs = null,
                pausedRemainingMs = null,
                sessionHardLimitElapsedMs = null,
                boundSleep = null,
                pauseReason = WhiteNoisePauseReason.NONE,
            ),
        )
        super.onDestroy()
    }

    private fun matchesActiveSession(targetSessionId: Long): Boolean =
        targetSessionId <= 0L || (currentState.sessionId > 0L && currentState.sessionId == targetSessionId)

    private fun extractBoundSleep(intent: Intent, timerMode: WhiteNoiseTimerMode): BoundSleepTarget? {
        if (timerMode != WhiteNoiseTimerMode.FOLLOW_SLEEP) return null
        val boundChildId = intent.getLongExtra(EXTRA_BOUND_CHILD_ID, -1L)
        val boundCareId = intent.getLongExtra(EXTRA_BOUND_CARE_ID, -1L)
        val boundSyncId = intent.getStringExtra(EXTRA_BOUND_SYNC_ID).orEmpty()
        val boundChildName = intent.getStringExtra(EXTRA_BOUND_CHILD_NAME).orEmpty()
        return if (boundChildId > 0L && (boundCareId > 0L || boundSyncId.isNotBlank())) {
            BoundSleepTarget(boundChildId, boundCareId, boundSyncId, boundChildName)
        } else {
            null
        }
    }

    private fun startNewPlayback(
        sound: WhiteNoiseSound,
        volume: Float,
        timerMode: WhiteNoiseTimerMode,
        fixedMinutes: Int,
        boundSleep: BoundSleepTarget?,
    ) {
        pausedIdleCleanupJob?.cancel()
        resumeValidationJob?.cancel()
        timerJob?.cancel()
        sleepObserverJob?.cancel()
        stopAudioRunnerImmediate()
        abandonAudioFocus()

        val newSessionId = sessionSeq.incrementAndGet()
        latchedRouteLossSessionId.set(0L)
        val nowElapsed = SystemClock.elapsedRealtime()
        val hardLimit = nowElapsed + WhiteNoiseTimerPolicy.MAX_SESSION_DURATION_MS
        val deadline = WhiteNoiseTimerPolicy.computeDeadlineElapsedMs(
            nowElapsedMs = nowElapsed,
            timerMode = timerMode,
            fixedMinutes = fixedMinutes,
            sessionHardLimitElapsedMs = hardLimit,
        )

        val startingState = WhiteNoiseState(
            sessionId = newSessionId,
            status = WhiteNoisePlaybackStatus.STARTING,
            sound = sound,
            volume = volume,
            timerMode = timerMode,
            selectedFixedMinutes = fixedMinutes,
            deadlineElapsedMs = deadline,
            pausedRemainingMs = null,
            sessionHardLimitElapsedMs = hardLimit,
            boundSleep = boundSleep,
            pauseReason = WhiteNoisePauseReason.NONE,
            lastError = null,
        )
        publishState(startingState)
        if (!promoteToForeground(startingState)) {
            stopImmediatelyAndReset(errorText = "系统限制了后台播放启动，请在应用内重试")
            return
        }

        if (!requestAudioFocus(newSessionId)) {
            stopImmediatelyAndReset(errorText = "当前有其他音频占用，未能播放白噪声")
            return
        }

        val started = startAudioOutput(
            sessionId = newSessionId,
            sound = sound,
            volume = volume,
            fadeInSeconds = WhiteNoiseSynthesizer.FADE_IN_SECONDS,
            hardDeadlineElapsedMs = deadline,
        )
        if (!started) {
            stopImmediatelyAndReset(errorText = "音频设备暂不可用，请重试")
            return
        }

        registerNoisyReceiver()
        updateWakeLockForDeadline(nowElapsed, deadline, hardLimit)
        publishState(
            currentState.copy(
                status = WhiteNoisePlaybackStatus.PLAYING,
                pauseReason = WhiteNoisePauseReason.NONE,
                lastError = null,
            ),
        )
        scheduleTimerForSession(newSessionId, deadline)
        if (timerMode == WhiteNoiseTimerMode.FOLLOW_SLEEP && boundSleep != null) {
            observeBoundSleep(newSessionId, boundSleep)
        }
    }

    private fun pauseByUser() {
        val st = currentState
        if (st.status == WhiteNoisePlaybackStatus.STOPPED ||
            st.status == WhiteNoisePlaybackStatus.PAUSED_BY_USER ||
            st.status == WhiteNoisePlaybackStatus.FADING_OUT
        ) {
            return
        }
        resumeValidationJob?.cancel()
        val nowElapsed = SystemClock.elapsedRealtime()
        val remaining = st.remainingMillisAt(nowElapsed)?.coerceAtLeast(0L)
        timerJob?.cancel()
        stopAudioRunnerImmediate()
        abandonAudioFocus()
        unregisterNoisyReceiver()
        releaseWakeLock()

        if (remaining != null && remaining <= 1_000L) {
            stopImmediatelyAndReset()
            return
        }

        publishState(
            st.copy(
                status = WhiteNoisePlaybackStatus.PAUSED_BY_USER,
                deadlineElapsedMs = null,
                pausedRemainingMs = remaining,
                pauseReason = WhiteNoisePauseReason.USER,
            ),
        )
        schedulePausedIdleCleanup(st.sessionId)
    }

    private fun resumeFromPaused() {
        val st = currentState
        val nowElapsed = SystemClock.elapsedRealtime()
        val hardLimit = st.sessionHardLimitElapsedMs ?: (nowElapsed + WhiteNoiseTimerPolicy.MAX_SESSION_DURATION_MS)
        val savedRem = st.remainingMillisAt(nowElapsed) ?: 0L
        val newDeadline = WhiteNoiseTimerPolicy.computeResumedDeadlineMs(
            nowElapsedMs = nowElapsed,
            savedRemainingMs = savedRem,
            sessionHardLimitElapsedMs = hardLimit,
        )
        if (newDeadline == null) {
            stopImmediatelyAndReset()
            return
        }

        val bound = st.boundSleep
        if (st.timerMode == WhiteNoiseTimerMode.FOLLOW_SLEEP && bound != null) {
            // 恢复随睡绑定前先在 Room 中核实该睡眠记录仍处于进行中，避免暂停期间睡眠已结束还误出声
            val expectedSession = st.sessionId
            resumeValidationJob?.cancel()
            resumeValidationJob = serviceScope.launch {
                val repo = (application as BabyApp).container.repo
                val active = runCatching { repo.activeSleepLogsOnce(bound.childId) }.getOrDefault(emptyList())
                if (currentState.sessionId != expectedSession) return@launch
                if (!WhiteNoiseTimerPolicy.isBoundSleepStillActive(bound, active)) {
                    stopImmediatelyAndReset()
                    return@launch
                }
                executeResumeOutput(currentState)
            }
            return
        }
        executeResumeOutput(st)
    }

    private fun executeResumeOutput(st: WhiteNoiseState) {
        val nowElapsed = SystemClock.elapsedRealtime()
        val hardLimit = st.sessionHardLimitElapsedMs ?: (nowElapsed + WhiteNoiseTimerPolicy.MAX_SESSION_DURATION_MS)
        val savedRem = st.remainingMillisAt(nowElapsed) ?: 0L
        val newDeadline = WhiteNoiseTimerPolicy.computeResumedDeadlineMs(
            nowElapsedMs = nowElapsed,
            savedRemainingMs = savedRem,
            sessionHardLimitElapsedMs = hardLimit,
        )
        if (newDeadline == null) {
            stopImmediatelyAndReset()
            return
        }

        pausedIdleCleanupJob?.cancel()
        val newSessionId = sessionSeq.incrementAndGet()
        latchedRouteLossSessionId.set(0L)
        val startingState = st.copy(
            sessionId = newSessionId,
            status = WhiteNoisePlaybackStatus.STARTING,
            deadlineElapsedMs = newDeadline,
            pausedRemainingMs = null,
            // 保留原始会话绝对硬上限，绝不通过暂停/恢复绕过 2 小时保护
            sessionHardLimitElapsedMs = hardLimit,
            pauseReason = WhiteNoisePauseReason.NONE,
            lastError = null,
        )
        publishState(startingState)
        if (!promoteToForeground(startingState)) {
            stopImmediatelyAndReset(errorText = "系统限制了后台恢复，请回到应用内播放")
            return
        }

        if (!requestAudioFocus(newSessionId)) {
            stopImmediatelyAndReset(errorText = "当前有其他音频占用，未能恢复播放")
            return
        }

        val started = startAudioOutput(
            sessionId = newSessionId,
            sound = st.sound,
            volume = st.volume,
            fadeInSeconds = WhiteNoiseSynthesizer.FADE_IN_SECONDS,
            hardDeadlineElapsedMs = newDeadline,
        )
        if (!started) {
            stopImmediatelyAndReset(errorText = "音频设备暂不可用，请重试")
            return
        }

        registerNoisyReceiver()
        updateWakeLockForDeadline(nowElapsed, newDeadline, hardLimit)
        publishState(
            currentState.copy(
                status = WhiteNoisePlaybackStatus.PLAYING,
                pauseReason = WhiteNoisePauseReason.NONE,
                lastError = null,
            ),
        )
        scheduleTimerForSession(newSessionId, newDeadline)
        val bound = currentState.boundSleep
        if (currentState.timerMode == WhiteNoiseTimerMode.FOLLOW_SLEEP && bound != null) {
            observeBoundSleep(newSessionId, bound)
        }
    }

    private fun handleSelectSound(sound: WhiteNoiseSound) {
        val st = currentState
        if (st.sound == sound) return
        synchronized(synthLock) {
            synthesizer?.switchSound(sound, WhiteNoiseSynthesizer.CROSSFADE_SECONDS)
        }
        publishState(st.copy(sound = sound))
    }

    private fun handleSetVolume(volume: Float) {
        val st = currentState
        synchronized(synthLock) {
            synthesizer?.setVolume(volume)
        }
        publishState(st.copy(volume = volume))
    }

    private fun handleSetTimer(
        timerMode: WhiteNoiseTimerMode,
        fixedMinutes: Int,
        boundSleep: BoundSleepTarget?,
    ) {
        val st = currentState
        if (st.status == WhiteNoisePlaybackStatus.STOPPED || st.status == WhiteNoisePlaybackStatus.FADING_OUT) {
            publishState(
                st.copy(
                    timerMode = timerMode,
                    selectedFixedMinutes = fixedMinutes,
                    boundSleep = boundSleep,
                ),
            )
            return
        }
        val nowElapsed = SystemClock.elapsedRealtime()
        val hardLimit = st.sessionHardLimitElapsedMs ?: (nowElapsed + WhiteNoiseTimerPolicy.MAX_SESSION_DURATION_MS)
        timerJob?.cancel()
        sleepObserverJob?.cancel()

        if (st.status == WhiteNoisePlaybackStatus.PAUSED_BY_USER) {
            val maxRem = (hardLimit - nowElapsed).coerceAtLeast(0L)
            val newRem = if (timerMode == WhiteNoiseTimerMode.FOLLOW_SLEEP) {
                maxRem
            } else {
                (fixedMinutes * 60_000L).coerceAtMost(maxRem)
            }
            if (newRem <= 1_000L) {
                stopImmediatelyAndReset()
                return
            }
            publishState(
                st.copy(
                    timerMode = timerMode,
                    selectedFixedMinutes = fixedMinutes,
                    deadlineElapsedMs = null,
                    pausedRemainingMs = newRem,
                    boundSleep = boundSleep,
                ),
            )
            // 暂停期间切换到随睡绑定也立即安装观察者，确保睡眠在暂停期内结束时自动清掉旧会话
            if (timerMode == WhiteNoiseTimerMode.FOLLOW_SLEEP && boundSleep != null) {
                observeBoundSleep(st.sessionId, boundSleep)
            }
        } else {
            val newDeadline = WhiteNoiseTimerPolicy.computeDeadlineElapsedMs(
                nowElapsedMs = nowElapsed,
                timerMode = timerMode,
                fixedMinutes = fixedMinutes,
                sessionHardLimitElapsedMs = hardLimit,
            )
            if (WhiteNoiseTimerPolicy.isExpired(nowElapsed, newDeadline)) {
                stopImmediatelyAndReset()
                return
            }
            publishState(
                st.copy(
                    timerMode = timerMode,
                    selectedFixedMinutes = fixedMinutes,
                    deadlineElapsedMs = newDeadline,
                    pausedRemainingMs = null,
                    boundSleep = boundSleep,
                ),
            )
            if (st.status.isActiveOutput) {
                audioRunner?.updateHardDeadline(minOf(newDeadline, hardLimit))
                updateWakeLockForDeadline(nowElapsed, newDeadline, hardLimit)
            }
            scheduleTimerForSession(st.sessionId, newDeadline)
            if (timerMode == WhiteNoiseTimerMode.FOLLOW_SLEEP && boundSleep != null) {
                observeBoundSleep(st.sessionId, boundSleep)
            }
        }
    }

    private fun handleExtend15Minutes() {
        val st = currentState
        val nowElapsed = SystemClock.elapsedRealtime()
        if (!st.canExtend15Minutes(nowElapsed)) return
        val hardLimit = st.sessionHardLimitElapsedMs ?: (nowElapsed + WhiteNoiseTimerPolicy.MAX_SESSION_DURATION_MS)
        val isPaused = st.status == WhiteNoisePlaybackStatus.PAUSED_BY_USER
        val (newDeadline, newPausedRem) = WhiteNoiseTimerPolicy.computeExtendedDeadlineMs(
            nowElapsedMs = nowElapsed,
            currentDeadlineElapsedMs = st.deadlineElapsedMs,
            pausedRemainingMs = st.pausedRemainingMs,
            sessionHardLimitElapsedMs = hardLimit,
            isPausedByUser = isPaused,
        )
        publishState(
            st.copy(
                deadlineElapsedMs = newDeadline,
                pausedRemainingMs = newPausedRem,
            ),
        )
        if (!isPaused && newDeadline != null) {
            if (st.status.isActiveOutput) {
                audioRunner?.updateHardDeadline(minOf(newDeadline, hardLimit))
                updateWakeLockForDeadline(nowElapsed, newDeadline, hardLimit)
            }
            scheduleTimerForSession(st.sessionId, newDeadline)
        }
    }

    private fun beginGracefulFadeOut(expectedSessionId: Long) {
        val st = currentState
        if (st.sessionId != expectedSessionId || st.status == WhiteNoisePlaybackStatus.STOPPED) return
        if (st.status == WhiteNoisePlaybackStatus.FADING_OUT) return
        if (st.status != WhiteNoisePlaybackStatus.PLAYING && st.status != WhiteNoisePlaybackStatus.STARTING) {
            stopImmediatelyAndReset()
            return
        }
        val nowElapsed = SystemClock.elapsedRealtime()
        val effectiveDeadline = when {
            st.deadlineElapsedMs != null && st.sessionHardLimitElapsedMs != null ->
                minOf(st.deadlineElapsedMs, st.sessionHardLimitElapsedMs)
            else -> st.deadlineElapsedMs ?: st.sessionHardLimitElapsedMs
        }
        val fadeSec = WhiteNoiseTimerPolicy.resolveFadeOutSeconds(nowElapsed, effectiveDeadline)
        if (fadeSec <= 0f) {
            stopImmediatelyAndReset()
            return
        }
        val dspFadeSec = if (effectiveDeadline != null) {
            (fadeSec - 0.14f).coerceAtLeast(0.08f)
        } else {
            fadeSec
        }

        timerJob?.cancel()
        sleepObserverJob?.cancel()
        pausedIdleCleanupJob?.cancel()
        if (effectiveDeadline != null) {
            audioRunner?.updateHardDeadline(effectiveDeadline)
        }
        synchronized(synthLock) {
            synthesizer?.startFadeOut(dspFadeSec)
        }
        publishState(st.copy(status = WhiteNoisePlaybackStatus.FADING_OUT))
        // 在状态发布与通知更新后按单调时钟重算剩余毫秒，保证硬切断严格不晚于 effectiveDeadline
        val hardCutoffMs = if (effectiveDeadline != null) {
            (effectiveDeadline - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
        } else {
            ((fadeSec * 1000f).toLong() + 1_000L).coerceIn(1_000L, 5_000L)
        }
        timerJob = serviceScope.launch {
            if (hardCutoffMs > 0L) delay(hardCutoffMs)
            if (currentState.sessionId == expectedSessionId && currentState.status == WhiteNoisePlaybackStatus.FADING_OUT) {
                stopImmediatelyAndReset()
            }
        }
    }

    private fun onFadeOutFinished(completedSessionId: Long, completedRunnerGen: Long) {
        if (currentState.sessionId != completedSessionId || activeRunnerGen != completedRunnerGen) return
        if (currentState.status != WhiteNoisePlaybackStatus.FADING_OUT) return
        stopImmediatelyAndReset()
    }

    private fun handleBecomingNoisy(expectedSessionId: Long, expectedRunnerGen: Long? = null) {
        val st = currentState
        if (st.sessionId != expectedSessionId || expectedSessionId <= 0L) return
        val isLatchedForThisSession = latchedRouteLossSessionId.get() == expectedSessionId
        if (expectedRunnerGen != null && !isLatchedForThisSession) {
            val matchesActive = activeRunnerGen == expectedRunnerGen
            val matchesTransientPaused = st.status == WhiteNoisePlaybackStatus.PAUSED_TRANSIENT &&
                lastRunnerGenForSession == expectedRunnerGen
            if (!matchesActive && !matchesTransientPaused) return
        }
        if (!st.status.isActiveOutput && st.status != WhiteNoisePlaybackStatus.PAUSED_TRANSIENT) return

        val nowElapsed = SystemClock.elapsedRealtime()
        val remaining = st.remainingMillisAt(nowElapsed)?.coerceAtLeast(0L)
        timerJob?.cancel()
        resumeValidationJob?.cancel()
        stopAudioRunnerImmediate()
        abandonAudioFocus()
        unregisterNoisyReceiver()
        releaseWakeLock()
        publishState(
            st.copy(
                status = WhiteNoisePlaybackStatus.PAUSED_BY_USER,
                deadlineElapsedMs = null,
                pausedRemainingMs = remaining,
                pauseReason = WhiteNoisePauseReason.BECOMING_NOISY,
            ),
        )
        schedulePausedIdleCleanup(st.sessionId)
    }

    private fun handleAudioFocusChange(callbackSessionId: Long, focusChange: Int) {
        val st = currentState
        if (st.sessionId != callbackSessionId || callbackSessionId <= 0L) return
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                stopImmediatelyAndReset()
            }

            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK,
            -> {
                if (st.status == WhiteNoisePlaybackStatus.PLAYING || st.status == WhiteNoisePlaybackStatus.STARTING) {
                    stopAudioRunnerImmediate()
                    releaseWakeLock()
                    publishState(
                        st.copy(
                            status = WhiteNoisePlaybackStatus.PAUSED_TRANSIENT,
                            pauseReason = WhiteNoisePauseReason.AUDIO_FOCUS_TRANSIENT,
                        ),
                    )
                } else if (st.status == WhiteNoisePlaybackStatus.FADING_OUT) {
                    stopImmediatelyAndReset()
                }
            }

            AudioManager.AUDIOFOCUS_GAIN -> {
                if (latchedRouteLossSessionId.get() == callbackSessionId) {
                    handleBecomingNoisy(callbackSessionId)
                    return
                }
                val nowElapsed = SystemClock.elapsedRealtime()
                if (WhiteNoiseTimerPolicy.shouldResumeAfterFocusGain(st, callbackSessionId, nowElapsed)) {
                    val hardLimit = st.sessionHardLimitElapsedMs ?: (nowElapsed + WhiteNoiseTimerPolicy.MAX_SESSION_DURATION_MS)
                    val effDeadline = st.deadlineElapsedMs?.let { minOf(it, hardLimit) } ?: hardLimit
                    val started = startAudioOutput(
                        sessionId = callbackSessionId,
                        sound = st.sound,
                        volume = st.volume,
                        fadeInSeconds = WhiteNoiseSynthesizer.FADE_IN_SECONDS,
                        hardDeadlineElapsedMs = effDeadline,
                    )
                    if (started) {
                        updateWakeLockForDeadline(nowElapsed, effDeadline, hardLimit)
                        publishState(
                            st.copy(
                                status = WhiteNoisePlaybackStatus.PLAYING,
                                pauseReason = WhiteNoisePauseReason.NONE,
                            ),
                        )
                    } else {
                        stopImmediatelyAndReset()
                    }
                } else if (st.status == WhiteNoisePlaybackStatus.PAUSED_TRANSIENT) {
                    val effDeadline = when {
                        st.deadlineElapsedMs != null && st.sessionHardLimitElapsedMs != null ->
                            minOf(st.deadlineElapsedMs, st.sessionHardLimitElapsedMs)
                        else -> st.deadlineElapsedMs ?: st.sessionHardLimitElapsedMs
                    }
                    if (WhiteNoiseTimerPolicy.isExpired(nowElapsed, effDeadline)) {
                        stopImmediatelyAndReset()
                    }
                }
            }
        }
    }

    private fun stopImmediatelyAndReset(errorText: String? = null) {
        timerJob?.cancel()
        sleepObserverJob?.cancel()
        pausedIdleCleanupJob?.cancel()
        resumeValidationJob?.cancel()
        stopAudioRunnerImmediate()
        lastRunnerGenForSession = 0L
        latchedRouteLossSessionId.set(0L)
        abandonAudioFocus()
        unregisterNoisyReceiver()
        releaseWakeLock()
        publishState(
            currentState.copy(
                sessionId = 0L,
                status = WhiteNoisePlaybackStatus.STOPPED,
                deadlineElapsedMs = null,
                pausedRemainingMs = null,
                sessionHardLimitElapsedMs = null,
                boundSleep = null,
                pauseReason = WhiteNoisePauseReason.NONE,
                lastError = errorText,
            ),
        )
        stopForegroundAndSelf(lastStartId)
    }

    private fun scheduleTimerForSession(sessionId: Long, deadlineElapsedMs: Long) {
        timerJob?.cancel()
        timerJob = serviceScope.launch {
            while (true) {
                val now = SystemClock.elapsedRealtime()
                val st = currentState
                if (st.sessionId != sessionId) return@launch
                if (st.status == WhiteNoisePlaybackStatus.STOPPED || st.status == WhiteNoisePlaybackStatus.PAUSED_BY_USER) {
                    return@launch
                }
                val effDeadline = st.sessionHardLimitElapsedMs?.let { minOf(deadlineElapsedMs, it) } ?: deadlineElapsedMs
                val waitToFade = WhiteNoiseTimerPolicy.millisUntilFadeOutStart(now, effDeadline) ?: return@launch
                if (waitToFade > 0L) {
                    delay(waitToFade.coerceAtMost(30_000L))
                    continue
                }
                if (st.status == WhiteNoisePlaybackStatus.PLAYING || st.status == WhiteNoisePlaybackStatus.STARTING) {
                    beginGracefulFadeOut(sessionId)
                    return@launch
                }
                val waitToEnd = (effDeadline - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
                if (waitToEnd > 0L) {
                    delay(waitToEnd)
                }
                val latest = currentState
                if (latest.sessionId == sessionId && WhiteNoiseTimerPolicy.isExpired(SystemClock.elapsedRealtime(), effDeadline)) {
                    stopImmediatelyAndReset()
                }
                return@launch
            }
        }
    }

    private fun observeBoundSleep(sessionId: Long, target: BoundSleepTarget) {
        sleepObserverJob?.cancel()
        val repo = (application as BabyApp).container.repo
        sleepObserverJob = serviceScope.launch {
            repo.activeSleepLogs(target.childId).collect { activeLogs ->
                val st = currentState
                if (st.sessionId != sessionId || st.timerMode != WhiteNoiseTimerMode.FOLLOW_SLEEP || !target.isSameTarget(st.boundSleep)) {
                    return@collect
                }
                if (!WhiteNoiseTimerPolicy.isBoundSleepStillActive(target, activeLogs)) {
                    if (st.status == WhiteNoisePlaybackStatus.PLAYING || st.status == WhiteNoisePlaybackStatus.STARTING) {
                        beginGracefulFadeOut(sessionId)
                    } else {
                        stopImmediatelyAndReset()
                    }
                }
            }
        }
    }

    private fun schedulePausedIdleCleanup(sessionId: Long) {
        pausedIdleCleanupJob?.cancel()
        pausedIdleCleanupJob = serviceScope.launch {
            delay(PAUSED_IDLE_TIMEOUT_MS)
            if (currentState.sessionId == sessionId && currentState.status == WhiteNoisePlaybackStatus.PAUSED_BY_USER) {
                stopImmediatelyAndReset()
            }
        }
    }

    private fun startAudioOutput(
        sessionId: Long,
        sound: WhiteNoiseSound,
        volume: Float,
        fadeInSeconds: Float,
        hardDeadlineElapsedMs: Long,
    ): Boolean {
        stopAudioRunnerImmediate()
        val runnerGen = runnerGenSeq.incrementAndGet()
        activeRunnerGen = runnerGen
        lastRunnerGenForSession = runnerGen
        val nativeRate = runCatching {
            audioManager.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull()
        }.getOrNull()?.takeIf { it in 22_050..96_000 } ?: WhiteNoiseSynthesizer.DEFAULT_SAMPLE_RATE

        val synth = WhiteNoiseSynthesizer(
            sampleRate = nativeRate,
            initialSound = sound,
            initialVolume = volume,
            seedBase = SystemClock.elapsedRealtimeNanos() xor (sessionId * 0x9E3779B97F4A7C15UL.toLong()) xor runnerGen,
        ).apply {
            startFadeIn(durationSeconds = fadeInSeconds, fromZero = true)
        }
        synchronized(synthLock) {
            synthesizer = synth
        }

        val runner = AudioOutputRunner(
            sessionId = sessionId,
            runnerGen = runnerGen,
            sampleRate = nativeRate,
            initialHardDeadlineElapsedMs = hardDeadlineElapsedMs,
            synthesizer = synth,
            synthLock = synthLock,
            onFadeOutCompleted = { sid, gen ->
                mainHandler.post { onFadeOutFinished(sid, gen) }
            },
            onExternalToSpeakerRouteDrop = { sid, gen ->
                // 同步原子锁存断连会话 ID，即使在投递主线程前发生焦点丢失+恢复也绝不在外放重播
                latchedRouteLossSessionId.set(sid)
                mainHandler.post { handleBecomingNoisy(sid, gen) }
            },
            onFatalError = { sid, gen ->
                mainHandler.post {
                    if (currentState.sessionId == sid && activeRunnerGen == gen) {
                        stopImmediatelyAndReset(errorText = "音频输出中断，已停止播放")
                    }
                }
            },
        )
        return if (runner.start()) {
            audioRunner = runner
            true
        } else {
            activeRunnerGen = 0L
            false
        }
    }

    private fun stopAudioRunnerImmediate() {
        activeRunnerGen = 0L
        audioRunner?.stopImmediate()
        audioRunner = null
        synchronized(synthLock) {
            synthesizer = null
        }
    }

    private fun requestAudioFocus(sessionId: Long): Boolean {
        abandonAudioFocus()
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attrs)
            .setWillPauseWhenDucked(true)
            .setOnAudioFocusChangeListener({ change ->
                handleAudioFocusChange(sessionId, change)
            }, mainHandler)
            .build()
        val res = runCatching { audioManager.requestAudioFocus(req) }.getOrDefault(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
        if (res == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            audioFocusRequest = req
            return true
        }
        return false
    }

    private fun abandonAudioFocus() {
        audioFocusRequest?.let { req ->
            runCatching { audioManager.abandonAudioFocusRequest(req) }
        }
        audioFocusRequest = null
    }

    private fun registerNoisyReceiver() {
        if (noisyReceiverRegistered) return
        val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(becomingNoisyReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                registerReceiver(becomingNoisyReceiver, filter)
            }
            noisyReceiverRegistered = true
        }
    }

    private fun unregisterNoisyReceiver() {
        if (!noisyReceiverRegistered) return
        runCatching { unregisterReceiver(becomingNoisyReceiver) }
        noisyReceiverRegistered = false
    }

    private fun updateWakeLockForDeadline(nowElapsedMs: Long, deadlineElapsedMs: Long, hardLimitElapsedMs: Long) {
        val effDeadline = minOf(deadlineElapsedMs, hardLimitElapsedMs)
        val remainingMs = (effDeadline - nowElapsedMs).coerceAtLeast(0L)
        acquireWakeLock(remainingMs + 60_000L)
    }

    private fun acquireWakeLock(timeoutMs: Long) {
        releaseWakeLock()
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
        val wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "BabyGrowth:WhiteNoisePlayback").apply {
            setReferenceCounted(false)
        }
        runCatching {
            wl.acquire(timeoutMs.coerceIn(60_000L, WhiteNoiseTimerPolicy.MAX_SESSION_DURATION_MS + 120_000L))
            wakeLock = wl
        }
    }

    private fun releaseWakeLock() {
        wakeLock?.let { wl ->
            runCatching { if (wl.isHeld) wl.release() }
        }
        wakeLock = null
    }

    private fun initMediaSession() {
        val session = MediaSession(this, "BabyGrowthWhiteNoise").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() {
                    if (currentState.status == WhiteNoisePlaybackStatus.PAUSED_BY_USER ||
                        currentState.status == WhiteNoisePlaybackStatus.PAUSED_TRANSIENT
                    ) {
                        resumeFromPaused()
                    }
                }

                override fun onPause() {
                    pauseByUser()
                }

                override fun onStop() {
                    if (currentState.status == WhiteNoisePlaybackStatus.PLAYING || currentState.status == WhiteNoisePlaybackStatus.STARTING) {
                        beginGracefulFadeOut(currentState.sessionId)
                    } else {
                        stopImmediatelyAndReset()
                    }
                }

                override fun onCustomAction(action: String, extras: android.os.Bundle?) {
                    when (action) {
                        CUSTOM_ACTION_EXTEND_15 -> handleExtend15Minutes()
                        CUSTOM_ACTION_STOP -> onStop()
                    }
                }
            }, mainHandler)
        }
        mediaSession = session
    }

    private fun publishState(newState: WhiteNoiseState) {
        currentState = newState
        controller.publishFromService(newState)
        updateMediaSession(newState)
        if (isInForeground && newState.status != WhiteNoisePlaybackStatus.STOPPED) {
            runCatching {
                notificationManager.notify(NOTIFICATION_ID, buildNotification(newState))
            }
        }
    }

    private fun updateMediaSession(st: WhiteNoiseState) {
        val session = mediaSession ?: return
        if (st.status == WhiteNoisePlaybackStatus.STOPPED) {
            session.setPlaybackState(
                PlaybackState.Builder()
                    .setState(PlaybackState.STATE_STOPPED, 0L, 0f)
                    .setActions(0L)
                    .build(),
            )
            session.isActive = false
            return
        }
        val subtitle = when {
            st.status == WhiteNoisePlaybackStatus.FADING_OUT -> "正在渐弱停止…"
            st.pauseReason == WhiteNoisePauseReason.BECOMING_NOISY -> "外接音频已断开 · 已暂停"
            st.status == WhiteNoisePlaybackStatus.PAUSED_BY_USER -> "已暂停"
            st.timerMode == WhiteNoiseTimerMode.FOLLOW_SLEEP -> {
                val who = st.boundSleep?.childName?.takeIf { it.isNotBlank() }.orEmpty()
                if (who.isNotEmpty()) "随${who}睡眠结束 · 最长 2 小时" else "随睡眠结束 · 最长 2 小时"
            }
            else -> "睡眠白噪声 · 定时助眠"
        }
        session.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, st.sound.label)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, subtitle)
                .build(),
        )
        val pbState = when (st.status) {
            WhiteNoisePlaybackStatus.PLAYING,
            WhiteNoisePlaybackStatus.STARTING,
            WhiteNoisePlaybackStatus.FADING_OUT,
            -> PlaybackState.STATE_PLAYING
            WhiteNoisePlaybackStatus.PAUSED_BY_USER,
            WhiteNoisePlaybackStatus.PAUSED_TRANSIENT,
            -> PlaybackState.STATE_PAUSED
            WhiteNoisePlaybackStatus.STOPPED -> PlaybackState.STATE_STOPPED
        }
        val allowedActions = if (st.status == WhiteNoisePlaybackStatus.FADING_OUT) {
            PlaybackState.ACTION_STOP
        } else {
            PlaybackState.ACTION_PLAY or
                PlaybackState.ACTION_PAUSE or
                PlaybackState.ACTION_PLAY_PAUSE or
                PlaybackState.ACTION_STOP
        }
        val pbBuilder = PlaybackState.Builder()
            .setState(pbState, 0L, if (pbState == PlaybackState.STATE_PLAYING) 1f else 0f)
            .setActions(allowedActions)
        if (st.canExtend15Minutes(SystemClock.elapsedRealtime())) {
            pbBuilder.addCustomAction(
                PlaybackState.CustomAction.Builder(
                    CUSTOM_ACTION_EXTEND_15,
                    "+15分钟",
                    R.drawable.ic_stat_white_noise,
                ).build(),
            )
        }
        pbBuilder.addCustomAction(
            PlaybackState.CustomAction.Builder(
                CUSTOM_ACTION_STOP,
                "停止",
                R.drawable.ic_stat_white_noise,
            ).build(),
        )
        session.setPlaybackState(pbBuilder.build())
        session.isActive = true
    }

    private fun promoteToForeground(st: WhiteNoiseState): Boolean {
        updateMediaSession(st)
        val notification = buildNotification(st)
        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        } else {
            0
        }
        return runCatching {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                fgsType,
            )
            isInForeground = true
            true
        }.getOrDefault(false)
    }

    private fun stopForegroundAndSelf(targetStartId: Int) {
        if (isInForeground) {
            runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
            isInForeground = false
        }
        if (targetStartId > 0) {
            stopSelfResult(targetStartId)
        } else {
            stopSelf()
        }
    }

    private fun ensureNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "睡眠白噪声",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "宝宝睡眠白噪声后台播放与锁屏控制"
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        notificationManager.createNotificationChannel(channel)
    }

    private fun buildNotification(st: WhiteNoiseState): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_WHITE_NOISE, true)
        }
        val contentPi = PendingIntent.getActivity(
            this,
            REQ_CONTENT,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val nowElapsed = SystemClock.elapsedRealtime()
        val remainingMs = st.remainingMillisAt(nowElapsed)
        val remainingText = WhiteNoiseTimerPolicy.formatRemainingCompact(remainingMs)
        val isPlaying = st.status == WhiteNoisePlaybackStatus.PLAYING || st.status == WhiteNoisePlaybackStatus.STARTING
        val isFading = st.status == WhiteNoisePlaybackStatus.FADING_OUT
        val who = st.boundSleep?.childName?.takeIf { it.isNotBlank() }.orEmpty()

        val statusText = when {
            isFading -> "正在温和渐弱停止…"
            st.pauseReason == WhiteNoisePauseReason.BECOMING_NOISY -> "外接音频已断开 · 已暂停保护宝宝"
            st.status == WhiteNoisePlaybackStatus.PAUSED_BY_USER -> "已暂停 · 剩余 $remainingText"
            st.status == WhiteNoisePlaybackStatus.PAUSED_TRANSIENT -> "暂避其他音频 · 定时运行中"
            st.timerMode == WhiteNoiseTimerMode.FOLLOW_SLEEP ->
                if (who.isNotEmpty()) "随${who}睡眠结束（2 小时兜底）" else "随睡眠结束（2 小时兜底）"
            else -> "定时助眠播放中"
        }

        val builder = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_white_noise)
            .setContentTitle("${st.sound.label} · 睡眠白噪声")
            .setContentText(statusText)
            .setContentIntent(contentPi)
            .setOngoing(isPlaying || isFading)
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)

        // 运行中启用原生倒计时 Chronometer，通知栏每秒自动刷新不陈旧
        if (isPlaying && remainingMs != null && remainingMs > 0L) {
            builder
                .setShowWhen(true)
                .setUsesChronometer(true)
                .setChronometerCountDown(true)
                .setWhen(System.currentTimeMillis() + remainingMs)
        } else {
            builder
                .setShowWhen(false)
                .setUsesChronometer(false)
        }

        val compactIndices = mutableListOf<Int>()
        var actionIdx = 0

        // 渐出态仅提供立即停止，与面板/迷你条/MediaSession 保持一致
        if (!isFading) {
            val toggleActionName = if (isPlaying) ACTION_PAUSE else ACTION_RESUME
            val toggleIntent = buildSimpleActionIntent(
                context = this,
                action = toggleActionName,
                sessionId = st.sessionId,
                startedAsFgs = !isPlaying,
            )
            val togglePi = if (!isPlaying) {
                PendingIntent.getForegroundService(
                    this,
                    REQ_TOGGLE,
                    toggleIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            } else {
                PendingIntent.getService(
                    this,
                    REQ_TOGGLE,
                    toggleIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            }
            builder.addAction(
                Notification.Action.Builder(null, if (isPlaying) "暂停" else "继续", togglePi).build(),
            )
            compactIndices.add(actionIdx++)
        }

        val canExtend = st.canExtend15Minutes(nowElapsed)
        if (canExtend) {
            val extendIntent = buildSimpleActionIntent(this, ACTION_EXTEND_15, sessionId = st.sessionId)
            val extendPi = PendingIntent.getService(
                this,
                REQ_EXTEND,
                extendIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            builder.addAction(Notification.Action.Builder(null, "+15分", extendPi).build())
            actionIdx++
        }

        val stopIntent = buildSimpleActionIntent(
            this,
            if (isFading) ACTION_STOP_IMMEDIATE else ACTION_STOP_GRACEFUL,
            sessionId = st.sessionId,
        )
        val stopPi = PendingIntent.getService(
            this,
            REQ_STOP,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        builder.addAction(Notification.Action.Builder(null, "停止", stopPi).build())
        compactIndices.add(actionIdx)

        // 暂停态通知允许用户左滑清除，清除时立刻结束休眠会话避免后台残留空挂服务
        if (!isPlaying && !isFading) {
            val deleteIntent = buildSimpleActionIntent(this, ACTION_STOP_IMMEDIATE, sessionId = st.sessionId)
            val deletePi = PendingIntent.getService(
                this,
                REQ_DELETE,
                deleteIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            builder.setDeleteIntent(deletePi)
        }

        val token = mediaSession?.sessionToken
        if (token != null) {
            val style = Notification.MediaStyle()
                .setMediaSession(token)
                .setShowActionsInCompactView(*compactIndices.toIntArray())
            builder.setStyle(style)
        }
        return builder.build()
    }

    /**
     * 独立封装的单次 AudioTrack 输出执行器：
     * - 通过 startLock 严格序列化 play() 与 stopImmediate()，取消后绝不迟到调用 play()；
     * - 携带唯一 runnerGen 校验全部异步回调，防止旧执行器残留回调误伤新会话；
     * - 完整处理 AudioTrack 短写与外接设备断连回落内置外放。
     */
    private class AudioOutputRunner(
        private val sessionId: Long,
        private val runnerGen: Long,
        private val sampleRate: Int,
        initialHardDeadlineElapsedMs: Long,
        private val synthesizer: WhiteNoiseSynthesizer,
        private val synthLock: Any,
        private val onFadeOutCompleted: (Long, Long) -> Unit,
        private val onExternalToSpeakerRouteDrop: (Long, Long) -> Unit,
        private val onFatalError: (Long, Long) -> Unit,
    ) {
        private val stopRequested = AtomicBoolean(false)
        private val startLock = Any()
        @Volatile
        private var hardDeadlineElapsedMs: Long = initialHardDeadlineElapsedMs
        @Volatile
        private var trackRef: AudioTrack? = null
        private var workerThread: Thread? = null

        fun updateHardDeadline(newDeadlineElapsedMs: Long) {
            hardDeadlineElapsedMs = newDeadlineElapsedMs
        }

        fun start(): Boolean {
            val minBufBytes = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            )
            if (minBufBytes <= 0) return false
            val targetBufBytes = ((sampleRate / 8) * 2).coerceAtLeast(minBufBytes * 2)

            val track = runCatching {
                AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build(),
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setSampleRate(sampleRate)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build(),
                    )
                    .setBufferSizeInBytes(targetBufBytes)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
            }.getOrNull() ?: return false

            if (track.state != AudioTrack.STATE_INITIALIZED) {
                runCatching { track.release() }
                return false
            }

            val routeLock = Any()
            var lastWasExternalOutput: Boolean? = null
            fun evaluateRoute(router: AudioRouting) {
                if (stopRequested.get()) return
                val snapshot = inspectExternalOutput(router) ?: return
                val (hasExternal, isBuiltinSpeakerOnly) = snapshot
                val droppedToSpeaker = synchronized(routeLock) {
                    val dropped = lastWasExternalOutput == true && !hasExternal && isBuiltinSpeakerOnly
                    lastWasExternalOutput = hasExternal
                    dropped
                }
                if (droppedToSpeaker) {
                    // 先同步原子锁存断连会话 ID，再立刻静音停播，杜绝焦点恢复在两步间隙抢跑外放
                    onExternalToSpeakerRouteDrop(sessionId, runnerGen)
                    stopImmediate()
                }
            }

            val routingListener = AudioRouting.OnRoutingChangedListener { router ->
                evaluateRoute(router)
            }
            runCatching { track.addOnRoutingChangedListener(routingListener, Handler(Looper.getMainLooper())) }

            synchronized(startLock) {
                if (stopRequested.get()) {
                    runCatching { track.removeOnRoutingChangedListener(routingListener) }
                    runCatching { track.release() }
                    return false
                }
                trackRef = track
            }

            val thread = Thread({
                Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
                val chunkSamples = (sampleRate / 40).coerceIn(512, 2048)
                val pcm = ShortArray(chunkSamples)
                var fadeFinished = false
                try {
                    val startedPlaying = synchronized(startLock) {
                        if (stopRequested.get()) {
                            false
                        } else {
                            track.play()
                            true
                        }
                    }
                    if (!startedPlaying) return@Thread

                    // 在 play() 建立真实音频路由后再采样一次初始外接设备状态
                    evaluateRoute(track)

                    // 预填极短静音平滑启动
                    if (writeFullyBeforeDeadline(track, pcm) != WriteOutcome.OK) return@Thread

                    while (!stopRequested.get()) {
                        if (SystemClock.elapsedRealtime() >= hardDeadlineElapsedMs) {
                            fadeFinished = true
                            break
                        }
                        val done = synchronized(synthLock) {
                            synthesizer.renderPcm16(pcm, pcm.size)
                        }
                        if (stopRequested.get()) break
                        val writeStatus = writeFullyBeforeDeadline(track, pcm)
                        if (writeStatus == WriteOutcome.DEADLINE_REACHED) {
                            fadeFinished = true
                            break
                        }
                        if (writeStatus == WriteOutcome.ERROR) {
                            if (!stopRequested.get()) {
                                onFatalError(sessionId, runnerGen)
                            }
                            break
                        }
                        if (done) {
                            fadeFinished = true
                            pcm.fill(0)
                            writeFullyBeforeDeadline(track, pcm)
                            break
                        }
                    }
                } catch (_: Throwable) {
                    if (!stopRequested.get()) {
                        onFatalError(sessionId, runnerGen)
                    }
                } finally {
                    runCatching { track.removeOnRoutingChangedListener(routingListener) }
                    synchronized(startLock) {
                        runCatching {
                            if (fadeFinished && !stopRequested.get()) {
                                // 自然渐出完成：仅 stop() 让硬件缓冲尾静音平稳排空，避免 flush() 咔嗒截断尾音
                                if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                                    track.stop()
                                }
                            } else {
                                track.setVolume(0f)
                                if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                                    track.pause()
                                }
                                track.flush()
                                track.stop()
                            }
                        }
                        runCatching { track.release() }
                        trackRef = null
                    }
                    if (fadeFinished && !stopRequested.get()) {
                        onFadeOutCompleted(sessionId, runnerGen)
                    }
                }
            }, "WhiteNoiseAudio-$sessionId-$runnerGen")
            workerThread = thread
            thread.start()
            return true
        }

        private enum class WriteOutcome { OK, DEADLINE_REACHED, ERROR }

        private fun writeFullyBeforeDeadline(track: AudioTrack, buffer: ShortArray): WriteOutcome {
            var offset = 0
            while (offset < buffer.size && !stopRequested.get()) {
                val remMs = hardDeadlineElapsedMs - SystemClock.elapsedRealtime()
                if (remMs <= 0L) return WriteOutcome.DEADLINE_REACHED
                val maxSamples = ((remMs * sampleRate) / 1000L)
                    .coerceIn(1L, (buffer.size - offset).toLong())
                    .toInt()
                val written = track.write(buffer, offset, maxSamples, AudioTrack.WRITE_BLOCKING)
                if (written < 0) return WriteOutcome.ERROR
                if (written == 0) {
                    if (stopRequested.get()) return WriteOutcome.ERROR
                    Thread.yield()
                } else {
                    offset += written
                }
            }
            return if (stopRequested.get()) WriteOutcome.ERROR else WriteOutcome.OK
        }

        fun stopImmediate() {
            if (!stopRequested.compareAndSet(false, true)) return
            synchronized(startLock) {
                trackRef?.let { t ->
                    runCatching {
                        t.setVolume(0f)
                        t.pause()
                        t.flush()
                    }
                }
            }
            workerThread?.let { t ->
                t.interrupt()
                if (Thread.currentThread() !== t) {
                    runCatching { t.join(150L) }
                }
            }
        }

        /** 返回 (是否存在外接耳机/蓝牙输出, 是否仅内置外放)；若系统尚未上报路由（null/空）返回 null 保留上次记录。 */
        private fun inspectExternalOutput(router: AudioRouting): Pair<Boolean, Boolean>? {
            if (Build.VERSION.SDK_INT >= 36) {
                val devices = runCatching { router.routedDevices }.getOrNull()
                if (!devices.isNullOrEmpty()) {
                    val hasExternal = devices.any { isExternalAudioDevice(it) }
                    val isSpeakerOnly = !hasExternal && devices.any { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                    return hasExternal to isSpeakerOnly
                }
            }
            val single = runCatching { router.routedDevice }.getOrNull() ?: return null
            val external = isExternalAudioDevice(single)
            return external to (!external && single.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
        }

        private fun isExternalAudioDevice(device: AudioDeviceInfo): Boolean = when (device.type) {
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_USB_DEVICE,
            AudioDeviceInfo.TYPE_HEARING_AID,
            -> true
            else -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                (device.type == AudioDeviceInfo.TYPE_BLE_HEADSET || device.type == AudioDeviceInfo.TYPE_BLE_SPEAKER)
        }
    }

    companion object {
        const val CHANNEL_ID = "sleep_white_noise"
        const val NOTIFICATION_ID = 2048
        const val EXTRA_OPEN_WHITE_NOISE = "open_white_noise_sheet"

        const val ACTION_PLAY = "com.family.babygrowth.action.WHITE_NOISE_PLAY"
        const val ACTION_PAUSE = "com.family.babygrowth.action.WHITE_NOISE_PAUSE"
        const val ACTION_RESUME = "com.family.babygrowth.action.WHITE_NOISE_RESUME"
        const val ACTION_STOP_GRACEFUL = "com.family.babygrowth.action.WHITE_NOISE_STOP_GRACEFUL"
        const val ACTION_STOP_IMMEDIATE = "com.family.babygrowth.action.WHITE_NOISE_STOP_IMMEDIATE"
        const val ACTION_SELECT_SOUND = "com.family.babygrowth.action.WHITE_NOISE_SELECT_SOUND"
        const val ACTION_SET_VOLUME = "com.family.babygrowth.action.WHITE_NOISE_SET_VOLUME"
        const val ACTION_SET_TIMER = "com.family.babygrowth.action.WHITE_NOISE_SET_TIMER"
        const val ACTION_EXTEND_15 = "com.family.babygrowth.action.WHITE_NOISE_EXTEND_15"

        private const val CUSTOM_ACTION_EXTEND_15 = "extend_15_min"
        private const val CUSTOM_ACTION_STOP = "stop_white_noise"
        private const val EXTRA_SOUND_ID = "sound_id"
        private const val EXTRA_VOLUME = "volume"
        private const val EXTRA_TIMER_MODE = "timer_mode"
        private const val EXTRA_FIXED_MINUTES = "fixed_minutes"
        private const val EXTRA_BOUND_CHILD_ID = "bound_child_id"
        private const val EXTRA_BOUND_CARE_ID = "bound_care_id"
        private const val EXTRA_BOUND_SYNC_ID = "bound_sync_id"
        private const val EXTRA_BOUND_CHILD_NAME = "bound_child_name"
        private const val EXTRA_SESSION_ID = "session_id"
        private const val EXTRA_STARTED_AS_FGS = "started_as_fgs"

        private val sessionSeq = AtomicLong(0L)

        private const val REQ_CONTENT = 3101
        private const val REQ_TOGGLE = 3102
        private const val REQ_EXTEND = 3103
        private const val REQ_STOP = 3104
        private const val REQ_DELETE = 3105

        private const val PAUSED_IDLE_TIMEOUT_MS = 10L * 60_000L

        fun buildPlayIntent(
            context: Context,
            sound: WhiteNoiseSound,
            volume: Float,
            timerMode: WhiteNoiseTimerMode,
            fixedMinutes: Int,
            boundSleep: BoundSleepTarget?,
            startedAsFgs: Boolean = false,
        ): Intent = Intent(context, WhiteNoiseService::class.java).apply {
            action = ACTION_PLAY
            putExtra(EXTRA_SOUND_ID, sound.id)
            putExtra(EXTRA_VOLUME, volume)
            putExtra(EXTRA_TIMER_MODE, timerMode.name)
            putExtra(EXTRA_FIXED_MINUTES, fixedMinutes)
            putExtra(EXTRA_STARTED_AS_FGS, startedAsFgs)
            if (boundSleep != null) {
                putExtra(EXTRA_BOUND_CHILD_ID, boundSleep.childId)
                putExtra(EXTRA_BOUND_CARE_ID, boundSleep.careLogId)
                putExtra(EXTRA_BOUND_SYNC_ID, boundSleep.careLogSyncId)
                putExtra(EXTRA_BOUND_CHILD_NAME, boundSleep.childName)
            }
        }

        fun buildSimpleActionIntent(
            context: Context,
            action: String,
            sessionId: Long = 0L,
            startedAsFgs: Boolean = false,
        ): Intent = Intent(context, WhiteNoiseService::class.java).apply {
            this.action = action
            if (sessionId > 0L) putExtra(EXTRA_SESSION_ID, sessionId)
            if (startedAsFgs) putExtra(EXTRA_STARTED_AS_FGS, true)
        }

        fun buildSelectSoundIntent(context: Context, sound: WhiteNoiseSound, sessionId: Long = 0L): Intent =
            Intent(context, WhiteNoiseService::class.java).apply {
                action = ACTION_SELECT_SOUND
                putExtra(EXTRA_SOUND_ID, sound.id)
                if (sessionId > 0L) putExtra(EXTRA_SESSION_ID, sessionId)
            }

        fun buildSetVolumeIntent(context: Context, volume: Float, sessionId: Long = 0L): Intent =
            Intent(context, WhiteNoiseService::class.java).apply {
                action = ACTION_SET_VOLUME
                putExtra(EXTRA_VOLUME, volume)
                if (sessionId > 0L) putExtra(EXTRA_SESSION_ID, sessionId)
            }

        fun buildSetTimerIntent(
            context: Context,
            timerMode: WhiteNoiseTimerMode,
            fixedMinutes: Int,
            boundSleep: BoundSleepTarget?,
            sessionId: Long = 0L,
        ): Intent = Intent(context, WhiteNoiseService::class.java).apply {
            action = ACTION_SET_TIMER
            putExtra(EXTRA_TIMER_MODE, timerMode.name)
            putExtra(EXTRA_FIXED_MINUTES, fixedMinutes)
            if (sessionId > 0L) putExtra(EXTRA_SESSION_ID, sessionId)
            if (boundSleep != null) {
                putExtra(EXTRA_BOUND_CHILD_ID, boundSleep.childId)
                putExtra(EXTRA_BOUND_CARE_ID, boundSleep.careLogId)
                putExtra(EXTRA_BOUND_SYNC_ID, boundSleep.careLogSyncId)
                putExtra(EXTRA_BOUND_CHILD_NAME, boundSleep.childName)
            }
        }
    }
}
