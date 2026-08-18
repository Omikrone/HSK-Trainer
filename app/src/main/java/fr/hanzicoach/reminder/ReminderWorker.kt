package fr.hanzicoach.reminder

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.*
import fr.hanzicoach.R
import java.time.Duration
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

class ReminderWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Rappel quotidien", NotificationManager.IMPORTANCE_DEFAULT))
        manager.notify(NOTIFICATION_ID, NotificationCompat.Builder(applicationContext, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle("Hanzi Coach")
            .setContentText("Votre séance quotidienne vous attend.")
            .setAutoCancel(true).build())
        return Result.success()
    }
    companion object { const val CHANNEL = "daily_review"; const val NOTIFICATION_ID = 301 }
}

@Singleton
class ReminderScheduler @Inject constructor(private val workManager: WorkManager) {
    fun schedule(enabled: Boolean, hour: Int) {
        if (!enabled) { workManager.cancelUniqueWork(WORK); return }
        val now = ZonedDateTime.now(); var next = now.withHour(hour).withMinute(0).withSecond(0).withNano(0)
        if (!next.isAfter(now)) next = next.plusDays(1)
        val request = PeriodicWorkRequestBuilder<ReminderWorker>(24, TimeUnit.HOURS)
            .setInitialDelay(Duration.between(now, next)).build()
        workManager.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.UPDATE, request)
    }
    companion object { const val WORK = "daily-study-reminder" }
}
