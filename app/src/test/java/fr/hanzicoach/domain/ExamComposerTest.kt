package fr.hanzicoach.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ExamComposerTest {

    /** Une phrase synthétique : « 我 » + le mot masqué + « 吗 », donc un trou en position 1. */
    private fun sentence(index: Int, items: Set<String> = setOf("item-$index")): ExamSentence {
        val word = "${'一' + index}${'宀' + index}"
        return ExamSentence(
            id = "s-$index",
            hanzi = "我${word}吗",
            french = "traduction numéro $index",
            blankStart = 1,
            blankLength = 2,
            blankWord = word,
            items = items
        )
    }

    private fun pool(size: Int) = (0 until size).map { sentence(it) }

    /** Des mots de deux caractères qui n'apparaissent dans aucune phrase du vivier. */
    private fun words(size: Int) = (0 until size).map {
        ExamWord("w-$it", "${'退' + it}${'鄀' + it}")
    }

    @Test
    fun `a rich pool yields a full paper`() {
        val paper = ExamComposer.compose(1, pool(120), words(30), Random(7))
        assertEquals(ExamPaper.QUESTIONS_PER_PART * ExamPart.entries.size, paper.questions.size)
        ExamPart.entries.forEach { part ->
            assertEquals(
                "partie $part",
                ExamPaper.QUESTIONS_PER_PART,
                paper.questions.count { it.part == part }
            )
        }
    }

    @Test
    fun `no sentence is used twice in the same paper`() {
        val paper = ExamComposer.compose(1, pool(120), words(30), Random(11))
        val sources = paper.questions.map { it.sourceId }
        assertEquals(sources.size, sources.distinct().size)
    }

    @Test
    fun `every question has exactly one correct answer among its options`() {
        val paper = ExamComposer.compose(1, pool(120), words(30), Random(13))
        paper.questions.forEach { question ->
            assertTrue(question.answerIndex in question.options.indices)
            assertEquals(
                "options distinctes pour ${question.sourceId}",
                question.options.size,
                question.options.distinct().size
            )
        }
    }

    @Test
    fun `a cloze question hides the word and offers it back among the options`() {
        val paper = ExamComposer.compose(1, pool(120), words(30), Random(17))
        val cloze = paper.questions.filter { it.part == ExamPart.CLOZE_BANK }
        assertTrue(cloze.isNotEmpty())
        cloze.forEach { question ->
            val source = pool(120).first { it.id == question.sourceId }
            assertTrue(question.prompt.contains(ExamComposer.BLANK))
            assertFalse("le mot masqué reste visible", question.prompt.contains(source.blankWord))
            assertEquals(source.blankWord, question.options[question.answerIndex])
        }
    }

    /**
     * Le point qui justifie toute la règle des leurres : deux phrases qui partagent un mot
     * peuvent parfaitement se traduire l'une l'autre, et une « mauvaise » réponse qui se trouve
     * être juste compte une faute à qui a raison.
     */
    @Test
    fun `a decoy never shares an item with the sentence it contradicts`() {
        val shared = setOf("bonjour")
        val custom = (0 until 80).map { index ->
            if (index < 2) sentence(index, shared) else sentence(index)
        }
        val byId = custom.associateBy { it.id }

        repeat(20) { seed ->
            val paper = ExamComposer.compose(1, custom, words(30), Random(seed))
            paper.questions.forEach { question ->
                val source = byId.getValue(question.sourceId)
                val siblings = custom.filter {
                    it.id != source.id && (it.items intersect source.items).isNotEmpty()
                }
                siblings.forEach { sibling ->
                    assertFalse(
                        "graine $seed : ${sibling.id} sert de leurre à ${source.id}",
                        question.options.contains(sibling.french) ||
                            question.prompt.contains(sibling.french)
                    )
                }
            }
        }
    }

    @Test
    fun `a true or false question shows the right translation when it is truthful`() {
        val paper = ExamComposer.compose(1, pool(120), words(30), Random(23))
        val byId = pool(120).associateBy { it.id }
        paper.questions.filter { it.part == ExamPart.TRUE_FALSE }.forEach { question ->
            val source = byId.getValue(question.sourceId)
            val truthful = question.answerIndex == 0
            assertEquals(truthful, question.prompt.contains(source.french))
        }
    }

    /**
     * Un vivier trop pauvre rend une copie courte, et surtout la rend : la boucle qui cherche un
     * leurre doit renoncer, pas tourner sur les quinze mille phrases du corpus à chaque question.
     */
    @Test
    fun `a poor pool yields a short paper rather than looping`() {
        val paper = ExamComposer.compose(1, pool(3), words(1), Random(29))
        assertTrue(paper.questions.size < ExamPaper.QUESTIONS_PER_PART * ExamPart.entries.size)
    }

    @Test
    fun `an empty pool yields an empty paper`() {
        val paper = ExamComposer.compose(1, emptyList(), emptyList(), Random(31))
        assertTrue(paper.isEmpty)
    }

    @Test
    fun `marking counts each part and passes at the official bar`() {
        val paper = ExamComposer.compose(1, pool(120), words(30), Random(37))
        val perfect = paper.questions.map { it.answerIndex }
        val outcome = paper.mark(perfect)
        assertEquals(paper.questions.size, outcome.correct)
        assertEquals(100, outcome.score)
        assertTrue(outcome.passed)

        // Une copie blanche ne vaut pas zéro par accident : `null` doit être compté comme faux,
        // et non tomber sur l'indice zéro qui est parfois la bonne réponse.
        val blank = paper.mark(List(paper.questions.size) { null })
        assertEquals(0, blank.correct)
        assertFalse(blank.passed)
    }

    @Test
    fun `the pass mark is the proportional image of the official one`() {
        val paper = ExamComposer.compose(1, pool(120), words(30), Random(41))
        val answers = paper.questions.mapIndexed { index, question ->
            if (index < 18) question.answerIndex else (question.answerIndex + 1) % question.options.size
        }
        val outcome = paper.mark(answers)
        assertEquals(18, outcome.correct)
        assertEquals(60, outcome.score)
        assertTrue(outcome.passed)
    }

    /** Tatoeba traduit souvent pareil des phrases sans rien en commun : « Merci. », « Allons-y ! ». */
    private fun sharedTranslations(): List<ExamSentence> = (0 until 40).map { i ->
        ExamSentence(
            id = "s$i", hanzi = "句$i", french = "traduction ${i % 8}",
            blankStart = 0, blankLength = 1, blankWord = "句", items = setOf("item-$i")
        )
    }

    @Test
    fun `the right translation is never offered twice`() {
        for (seed in 1..50) {
            val paper = ExamComposer.compose(1, sharedTranslations(), emptyList(), Random(seed))
            paper.questions.filter { it.part == ExamPart.TRANSLATION }
                .forEach { assertEquals(it.options.size, it.options.distinct().size) }
        }
    }

    @Test
    fun `a false statement never shows the sentence's own translation`() {
        val bySource = sharedTranslations().associateBy { it.id }
        for (seed in 1..50) {
            val paper = ExamComposer.compose(1, sharedTranslations(), emptyList(), Random(seed))
            paper.questions.filter { it.part == ExamPart.TRUE_FALSE && it.answerIndex == 1 }.forEach {
                assertFalse(it.prompt.endsWith("« ${bySource.getValue(it.sourceId).french} »"))
            }
        }
    }
}
