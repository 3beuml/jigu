package com.jigu.app.data

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.jigu.app.MainActivity
import com.jigu.app.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit

/** 每日推送：WorkManager 周期任务（默认 07:30），通知亮出今日名句 */
object DailyPush {

    const val CHANNEL_ID = "daily_poem"
    private const val WORK_NAME = "daily_poem"
    const val DEFAULT_HOUR = 7
    const val DEFAULT_MINUTE = 30

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID, "每日一首", NotificationManager.IMPORTANCE_LOW,
        ).apply { description = "每天一首诗，跟着节气过日子" }
        manager.createNotificationChannel(channel)
    }

    fun hasPermission(context: Context): Boolean =
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        } else true

    /** 固定每日 24h 周期，初始延迟对齐到下一个推送时刻 */
    fun schedule(context: Context, hour: Int = DEFAULT_HOUR, minute: Int = DEFAULT_MINUTE) {
        ensureChannel(context)
        val now = LocalDateTime.now()
        var next = now.toLocalDate().atTime(hour, minute)
        if (!next.isAfter(now)) next = next.plusDays(1)
        val delay = Duration.between(now, next)
        val request = PeriodicWorkRequestBuilder<DailyPoemWorker>(24, TimeUnit.HOURS)
            .setInitialDelay(delay.toMinutes(), TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, request,
        )
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
    }
}

class DailyPoemWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val context = applicationContext
        if (!DailyPush.hasPermission(context)) return@withContext Result.success()
        // ⚠️ 必须先加载节气数据：Worker 是**独立进程入口**，可能被系统单独唤醒
        // （App 未打开 / 重启后），此时 JiguCalendar 内存缓存为空 →
        // currentTermStart 返回 null → isSolarPushDay 退回「每天推」、
        // PoemOfDay 的节气/候相关分支全部失效。
        // 这个坑在 widget 侧同样存在（D-091 已修）。
        runCatching { JiguCalendar.load(context) }
        // D-090（调研 S5）：SOLAR_ONLY 档只在交节日与候更替日推，每 5 天最多一条。
        // 注意：WorkManager 照常每天唤醒，这里只是「不 notify」，保证切回 DAILY 立即可用。
        if (JiguSettings.pushMode(context) == JiguSettings.PushMode.SOLAR_ONLY &&
            !JiguSettings.isSolarPushDay(LocalDate.now())
        ) {
            return@withContext Result.success()
        }
        WeatherService.refreshAsync(context) // 天气城市已配置才联网
        val result = runCatching { PoemOfDay.pick(context, PoemsDb.get(context), LocalDate.now()) }.getOrNull()
            ?: return@withContext Result.success()
        val poem = result.poem
        val line = poem.famousLine.ifBlank { poem.paragraphs.firstOrNull().orEmpty() }

        DailyPush.ensureChannel(context)
        val intent = Intent(context, MainActivity::class.java)
        val pending = PendingIntent.getActivity(
            context, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, DailyPush.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            // D-089（调研 S2，D-052 早已决议但代码未改）：
            // 原标题是「汲古 · 今日一首」——锁屏第一眼看到的是品牌，不是诗。
            // 现改为**诗句本身作标题**（截 20 字），品牌退到正文，符合
            // 「把诗送进生活，而不是把用户拉进 App」的定位。
            .setContentTitle(line.take(20))
            .setContentText(
                buildString {
                    append(poem.author)
                    if (poem.title.isNotBlank()) append("《").append(poem.title).append("》")
                    // why（今日注）作为副标题，解释「为什么是今天」
                    result.why?.takeIf { it.isNotBlank() }?.let { append(" · ").append(it) }
                },
            )
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    buildString {
                        append(line).append("\n—— ").append(poem.author)
                        if (poem.title.isNotBlank()) append("《").append(poem.title).append("》")
                        result.why?.takeIf { it.isNotBlank() }?.let { append("\n").append(it) }
                    },
                ),
            )
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()
        // D-089：通知 id 改用 epochDay——原来用 poem.id，同一天不同诗会产生多条通知，
        // 且「换一首」后会残留上一条。按天固定 id 保证每天只有一条最新。
        androidx.core.app.NotificationManagerCompat.from(context)
            .notify(LocalDate.now().toEpochDay().toInt(), notification)
        Result.success()
    }
}
