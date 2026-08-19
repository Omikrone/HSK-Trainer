package fr.hanzicoach.di

import android.content.Context
import androidx.room.Room
import fr.hanzicoach.data.BackupRepository
import fr.hanzicoach.data.LearningRepository
import fr.hanzicoach.data.DataStoreSettingsRepository
import fr.hanzicoach.data.SettingsRepository
import fr.hanzicoach.data.catalog.CatalogDao
import fr.hanzicoach.data.catalog.CatalogDatabase
import fr.hanzicoach.data.progress.ProgressDao
import fr.hanzicoach.data.progress.ProgressDatabase
import fr.hanzicoach.reminder.ReminderScheduler

/**
 * Graphe de dépendances, construit à la main : une dizaine d'objets, une seule Activity.
 * Tout est `by lazy`, donc `Application.onCreate` ne fait rien de coûteux.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    /**
     * Catalogue livré précompilé en asset : aucun parse au démarrage, contrairement à la V1 qui
     * relisait 6 Mo de JSON à chaque lancement. Migration destructive assumée — il n'y a ici que
     * des données de référence, jamais rien de personnel.
     */
    val catalogDatabase: CatalogDatabase by lazy {
        Room.databaseBuilder(appContext, CatalogDatabase::class.java, "catalog.db")
            .createFromAsset("catalog.db")
            .fallbackToDestructiveMigration(dropAllTables = true)
            .build()
    }

    /** Progression personnelle : vraies migrations, c'est elle que la sauvegarde JSON protège. */
    val progressDatabase: ProgressDatabase by lazy {
        Room.databaseBuilder(appContext, ProgressDatabase::class.java, "progress.db").build()
    }

    val catalog: CatalogDao by lazy { catalogDatabase.catalog() }
    val progress: ProgressDao by lazy { progressDatabase.progress() }
    val settings: SettingsRepository by lazy { DataStoreSettingsRepository(appContext) }
    val reminders: ReminderScheduler by lazy { ReminderScheduler(appContext) }
    val backup: BackupRepository by lazy { BackupRepository(progressDatabase, progress, settings) }
    val learning: LearningRepository by lazy { LearningRepository(catalog, progress, settings) }
}
