package fr.hanzicoach.domain

import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * Les trois parties du HSK blanc, dans l'ordre où elles sont posées.
 *
 * Ce sont les trois exercices de compréhension écrite que le catalogue permet de fabriquer
 * honnêtement. La partie 听力 du vrai examen — la moitié de la note — n'y est pas : l'application
 * est hors ligne et ne porte aucun enregistrement. Une voix de synthèse aurait pu en tenir lieu,
 * mais elle ne ressemble pas aux enregistrements du HSK, elle n'est pas installée sur tous les
 * appareils, et un examen blanc qui n'entraîne pas à ce qu'on entendra le jour dit vaut moins que
 * pas d'examen blanc du tout. Le score est donc sur cent et non deux cents, et l'écran de
 * résultat dit ce qu'il ne mesure pas.
 */
enum class ExamPart(val label: String, val chinese: String, val instruction: String) {
    TRUE_FALSE(
        "Vrai ou faux", "判断对错",
        "La traduction proposée correspond-elle à la phrase chinoise ?"
    ),
    CLOZE_BANK(
        "Mot manquant", "选词填空",
        "Choisissez le mot qui complète la phrase."
    ),
    TRANSLATION(
        "Compréhension", "句子理解",
        "Choisissez la traduction de la phrase."
    )
}

/** Une phrase du catalogue, avec de quoi en tirer une question. */
data class ExamSentence(
    val id: String,
    val hanzi: String,
    val french: String,
    val blankStart: Int,
    val blankLength: Int,
    /** La forme chinoise du mot masqué : c'est la bonne réponse de la banque de mots. */
    val blankWord: String,
    /** Les objets du catalogue que la phrase emploie, qui servent à écarter les faux leurres. */
    val items: Set<String>
)

/** Un mot du catalogue candidat au rôle de leurre dans une banque. */
data class ExamWord(val id: String, val hanzi: String)

data class ExamQuestion(
    val part: ExamPart,
    val prompt: String,
    val options: List<String>,
    val answerIndex: Int,
    val sourceId: String
) {
    fun isCorrect(answer: Int?) = answer == answerIndex
}

data class ExamPaper(val level: Int, val questions: List<ExamQuestion>) {
    val isEmpty: Boolean get() = questions.isEmpty()

    /** Corrige la copie : [answers] est indexé comme [questions], `null` valant « sans réponse ». */
    fun mark(answers: List<Int?>): ExamOutcome {
        val byPart = ExamPart.entries.associateWith { part ->
            questions.withIndex().count { (index, question) ->
                question.part == part && question.isCorrect(answers.getOrNull(index))
            }
        }
        val totals = ExamPart.entries.associateWith { part -> questions.count { it.part == part } }
        return ExamOutcome(level, byPart.values.sum(), questions.size, byPart, totals)
    }

    companion object {
        /** Questions par partie. Trente au total, contre vingt au 阅读 officiel. */
        const val QUESTIONS_PER_PART = 10

        /**
         * Vingt minutes.
         *
         * Le 阅读 officiel en donne dix-sept pour vingt questions ; on en pose trente, mais sans
         * la fatigue des vingt questions d'écoute qui les précèdent au vrai examen. Le rapport
         * temps/question reste un peu plus large, ce qui est le bon sens pour un blanc : on
         * cherche à mesurer ce qui est su, pas à ajouter une difficulté que l'examen n'a pas.
         */
        const val DURATION_SECONDS = 20 * 60

        /** La barre de réussite, proportionnelle au 120 sur 200 de l'examen officiel. */
        const val PASS_MARK = 60
    }
}

data class ExamOutcome(
    val level: Int,
    val correct: Int,
    val total: Int,
    val byPart: Map<ExamPart, Int>,
    val totalByPart: Map<ExamPart, Int>
) {
    val score: Int get() = if (total <= 0) 0 else (100.0 * correct / total).roundToInt()
    val passed: Boolean get() = score >= ExamPaper.PASS_MARK
}

/**
 * Fabrique une copie depuis le catalogue.
 *
 * **Le piège des leurres.** Une mauvaise réponse doit être fausse, et cela ne va pas de soi.
 * Apparier la phrase A à la traduction de la phrase B ne produit une réponse fausse que si les
 * deux phrases disent bien autre chose : au niveau 1, où le corpus contient des centaines de
 * salutations et de présentations, deux phrases tirées au hasard sont quasi synonymes assez
 * souvent pour que la question devienne injuste — l'utilisateur répond « vrai » et on lui compte
 * une faute. La table des objets employés donne le critère : **on n'accepte un leurre que si son
 * ensemble d'objets est disjoint de celui de l'original**. Deux phrases sans un seul mot commun
 * ne se traduisent pas l'une l'autre.
 *
 * Pour la banque de mots, il n'existe pas de garantie équivalente : un leurre de même longueur
 * tiré du même niveau reste parfois grammaticalement acceptable dans le trou. C'est une limite
 * assumée — le vrai examen l'évite à la main, question par question, ce qu'aucune règle ne peut
 * faire ici. On s'en approche en excluant les mots déjà présents dans la phrase, qui eux se
 * repèrent d'un coup d'œil et rendraient la question triviale.
 *
 * [random] est un paramètre et non `Random.Default` : c'est ce qui rend la disjonction des
 * leurres vérifiable à graine fixe.
 */
object ExamComposer {

    /** Ce qui remplace le mot masqué dans l'énoncé d'une phrase à trou. */
    const val BLANK = "＿＿＿"

