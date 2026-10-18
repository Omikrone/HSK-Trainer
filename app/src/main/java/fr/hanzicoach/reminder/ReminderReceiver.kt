package fr.hanzicoach.reminder

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import fr.hanzicoach.HanziCoachApp
import fr.hanzicoach.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Reçoit soit l'alarme quotidienne, soit le redémarrage de l'appareil ou la mise à jour de
 * l'application.
 *
 * Les alarmes répétitives ne survivent ni à un redémarrage ni à une mise à jour : sans ces deux
 * cas, le rappel cesserait silencieusement — précisément quand l'utilisateur compte dessus.
 */
class ReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> reschedule(context)
            else -> {
                notify(context)
                // L'alarme ne vaut qu'une fois : c'est elle qui programme celle du lendemain.
                reschedule(context)
            }
        }
    }

    private fun notify(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Rappel quotidien", NotificationManager.IMPORTANCE_DEFAULT)
        )
        val openApp = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        manager.notify(
            NOTIFICATION_ID,
            NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_popup_reminder)
                .setContentTitle("Hanzi Coach")
                .setContentText("Votre séance quotidienne vous attend.")
                .setContentIntent(openApp)
                .setAutoCancel(true)
                .build()
        )
    }

    private fun reschedule(context: Context) {
        val container = (context.applicationContext as? HanziCoachApp)?.container ?: return
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                val settings = container.settings.settings.first()
                ReminderScheduler(context).schedule(settings.reminderEnabled, settings.reminderHour)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_REMIND = "fr.hanzicoach.action.REMIND"
        const val CHANNEL = "daily_review"
        const val NOTIFICATION_ID = 301
    }
}
