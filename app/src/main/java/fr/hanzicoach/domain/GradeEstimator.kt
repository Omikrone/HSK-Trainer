package fr.hanzicoach.domain

/** Ce qui s'est passé pendant une carte, résumé pour en déduire une note. */
data class Attempt(
    val strokeCount: Int,
    val wrongStrokes: Int,
    val hintsUsed: Int,
    /**
     * Durée de la carte, de son affichage (ou de la fin de la leçon) au verdict. Elle est
     * journalisée — l'écran des progrès en fait le temps passé. Elle ne fait jamais baisser la
     * note ; elle ne peut que hisser une réponse juste et sans aide au rang de « facile », sous
     * [fastMillis]. Voir [GradeEstimator].
     */
    val elapsedMillis: Long,
    /** L'utilisateur a renoncé et demandé la réponse. */
    val revealed: Boolean = false,
    /** Vérifications ratées du caractère entier, quand il a été écrit de mémoire. */
    val failedChecks: Int = 0,
    /**
     * Essais où la lecture était bonne et où seul le ton manquait.
     *
     * Ils sont comptés à part parce qu'ils ne valent pas un essai perdu. Retrouver `bu ke qi`
     * devant 不客气 et se tromper de ton, ce n'est pas ne pas savoir : c'est savoir la moitié de
     * ce que la carte demande, et la moitié qui manque est justement celle qu'on vient
     * d'apprendre en lisant la correction. Les mettre sur le même pied qu'une lecture fausse
     * envoyait au rattrapage quelqu'un qui n'avait jamais cessé de reconnaître le mot.
     */
    val toneSlips: Int = 0,
    /**
     * Les syllabes ont été retrouvées, au ton près au moins.
     *
     * La carte de prononciation demande deux choses à la fois, la lecture et son ton, et elle n'a
     * pas de moyen terme : on la quitte juste ou fausse. Celui qui écrit `xiansheng` sans jamais
     * retrouver le premier ton, et qui finit par demander la réponse ou par épuiser ses essais, ne
     * se souvenait pourtant pas de rien — il savait la moitié de ce qui était demandé, et c'est
     * exactement la moitié que `toneSlips` facture à demi-prix tant que la carte se termine bien.
     * La noter « à revoir » parce qu'elle s'est mal terminée efface cette moitié-là.
     */
    val readingFound: Boolean = false,
    /**
     * Seuil propre à l'exercice sous lequel une réponse juste et sans aide est « facile ».
     * `null` quand la carte ne peut pas l'être (hors révision : première note, reprise,
     * entraînement) — voir [GradeEstimator.fastMillis].
     */
    val fastMillis: Long? = null
)

/**
 * Déduit la note FSRS d'une carte de ce qui s'y est passé.
 *
 * Le principe : ce qu'on mesure — traits ratés, essais manqués, indices demandés — est un bon
 * indice du souvenir. Un tracé réussi après trois indices n'est pas un souvenir facile ; une
 * réponse trouvée du premier coup, sans aide, en est un.
 *
 * La lenteur, elle, ne fait jamais baisser la note. Elle l'a longtemps fait : au-delà d'un seuil
 * la carte était « retrouvée, mais lentement ». Ce signal-là mesurait trop de choses qui n'ont
 * rien à voir avec la mémoire — le téléphone posé pour répondre à quelqu'un, un caractère relu
 * par curiosité, la main qui trace lentement par application plutôt que par hésitation — et il
 * s'invitait dans le calendrier de révision comme s'il s'agissait d'un oubli. Ce qui fait
 * baisser la note est ce que la carte a réellement constaté : des erreurs, ou de l'aide.
 *
 * La vitesse, en revanche, peut la faire monter, et elle seule. Une réponse juste, sans aide et
 * nettement plus rapide que ce que l'exercice demande (voir [fastMillis]) devient « facile » :
 * c'est le seul moyen de dire au calendrier qu'une carte est acquise et peut s'espacer davantage.
 * Le seuil est volontairement sévère — un « facile » manqué coûte une révision de plus, un
 * « facile » immérité éloigne la carte bien au-delà de ce que la mémoire tient. Il ne vaut qu'en
 * révision : une première note ou une reprise ne mesurent pas un souvenir installé.
 */
object GradeEstimator {

    /** Au-delà, le caractère n'a pas été retrouvé : il a fini par être recopié. */
    private const val FAILED_CHECKS_FOR_AGAIN = 3

    /**
     * Ce que pèse un essai manqué, et ce que pèse un ton manqué : deux contre un.
     *
     * Le compte se fait en demi-essais pour n'avoir pas à manier de fractions. Un ton manqué
     * suffit donc encore à faire descendre la carte de « juste du premier coup » à « retrouvé,
     * mais avec de l'aide » — l'erreur est réelle et l'échéance doit s'en ressentir —, mais il en
     * faut six pour la renvoyer au rattrapage, là où trois lectures fausses y suffisent.
     */
    private const val MISS_WEIGHT = 2
    private const val TONE_SLIP_WEIGHT = 1

    /** Part d'erreurs au-delà de laquelle un tracé n'est plus une hésitation mais un oubli. */
    private const val ERROR_RATE_FOR_AGAIN = .34f

