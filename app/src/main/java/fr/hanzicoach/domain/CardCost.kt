package fr.hanzicoach.domain

/**
 * Ce que coûte une carte, en secondes estimées.
 *
 * Ces nombres étaient nés privés dans [DailySessionPlanner], qui était seul à en avoir besoin :
 * la séance est bornée par un budget de temps, et chaque carte doit donc porter un prix. Ils sont
 * ici parce qu'un second client est apparu — le régulateur de rythme, qui chiffre le retard en
 * secondes pour le rapporter au budget d'une séance (voir [PaceController]). Un retard compté en
 * cartes n'aurait rien voulu dire : cinquante reconnaissances et cinquante tracés de mémoire, ce
 * sont dix minutes d'écart.
 *
 * Le déplacement n'a rien changé à aucune valeur. C'est important : ces prix et la séance qu'ils
 * composent ont été réglés l'un sur l'autre, et une constante retouchée ici allonge ou raccourcit
 * silencieusement toutes les journées.
 */
internal object CardCost {

    /**
     * Reconnaître un sens parmi quatre : lire le caractère, parcourir les propositions,
     * en désigner une.
     *
     * Le prix a longtemps été de six secondes, hérité d'une carte qui n'a jamais existé :
     * faute d'écran propre, la reconnaissance était posée comme l'écriture, et coûtait donc
     * le prix de celle-ci. Une séance de quinze minutes prévoyait trente vérifications à
     * trois minutes et en demandait quinze, ce qui suffisait à la faire déborder du double.
     */
    const val RECOGNITION = 12

    /** Retrouver le ton : à peine plus long. */
    const val TONE = 8

    /** Tracer de mémoire : l'exercice le plus coûteux. */
    const val WRITING = 25

    /**
     * Tracer une case d'un mot connu. Moins cher qu'un caractère isolé : le mot en donne le
     * contexte, et l'utilisateur enchaine les cases sans changer d'écran.
     */
    const val WORD_PRODUCTION = 18

    /**
     * Lire la phrase, comprendre le trou, taper la réponse. Plus court qu'un tracé — le
     * clavier va plus vite que la main — mais la lecture prend son temps.
     */
    const val CLOZE = 20

    /**
     * Découvrir un objet qu'on n'aura jamais à tracer : lire le glyphe, sa prononciation, ses sens
     * et un ou deux mots qui l'emploient, puis répondre au choix multiple.
     *
     * Le prix ne dépend d'aucune taille — il n'y a pas de trait à apprendre —, d'où une constante
     * là où la découverte d'écriture a une fonction. Deux fois le prix d'une révision de
     * reconnaissance, la moitié d'une découverte de caractère à huit traits : c'est bien un temps
     * d'enseignement, mais le plus court des trois.
     */
    const val RECOGNITION_DISCOVERY = 25

    private const val DISCOVERY_BASE = 20
    private const val PER_STROKE = 3
    private const val DISCOVERY_MAX = 75

    /** Le temps de lire la glose française et de se représenter le mot, avant de tracer. */
    private const val WORD_DISCOVERY_BASE = 10

    /**
     * Repasser sur une case pendant la découverte d'un mot. Moins cher que la découverte
     * d'un caractère : le tracé est déjà acquis, on ne fait que le retrouver dans le mot.
     */
    private const val WORD_TRACE = 12

    fun review(skill: Skill) = when (skill) {
        Skill.RECOGNITION -> RECOGNITION
        Skill.TONE -> TONE
        Skill.WRITING -> WRITING
        Skill.WORD_PRODUCTION -> WORD_PRODUCTION
        Skill.CLOZE -> CLOZE
    }

    /** Découvrir un caractère coûte d'autant plus cher qu'il a de traits à apprendre. */
    fun discovery(strokeCount: Int) =
        (DISCOVERY_BASE + strokeCount * PER_STROKE).coerceAtMost(DISCOVERY_MAX)

    /**
     * Découvrir un mot coûte moins cher que ses caractères pris un à un : ils sont déjà tous
     * validés en écriture, sans quoi le mot ne serait pas proposé. Ce qui reste à apprendre,
     * c'est l'association du sens à la suite.
     *
     * La carte se joue néanmoins en deux temps, comme celle d'un caractère : on découvre le mot
     * en repassant sur chacune de ses cases, puis on l'écrit de mémoire. Le premier temps est
     * bien plus court que pour un caractère neuf — le tracé est déjà su, on ne fait que le
     * reconnaître dans un mot — mais il n'est pas gratuit, et l'ignorer faisait déborder la
     * séance de la durée de tous les mots du jour.
     */
    fun wordDiscovery(charCount: Int) = WORD_DISCOVERY_BASE + charCount * (WORD_TRACE + WORD_PRODUCTION)

    /**
     * Ce que coûte une carte qui **enseigne** — découverte ou ré-enseignement — pour un objet de
     * cette nature, enseigné dans cette compétence, et de cette taille.
     *
     * Un ré-enseignement se paie au prix d'une découverte et non d'une révision : il en reprend
     * exactement le déroulé, modèle montré et repassé avant d'être redemandé de mémoire.
     *
     * La compétence est nécessaire depuis que la découverte ne passe plus forcément par le tracé :
     * ce que le standard ne demande qu'en lecture s'enseigne en le montrant, pas en le faisant
     * écrire, et la taille — traits, cases — n'y veut alors plus rien dire.
     */
    fun teaching(itemType: ItemType, skill: Skill, size: Int) = when {
        skill == Skill.RECOGNITION -> RECOGNITION_DISCOVERY
        itemType == ItemType.CHARACTER -> discovery(size)
        itemType == ItemType.WORD -> wordDiscovery(size)
        else -> CLOZE
    }
}
