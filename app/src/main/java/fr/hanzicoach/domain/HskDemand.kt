package fr.hanzicoach.domain

/**
 * Ce que le programme officiel exige d'un objet, et ce qui suffit à l'avoir satisfait.
 *
 * **D'où ça vient.** Le HSK 3.0 publie deux listes par niveau : 认读, ce qu'il faut reconnaître, et
 * 书写, ce qu'il faut savoir tracer à la main. La seconde est un sous-ensemble strict de la
 * première — 700 caractères sur les 1 940 du catalogue — et elle retarde d'un niveau au HSK 1,
 * dont **aucun** des 246 caractères n'est demandé à l'écrit ; 95 le seront au HSK 2. L'application
 * a longtemps ignoré cette distinction et faisait tracer de mémoire les 246, soit près de quatre
 * fois le travail que le standard réclame.
 *
 * **Pourquoi l'objectif et non le niveau courant.** Un caractère du HSK 1 dont le tracé n'est exigé
 * qu'au HSK 2 doit s'apprendre pendant le HSK 1 : c'est là qu'il est introduit, et repousser son
 * écriture au niveau suivant ferait tomber cent tracés neufs d'un bloc sur le HSK 2. La demande se
 * lit donc jusqu'au **niveau visé**, ce qui a la propriété qu'on attend d'un objectif : viser le
 * HSK 1 ne fait rien tracer du tout, viser plus haut fait travailler dès maintenant ce que la
 * suite exigera.
 */
object HskDemand {

    /**
     * La compétence que le programme exige de ce caractère, ou `null` s'il n'exige rien de plus
     * que de le reconnaître.
     */
    fun of(writeLevel: Int?, goalLevel: Int): Skill =
        if (writeLevel != null && writeLevel <= goalLevel) Skill.WRITING else Skill.RECOGNITION

    /**
     * Les compétences dont l'une **suffit** à satisfaire cette exigence.
     *
     * Savoir produire vaut savoir reconnaître, et non l'inverse : la carte d'écriture part de la
     * glose française pour faire retrouver le glyphe de mémoire, quand la carte de reconnaissance
     * montre le glyphe et fait désigner sa glose parmi quatre. La première contient la seconde.
     * Il en va de même d'un mot tracé case par case face au même mot simplement reconnu.
     *
     * Ce n'est pas une commodité de calcul, c'est ce qui rend la bascule indolore : les caractères
     * qu'on a déjà appris à tracer sous l'ancien modèle — dont 151 par niveau au HSK 1 que le
     * standard ne demande qu'en lecture — comptent tels quels, sans qu'une seule carte soit
     * reposée pour constater ce qui est déjà su.
     */
    fun satisfiedBy(demanded: Skill): Set<Skill> =
        if (demanded == Skill.RECOGNITION)
            setOf(Skill.RECOGNITION, Skill.WRITING, Skill.WORD_PRODUCTION)
        else setOf(demanded)

    /**
     * Le niveau jusqu'auquel la demande d'écriture se lit, à partir de l'objectif enregistré.
     *
     * Sans objectif, on prend le programme entier : c'est le seul repli qui ne fasse pas passer
     * pour « jamais demandé à l'écrit » un caractère que le standard exige bel et bien.
     */
    fun horizon(goalLevel: Int): Int =
        goalLevel.takeIf { it > 0 } ?: LevelProgression.LAST_LEVEL
}
