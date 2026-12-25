package fr.hanzicoach.domain

import java.time.Instant

/**
 * Ce qu'une carte demande de faire.
 *
 * Les trois premières portent sur un caractère. [WORD_PRODUCTION] porte sur un mot : le sens
 * français est affiché et le mot chinois se trace, case par case. C'est bien de la production
 * et non de la reconnaissance — on part du sens pour retrouver la forme —, et cela évite d'avoir
 * à taper du français, dont les gloses issues de CFDict sont trop approximatives pour être
 * exigées au caractère près.
 *
 * [CLOZE] porte sur une phrase dont un mot est masqué, à toucher parmi quatre tant que la phrase
 * n'est pas maîtrisée, à taper au clavier ensuite. C'est la seule compétence qui ne se trace pas,
 * et la seule qui enseigne les particules : 的, 了, 吗 n'ont aucun sens autonome à gloser, mais une
 * phrase à trou les place exactement là où leur emploi se décide. Comme Android ne permet pas de
 * basculer le clavier par programme, ces cartes sont regroupées en fin de séance, pour n'imposer
 * qu'un seul changement de clavier.
 */
enum class Skill { RECOGNITION, WRITING, TONE, WORD_PRODUCTION, CLOZE }

/**
 * Cette compétence a un temps d'enseignement à rejouer : un modèle à montrer et à repasser avant
 * de demander la réponse de mémoire.
 *
 * Seules celles-là peuvent faire l'objet d'un ré-enseignement ([Phase.RELEARNING]). Reconnaître un
 * sens parmi quatre, retrouver un ton, compléter une phrase à trou : ces trois cartes-là n'ont
 * rien à remontrer, et leur « ré-enseignement » serait mot pour mot la révision qu'on cherche
 * justement à ne pas reposer une quatrième fois.
 */
val Skill.teachable: Boolean get() = this == Skill.WRITING || this == Skill.WORD_PRODUCTION

/**
 * Nature de l'objet révisé : un caractère isolé, un mot du vocabulaire, une phrase à trou.
 *
 * Les trois partagent le même moteur FSRS et la même séance. Ce qu'ils ne partagent pas, ce sont
 * les agrégats : le quota de nouveautés du jour et le seuil de retard qui suspend la découverte se
 * comptent **par nature**, faute de quoi une nature avalerait silencieusement la place de l'autre.
 * La progression de niveau HSK, elle, compte les caractères et les mots séparément, et exige les
 * deux (voir [LevelStatus]) ; les phrases n'y entrent pas, leur stock étant sans fin.
 */
enum class ItemType { CHARACTER, WORD, SENTENCE }

/**
 * Phase de la séance dont provient une carte.
 *
 * `PRACTICE` est à part : c'est la révision libre, qui rejoue ce qui est déjà connu une fois
 * la séance du jour terminée. Elle est journalisée comme le reste — l'activité du jour reste
 * juste — mais elle ne touche ni les états FSRS ni la validation d'un niveau : s'entraîner autant
 * qu'on veut ne doit pas faire avancer l'acquisition plus vite que l'oubli ne l'exige.
 *
 * `RELEARNING` est une révision déguisée en découverte : un objet qui rechute encore après
 * plusieurs oublis n'a pas besoin d'un test de plus, il a besoin d'être **ré-enseigné**. La carte
 * remontre donc le modèle et le fait repasser avant de le demander de mémoire, exactement comme
 * une découverte — mais elle porte un état FSRS existant, elle compte pour la validation du
 * niveau, et elle ne consomme pas le quota de nouveautés du jour.
 *
 * `RECALL` (« Retrouver ») suit la découverte de quelques cartes, le jour même : le sens est
 * montré, on touche le bon caractère (ou le bon mot) parmi des proches. C'est elle, et non la
 * découverte, qui donne au nouvel objet sa première note FSRS. Elle ne mesure pas la rétention
 * (quelques minutes seulement la séparent de la leçon).
 */
enum class Phase { VERIFICATION, DISCOVERY, REVIEW, RECOVERY, PRACTICE, RELEARNING, RECALL }

/**
 * Cette phase montre le modèle avant de demander la réponse.
 *
 * L'écran de séance décidait de son déroulé sur `phase == DISCOVERY`, en trois endroits. Le
 * ré-enseignement rendait cette égalité fausse sans rien changer à l'intention, qui n'a jamais
 * été « c'est une nouveauté » mais « on enseigne avant de demander ».
 */
