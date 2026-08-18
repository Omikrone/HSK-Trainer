package fr.hanzicoach.di

import android.content.Context
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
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
abstract class Bindings {
    @Binds abstract fun settings(impl: DataStoreSettingsRepository): SettingsRepository
    @Binds abstract fun catalogRepository(impl: RoomCatalogRepository): CatalogRepository
    @Binds abstract fun progressRepository(impl: RoomProgressRepository): ProgressRepository
    @Binds abstract fun statisticsRepository(impl: RoomStatisticsRepository): StatisticsRepository
    @Binds abstract fun sessionRepository(impl: AdaptiveSessionRepository): SessionRepository
}

@Module @InstallIn(SingletonComponent::class)
object AppModule {
    val MIGRATION_1_2 = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) { db.execSQL("CREATE TABLE IF NOT EXISTS `catalog_metadata` (`key` TEXT NOT NULL, `version` TEXT NOT NULL, PRIMARY KEY(`key`))") }
    }
    @Provides @Singleton fun database(@ApplicationContext context: Context): HanziDatabase = Room.databaseBuilder(context, HanziDatabase::class.java, "hanzi-coach.db").addMigrations(MIGRATION_1_2).build()
    @Provides fun catalog(db: HanziDatabase) = db.catalog()
    @Provides fun progress(db: HanziDatabase) = db.progress()
    @Provides @Singleton fun workManager(@ApplicationContext context: Context): WorkManager = WorkManager.getInstance(context)
}
