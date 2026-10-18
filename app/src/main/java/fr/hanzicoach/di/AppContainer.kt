package fr.hanzicoach.di

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import fr.hanzicoach.data.BackupRepository
import fr.hanzicoach.data.ExamRepository
import fr.hanzicoach.data.LearningRepository
import fr.hanzicoach.data.DataStoreSettingsRepository
import fr.hanzicoach.data.ProgressionRepository
import fr.hanzicoach.data.ReviewRecorder
import fr.hanzicoach.data.Transactor
import fr.hanzicoach.data.VocabularyMerges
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

    /**
     * Progression personnelle, celle que la sauvegarde JSON protège.
     *
     * Le repli destructif reste en place pour les versions antérieures : le passage de `charId` à
     * `itemId` aurait demandé de recréer les deux tables et d'y recopier les lignes, puisque
     * minSdk 26 embarque SQLite 3.18, antérieur à `ALTER TABLE RENAME COLUMN`. Il n'y avait donc
     * jamais eu de vraie `Migration`, et l'export JSON tenait lieu de filet.
     *
     * [MIGRATION_2_3] est la première, et elle existe parce que l'occasion s'y prêtait enfin :
     * ajouter la table des HSK blancs n'est qu'un `CREATE TABLE`, sans une seule ligne à
     * recopier ni une colonne à renommer. S'en passer aurait effacé la progression de tous ceux
     * qui mettent l'application à jour, pour la seule raison qu'une table s'ajoutait à côté.
     */
    val progressDatabase: ProgressDatabase by lazy {
        Room.databaseBuilder(appContext, ProgressDatabase::class.java, "progress.db")
            .addMigrations(MIGRATION_2_3, MIGRATION_3_4)
            .fallbackToDestructiveMigration(dropAllTables = true)
            .build()
    }

    val catalog: CatalogDao by lazy { catalogDatabase.catalog() }
    val progress: ProgressDao by lazy { progressDatabase.progress() }
    private val transactor = Transactor { block -> progressDatabase.withTransaction(block) }
    val settings: SettingsRepository by lazy { DataStoreSettingsRepository(appContext) }
    val reminders: ReminderScheduler by lazy { ReminderScheduler(appContext) }
    val backup: BackupRepository by lazy {
        BackupRepository(transactor, progress, settings)
    }
    val progression: ProgressionRepository by lazy { ProgressionRepository(catalog, progress) }
    val recorder: ReviewRecorder by lazy { ReviewRecorder(progress, transactor) }
    val exams: ExamRepository by lazy { ExamRepository(catalog, progress) }
    val learning: LearningRepository by lazy {
        LearningRepository(catalog, progress, settings, progression)
    }

    /**
     * Ouvert au test instrumenté : la seule garantie que ce SQL recopié à la main corresponde au
     * schéma exporté par Room, c'était jusqu'ici un commentaire.
     */
    internal companion object {
        /**
         * Ajoute la table des HSK blancs, sans toucher à rien d'autre.
         *
         * Le SQL est celui que Room a exporté dans `app/schemas/…ProgressDatabase/3.json` : il
         * doit en être la copie exacte, sinon Room refuse d'ouvrir la base au démarrage suivant
         * en constatant que le schéma trouvé ne correspond pas à celui qu'il attend.
         */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(connection: SQLiteConnection) {
                connection.execSQL(
                    "CREATE TABLE IF NOT EXISTS `exam_results` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`level` INTEGER NOT NULL, `score` INTEGER NOT NULL, " +
                        "`correct` INTEGER NOT NULL, `total` INTEGER NOT NULL, " +
                        "`byPart` TEXT NOT NULL, `passed` INTEGER NOT NULL, " +
                        "`takenAt` INTEGER NOT NULL)"
                )
                connection.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_exam_results_takenAt` ON `exam_results` (`takenAt`)"
                )
                connection.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_exam_results_level` ON `exam_results` (`level`)"
                )
            }
        }

        /**
         * Reporte sur le mot conservé ce qui avait été travaillé sur un mot fondu dans un autre
         * (voir [VocabularyMerges]). Le schéma ne change pas : seules des lignes changent de nom.
         *
         * Quand les deux mots avaient chacun leur état pour la même compétence, celui du mot
         * conservé l'emporte ; le journal, lui, garde toutes ses lignes.
         */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(connection: SQLiteConnection) {
                for ((gone, kept) in VocabularyMerges.replacedBy) {
                    connection.execSQL("UPDATE OR IGNORE `learning_states` SET `itemId` = '$kept' WHERE `itemId` = '$gone'")
                    connection.execSQL("DELETE FROM `learning_states` WHERE `itemId` = '$gone'")
                    connection.execSQL("UPDATE `review_events` SET `itemId` = '$kept' WHERE `itemId` = '$gone'")
                }
            }
        }
    }
}
