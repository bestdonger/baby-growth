package com.family.babygrowth.work

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.family.babygrowth.BabyApp
import com.family.babygrowth.MainActivity
import com.family.babygrowth.R
import com.family.babygrowth.data.db.Child
import com.family.babygrowth.data.vaccine.DosePlan
import com.family.babygrowth.data.vaccine.DoseStatus
import com.family.babygrowth.data.vaccine.VaccineScheduler
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.WeekFields
import java.util.concurrent.TimeUnit

data class PendingNotification(
    val id: Int,
    val title: String,
    val content: String,
    val dedupeKeys: List<String>,
)

/**
 * 纯逻辑提醒规划器（方便单元测试）：
 * - 进入提前提醒窗口（1..daysBefore）即触发，即使 WorkManager 晚跑一天也不漏发；
 * - 计划日当天再提醒一次；
 * - 超期未种（不含超龄 EXPIRED）每个自然周提醒一次；
 * - 通过持久化 dedupeKeys 避免同一窗口内重复打扰。
 */
object VaccineReminderPlanner {
    fun planNotifications(
        child: Child,
        plans: List<DosePlan>,
        daysBefore: Long,
        today: LocalDate,
        alreadySentKeys: Set<String>,
    ): List<PendingNotification> {
        val result = mutableListOf<PendingNotification>()

        // 1. 当天到期
        val dueToday = plans.filter {
            (it.status == DoseStatus.DUE_SOON || it.status == DoseStatus.UPCOMING) && it.daysUntilDue == 0L
        }
        val todayNew = dueToday.map { it to "today:${today}:${child.id}:${it.key}:${it.plannedDate}" }
            .filter { (_, k) -> k !in alreadySentKeys }
        if (todayNew.isNotEmpty()) {
            val names = todayNew.joinToString("、") { "${it.first.vaccine.name}(第${it.first.dose.n}剂)" }
            result.add(
                PendingNotification(
                    id = (child.id * 100 + 1).toInt(),
                    title = "${child.name}疫苗提醒（今天到期）",
                    content = "记得带宝宝接种：$names",
                    dedupeKeys = todayNew.map { it.second },
                )
            )
        }

        // 2. 提前提醒窗口（1..daysBefore）
        if (daysBefore > 0L) {
            val dueSoon = plans.filter {
                (it.status == DoseStatus.DUE_SOON || it.status == DoseStatus.UPCOMING) &&
                    it.daysUntilDue in 1L..daysBefore
            }
            val soonNew = dueSoon.map { it to "lead:${child.id}:${it.key}:${it.plannedDate}" }
                .filter { (_, k) -> k !in alreadySentKeys }
            if (soonNew.isNotEmpty()) {
                val minDays = soonNew.minOf { it.first.daysUntilDue }
                val names = soonNew.joinToString("、") { "${it.first.vaccine.name}(第${it.first.dose.n}剂)" }
                result.add(
                    PendingNotification(
                        id = (child.id * 100 + 3).toInt(),
                        title = "${child.name}疫苗提醒（${minDays}天后到期）",
                        content = "即将到期：$names",
                        dedupeKeys = soonNew.map { it.second },
                    )
                )
            }
        }

        // 3. 待补种（不含已超龄 EXPIRED），每自然周提醒一次
        val overdue = plans.filter { it.status == DoseStatus.OVERDUE }
        if (overdue.isNotEmpty()) {
            val wf = WeekFields.ISO
            val weekTag = "${today.get(wf.weekBasedYear())}-W${today.get(wf.weekOfWeekBasedYear())}"
            val key = "overdue:$weekTag:${child.id}"
            if (key !in alreadySentKeys) {
                val names = overdue.take(3).joinToString("、") { it.vaccine.name }
                val suffix = if (overdue.size > 3) " 等${overdue.size}剂" else ""
                result.add(
                    PendingNotification(
                        id = (child.id * 100 + 2).toInt(),
                        title = "${child.name}有${overdue.size}剂疫苗待补种",
                        content = "$names$suffix，建议尽快咨询预防接种门诊安排补种。",
                        dedupeKeys = listOf(key),
                    )
                )
            }
        }

        return result
    }
}

enum class VaccineChannelState {
    READY,
    PERMISSION_DENIED,
    APP_NOTIFICATIONS_DISABLED,
    CHANNEL_BLOCKED,
    CHANNEL_SILENT,
}

object VaccineNotifications {
    const val CHANNEL_ID = "vaccine_reminders"
    private const val WORK_NAME = "daily_vaccine_reminder"

