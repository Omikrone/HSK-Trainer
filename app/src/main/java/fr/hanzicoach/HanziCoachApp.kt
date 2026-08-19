package fr.hanzicoach

import android.app.Application
import fr.hanzicoach.di.AppContainer

class HanziCoachApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
