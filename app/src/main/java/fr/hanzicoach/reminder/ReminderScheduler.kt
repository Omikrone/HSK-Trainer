package fr.hanzicoach.reminder

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import java.time.ZonedDateTime

/**
 * Programme le rappel quotidien via [AlarmManager].
 *
 * Volontairement inexact (`setInexactRepeating`) : un rappel d'étude n'a pas besoin d'être à la
 * minute près, et cela évite d'avoir à demander la permission `SCHEDULE_EXACT_ALARM`, que Google
 * réserve aux alarmes et minuteurs.
 */
class ReminderScheduler(private val context: Context) {

    fun schedule(enabled: Boolean, hour: Int) {
        val manager = context.getSystemService(AlarmManager::class.java) ?: return
        val pending = pendingIntent(context)
        if (!enabled) {
            manager.cancel(pending)
            return
        }
        val now = ZonedDateTime.now()
        var next = now.withHour(hour.coerceIn(0, 23)).withMinute(0).withSecond(0).withNano(0)
        if (!next.isAfter(now)) next = next.plusDays(1)
        manager.setInexactRepeating(
            AlarmManager.RTC_WAKEUP,
            next.toInstant().toEpochMilli(),
            AlarmManager.INTERVAL_DAY,
            pending
        )
    }

    companion object {
        private const val REQUEST_CODE = 301

        fun pendingIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            Intent(context, ReminderReceiver::class.java).setAction(ReminderReceiver.ACTION_REMIND),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