    fun ensureChannel(context: Context) {
        val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (mgr.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "疫苗接种提醒",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "宝宝疫苗即将到期或待补种时发出提醒"
            }
            mgr.createNotificationChannel(channel)
        }
    }

    fun scheduleDaily(
        context: Context,
        policy: ExistingPeriodicWorkPolicy = ExistingPeriodicWorkPolicy.UPDATE,
    ) {
        val now = LocalDateTime.now()
        var nextRun = now.with(LocalTime.of(9, 0))
        if (!nextRun.isAfter(now)) nextRun = nextRun.plusDays(1)
        val initialDelay = Duration.between(now, nextRun).toMinutes().coerceAtLeast(1)

        val request = PeriodicWorkRequestBuilder<VaccineReminderWorker>(1, TimeUnit.DAYS)
            .setInitialDelay(initialDelay, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            WORK_NAME,
            policy,
            request,
        )
    }

    fun cancelDaily(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
    }

    fun inspectChannelState(context: Context): VaccineChannelState {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return VaccineChannelState.PERMISSION_DENIED
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) {
            return VaccineChannelState.APP_NOTIFICATIONS_DISABLED
        }
        ensureChannel(context)
        val mgr = context.getSystemService(NotificationManager::class.java)
        val ch = mgr?.getNotificationChannel(CHANNEL_ID)
        if (ch != null) {
            if (ch.importance == NotificationManager.IMPORTANCE_NONE) {
                return VaccineChannelState.CHANNEL_BLOCKED
            }
            if (ch.importance <= NotificationManager.IMPORTANCE_LOW || (ch.sound == null && !ch.shouldVibrate())) {
                return VaccineChannelState.CHANNEL_SILENT
            }
        }
        return VaccineChannelState.READY
    }

    fun canPost(context: Context): Boolean = when (inspectChannelState(context)) {
        VaccineChannelState.READY, VaccineChannelState.CHANNEL_SILENT -> true
        VaccineChannelState.PERMISSION_DENIED,
        VaccineChannelState.APP_NOTIFICATIONS_DISABLED,
        VaccineChannelState.CHANNEL_BLOCKED -> false
    }

    const val EXTRA_NAV_TARGET = "extra_nav_target"
    const val EXTRA_CHILD_ID = "extra_child_id"
    const val NAV_TARGET_HEALTH_VACCINE = "health_vaccine"

    /** 返回是否实际发出了通知（无权限、应用通知关闭或疫苗子渠道被屏蔽时均返回 false，避免误记已发送） */
    fun notifyUser(
        context: Context,
        id: Int,
        title: String,
        content: String,
        childId: Long = -1L,
    ): Boolean {
        if (!canPost(context)) return false

        ensureChannel(context)
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_NAV_TARGET, NAV_TARGET_HEALTH_VACCINE)
            if (childId > 0L) putExtra(EXTRA_CHILD_ID, childId)
        }
        val pendingIntent = PendingIntent.getActivity(
            context, id, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(content)
            .setStyle(NotificationCompat.BigTextStyle().bigText(content))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()

        return try {
            NotificationManagerCompat.from(context).notify(id, notification)
            true
        } catch (_: SecurityException) {
            false
        }
    }
}

class VaccineReminderWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? BabyApp ?: return Result.success()
        val container = app.container
        if (!container.prefs.reminderEnabled.value) return Result.success()
        if (!VaccineNotifications.canPost(applicationContext)) return Result.success()

        val daysBefore = container.prefs.reminderDaysBefore.value.toLong()
        val today = LocalDate.now()
        val dao = container.db.dao()
        val children = dao.childrenNow()
        val sent = container.prefs.sentReminderKeys()
        val newlySent = mutableListOf<String>()

        children.forEach { child ->
            val records = dao.vaccinationsNow(child.id)
            val options = dao.optionsNow(child.id).toSet()
            val plans = VaccineScheduler.planFor(
                child = child,
                catalog = container.vaccineCatalog,
                records = records,
                enabledOptions = options,
                today = today,
                soonDays = maxOf(daysBefore, 1L),
            )

            val alerts = VaccineReminderPlanner.planNotifications(
                child = child,
                plans = plans,
                daysBefore = daysBefore,
                today = today,
                alreadySentKeys = sent,
            )
            alerts.forEach { alert ->
                if (VaccineNotifications.notifyUser(applicationContext, alert.id, alert.title, alert.content, childId = child.id)) {
                    newlySent.addAll(alert.dedupeKeys)
                }
            }
        }
        container.prefs.markRemindersSent(newlySent)
        return Result.success()
    }
}
