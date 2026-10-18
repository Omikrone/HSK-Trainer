package fr.hanzicoach

import android.app.Application
import fr.hanzicoach.di.AppContainer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class HanziCoachApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        // Le rappel suit ses deux réglages où qu'ils changent — l'écran des paramètres comme la
        // restauration d'une sauvegarde —, et se réarme à chaque démarrage. Rien ne l'appelait
        // plus : le rappel ne pouvait ni s'activer ni se couper.
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            container.settings.settings
                .map { it.reminderEnabled to it.reminderHour }
                .distinctUntilChanged()
                .collect { (enabled, hour) -> container.reminders.schedule(enabled, hour) }
        }
    }
}