    /** Reconnaissance : un choix parmi quatre, d'un seul geste, quelle que soit la taille. */
    private const val RECOGNITION_FAST = 4_000L

    /** Paires : pour chaque lien, lire un objet, trouver son sens, et toucher l'un puis l'autre. */
    private const val PAIRS_PER_LINK = 2_000L

    /** Prononciation : lire l'objet, puis taper chaque syllabe et poser son ton. */
    private const val TONE_BASE = 2_500L
    private const val TONE_PER_CHAR = 2_500L

    /** Écriture : se rappeler le caractère, puis tracer chacun de ses traits. */
    private const val WRITING_BASE = 2_000L
    private const val PER_STROKE = 800L

    /** Mot écrit : chaque case de plus se termine par un « Continuer » touché dans le temps. */
    private const val PER_EXTRA_BOX = 1_500L

    /** Phrase à trou : lire la phrase entière, puis taper ce qui manque. */
    private const val CLOZE_BASE = 5_000L
    private const val CLOZE_PER_CHAR = 2_000L

    fun estimate(attempt: Attempt): Rating {
        val rating = judge(attempt)
        // Une lecture retrouvée ne retombe pas à rien parce que le ton a manqué jusqu'au bout :
        // voir [Attempt.readingFound]. Le plancher ne remonte que la note la plus basse — il ne
        // transforme pas une carte hésitante en carte sue.
        if (rating == Rating.AGAIN && attempt.readingFound) return Rating.HARD
        // Juste, sans aide et rapide : seule une note déjà « bien » monte. La vitesse ne rachète
        // aucune erreur, et la lenteur n'en est pas une.
        val fast = attempt.fastMillis
        if (rating == Rating.GOOD && fast != null && attempt.elapsedMillis in 0L..fast) {
            return Rating.EASY
        }
        return rating
    }

    /**
     * Durée sous laquelle une réponse juste et sans aide est « facile ».
     *
     * Chaque exercice demande un geste différent : un choix parmi quatre se fait d'un toucher,
     * un caractère se trace trait par trait, une phrase à trou se lit avant de se compléter. Le
     * seuil suit donc ce qu'il y a à produire — [size] : les traits à tracer, ou les caractères à
     * taper — et, pour un mot écrit, ses [parts], le nombre de cases, chacune close par un
     * « Continuer ». Les valeurs sont volontairement sévères : elles visent la réponse qui ne
     * demande aucune recherche, pas la réponse simplement sans faute.
     *
     * Quand la réponse se touche parmi des propositions ([choices] : le ton encore fragile, la
     * phrase pas encore maîtrisée), il n'y a plus rien à taper. Le ton se choisit alors d'un geste,
     * comme un sens ; la phrase se lit toujours en entier, puis un seul toucher la complète.
     *
     * Des [pairs] font relier plusieurs objets à leurs sens : chaque lien est une petite
     * reconnaissance, et [size] compte alors les liens.
     */
    fun fastMillis(
        skill: Skill,
        size: Int,
        parts: Int = 1,
        choices: Boolean = false,
        pairs: Boolean = false
    ): Long {
        val n = size.coerceAtLeast(1)
        return when (skill) {
            Skill.RECOGNITION -> if (pairs) PAIRS_PER_LINK * n else RECOGNITION_FAST
            Skill.TONE -> if (choices) RECOGNITION_FAST else TONE_BASE + TONE_PER_CHAR * n
            Skill.WRITING -> WRITING_BASE + PER_STROKE * n
            Skill.WORD_PRODUCTION ->
                WRITING_BASE + PER_STROKE * n + PER_EXTRA_BOX * (parts.coerceAtLeast(1) - 1)
            Skill.CLOZE -> CLOZE_BASE + CLOZE_PER_CHAR * (if (choices) 1 else n)
        }
    }

    private fun judge(attempt: Attempt): Rating {
        if (attempt.revealed) return Rating.AGAIN

        // Une vérification ratée porte sur le caractère entier, pas sur un trait : elle ne se
        // rapporte donc pas à un nombre de traits, et se juge en valeur absolue. Trois essais
        // manqués disent la même chose qu'un caractère non retrouvé, qu'il fasse deux traits
        // ou vingt. Un ton manqué compte pour la moitié d'un essai : voir [Attempt.toneSlips].
        val missed = attempt.failedChecks * MISS_WEIGHT + attempt.toneSlips * TONE_SLIP_WEIGHT
        if (missed >= FAILED_CHECKS_FOR_AGAIN * MISS_WEIGHT) return Rating.AGAIN
        if (missed > 0) return Rating.HARD
        if (attempt.hintsUsed > 0 || attempt.wrongStrokes > 0) {
            // Un caractère de vingt traits tolère plus d'hésitations qu'un caractère de deux :
            // on raisonne en proportion, pas en valeur absolue.
            val errorRate = (attempt.wrongStrokes + attempt.hintsUsed).toFloat() /
                attempt.strokeCount.coerceAtLeast(1)
            return if (errorRate > ERROR_RATE_FOR_AGAIN) Rating.AGAIN else Rating.HARD
        }
        return Rating.GOOD
    }
}
