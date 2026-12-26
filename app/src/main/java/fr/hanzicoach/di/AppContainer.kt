package fr.hanzicoach.di

import android.content.Context
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.util.Log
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
import fr.hanzicoach.speech.Speech
import java.io.File
import java.io.IOException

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
     * Aucun repli destructif : chaque version du schéma a sa `Migration`, depuis [MIGRATION_1_2].
     * S'il en manquait une, ou si une version plus ancienne de l'application tombait sur une base
     * plus récente, Room lèverait une exception au lieu de tout effacer : l'application ne
     * s'ouvrirait pas, mais la progression resterait sur le téléphone. Jusqu'ici, le repli
     * destructif l'effaçait sans un mot.
     *
     * Room enchaîne les migrations et la vérification du schéma dans une seule transaction : un
     * échec annule tout. La copie faite par [keepCopyBeforeMigration] couvre le cas restant, une
     * migration qui réussirait en faisant fausse route.
     */
    val progressDatabase: ProgressDatabase by lazy {
        val migrations = arrayOf<Migration>(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
        keepCopyBeforeMigration("progress.db", migrations.maxOf { it.endVersion })
        Room.databaseBuilder(appContext, ProgressDatabase::class.java, "progress.db")
            .addMigrations(*migrations)
            .build()
    }

    val catalog: CatalogDao by lazy { catalogDatabase.catalog() }
    val progress: ProgressDao by lazy { progressDatabase.progress() }
    private val transactor = Transactor { block -> progressDatabase.withTransaction(block) }
    val settings: SettingsRepository by lazy { DataStoreSettingsRepository(appContext) }
    val reminders: ReminderScheduler by lazy { ReminderScheduler(appContext) }
    /** La voix : le moteur de synthèse ne démarre qu'au premier haut-parleur affiché. */
    val speech: Speech by lazy { Speech(appContext) }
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
     * Copie la base telle qu'elle est avant que Room ne la fasse changer de version, par exemple
     * dans `databases/avant-migration/progress-v3-vers-v4-<horodatage>/progress.db`.
     *
     * La version est lue par SQLite, pas dans l'en-tête du fichier : en mode WAL, celui-ci peut
     * retarder sur la vraie. Le journal WAL est copié avec la base, et la base en dernier, sous un
     * nom provisoire qu'elle ne quitte qu'une fois complète : un dossier sans `progress.db` est
     * une copie interrompue. Il n'y a qu'une copie complète par passage d'une version à l'autre,
     * même si la migration échoue à chaque lancement.
     *
     * La copie n'est faite que s'il reste au moins trois fois sa taille de libre. Un échec est
     * journalisé mais ne bloque jamais l'ouverture. Rien n'est jamais effacé : une version future
     * de l'application, ou `adb` sur une version de débogage, peut relire la copie.
     *
     * Le gestionnaire d'erreurs vide n'est pas un oubli : celui d'Android, par défaut, supprime le
     * fichier qu'il juge corrompu, même ouvert en lecture seule.
     */
    private fun keepCopyBeforeMigration(name: String, targetVersion: Int) {
        val db = appContext.getDatabasePath(name)
        val dir = db.absoluteFile.parentFile ?: return
        if (!db.exists()) return
        try {
            val onDisk = SQLiteDatabase.openDatabase(
                db.path,
                null,
                SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS,
                DatabaseErrorHandler { }
            ).use { it.version }
            if (onDisk !in 1 until targetVersion) return
            val copies = File(dir, "avant-migration")
            val passage = "${name.removeSuffix(".db")}-v$onDisk-vers-v$targetVersion"
            val alreadyKept = copies.listFiles()
                ?.any { it.name.startsWith("$passage-") && File(it, name).exists() } == true
            if (alreadyKept) return
            val wal = File(db.path + "-wal")
            if (dir.usableSpace < 3 * (db.length() + wal.length())) {
                Log.w(TAG, "Pas assez de place pour copier $name avant sa migration")
                return
            }
            val target = File(copies, "$passage-${System.currentTimeMillis()}")
            if (wal.length() > 0) wal.copyTo(File(target, "$name-wal"))
            val partial = db.copyTo(File(target, "$name.part"))
            if (!partial.renameTo(File(target, name))) throw IOException("Renommage impossible : $partial")
        } catch (e: SQLiteException) {
            Log.w(TAG, "Version de $name illisible, migration sans copie préalable", e)
        } catch (e: IOException) {
            Log.w(TAG, "Copie de $name avant migration impossible", e)
        }
    }

    /**
     * Ouvert au test instrumenté : la seule garantie que ce SQL recopié à la main corresponde au
     * schéma exporté par Room, c'était jusqu'ici un commentaire.
     */
    internal companion object {
        private const val TAG = "AppContainer"

        /**
         * Passe de `charId` au couple `itemId` + `itemType`, ajouté quand l'application s'est
         * mise aux mots et aux phrases en plus des caractères.
         *
         * SQLite 3.18, celui de minSdk 26, ne sait pas renommer une colonne : les deux tables sont
         * recréées, leurs lignes recopiées, puis l'ancienne laisse sa place à la nouvelle. Les
         * identifiants de la v1 (`char-4f60`) sont déjà ceux du catalogue et ne désignaient que
         * des caractères, d'où `'CHARACTER'`, comme le fait déjà l'import des sauvegardes de
         * cette époque. Le journal garde ses numéros ; `knowledge_claims` ne change pas.
         *
         * Le SQL est celui que Room a exporté dans `app/schemas/…ProgressDatabase/2.json`.
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(connection: SQLiteConnection) {
                connection.execSQL(
                    "CREATE TABLE IF NOT EXISTS `_new_learning_states` (" +
                        "`itemId` TEXT NOT NULL, `itemType` TEXT NOT NULL, `skill` TEXT NOT NULL, " +
                        "`level` INTEGER NOT NULL, `stabilityDays` REAL NOT NULL, " +
                        "`difficulty` REAL NOT NULL, `dueEpochMillis` INTEGER NOT NULL, " +
                        "`lapses` INTEGER NOT NULL, `lastReviewEpochMillis` INTEGER, " +
                        "PRIMARY KEY(`itemId`, `skill`))"
                )
                connection.execSQL(
                    "INSERT INTO `_new_learning_states` (`itemId`, `itemType`, `skill`, `level`, " +
                        "`stabilityDays`, `difficulty`, `dueEpochMillis`, `lapses`, " +
                        "`lastReviewEpochMillis`) " +
                        "SELECT `charId`, 'CHARACTER', `skill`, `level`, `stabilityDays`, " +
                        "`difficulty`, `dueEpochMillis`, `lapses`, `lastReviewEpochMillis` " +
                        "FROM `learning_states`"
                )
                connection.execSQL("DROP TABLE `learning_states`")
                connection.execSQL("ALTER TABLE `_new_learning_states` RENAME TO `learning_states`")
                connection.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_learning_states_dueEpochMillis` " +
                        "ON `learning_states` (`dueEpochMillis`)"
                )
                connection.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_learning_states_level` ON `learning_states` (`level`)"
                )
                connection.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_learning_states_itemType` " +
                        "ON `learning_states` (`itemType`)"
                )
                connection.execSQL(
                    "CREATE TABLE IF NOT EXISTS `_new_review_events` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`itemId` TEXT NOT NULL, `itemType` TEXT NOT NULL, `skill` TEXT NOT NULL, " +
                        "`phase` TEXT NOT NULL, `rating` TEXT NOT NULL, `success` INTEGER NOT NULL, " +
                        "`durationMillis` INTEGER NOT NULL, `hintsUsed` INTEGER NOT NULL, " +
                        "`wrongStrokes` INTEGER NOT NULL, `reviewedAt` INTEGER NOT NULL)"
                )
                connection.execSQL(
                    "INSERT INTO `_new_review_events` (`id`, `itemId`, `itemType`, `skill`, " +
                        "`phase`, `rating`, `success`, `durationMillis`, `hintsUsed`, " +
                        "`wrongStrokes`, `reviewedAt`) " +
                        "SELECT `id`, `charId`, 'CHARACTER', `skill`, `phase`, `rating`, " +
                        "`success`, `durationMillis`, `hintsUsed`, `wrongStrokes`, `reviewedAt` " +
                        "FROM `review_events`"
                )
                connection.execSQL("DROP TABLE `review_events`")
                connection.execSQL("ALTER TABLE `_new_review_events` RENAME TO `review_events`")
                connection.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_review_events_reviewedAt` " +
                        "ON `review_events` (`reviewedAt`)"
                )
                connection.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_review_events_itemId` ON `review_events` (`itemId`)"
                )
                connection.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_review_events_itemType` " +
                        "ON `review_events` (`itemType`)"
                )
            }
        }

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
