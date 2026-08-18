package fr.hanzicoach.di

import android.content.Context
import androidx.room.Room
import androidx.work.WorkManager
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import fr.hanzicoach.data.*
import javax.inject.Singleton

@Module @InstallIn(SingletonComponent::class)
abstract class Bindings { @Binds abstract fun settings(impl: DataStoreSettingsRepository): SettingsRepository }

@Module @InstallIn(SingletonComponent::class)
object AppModule {
    @Provides @Singleton fun database(@ApplicationContext context: Context): HanziDatabase = Room.databaseBuilder(context, HanziDatabase::class.java, "hanzi-coach.db").build()
    @Provides fun catalog(db: HanziDatabase) = db.catalog()
    @Provides fun progress(db: HanziDatabase) = db.progress()
    @Provides @Singleton fun workManager(@ApplicationContext context: Context): WorkManager = WorkManager.getInstance(context)
}