val Phase.teaches: Boolean get() = this == Phase.DISCOVERY || this == Phase.RELEARNING

/** Ce que l'utilisateur a déclaré au triage initial. */
enum class Claim { RECOGNISED, WRITTEN }

/**
 * Note FSRS d'une réponse.
 *
 * [EASY] se mérite en révision seulement : une réponse juste, sans aide et plus rapide que le
 * seuil de son exercice (voir [GradeEstimator.fastMillis]). La lenteur, elle, ne fait jamais
 * baisser la note : ce sont les erreurs et l'aide qui le font.
 */
enum class Rating { AGAIN, HARD, GOOD, EASY }

/** État de mémorisation FSRS d'un couple (objet révisé, compétence). */
data class LearningState(
    val itemId: String,
    val skill: Skill,
    /**
     * Par défaut un caractère : c'est la seule nature que le triage et le moteur FSRS aient à
     * fabriquer eux-mêmes. Les mots et les phrases arrivent toujours par une [Card], qui, elle,
     * exige le type — on ne peut donc pas en oublier un par distraction.
     */
    val itemType: ItemType = ItemType.CHARACTER,
    val level: Int = 1,
    val stabilityDays: Double = 0.0,
    val difficulty: Double = 5.0,
    val dueAt: Instant = Instant.EPOCH,
    val lapses: Int = 0,
    val lastReviewAt: Instant? = null
) {
    /** Probabilité de se souvenir maintenant, selon la courbe d'oubli FSRS-6. */
    fun recallProbability(now: Instant): Double {
        if (lastReviewAt == null || stabilityDays <= 0.0) return 0.0
        val elapsed = (now.epochSecond - lastReviewAt.epochSecond).coerceAtLeast(0) / 86_400.0
        val decay = -FsrsScheduler.DEFAULT_PARAMETERS[20]
        val factor = Math.pow(0.9, 1.0 / decay) - 1.0
        return Math.pow(1.0 + factor * elapsed / stabilityDays, decay)
    }

    /** Seuil de « maîtrisé » retenu dans toute l'application : trois semaines de stabilité. */
    val isMastered: Boolean get() = stabilityDays >= MASTERED_STABILITY_DAYS

    /**
     * À quel point ce couple (objet, compétence) est mal en point : plus le score est haut, plus
     * il mérite d'être proposé tôt, ou montré comme une difficulté.
     *
     * Les rechutes pèsent le plus lourd — ce sont des oublis constatés, pas des estimations —,
     * puis vient l'écart de rappel actuel, et enfin la difficulté FSRS, qui départage les objets
     * sur lesquels rien n'a encore mal tourné.
     *
     * La révision libre en tire son ordre, et le ré-enseignement celui dans lequel il reprend ce
     * qui rechute : les plus fragiles d'abord, dans les deux cas.
     */
    fun fragility(now: Instant): Double =
        lapses * LAPSE_WEIGHT + (1.0 - recallProbability(now)) + (difficulty / 10.0)

    /**
     * Cet objet rechute encore, maintenant.
     *
     * Les deux conditions comptent. Les rechutes seules désigneraient à vie un caractère qui a
     * fini par tenir ; la stabilité seule attraperait n'importe quelle nouveauté ratée une fois.
     * Ensemble elles disent la seule chose qui justifie de tout reprendre depuis le début.
     */
    val resists: Boolean get() = lapses >= LAPSES_BEFORE_RETEACHING && stabilityDays < VALIDATED_STABILITY_DAYS

    /**
     * Cet objet est à reprendre depuis le début : il rechute encore, **et** la dernière réponse
     * qu'on lui a donnée était fausse.
     *
     * La seconde moitié manquait, et son absence faisait boucler le ré-enseignement. La raison
     * tient au moteur FSRS : un objet qui a rechuté quatre fois porte une difficulté proche du
     * maximum, et une difficulté maximale fait remonter la stabilité très lentement. Retombée à
     * un tiers de journée par la rechute, elle ne remonte qu'aux trois quarts d'une journée après
     * une reprise réussie, et ne repasse la barre qu'à la seconde — si bien qu'après une reprise
     * parfaitement réussie, [resists] restait vrai et la carte était
     * ré-enseignée le lendemain, puis le surlendemain. L'utilisateur voyait « on reprend depuis le
     * début » sur le même caractère à chaque séance, sans que rien de ce qu'il faisait n'y change
     * quoi que ce soit.
     *
     * La dernière réponse, elle, dit exactement ce qu'on cherche : « celui-là, je viens encore de
     * le rater ». Une reprise réussie rend donc l'objet aux révisions ordinaires, où il finira par
     * remonter ; le rater de nouveau le renvoie à l'enseignement. C'est le même raisonnement que
     * [struggling], et il a été tiré du même bug — voir son commentaire.
     *
     * @param lastAnswerMissed la dernière réponse donnée à ce couple (objet, compétence) était
     *   fausse. Faux quand il n'y en a jamais eu.
     */
    fun needsReteaching(lastAnswerMissed: Boolean): Boolean = resists && lastAnswerMissed

    /**
     * Cet objet est **en difficulté maintenant** : il a déjà été oublié plusieurs fois, et il a été
     * manqué la dernière fois qu'on l'a demandé.
     *
     * Les deux moitiés sont indispensables, et la seconde a déjà été prise deux fois de travers.
     * Le nombre d'oublis ne redescend jamais — FSRS l'incrémente, rien ne le décrémente —, si bien
     * que le seul compte d'oublis peignait un caractère en rouge à vie. Le compléter d'un seuil de
     * stabilité — une semaine — n'a pas suffi : le rouge et l'orange couvrent alors la même plage,
     * et il faut trois ou quatre révisions justes étalées sur une dizaine de jours pour en sortir.
     * Réussir la carte ne changeait donc rien de visible, ce qui est exactement ce qu'on reproche
     * au rouge à vie.
     *
     * Aucun seuil de stabilité ne pouvait dire cela, d'ailleurs : un oubli fait retomber la
     * stabilité d'un facteur au moins 2,8, mais un caractère oublié après trois semaines retombe à
     * deux jours quand une nouveauté ratée retombe à quelques heures. La même barre ne peut pas
     * attraper les deux. La dernière réponse, elle, le dit sans ambiguïté et pour tout le monde.
     *
     * Le rouge redevient donc ce qu'il devrait être : « celui-là, je viens de le rater ». Il
     * s'efface à la première reprise réussie — l'objet repasse alors en apprentissage, ce qu'il
     * est réellement — et revient si l'on retombe dessus.
     *
     * @param lastAnswerMissed la dernière réponse donnée à ce couple (objet, compétence) était
     *   fausse. Faux quand il n'y en a jamais eu : un état amorcé par le triage n'a rien raté.
     */
    fun struggling(lastAnswerMissed: Boolean): Boolean =
        lapses >= LAPSES_BEFORE_STRUGGLING && lastAnswerMissed

    companion object {
        const val MASTERED_STABILITY_DAYS = 21.0

        /** Une semaine de stabilité : l'objet tient, sans être encore acquis. */
        const val SOLID_STABILITY_DAYS = 7.0

        /**
         * En dessous de trois jours de stabilité, l'objet est encore fragile : on le reconnaît
         * parmi d'autres plutôt que de le produire. Ce sont les trois étapes de la refonte
         * (docs/REFONTE.md) : fragile sous trois jours, en cours jusqu'à [MASTERED_STABILITY_DAYS],
         * solide au-delà.
         */
        const val FRAGILE_STABILITY_DAYS = 3.0

        /**
         * En dessous de deux oublis, ce n'est pas encore une difficulté : c'est l'apprentissage.
         */
        const val LAPSES_BEFORE_STRUGGLING = 2

        /** Une rechute vaut, dans le tri par fragilité, plus qu'un rappel incertain. */
        const val LAPSE_WEIGHT = 2.0

        /**
         * Nombre d'oublis au-delà duquel re-tester ne sert plus à rien.
         *
         * Trois rechutes sont un mauvais départ ; à la quatrième, la carte ne mesure plus qu'une
         * chose qu'on sait déjà. C'est le seuil de « leech » usuel des logiciels de répétition
         * espacée, à ceci près qu'il n'entraîne pas une suspension — l'application n'a pas de
         * raison d'abandonner un caractère du programme — mais un ré-enseignement.
         */
        const val LAPSES_BEFORE_RETEACHING = 4

        /**
         * Seuil de « validé », celui qui ouvre le niveau HSK suivant : le caractère a été
         * retrouvé au moins une fois sans échec. Un premier passage raté laisse une stabilité
         * de quelques heures, un premier passage réussi plus d'une journée — c'est exactement
         * ce que cette borne sépare.
         */
        const val VALIDATED_STABILITY_DAYS = 1.0
    }
}
