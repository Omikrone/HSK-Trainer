package fr.hanzicoach.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Le nombre de réponses données un jour donné, ou d'échéances qui y tombent. */
data class DayLoad(val date: LocalDate, val count: Int)

/**
 * Une réponse du journal de révision, réduite à ce dont les statistiques ont besoin.
 *
 * Le journal complet porte aussi la note, les indices et les traits ratés : rien de tout cela
 * n'entre ici. Ce qui compte pour un bilan, c'est quand la réponse a été donnée, si elle était
 * juste, combien de temps elle a pris, et à quel couple (objet, compétence) elle se rapporte.
 */
data class ReviewLog(
    val itemId: String,
    val skill: Skill,
    val phase: Phase,
    val success: Boolean,
    val durationMillis: Long,
    val reviewedAt: Instant
)

/**
 * Le bilan de l'onglet Progrès, calculé à part de l'écran qui l'affiche.
 *
 * Ces quatre-vingt-dix lignes vivaient dans `ProgressViewModel.refresh`, au milieu d'une coroutine
 * et de ses deux allers-retours en base. Elles n'y avaient aucune raison d'être : ce sont des
 * fonctions pures des états de progression et du journal, et les tenir enfermées dans le modèle de
 * vue les rendait intestables — c'était le plus gros bloc de logique de l'application sans un
 * seul test, alors que ce qu'il calcule est précisément ce qu'on lit pour savoir où l'on en est.
 *
 * @property resisting les objets qui résistent, les plus fragiles d'abord et bornés à [SHOWN].
 *   Rendus tels quels, sans étiquette : les états de progression ne portent aucun texte, et c'est
 *   à l'appelant d'aller chercher les glyphes dans le catalogue — pour ces quelques lignes-là
 *   seulement.
 */
data class ProgressReport(
    val mastered: Int,
    val learning: Int,
    val struggling: Int,
    val streakDays: Int,
    val minutesStudied: Int,
    val accuracy: Int,
    val activity: List<DayLoad>,
    val forecast: List<DayLoad>,
    val byLevel: Map<Int, Pair<Int, Int>>,
    val resisting: List<LearningState>
) {
    companion object {
        /** Deux semaines d'activité : de quoi voir une habitude sans faire un mur de barres. */
        const val ACTIVITY_DAYS = 14

        /**
         * Un mois de prévision de charge.
         *
         * C'est l'information qui manque le plus dans les applications de révision : elle permet
         * d'anticiper un pic plutôt que de le subir.
         */
        const val FORECAST_DAYS = 30

        /**
         * Une liste, pas un inventaire. Au-delà d'une dizaine, on ne lit plus : on constate un
         * chiffre, ce que la statistique juste au-dessus dit déjà mieux.
         */
        const val SHOWN = 10

        /**
         * @param states tous les états de progression, toutes natures et toutes compétences.
         * @param journal le journal de révision, du plus ancien au plus récent — l'ordre compte,
         *   c'est la **dernière** réponse d'un couple (objet, compétence) qui dit s'il est en
         *   difficulté.
         * @param demandsWriting les caractères dont le programme exige le tracé jusqu'au niveau
         *   visé (voir [HskDemand]).
         */
        fun of(
            states: List<LearningState>,
            journal: List<ReviewLog>,
            demandsWriting: Set<String>,
            now: Instant,
            zone: ZoneId = ZoneId.systemDefault()
        ): ProgressReport {
            val today = now.atZone(zone).toLocalDate()

            // Ce que le standard exige de chaque caractère : les états de progression ne le
            // portent pas, et juger sur l'écriture seule laissait à jamais « en cours » les
            // caractères que le HSK ne fait que lire — 151 sur 246 au seul HSK 1.
            fun acquired(state: LearningState): Boolean {
                val demanded = if (state.itemId in demandsWriting) Skill.WRITING else Skill.RECOGNITION
                return state.skill in HskDemand.satisfiedBy(demanded)
            }

            val acquisition = states.filter { it.itemType == ItemType.CHARACTER && acquired(it) }
            val mastered = acquisition.filter { it.isMastered }.distinctBy { it.itemId }.size

            // « Difficiles » compte ce qui l'est encore, pas ce qui l'a été : un oubli ne se
            // rattrape jamais dans le compteur de FSRS (voir [LearningState.struggling]). Le
            // compteur et la liste qui le détaille lisent donc la même règle, sur les mêmes états.
            //
            // La révision libre en est exclue — s'entraîner n'est pas être interrogé —, comme
            // elle l'est dans la grille des caractères, qui lit la même chose par
            // `ProgressDao.masteryForLevel`. Elle compte en revanche dans l'activité, le temps
            // passé et la réussite juste en dessous : c'est bien du travail, et le journal doit
            // rester fidèle.
            val missed = journal
                .filterNot { it.phase == Phase.PRACTICE }
                .associateBy({ it.itemId to it.skill }, { !it.success })
            val inTrouble = states.filter { it.struggling(missed[it.itemId to it.skill] == true) }

            // Série : on remonte les jours consécutifs d'activité depuis aujourd'hui.
            val activeDays = journal.mapTo(mutableSetOf()) { it.reviewedAt.atZone(zone).toLocalDate() }
            var streak = 0
            while (today.minusDays(streak.toLong()) in activeDays) streak++

            val answeredOn = journal
                .groupingBy { it.reviewedAt.atZone(zone).toLocalDate() }
                .eachCount()
            val activity = (ACTIVITY_DAYS - 1 downTo 0).map { offset ->
                val day = today.minusDays(offset.toLong())
                DayLoad(day, answeredOn[day] ?: 0)
            }

            val dueOn = states
                .groupingBy { it.dueAt.atZone(zone).toLocalDate() }
                .eachCount()
            val forecast = (0 until FORECAST_DAYS).map { offset ->
                val day = today.plusDays(offset.toLong())
                DayLoad(day, dueOn[day] ?: 0)
            }

            // Ce tableau se lit comme l'avancement d'un niveau HSK, celui-là même que
            // `LevelProgression` arbitre : il ne compte donc que des caractères. Y laisser entrer
            // les mots et les phrases afficherait un avancement que le passage de niveau ne
            // reconnaîtrait pas.
            val byLevel = states.filter { it.itemType == ItemType.CHARACTER }
                .groupBy { it.level }
                .mapValues { (_, rows) ->
                    val done = rows.filter { acquired(it) && it.isMastered }.distinctBy { it.itemId }.size
                    done to rows.distinctBy { it.itemId }.size
                }

            return ProgressReport(
                mastered = mastered,
                learning = acquisition.distinctBy { it.itemId }.size - mastered,
                struggling = inTrouble.distinctBy { it.itemId }.size,
                streakDays = streak,
                minutesStudied = (journal.sumOf { it.durationMillis } / 60_000).toInt(),
                accuracy = if (journal.isEmpty()) 0
                else journal.count { it.success } * 100 / journal.size,
                activity = activity,
                forecast = forecast,
                byLevel = byLevel,
                // L'ordre suit la même fragilité que celle dont la révision libre tire le sien,
                // sans quoi la carte annoncée ici comme la plus fragile ne serait pas celle que la
                // révision libre pose en premier.
                resisting = inTrouble.sortedByDescending { it.fragility(now) }.take(SHOWN)
            )
        }
    }
}
