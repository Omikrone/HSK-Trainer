package fr.hanzicoach.data

import fr.hanzicoach.data.progress.KnowledgeClaimEntity
import fr.hanzicoach.data.progress.LearningStateEntity
import fr.hanzicoach.data.progress.ProgressDao
import fr.hanzicoach.data.progress.ReviewEventEntity
import fr.hanzicoach.domain.*
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * Ce qu'une réponse laisse derrière elle.
 *
 * La seule pièce qui **écrit** la progression : l'état FSRS de la carte, la ligne de journal, et
 * les quelques effets de bord qu'une réponse déclenche — la prononciation qui s'ouvre, la
 * déclaration de triage qu'une vérification infirme. Tout le reste de l'application lit.
 *
 * Elle ne touche pas au catalogue : ce qu'elle écrit ne dépend que de la carte qu'on lui rend et
 * de ce que la base de progression en dit déjà.
 */
class ReviewRecorder(
    private val progress: ProgressDao,
    private val transactor: Transactor,
    private val scheduler: FsrsScheduler = FsrsScheduler()
) {

    /**
     * Applique une note FSRS et journalise la réponse.
     *
     * Sauf pour la découverte d'un caractère ou d'un mot : journalisée, elle n'est pas notée et ne
     * laisse qu'un état provisoire, dû tout de suite, que « Retrouver » notera ([Phase.RECALL]).
     * Sauf aussi pour une reprise ([Phase.RECOVERY]) : seule la première réponse du jour compte,
     * la reprise est journalisée sans rien changer à l'état.
     *
     * @return l'état obtenu, dont la séance tire l'échéance qu'elle annonce. Elle la recalculait
     *   jusque-là de son côté, à partir d'un état **vierge** : l'aperçu de fin de carte promettait
     *   donc toujours la première échéance venue — un ou deux jours —, quand la carte repartait en
     *   réalité à trois semaines. Rendre l'état calculé ici est le seul moyen d'annoncer la date
     *   qui sera réellement tenue, sans rejouer le moteur une seconde fois.
     *
     *   `null` quand il n'y a plus d'état à annoncer : une déclaration infirmée efface celui qui
     *   venait d'être écrit, et le caractère repart en découverte au lieu de revenir à la date
     *   qu'on aurait promise. Mieux vaut alors ne rien dire que donner un rendez-vous que
     *   personne ne tiendra.
     */
    suspend fun record(
        card: Card, rating: Rating, attempt: Attempt, level: Int, retention: Double, now: Instant
    ): LearningState? {
        // Tout ou rien : un état FSRS avancé sans sa ligne de journal faisait rejouer la carte le
        // jour même et ne la validait jamais, puisque la validation exige une réussite journalisée.
        var result: LearningState? = null
        transactor.inTransaction { result = recordNow(card, rating, attempt, level, retention, now) }
        return result
    }

    private suspend fun recordNow(
        card: Card, rating: Rating, attempt: Attempt, level: Int, retention: Double, now: Instant
    ): LearningState? {
        val states = progress.statesFor(card.itemId)
        val existing = states.firstOrNull { it.skill == card.skill.name }
        // Une découverte n'est pas notée : le modèle vient d'être montré et repassé, rien n'a
        // encore été demandé de mémoire. Elle laisse un état provisoire — vierge, dû tout de
        // suite — qui retire l'objet des nouveautés (et compte son écriture comme couverte) ;
        // « Retrouver », quelques cartes plus loin, lui donne sa première note (voir [Phase]).
        // Une phrase, elle, se découvre en répondant : sa découverte reste notée.
        if (card.phase == Phase.DISCOVERY && card.itemType != ItemType.SENTENCE) {
            val provisional = existing?.toDomain()
                ?: LearningState(card.itemId, card.skill, card.itemType, level, dueAt = now)
                    .also { progress.save(it.toEntity()) }
            progress.record(eventOf(card, card.phase, rating, attempt, now))
            return provisional
        }
        // Une reprise rejoue une carte déjà ratée aujourd'hui : seule la première réponse du jour
        // compte pour FSRS. Notée, la reprise réussie effaçait l'échec et la carte repartait comme
        // sue. Elle reste journalisée : la séance recomposée en a besoin pour savoir ce qui est dû.
        // Une déclaration infirmée a effacé ses états : la reprise ne les recrée pas, sans quoi le
        // caractère restait hors de la découverte.
        if (card.phase == Phase.RECOVERY) {
            progress.record(eventOf(card, card.phase, rating, attempt, now))
            return existing?.toDomain()
        }
        val current = existing?.toDomain() ?: LearningState(card.itemId, card.skill, card.itemType, level)
        val next = scheduler.review(current, rating, now, retention)
        progress.save(next.toEntity())
        openPinyin(card, next, level, states)
        progress.record(eventOf(card, card.phase, rating, attempt, now))
        // Une déclaration infirmée est révoquée : le caractère repart en découverte complète
        // plutôt que de rester une révision ratée de plus.
        if (card.phase == Phase.VERIFICATION && rating == Rating.AGAIN) {
            // Un « je sais l'écrire » infirmé avait aussi amorcé l'écriture : gardé, cet état
            // suffisait à tenir le caractère hors de la découverte, et il revenait en écriture de
            // mémoire d'un caractère qu'on venait de ne pas reconnaître.
            val written = progress.activeClaimsOnce()
                .any { it.charId == card.itemId && it.claim == Claim.WRITTEN.name }
            progress.revokeClaim(card.itemId, now.toEpochMilli())
            progress.deleteState(card.itemId, Skill.RECOGNITION.name)
            progress.deleteState(card.itemId, Skill.TONE.name)
            if (written) progress.deleteState(card.itemId, Skill.WRITING.name)
            return null
        }
        return next
    }

    /**
     * Ouvre la prononciation d'un objet dès qu'on le tient dans ce que le programme en demande.
     *
     * L'ordre est délibéré : demander le pinyin d'un caractère qu'on ne sait pas encore retrouver
     * ferait deux apprentissages de front. Une fois cette première compétence acquise, en
     * revanche, la lecture n'a plus de raison d'attendre.
     *
     * La compétence qui ouvre la porte n'est plus l'écriture seule. Depuis que le standard ne fait
     * pas tracer tout ce qu'il fait lire, un caractère en lecture seule n'aura jamais d'état
     * d'écriture : conditionner la prononciation au tracé aurait privé de carte de prononciation
     * les 151 caractères du seul HSK 1 que le HSK ne demande qu'en lecture. C'est donc la carte
     * qui vient d'être validée qui ouvre, quelle qu'elle soit — sauf la prononciation elle-même et
     * les phrases à trou, qui portent sur autre chose.
     *
     * La première échéance est celle de la révision qui vient : la carte de prononciation arrive
     * ainsi le jour où l'objet devait de toute façon revenir, et n'ajoute aucune journée chargée
     * là où il n'y en avait pas. Rien n'est amorcé tant que la compétence n'est pas validée, ni si
     * la prononciation a déjà son état — le triage en crée pour tout ce qui est déclaré connu.
     */
    private suspend fun openPinyin(
        card: Card,
        acquired: LearningState,
        level: Int,
        states: List<LearningStateEntity>
    ) {
        if (card.skill == Skill.TONE || card.skill == Skill.CLOZE) return
        if (acquired.stabilityDays < LearningState.VALIDATED_STABILITY_DAYS) return
        if (states.any { it.skill == Skill.TONE.name }) return
        progress.save(
            LearningState(
                itemId = card.itemId,
                skill = Skill.TONE,
                itemType = card.itemType,
                level = level,
                dueAt = acquired.dueAt
            ).toEntity()
        )
    }

    /**
     * Journalise une carte de révision libre, sans rien changer à la mémorisation.
     *
     * Aucun état FSRS n'est écrit : ni échéance repoussée, ni stabilité augmentée, ni rechute
     * comptée. L'utilisateur peut donc rejouer un caractère autant de fois qu'il veut sans
     * fausser son propre calendrier de révision — c'est précisément ce que la révision libre
     * promet. Seul l'événement est conservé, pour que le journal d'activité reste fidèle.
     */
    suspend fun recordPractice(card: Card, rating: Rating, attempt: Attempt, now: Instant) {
        progress.record(eventOf(card, Phase.PRACTICE, rating, attempt, now))
    }

    private fun eventOf(card: Card, phase: Phase, rating: Rating, attempt: Attempt, now: Instant) =
        ReviewEventEntity(
            itemId = card.itemId,
            itemType = card.itemType.name,
            skill = card.skill.name,
            phase = phase.name,
            rating = rating.name,
            success = rating != Rating.AGAIN,
            durationMillis = attempt.elapsedMillis,
            hintsUsed = attempt.hintsUsed,
            wrongStrokes = attempt.wrongStrokes,
            reviewedAt = now.toEpochMilli()
        )

    /** Cartes de la séance du jour déjà répondues : c'est ce qui distingue « terminée » de « rien à faire ». */
    suspend fun answeredToday(now: Instant): Int = progress.answeredSince(startOfToday(now))

    /** Nombre d'objets déjà rencontrés, donc rejouables en révision libre. */
    suspend fun knownItemCount(): Int = progress.knownItemCount()

    /** Enregistre les déclarations du triage sous forme d'états FSRS étalés. */
    suspend fun applyTriage(declarations: List<Declaration>, now: Instant, verificationsPerDay: Int = 30) {
        if (declarations.isEmpty()) return
        transactor.inTransaction {
            progress.claimAll(declarations.map {
                KnowledgeClaimEntity(
                    charId = it.ref.id, claim = it.claim.name, level = it.ref.level,
                    claimedAt = now.toEpochMilli()
                )
            })
            progress.saveAll(KnowledgeSeeder.seed(declarations, now, verificationsPerDay).map { it.toEntity() })
        }
    }

    /**
     * Réétale les déclarations encore à vérifier sur un nouveau débit quotidien.
     *
     * Le triage étale ses vérifications selon la durée de séance du moment — or, à l'installation,
     * la durée ne se choisit qu'à l'écran suivant : tout était étalé sur les quinze minutes par
     * défaut, et qui en choisissait quarante-cinq voyait sa part de vérification sous-employée
     * des semaines durant. L'ordre reste celui du triage ; seuls les états jamais travaillés
     * depuis leur déclaration sont déplacés.
     */
    suspend fun spreadClaims(verificationsPerDay: Int, now: Instant) {
        require(verificationsPerDay > 0) { "le débit de vérification doit être positif" }
        val verified = progress.verifiedCharIds().toSet()
        val claims = progress.activeClaimsOnce().filter { it.charId !in verified }
        transactor.inTransaction {
            claims
                .map { claim -> progress.statesFor(claim.charId).filter { it.lastReviewEpochMillis == claim.claimedAt } }
                .filter { it.isNotEmpty() }
                .sortedWith(compareBy({ states -> states.minOf { it.dueEpochMillis } }, { it.first().itemId }))
                .forEachIndexed { index, states ->
                    val due = now.plus((index / verificationsPerDay).toLong(), ChronoUnit.DAYS).toEpochMilli()
                    progress.saveAll(states.map { it.copy(dueEpochMillis = due) })
                }
        }
    }

    private fun startOfToday(now: Instant): Long =
        now.atZone(ZoneId.systemDefault()).toLocalDate().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
}
