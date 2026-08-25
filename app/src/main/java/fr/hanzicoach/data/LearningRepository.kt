package fr.hanzicoach.data

import fr.hanzicoach.data.catalog.CatalogDao
import fr.hanzicoach.data.catalog.CharacterRefRow
import fr.hanzicoach.data.catalog.SentenceRefRow
import fr.hanzicoach.data.catalog.WordRefRow
import fr.hanzicoach.data.progress.KnowledgeClaimEntity
import fr.hanzicoach.data.progress.LearningStateEntity
import fr.hanzicoach.data.progress.ProgressDao
import fr.hanzicoach.data.progress.ReviewEventEntity
import fr.hanzicoach.domain.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId

/**
 * Assemble les données des deux bases pour le planificateur, et enregistre les réponses.
 *
 * Les deux bases ne peuvent pas être jointes par SQLite : ce recoupement se fait donc ici, mais
 * sur des volumes délibérément petits — les états de progression, pas le catalogue entier.
 */
class LearningRepository(
    private val catalog: CatalogDao,
    private val progress: ProgressDao,
    private val settingsRepository: SettingsRepository,
    private val scheduler: FsrsScheduler = FsrsScheduler()
) {

    /**
     * Avancement du niveau demandé, dans ses deux moitiés : caractères validés sur caractères du
     * niveau, mots validés sur mots à carte du niveau. Les totaux viennent du catalogue, les
     * comptes des états de progression.
     */
    suspend fun levelStatus(level: Int): LevelStatus = LevelStatus(
        level = level,
        validated = progress.countValidatedForLevel(level, LearningState.VALIDATED_STABILITY_DAYS),
        total = characterCount(level),
        validatedWords = progress.countValidatedWordsForLevel(level, LearningState.VALIDATED_STABILITY_DAYS),
        totalWords = wordCardCount(level)
    )

    /**
     * Combien de mots neufs par jour pour que le vocabulaire d'un niveau s'achève en même temps
     * que ses caractères.
     *
     * Le rythme n'est pas réglable, il se déduit : c'est celui des caractères, multiplié par ce
     * que le niveau compte de mots par caractère. Ce rapport n'a rien d'une constante — 0,6 mot
     * par caractère au HSK 1, 3,7 au HSK 6 —, si bien qu'un nombre fixe choisi une fois pour
     * toutes est forcément faux presque partout : cinq mots par jour au HSK 6, c'est huit mois
     * de vocabulaire après le dernier caractère du niveau. Et depuis qu'un niveau ne se franchit
     * qu'une fois ses mots sus, ce retard n'est plus seulement un déséquilibre : c'est le niveau
     * suivant qui n'arrive jamais.
     *
     * Le quota reste un plafond, comme celui des caractères : la part de découverte du budget de
     * séance borne ce qui entre réellement, et un mot ne se propose de toute façon qu'une fois
     * tous ses caractères validés.
     */
    suspend fun wordsPerDay(level: Int, newCharsPerDay: Int): Int {
        if (newCharsPerDay <= 0) return 0
        val characters = characterCount(level)
        val words = wordCardCount(level)
        if (characters <= 0 || words <= 0) return 0
        return ((newCharsPerDay * words + characters - 1) / characters).coerceAtLeast(1)
    }

    /**
     * Les deux totaux d'un niveau, retenus une fois pour toutes : le catalogue est en lecture
     * seule, ces comptes ne changent donc jamais d'une séance à l'autre, et ils sont demandés à
     * chaque ouverture de l'accueil comme de la séance.
     */
    private val levelTotals = java.util.concurrent.ConcurrentHashMap<Int, Pair<Int, Int>>()

    private suspend fun characterCount(level: Int): Int = totalsOf(level).first

    private suspend fun wordCardCount(level: Int): Int = totalsOf(level).second

    private suspend fun totalsOf(level: Int): Pair<Int, Int> =
        levelTotals[level] ?: (catalog.countForLevel(level) to catalog.countWordCardsForLevel(level))
            .also { levelTotals[level] = it }

    /**
     * Niveau HSK travaillé aujourd'hui, avancé et enregistré si le précédent est terminé.
     *
     * La boucle vaut pour le cas — rare mais réel — où un triage exhaustif valide plusieurs
     * niveaux d'un coup : on ne s'arrête pas au premier palier franchi.
     */
    suspend fun currentLevel(settings: UserSettings): Int {
        var level = settings.targetLevel.coerceIn(LevelProgression.FIRST_LEVEL, LevelProgression.LAST_LEVEL)
        while (true) {
            val next = LevelProgression.next(levelStatus(level))
            if (next == level) break
            level = next
        }
        if (level != settings.targetLevel) settingsRepository.update(settings.copy(targetLevel = level))
        return level
    }

    suspend fun plannerInput(settings: UserSettings, now: Instant): PlannerInput = withContext(Dispatchers.Default) {
        val level = currentLevel(settings)
        val stateRows = progress.listStates()
        val states = stateRows.map { it.toDomain() }
        val claims = progress.activeClaimsOnce()

        // Une déclaration reste à vérifier tant qu'aucune carte de vérification ne l'a testée.
        val alreadyVerified = progress.verifiedCharIds().toSet()
        val dueByChar = stateRows
            .filter { it.skill == Skill.RECOGNITION.name && it.itemType == ItemType.CHARACTER.name }
            .associate { it.itemId to Instant.ofEpochMilli(it.dueEpochMillis) }

        val pending = claims.map { it.charId }.filter { it !in alreadyVerified }
        val refById = (if (pending.isEmpty()) emptyList() else catalog.refsFor(pending)).associateBy { it.id }
        val unverified = claims.mapNotNull { claim ->
            val ref = refById[claim.charId] ?: return@mapNotNull null
            ClaimedCharacter(
                ref = ref.toDomain(),
                claim = Claim.valueOf(claim.claim),
                dueAt = dueByChar[claim.charId] ?: now
            )
        }

        // Ce qui interdit de proposer un caractère en découverte, c'est de savoir déjà le tracer
        // — pas de l'avoir déclaré reconnu.
        //
        // Le triage propose deux marques, et un simple appui ne dit rien du tracé : « je le
        // reconnais » veut dire « je sais ce que ça veut dire », et très souvent « je ne saurais
        // pas l'écrire ». Écarter ces caractères de la découverte, comme le faisait un ensemble
        // `seen` qui prenait tout état et toute déclaration, revenait à ne jamais leur enseigner
        // ni tester l'écriture : ils tournaient indéfiniment entre reconnaissance et
        // prononciation. Le silence était double, car le déblocage du vocabulaire exige de savoir
        // écrire chaque caractère d'un mot — un HSK 1 balayé au simple appui verrouillait donc
        // tout son vocabulaire, sans que rien ne l'explique.
        //
        // Les déclarations encore à confirmer en sont exclues elles aussi : on confirme d'abord,
        // on enseigne le tracé ensuite. Sans cela le même caractère recevrait dans la même séance
        // sa carte de vérification et sa carte de découverte, et une déclaration infirmée — qui
        // renvoie justement le caractère en découverte — ferait doublon.
        //
        // Ce qui a déjà été travaillé aujourd'hui en est exclu de la même façon : la découverte
        // est la seule phase à laquelle cette règle ne s'appliquait pas, faute d'en avoir jamais
        // eu besoin — un caractère vérifié le matin ne pouvait pas être un caractère neuf. Il
        // peut l'être maintenant, et reviendrait donc le jour même par une autre porte.
        val playedToday = playedToday(startOfToday(now))
        val answeredToday = playedToday.mapTo(mutableSetOf()) { it.itemId }
        // Le journal complète les états : un caractère dont l'écriture a déjà été demandée ne
        // redevient jamais neuf, même si son état d'écriture a disparu entre-temps. Les deux
        // sources devraient dire la même chose ; quand elles divergent, c'est toujours au
        // détriment de l'utilisateur, à qui l'on réapprend ce qu'il a déjà appris.
        val writingCovered = stateRows
            .filter { it.itemType == ItemType.CHARACTER.name && it.skill == Skill.WRITING.name }
            .map { it.itemId }
            .toSet() + progress.writtenCharIds() + pending + answeredToday
        val seenWords = stateRows.filter { it.itemType == ItemType.WORD.name }.map { it.itemId }.toSet()
        val seenSentences = stateRows.filter { it.itemType == ItemType.SENTENCE.name }.map { it.itemId }.toSet()
        val validatedWords = stateRows.asSequence()
            .filter { it.itemType == ItemType.WORD.name }
            .filter { it.stabilityDays >= LearningState.VALIDATED_STABILITY_DAYS }
            .map { it.itemId }
            .toSet()

        // Les caractères que l'utilisateur sait tracer. C'est la clé du déblocage des mots :
        // proposer 电脑 avant de savoir écrire 电 et 脑 reviendrait à faire découvrir deux
        // caractères sous couvert de vocabulaire, hors du quota prévu pour cela.
        val writtenChars = stateRows.asSequence()
            .filter { it.itemType == ItemType.CHARACTER.name && it.skill == Skill.WRITING.name }
            .filter { it.stabilityDays >= LearningState.VALIDATED_STABILITY_DAYS }
            .map { it.itemId }
            .toSet()

        // Le rythme du vocabulaire n'est pas réglé, il est calé sur celui des caractères pour que
        // les deux moitiés du niveau s'achèvent ensemble (voir [wordsPerDay]).
        val wordsPerDay = wordsPerDay(level, settings.newCharsPerDay)

        PlannerInput(
            now = now,
            budgetSeconds = settings.sessionMinutes * 60,
            newCharsPerDay = settings.newCharsPerDay,
            newWordsPerDay = wordsPerDay,
            newSentencesPerDay = settings.newSentencesPerDay,
            targetLevel = level,
            states = states,
            unverifiedClaims = unverified,
            neverSeen = nextNew(level, writingCovered, settings.newCharsPerDay),
            neverSeenWords = nextNewWords(level, seenWords, wordsPerDay, writtenChars),
            neverSeenSentences = nextNewSentences(
                level, seenSentences, settings.newSentencesPerDay, writtenChars, validatedWords
            ),
            introducedToday = playedToday.countIntroduced(ItemType.CHARACTER),
            introducedWordsToday = playedToday.countIntroduced(ItemType.WORD),
            introducedSentencesToday = playedToday.countIntroduced(ItemType.SENTENCE),
            playedToday = playedToday,
            practicedToday = practicedToday(startOfToday(now))
        )
    }

    /**
     * Ce que la révision libre a rejoué aujourd'hui, et combien de fois.
     *
     * C'est la seule trace qu'elle laisse, faute d'écrire le moindre état FSRS : sans elle, la
     * quitter et y revenir reproposait exactement les mêmes cartes, dans le même ordre.
     */
    private suspend fun practicedToday(dayStart: Long): Map<Pair<String, Skill>, Int> =
        progress.practicedSince(dayStart).associate { (it.itemId to Skill.valueOf(it.skill)) to it.plays }

    private fun List<PlayedCard>.countIntroduced(itemType: ItemType) =
        count { it.phase == Phase.DISCOVERY && it.itemType == itemType }

    /**
     * Les cartes déjà jouées aujourd'hui, tarifables.
     *
     * Le journal ne retient pas ce qu'une carte avait coûté, seulement de quoi le recalculer — et
     * le prix d'une découverte dépend d'une mesure qui vit dans le catalogue : le nombre de traits
     * d'un caractère, le nombre de cases d'un mot. Ces deux relevés-là sont donc les seuls à
     * demander un aller-retour, sur les quelques nouveautés du jour et sur elles seules.
     */
    private suspend fun playedToday(dayStart: Long): List<PlayedCard> {
        val rows = progress.playedSince(dayStart)
        val discovered = rows.filter { it.phase == Phase.DISCOVERY.name }
        val charIds = discovered.filter { it.itemType == ItemType.CHARACTER.name }.map { it.itemId }.distinct()
        val wordIds = discovered.filter { it.itemType == ItemType.WORD.name }.map { it.itemId }.distinct()
        val sizes = buildMap {
            if (charIds.isNotEmpty()) catalog.refsFor(charIds).forEach { put(it.id, it.strokeCount) }
            if (wordIds.isNotEmpty()) catalog.wordRefsFor(wordIds).forEach { put(it.id, it.charCount) }
        }
        return rows.map {
            PlayedCard(
                itemId = it.itemId,
                itemType = ItemType.valueOf(it.itemType),
                skill = Skill.valueOf(it.skill),
                phase = Phase.valueOf(it.phase),
                size = sizes[it.itemId] ?: 0
            )
        }
    }

    /**
     * Les caractères à introduire, dans l'ordre d'introduction. Parcouru par pages : les
     * caractères déjà connus sont dispersés dans le catalogue, donc un simple OFFSET ne suffit
     * pas — mais quelques pages de cent lignes suffisent à en trouver cinq.
     *
     * @param covered ceux dont l'écriture est déjà prise en charge, à ne pas réintroduire.
     */
    private suspend fun nextNew(targetLevel: Int, covered: Set<String>, count: Int): List<CharacterRef> {
        if (count <= 0) return emptyList()
        val found = mutableListOf<CharacterRef>()
        var offset = 0
        while (found.size < count) {
            val page = catalog.refsByIntroOrder(targetLevel, PAGE, offset)
            if (page.isEmpty()) break
            page.asSequence()
                .filter { it.id !in covered }
                .take(count - found.size)
                .forEach { found += it.toDomain() }
            offset += PAGE
        }
        return found
    }

    /**
     * Les mots débloqués et jamais vus, dans l'ordre du catalogue.
     *
     * Un mot n'est proposé que si **tous** ses caractères sont validés en écriture. La règle se
     * vérifie ici et non en SQL : les états vivent dans `progress.db`, la jointure caractère-mot
     * dans `catalog.db`, et SQLite ne peut pas joindre deux bases distinctes.
     *
     * Le parcours est paginé pour la même raison que celui des caractères — les mots déjà vus et
     * ceux encore verrouillés sont dispersés dans le catalogue, donc un OFFSET seul ne suffit
     * pas. Une borne de pages est nécessaire ici en revanche : au premier jour, aucun caractère
     * n'est validé, donc aucun mot n'est débloqué, et sans borne on parcourrait les 5 399 mots
     * pour n'en retenir aucun.
     */
    private suspend fun nextNewWords(
        targetLevel: Int,
        seen: Set<String>,
        count: Int,
        writtenChars: Set<String>
    ): List<WordRef> {
        if (count <= 0 || writtenChars.isEmpty()) return emptyList()
        val found = mutableListOf<WordRef>()
        var offset = 0
        var pages = 0
        val budget = MAX_WORD_PAGES + seen.size / PAGE
        while (found.size < count && pages < budget) {
            val page = catalog.wordRefsByLevel(targetLevel, PAGE, offset)
            if (page.isEmpty()) break
            val candidates = page.filter { it.id !in seen }
            val components = if (candidates.isEmpty()) emptyList()
            else catalog.componentsOf(candidates.map { it.id })
            val charsOf = components.groupBy({ it.vocabId }, { it.charId })
            for (candidate in candidates) {
                if (found.size == count) break
                val chars = charsOf[candidate.id] ?: continue
                if (chars.all { it in writtenChars }) found += candidate.toDomain()
            }
            offset += PAGE
            pages++
        }
        return found
    }

    /**
     * Les phrases jouables et jamais vues.
     *
     * Deux conditions, et les deux comptent :
     *
     * - **Tout ce que la phrase emploie est su.** Chaque unité de la phrase — mot ou caractère
     *   rattrapé par la segmentation — doit avoir tous ses caractères validés en écriture. Sans
     *   cela la phrase n'est pas lisible, et un exercice sur un texte qu'on ne peut pas lire ne
     *   mesure rien.
     * - **Le mot masqué est produisible.** S'il est glossable, il a eu sa carte de vocabulaire et
     *   celle-ci est validée. S'il ne l'est pas — particule, classificateur —, il n'aura jamais de
     *   carte à lui : c'est justement le rôle des phrases à trou de les enseigner, et savoir en
     *   écrire les caractères suffit.
     *
     * Comme pour les mots, le recoupement se fait ici : les états sont dans `progress.db`, les
     * phrases dans `catalog.db`.
     */
    private suspend fun nextNewSentences(
        targetLevel: Int,
        seen: Set<String>,
        count: Int,
        writtenChars: Set<String>,
        validatedWords: Set<String>
    ): List<SentenceRef> {
        if (count <= 0 || writtenChars.isEmpty()) return emptyList()
        val found = mutableListOf<SentenceRef>()
        var offset = 0
        var pages = 0
        val budget = MAX_SENTENCE_PAGES + seen.size / PAGE
        while (found.size < count && pages < budget) {
            val page = catalog.sentenceRefsByLevel(targetLevel, PAGE, offset)
            if (page.isEmpty()) break
            val candidates = page.filter { it.id !in seen }
            if (candidates.isNotEmpty()) {
                val itemsBySentence = catalog.itemsOf(candidates.map { it.id })
                    .groupBy({ it.sentenceId }, { it.itemId })
                val wordIds = itemsBySentence.values.flatten().filter { it.startsWith(VOCAB_PREFIX) }.distinct()
                val charsByWord = catalog.componentsOf(wordIds).groupBy({ it.vocabId }, { it.charId })
                fun known(itemId: String): Boolean =
                    if (itemId.startsWith(VOCAB_PREFIX)) charsByWord[itemId]?.all { it in writtenChars } == true
                    else itemId in writtenChars
                for (candidate in candidates) {
                    if (found.size == count) break
                    val items = itemsBySentence[candidate.id] ?: continue
                    if (!items.all(::known)) continue
                    val blank = candidate.blankVocabId
                    // Un mot d'un seul caractère n'a pas de carte de vocabulaire — sa carte
                    // ferait doublon avec celle de son caractère —, donc rien à valider : savoir
                    // écrire son caractère est tout ce qu'on peut exiger avant de le faire
                    // rencontrer dans une phrase.
                    val producible = if (candidate.blankGlossable && candidate.blankLength > 1)
                        blank in validatedWords else known(blank)
                    if (producible) found += SentenceRef(candidate.id, candidate.level)
                }
            }
            offset += PAGE
            pages++
        }
        return found
    }

    /** Applique une note FSRS et journalise la réponse. */
    suspend fun record(card: Card, rating: Rating, attempt: Attempt, level: Int, retention: Double, now: Instant) {
        val states = progress.statesFor(card.itemId)
        val existing = states.firstOrNull { it.skill == card.skill.name }
        val current = existing?.toDomain() ?: LearningState(card.itemId, card.skill, card.itemType, level)
        val next = scheduler.review(current, rating, now, retention)
        progress.save(next.toEntity())
        openPinyin(card, next, level, states)
        progress.record(
            ReviewEventEntity(
                itemId = card.itemId,
                itemType = card.itemType.name,
                skill = card.skill.name,
                phase = card.phase.name,
                rating = rating.name,
                success = rating != Rating.AGAIN,
                durationMillis = attempt.elapsedMillis,
                hintsUsed = attempt.hintsUsed,
                wrongStrokes = attempt.wrongStrokes,
                reviewedAt = now.toEpochMilli()
            )
        )
        // Une déclaration infirmée est révoquée : le caractère repart en découverte complète
        // plutôt que de rester une révision ratée de plus.
        if (card.phase == Phase.VERIFICATION && rating == Rating.AGAIN) {
            progress.revokeClaim(card.itemId, now.toEpochMilli())
            progress.deleteState(card.itemId, Skill.RECOGNITION.name)
            progress.deleteState(card.itemId, Skill.TONE.name)
        }
    }

    /**
     * Ouvre la prononciation d'un objet dès qu'on sait l'écrire.
     *
     * L'ordre est délibéré : demander le pinyin d'un caractère qu'on ne sait pas encore tracer
     * ferait deux apprentissages de front. Une fois l'écriture acquise, en revanche, la lecture
     * n'a plus de raison d'attendre — et c'est la compétence qui manquait à l'appel, le modèle
     * la prévoyant depuis toujours sans qu'aucun exercice ne l'emploie.
     *
     * La première échéance est celle de la révision qui vient : la carte de prononciation arrive
     * ainsi le jour où l'objet devait de toute façon revenir, et n'ajoute aucune journée chargée
     * là où il n'y en avait pas. Rien n'est amorcé tant que l'écriture n'est pas validée, ni si
     * la prononciation a déjà son état — le triage en crée pour tout ce qui est déclaré connu.
     */
    private suspend fun openPinyin(
        card: Card,
        written: LearningState,
        level: Int,
        states: List<LearningStateEntity>
    ) {
        if (card.skill != Skill.WRITING && card.skill != Skill.WORD_PRODUCTION) return
        if (written.stabilityDays < LearningState.VALIDATED_STABILITY_DAYS) return
        if (states.any { it.skill == Skill.TONE.name }) return
        progress.save(
            LearningState(
                itemId = card.itemId,
                skill = Skill.TONE,
                itemType = card.itemType,
                level = level,
                dueAt = written.dueAt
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
        progress.record(
            ReviewEventEntity(
                itemId = card.itemId,
                itemType = card.itemType.name,
                skill = card.skill.name,
                phase = Phase.PRACTICE.name,
                rating = rating.name,
                success = rating != Rating.AGAIN,
                durationMillis = attempt.elapsedMillis,
                hintsUsed = attempt.hintsUsed,
                wrongStrokes = attempt.wrongStrokes,
                reviewedAt = now.toEpochMilli()
            )
        )
    }

    /** Cartes de la séance du jour déjà répondues : c'est ce qui distingue « terminée » de « rien à faire ». */
    suspend fun answeredToday(now: Instant): Int = progress.answeredSince(startOfToday(now))

    /** Nombre d'objets déjà rencontrés, donc rejouables en révision libre. */
    suspend fun knownItemCount(): Int = progress.knownItemCount()

    /** Enregistre les déclarations du triage sous forme d'états FSRS étalés. */
    suspend fun applyTriage(declarations: List<Declaration>, now: Instant, verificationsPerDay: Int = 30) {
        if (declarations.isEmpty()) return
        progress.claimAll(declarations.map {
            KnowledgeClaimEntity(
                charId = it.ref.id, claim = it.claim.name, level = it.ref.level,
                claimedAt = now.toEpochMilli()
            )
        })
        progress.saveAll(KnowledgeSeeder.seed(declarations, now, verificationsPerDay).map { it.toEntity() })
    }

    private fun startOfToday(now: Instant): Long =
        now.atZone(ZoneId.systemDefault()).toLocalDate().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private companion object {
        const val PAGE = 100

        /**
         * Combien de pages de mots explorer **au-delà de ce qui est déjà vu** avant d'abandonner.
         * L'ordre du catalogue suit le curriculum des caractères, donc les mots débloqués sont
         * groupés en tête : dépasser quelques pages signifie qu'il n'y en a plus à trouver.
         *
         * La borne est relative et non absolue, parce que le parcours repart de l'offset zéro à
         * chaque séance et que les mots déjà vus en occupent la tête. Une borne fixe de vingt
         * pages devenait un plafond de deux mille mots : au-delà, le parcours n'atteignait plus
         * que du déjà-vu, aucun mot neuf n'était trouvé, et le vocabulaire du HSK 5 s'arrêtait
         * net — un niveau qui, depuis, ne se franchit pas sans lui.
         */
        const val MAX_WORD_PAGES = 20

        /**
         * Même borne pour les phrases, et pour la même raison — mais plus large : les phrases
         * jouables sont bien plus dispersées que les mots, faute d'un ordre d'introduction
         * calculé sur ce que l'utilisateur sait déjà.
         */
        const val MAX_SENTENCE_PAGES = 40

        const val VOCAB_PREFIX = "vocab-"
    }
}

internal fun LearningStateEntity.toDomain() = LearningState(
    itemId = itemId,
    itemType = ItemType.valueOf(itemType),
    skill = Skill.valueOf(skill),
    level = level,
    stabilityDays = stabilityDays,
    difficulty = difficulty,
    dueAt = Instant.ofEpochMilli(dueEpochMillis),
    lapses = lapses,
    lastReviewAt = lastReviewEpochMillis?.let(Instant::ofEpochMilli)
)

internal fun LearningState.toEntity() = LearningStateEntity(
    itemId = itemId,
    itemType = itemType.name,
    skill = skill.name,
    level = level,
    stabilityDays = stabilityDays,
    difficulty = difficulty,
    dueEpochMillis = dueAt.toEpochMilli(),
    lapses = lapses,
    lastReviewEpochMillis = lastReviewAt?.toEpochMilli()
)

internal fun CharacterRefRow.toDomain() = CharacterRef(id, level, introOrder, strokeCount)

internal fun WordRefRow.toDomain() = WordRef(id, level, charCount)

internal fun SentenceRefRow.toDomain() = SentenceRef(id, level)
