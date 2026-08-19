package fr.hanzicoach.di

import android.content.Context
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import fr.hanzicoach.data.*
import fr.hanzicoach.reminder.ReminderScheduler

/**
 * Graphe de dépendances de l'application, construit à la main.
 *
 * Tout est `by lazy` : rien n'est instancié tant qu'un écran ne le demande, ce qui garde
 * `Application.onCreate` quasi gratuit. Un conteneur explicite suffit largement ici — le graphe
 * tient en une dizaine d'objets et l'app n'a qu'un module et qu'une Activity.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val database: HanziDatabase by lazy {
        Room.databaseBuilder(appContext, HanziDatabase::class.java, "hanzi-coach.db")
            .addMigrations(MIGRATION_1_2)
            .build()
    }
    private val catalogDao: CatalogDao by lazy { database.catalog() }
    private val progressDao: ProgressDao by lazy { database.progress() }

    val settings: SettingsRepository by lazy { DataStoreSettingsRepository(appContext) }
    val catalog: CatalogRepository by lazy { RoomCatalogRepository(catalogDao) }
    val progress: ProgressRepository by lazy { RoomProgressRepository(progressDao) }
    val statistics: StatisticsRepository by lazy { RoomStatisticsRepository(progressDao) }
    val sessions: SessionRepository by lazy { AdaptiveSessionRepository() }
    val reminders: ReminderScheduler by lazy { ReminderScheduler(appContext) }
    val backup: BackupRepository by lazy { BackupRepository(database, catalogDao, progressDao, settings) }
    val catalogBootstrap: CatalogBootstrap by lazy { CatalogBootstrap(appContext, database, catalogDao) }

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `catalog_metadata` (`key` TEXT NOT NULL, `version` TEXT NOT NULL, PRIMARY KEY(`key`))")
            }
        }
    }
}