    fun compose(
        level: Int,
        sentences: List<ExamSentence>,
        words: List<ExamWord>,
        random: Random = Random.Default
    ): ExamPaper {
        val pool = sentences.shuffled(random)
        val used = mutableSetOf<String>()
        val questions = mutableListOf<ExamQuestion>()

        questions += trueFalse(pool, used, random)
        questions += clozeBank(pool, words, used, random)
        questions += translation(pool, used, random)

        return ExamPaper(level, questions)
    }

    private fun trueFalse(
        pool: List<ExamSentence>,
        used: MutableSet<String>,
        random: Random
    ): List<ExamQuestion> {
        val questions = mutableListOf<ExamQuestion>()
        for (sentence in pool) {
            if (questions.size == ExamPaper.QUESTIONS_PER_PART) break
            if (sentence.id in used) continue
            // Une question sur deux environ est vraie : un blanc dont toutes les réponses vont
            // dans le même sens s'apprend en trois questions et ne mesure plus rien.
            val truthful = random.nextBoolean()
            val shown =
                if (truthful) sentence.french
                else foreignTo(sentence, pool, used, random)?.french ?: continue
            used += sentence.id
            questions += ExamQuestion(
                part = ExamPart.TRUE_FALSE,
                prompt = "${sentence.hanzi}\n\n« $shown »",
                options = listOf("对 — vrai", "错 — faux"),
                answerIndex = if (truthful) 0 else 1,
                sourceId = sentence.id
            )
        }
        return questions
    }

    private fun clozeBank(
        pool: List<ExamSentence>,
        words: List<ExamWord>,
        used: MutableSet<String>,
        random: Random
    ): List<ExamQuestion> {
        val questions = mutableListOf<ExamQuestion>()
        for (sentence in pool) {
            if (questions.size == ExamPaper.QUESTIONS_PER_PART) break
            if (sentence.id in used) continue
            if (sentence.blankWord.isEmpty()) continue
            if (sentence.blankStart < 0 || sentence.blankStart + sentence.blankLength > sentence.hanzi.length) continue

            val decoys = words.asSequence()
                .filter { it.hanzi != sentence.blankWord }
                .filter { it.hanzi.length == sentence.blankWord.length }
                .filterNot { sentence.hanzi.contains(it.hanzi) }
                .map { it.hanzi }
                .distinct()
                .shuffled(random)
                .take(OPTIONS - 1)
                .toList()
            if (decoys.size < OPTIONS - 1) continue

            val options = (decoys + sentence.blankWord).shuffled(random)
            used += sentence.id
            questions += ExamQuestion(
                part = ExamPart.CLOZE_BANK,
                prompt = sentence.hanzi.replaceRange(
                    sentence.blankStart,
                    sentence.blankStart + sentence.blankLength,
                    BLANK
                ),
                options = options,
                answerIndex = options.indexOf(sentence.blankWord),
                sourceId = sentence.id
            )
        }
        return questions
    }

    private fun translation(
        pool: List<ExamSentence>,
        used: MutableSet<String>,
        random: Random
    ): List<ExamQuestion> {
        val questions = mutableListOf<ExamQuestion>()
        for (sentence in pool) {
            if (questions.size == ExamPaper.QUESTIONS_PER_PART) break
            if (sentence.id in used) continue

            val decoys = pool.asSequence()
                .filter { it.id != sentence.id }
                .filter { it.items.isNotEmpty() && sentence.items.isNotEmpty() }
                .filter { (it.items intersect sentence.items).isEmpty() }
                .map { it.french }
                // Deux phrases sans objet commun peuvent se traduire pareil — « Merci. », « Allons-y ! »
                // sont fréquents —, et la bonne réponse apparaissait alors deux fois, la seconde
                // comptée fausse.
                .filter { it != sentence.french }
                .distinct()
                .take(DECOY_LOOKUP)
                .toList()
                .shuffled(random)
                .take(OPTIONS - 1)
            if (decoys.size < OPTIONS - 1) continue

            val options = (decoys + sentence.french).shuffled(random)
            used += sentence.id
            questions += ExamQuestion(
                part = ExamPart.TRANSLATION,
                prompt = sentence.hanzi,
                options = options,
                answerIndex = options.indexOf(sentence.french),
                sourceId = sentence.id
            )
        }
        return questions
    }

    /**
     * Une phrase qui ne dit rien de ce que dit [sentence] : aucun objet en commun.
     *
     * Une phrase sans objet enregistré ne peut rien garantir et n'est donc jamais retenue —
     * l'absence d'intersection y serait vraie par accident, et c'est exactement le cas où le
     * leurre risque d'être une traduction correcte.
     */
    private fun foreignTo(
        sentence: ExamSentence,
        pool: List<ExamSentence>,
        used: Set<String>,
        random: Random
    ): ExamSentence? = pool.asSequence()
        .filter { it.id != sentence.id && it.id !in used }
        .filter { it.items.isNotEmpty() && sentence.items.isNotEmpty() }
        .filter { (it.items intersect sentence.items).isEmpty() }
        // Même traduction, même affirmation : la question attendait « faux » en montrant la vraie.
        .filter { it.french != sentence.french }
        .take(DECOY_LOOKUP)
        .toList()
        .randomOrNull(random)

    /** Quatre propositions, comme au 阅读 officiel et comme aux cartes de reconnaissance. */
    private const val OPTIONS = 4

    /**
     * Combien de candidats on examine avant de renoncer à un leurre.
     *
     * La borne existe pour le cas d'un corpus pauvre : sans elle, une phrase dont aucune autre
     * n'est disjointe faisait parcourir les quinze mille phrases du corpus à chaque question.
     */
    private const val DECOY_LOOKUP = 40
}
