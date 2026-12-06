package com.family.babygrowth.data.audio

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.family.babygrowth.data.AppPrefs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 全 App 统一白噪声控制器（挂在 AppContainer 中）：
 * - 暴露只读 StateFlow<WhiteNoiseState> 给首页、照护页、迷你条和底部面板；
 * - 播放期间由 WhiteNoiseService 作为唯一状态写入者；未启动服务时仅更新本地偏好与静态状态，零无谓 FGS 启动。
 */
class WhiteNoiseController(
    private val appContext: Context,
    private val prefs: AppPrefs,
) {
    private val _state = MutableStateFlow(
        WhiteNoiseState(
            sound = WhiteNoiseSound.fromId(prefs.whiteNoiseSoundId.value),
            volume = prefs.whiteNoiseVolume.value,
            selectedFixedMinutes = prefs.whiteNoiseTimerMinutes.value,
        ),
    )
    val state: StateFlow<WhiteNoiseState> = _state.asStateFlow()

    @Volatile
    private var cachedHairdryerSample: DecodedLoopSample? = null
    private val sampleLock = Any()

    /** 在后台 IO 线程预热解码 CC0 实录吹风机样本（129KB -> ~2ms），避免播放启动时阻塞主线程。 */
    internal fun prewarmSamples() {
        getOrLoadHairdryerSample()
    }

    internal fun cachedHairdryerSampleOrNull(): DecodedLoopSample? = cachedHairdryerSample

    internal fun getOrLoadHairdryerSample(): DecodedLoopSample? {
        cachedHairdryerSample?.let { return it }
        return synchronized(sampleLock) {
            cachedHairdryerSample?.let { return@synchronized it }
            val loaded = runCatching {
                appContext.assets.open(HAIRDRYER_ASSET_PATH).use { stream ->
                    ImaAdpcmDecoder.decode(stream.readBytes())
                }
            }.getOrNull()
            if (loaded != null && loaded.isValid) {
                cachedHairdryerSample = loaded
            }
            cachedHairdryerSample
        }
    }

    companion object {
        const val HAIRDRYER_ASSET_PATH = "audio/hairdryer_cc0.adpcm"
    }

    internal fun publishFromService(newState: WhiteNoiseState) {
        _state.value = newState
    }

    /**
     * 从可见前台用户操作启动白噪声；若前台服务受系统策略限制启动失败，返回 false 以便调用方提示并保留业务记录。
     */
    fun play(
        sound: WhiteNoiseSound = _state.value.sound,
        volume: Float = _state.value.volume,
        timerMode: WhiteNoiseTimerMode = _state.value.timerMode,
        fixedMinutes: Int = _state.value.selectedFixedMinutes,
        boundSleep: BoundSleepTarget? = _state.value.boundSleep,
    ): Boolean {
        val safeMinutes = WhiteNoiseTimerPolicy.sanitizeFixedMinutes(fixedMinutes)
        val safeVolume = volume.coerceIn(0.05f, 1f)
        val effectiveMode = if (timerMode == WhiteNoiseTimerMode.FOLLOW_SLEEP && boundSleep != null) {
            WhiteNoiseTimerMode.FOLLOW_SLEEP
        } else {
            WhiteNoiseTimerMode.FIXED_MINUTES
        }
        prefs.setWhiteNoiseSoundId(sound.id)
        prefs.setWhiteNoiseVolume(safeVolume)
        prefs.setWhiteNoiseTimerMinutes(safeMinutes)

        val intent = WhiteNoiseService.buildPlayIntent(
            context = appContext,
            sound = sound,
            volume = safeVolume,
            timerMode = effectiveMode,
            fixedMinutes = safeMinutes,
            boundSleep = if (effectiveMode == WhiteNoiseTimerMode.FOLLOW_SLEEP) boundSleep else null,
            startedAsFgs = true,
        )
        return dispatchToService(intent, requireForegroundStart = true)
    }

    fun togglePlayPause(allowStartNew: Boolean = true): Boolean {
        val current = _state.value
        val nowElapsed = SystemClock.elapsedRealtime()
        return when (current.status) {
            WhiteNoisePlaybackStatus.PLAYING,
            WhiteNoisePlaybackStatus.STARTING,
            -> {
                dispatchToService(
                    WhiteNoiseService.buildSimpleActionIntent(
                        context = appContext,
                        action = WhiteNoiseService.ACTION_PAUSE,
                        sessionId = current.sessionId,
                    ),
                    requireForegroundStart = false,
                )
            }

            WhiteNoisePlaybackStatus.FADING_OUT -> false

            WhiteNoisePlaybackStatus.PAUSED_BY_USER,
            WhiteNoisePlaybackStatus.PAUSED_TRANSIENT,
            -> {
                val rem = current.remainingMillisAt(nowElapsed)
                if (rem != null && rem <= 1_000L) {
                    // 会话已逼近或超过绝对 2 小时上限，直接收尾停播，绝不自动新开 2 小时会话
                    dispatchToService(
                        WhiteNoiseService.buildSimpleActionIntent(
                            context = appContext,
                            action = WhiteNoiseService.ACTION_STOP_IMMEDIATE,
                            sessionId = current.sessionId,
                        ),
                        requireForegroundStart = false,
                    )
                    false
                } else {
                    dispatchToService(
                        WhiteNoiseService.buildSimpleActionIntent(
                            context = appContext,
                            action = WhiteNoiseService.ACTION_RESUME,
                            sessionId = current.sessionId,
                            startedAsFgs = true,
                        ),
                        requireForegroundStart = true,
                    )
                }
            }

            WhiteNoisePlaybackStatus.STOPPED -> if (allowStartNew) play() else false
        }
    }

    fun stopGracefully() {
        val current = _state.value
        if (current.status == WhiteNoisePlaybackStatus.STOPPED) return
        dispatchToService(
            WhiteNoiseService.buildSimpleActionIntent(
                context = appContext,
                action = WhiteNoiseService.ACTION_STOP_GRACEFUL,
                sessionId = current.sessionId,
            ),
            requireForegroundStart = false,
        )
    }

    fun selectSound(sound: WhiteNoiseSound) {
        prefs.setWhiteNoiseSoundId(sound.id)
        val current = _state.value
        if (current.status == WhiteNoisePlaybackStatus.STOPPED) {
            _state.value = current.copy(sound = sound, lastError = null)
        } else {
            dispatchToService(
                WhiteNoiseService.buildSelectSoundIntent(appContext, sound, current.sessionId),
                requireForegroundStart = false,
            )
        }
    }

    fun setVolume(volume: Float) {
        val safe = volume.coerceIn(0.05f, 1f)
        prefs.setWhiteNoiseVolume(safe)
        val current = _state.value
        if (current.status == WhiteNoisePlaybackStatus.STOPPED) {
            _state.value = current.copy(volume = safe)
        } else {
            dispatchToService(
                WhiteNoiseService.buildSetVolumeIntent(appContext, safe, current.sessionId),
                requireForegroundStart = false,
            )
        }
    }

    fun selectFixedTimer(minutes: Int) {
        val safe = WhiteNoiseTimerPolicy.sanitizeFixedMinutes(minutes)
        prefs.setWhiteNoiseTimerMinutes(safe)
        val current = _state.value
        if (current.status == WhiteNoisePlaybackStatus.STOPPED) {
            _state.value = current.copy(
                timerMode = WhiteNoiseTimerMode.FIXED_MINUTES,
                selectedFixedMinutes = safe,
                boundSleep = null,
            )
        } else {
            dispatchToService(
                WhiteNoiseService.buildSetTimerIntent(
                    context = appContext,
                    timerMode = WhiteNoiseTimerMode.FIXED_MINUTES,
                    fixedMinutes = safe,
                    boundSleep = null,
                    sessionId = current.sessionId,
                ),
                requireForegroundStart = false,
            )
        }
    }

    fun selectFollowSleep(target: BoundSleepTarget) {
        val current = _state.value
        if (current.status == WhiteNoisePlaybackStatus.STOPPED) {
            _state.value = current.copy(
                timerMode = WhiteNoiseTimerMode.FOLLOW_SLEEP,
                boundSleep = target,
            )
        } else {
            dispatchToService(
                WhiteNoiseService.buildSetTimerIntent(
                    context = appContext,
                    timerMode = WhiteNoiseTimerMode.FOLLOW_SLEEP,
                    fixedMinutes = current.selectedFixedMinutes,
                    boundSleep = target,
                    sessionId = current.sessionId,
                ),
                requireForegroundStart = false,
            )
        }
    }

    fun extend15Minutes() {
        val current = _state.value
        if (!current.canExtend15Minutes(SystemClock.elapsedRealtime())) return
        dispatchToService(
            WhiteNoiseService.buildSimpleActionIntent(
                context = appContext,
                action = WhiteNoiseService.ACTION_EXTEND_15,
                sessionId = current.sessionId,
            ),
            requireForegroundStart = false,
        )
    }

    fun clearError() {
        if (_state.value.lastError != null) {
            _state.value = _state.value.copy(lastError = null)
        }
    }

    private fun dispatchToService(intent: Intent, requireForegroundStart: Boolean): Boolean {
        return try {
            if (requireForegroundStart) {
                ContextCompat.startForegroundService(appContext, intent)
            } else {
                appContext.startService(intent)
            }
            true
        } catch (_: Throwable) {
            _state.value = _state.value.copy(
                lastError = "白噪声未能启动，请保持在应用内重试",
            )
            false
        }
    }
}
