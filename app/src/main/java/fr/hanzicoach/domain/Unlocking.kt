package fr.hanzicoach.domain

/**
 * Ce que l'utilisateur tient assez bien pour que la journée s'appuie dessus.
 *
 * Deux usages, et deux seulement : un mot n'est proposé que si tous ses caractères sont acquis en
 * écriture, une phrase que si son mot masqué est produisible. Le reste de l'application se moque
 * de cette notion — la révision ne demande pas la permission, elle suit les échéances.
 *
 * **La règle du jour.** Ce qui a été *enseigné* aujourd'hui — découvert ou ré-enseigné — n'est pas
 * acquis aujourd'hui. Ce n'est pas une précaution pédagogique ajoutée après coup, même si elle en
 * a la forme : c'est ce qui donne à la séance du jour une file de découverte stable.
 *
 * Sans elle, la mesure d'acquisition changeait **en cours de séance**. Un premier tracé réussi
 * vaut d'emblée une stabilité de plus de deux jours (voir [FsrsScheduler], troisième paramètre),
 * donc largement au-dessus de [LearningState.VALIDATED_STABILITY_DAYS] : le caractère appris à la
 * troisième carte débloquait les mots qui l'emploient à la quatrième. La file de découverte des
 * mots s'allongeait alors d'un cran, et comme l'entrelacement répartit les places d'après la
 * taille de chaque file (voir [DailySessionPlanner.discoveryCards]), tout ce qui restait à faire
 * se décalait — le caractère annoncé pour tout de suite se retrouvait une ou deux cartes plus
 * loin. Le planificateur, lui, faisait son travail : il rejoue exactement le même ordre tant qu'on
 * lui présente les mêmes candidats.
 *
 * Attendre une nuit est de toute façon ce que le déblocage voulait dire. Un caractère tracé pour
 * la première fois il y a trois minutes n'est pas un caractère qu'on sait écrire, et le mot qui
 * l'emploie ne mesurerait alors que la mémoire immédiate.
 *
 * **Ce que la règle ne couvre pas.** Ce qui a été *révisé* aujourd'hui bouge aussi, et dans les
 * deux sens : un oubli referme ce qu'un caractère avait ouvert, et une révision réussie fait
 * repasser le seuil à un caractère raté la veille — ce second cas, loin d'être rare, faisait surgir
 * un mot neuf en tête de la séance qu'on reprenait. Aucune table ne garde l'acquisition de la veille
 * pour les démêler ; c'est donc la liste des nouveautés elle-même qui est arrêtée à la première
 * ouverture de la journée (voir `DayDiscovery`). Cette règle-ci reste ce qui la calcule juste
 * quand un réglage changé dans la journée oblige à la refaire.
 */
object Unlocking {

    /**
     * Les caractères que l'utilisateur sait tracer.
     *
     * C'est la clé du déblocage du vocabulaire : proposer 电脑 avant de savoir écrire 电 et 脑
     * reviendrait à faire découvrir deux caractères sous couvert de mot, hors du quota prévu pour
     * cela.
     */
    fun charactersWritten(states: List<LearningState>, taughtToday: Set<String>): Set<String> =
        acquired(states, taughtToday) {
            it.itemType == ItemType.CHARACTER && it.skill == Skill.WRITING
        }

    /**
     * Les caractères que l'utilisateur tient, **dans la compétence que le programme leur demande**.
     *
     * Depuis que le standard ne fait pas tracer tout ce qu'il fait lire, un mot n'exige plus le
     * tracé de chacun de ses caractères : sa carte de reconnaissance ne demande que de le lire, et
     * un caractère lu suffit à la rendre honnête. C'est ce qui ouvre les 103 mots du seul HSK 1
     * que la règle du tracé condamnait — et avec eux le niveau, qu'on ne pouvait plus terminer.
     *
     * `WRITING` compte des deux côtés : savoir écrire vaut savoir reconnaître (voir
     * [HskDemand.satisfiedBy]). Le tracé, lui, garde sa propre porte — [charactersWritten] —, sans
     * quoi une carte de production ferait tracer un caractère jamais enseigné à l'écrit.
     */
    fun charactersAcquired(states: List<LearningState>, taughtToday: Set<String>): Set<String> =
        acquired(states, taughtToday) {
            it.itemType == ItemType.CHARACTER &&
                (it.skill == Skill.WRITING || it.skill == Skill.RECOGNITION)
        }

    /**
     * Les mots que l'utilisateur sait produire, et qui rendent donc jouable une phrase à trou.
     *
     * Toutes compétences confondues, comme le compte de niveau : un mot n'a de toute façon qu'une
     * carte qui l'enseigne.
     */
    fun words(states: List<LearningState>, taughtToday: Set<String>): Set<String> =
        acquired(states, taughtToday) { it.itemType == ItemType.WORD }

    private fun acquired(
        states: List<LearningState>,
        taughtToday: Set<String>,
        predicate: (LearningState) -> Boolean
    ): Set<String> = states.asSequence()
        .filter(predicate)
        .filter { it.stabilityDays >= LearningState.VALIDATED_STABILITY_DAYS }
        .map { it.itemId }
        .filterNot { it in taughtToday }
        .toSet()

    /** Ce que la journée a enseigné : découvertes et ré-enseignements, qui ne débloquent rien. */
    fun taughtToday(played: List<PlayedCard>): Set<String> =
        played.asSequence().filter { it.phase.teaches }.mapTo(mutableSetOf()) { it.itemId }
}
