package com.family.babygrowth.ui.home

import com.family.babygrowth.data.db.CareLog

sealed interface HomeSleepBannerMode {
    data object Loading : HomeSleepBannerMode
    data object LastFeed : HomeSleepBannerMode
    data class SingleActive(val timer: CareLog, val elapsedMillis: Long) : HomeSleepBannerMode
    data class MultipleActive(val count: Int) : HomeSleepBannerMode
}

data class HomeSleepPresentation(
    val mode: HomeSleepBannerMode,
    val canStartInstantSleep: Boolean,
)

/**
 * 首页睡眠计时展示纯函数策略：
 * - 过滤非当前 childId 的残留行，避免切换宝宝时闪现旧计时；
 * - 0 条 → 上次喂养；1 条 → 跨午夜累计时长 + 一键结束；多条 → "N 条睡眠计时中 · 查看" 跳转照护页；
 * - 加载完成前及任意进行中计时存在时，禁用首页一键开始睡觉，防止重复开计时。
 */
object ActiveSleepPresentation {

    fun elapsedMillis(startMillis: Long, nowMillis: Long): Long =
        (nowMillis - startMillis).coerceAtLeast(0L)

    fun formatElapsedDuration(elapsedMillis: Long): String {
        val totalMin = (elapsedMillis.coerceAtLeast(0L) / 60_000L).toInt()
        val h = totalMin / 60
        val m = totalMin % 60
        return when {
            h > 0 && m > 0 -> "${h}小时${m}分"
            h > 0 -> "${h}小时"
            else -> "${m}分钟"
        }
    }

    fun resolve(
        expectedChildId: Long,
        activeTimers: List<CareLog>?,
        nowMillis: Long,
    ): HomeSleepPresentation {
        if (activeTimers == null) {
            return HomeSleepPresentation(
                mode = HomeSleepBannerMode.Loading,
                canStartInstantSleep = false,
            )
        }
        // 若收到上一位宝宝的残留发射（包含非当前 expectedChildId 的行），保持 Loading 并禁用即时开始，直到当前宝宝首帧到达
        if (activeTimers.any { it.childId != expectedChildId }) {
            return HomeSleepPresentation(
                mode = HomeSleepBannerMode.Loading,
                canStartInstantSleep = false,
            )
        }
        val scoped = activeTimers
            .filter { it.end == null }
            .sortedWith(compareByDescending<CareLog> { it.start }.thenByDescending { it.id })

        return when (scoped.size) {
            0 -> HomeSleepPresentation(
                mode = HomeSleepBannerMode.LastFeed,
                canStartInstantSleep = true,
            )
            1 -> {
                val timer = scoped.first()
                HomeSleepPresentation(
                    mode = HomeSleepBannerMode.SingleActive(
                        timer = timer,
                        elapsedMillis = elapsedMillis(timer.start, nowMillis),
                    ),
                    canStartInstantSleep = false,
                )
            }
            else -> HomeSleepPresentation(
                mode = HomeSleepBannerMode.MultipleActive(count = scoped.size),
                canStartInstantSleep = false,
            )
        }
    }
}
