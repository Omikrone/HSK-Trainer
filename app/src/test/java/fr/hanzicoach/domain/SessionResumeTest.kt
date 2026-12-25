package fr.hanzicoach.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.random.Random

/**
 * Quitter la séance en plein travail et y revenir doit rendre la carte qu'on avait sous les yeux.
 *
 * Le symptôme, constaté à l'usage : on commence à tracer un caractère, on quitte, on revient, et
 * ce n'est plus la même carte. Deux corrections l'ont déjà visé sans l'atteindre — l'ordre des
 * files de découverte, puis l'horizon des échéances —, parce que la cause n'était dans aucun des
 * deux : c'était le **rattrapage**. Une carte ratée revient quelques cartes plus loin, et cette
 * carte-là n'existait qu'en mémoire ; l'objet manqué étant déjà répondu pour la journée, la séance
 * recomposée ne le reproposait pas, et la file s'arrêtait une carte plus tôt qu'annoncé.
 *
 * Ces tests rejouent la séance carte par carte, en faisant bouger les états FSRS comme le dépôt le
 * fait, et tentent la reprise à **chaque** carte. C'est la seule façon d'attraper ce défaut : les
 * tests de reprise qui posaient un `playedToday` sans jouer la séance ne pouvaient pas produire de
 * rattrapage, et passaient donc tous.
 */
class SessionResumeTest {

    private val now: Instant = Instant.parse("2027-03-01T08:00:00Z")
    private val endOfDay: Instant = Instant.parse("2027-03-01T23:59:59Z")
    private val planner = DailySessionPlanner()
    private val scheduler = FsrsScheduler()

    /**
     * Une journée rejouée d'un bout à l'autre, avec une reprise tentée avant chaque carte.
     *
     * @param fail décide si la réponse est fausse, au rang donné parmi les cartes qui peuvent
     *   l'être : une découverte ne se rate pas, on la regarde et on la repasse.
     * @return le nombre de cartes jouées, de quoi vérifier que la journée n'était pas vide.
     */
    private fun playDay(seed: Int, fail: (Int) -> Boolean): Int {
        val rng = Random(seed)
        val budget = listOf(10, 15, 20, 30, 45).random(rng) * 60
        val newCharsPerDay = listOf(3, 5, 8).random(rng)
        val newWordsPerDay = listOf(0, 2, 5).random(rng)
        val newSentencesPerDay = listOf(0, 2).random(rng)

        val base = mutableListOf<LearningState>()
        for (index in 1..rng.nextInt(0, 60)) {
            val due = now.minus(rng.nextLong(1, 72), ChronoUnit.HOURS)
            // Un caractère porte souvent plusieurs compétences échues ensemble : le triage les
            // sème à la même échéance, et la prononciation s'ouvre à celle de la compétence qui
            // l'a débloquée. Un seul état par objet, comme ce générateur en tirait jusqu'ici, ne
            // pouvait pas produire le doublon — ni la carte qui disparaissait avec lui.
            val skills = listOf(Skill.WRITING, Skill.RECOGNITION, Skill.TONE).shuffled(rng)
                .take(rng.nextInt(1, 4))
            for (skill in skills) base += LearningState(
                itemId = "char-$index",
                skill = skill,
                itemType = ItemType.CHARACTER, level = 1,
                stabilityDays = rng.nextDouble(.1, 20.0), difficulty = rng.nextDouble(1.0, 10.0),
                dueAt = if (rng.nextBoolean()) due else now.minus(rng.nextLong(1, 72), ChronoUnit.HOURS),
                lastReviewAt = now.minus(rng.nextLong(1, 30), ChronoUnit.DAYS),
                lapses = rng.nextInt(0, 6)
            )
        }
        for (index in 1..rng.nextInt(0, 20)) base += LearningState(
            itemId = "vocab-$index", skill = Skill.WORD_PRODUCTION, itemType = ItemType.WORD, level = 1,
            stabilityDays = rng.nextDouble(.1, 20.0), difficulty = rng.nextDouble(1.0, 10.0),
            dueAt = now.minus(rng.nextLong(1, 72), ChronoUnit.HOURS),
            lastReviewAt = now.minus(rng.nextLong(1, 30), ChronoUnit.DAYS),
            lapses = rng.nextInt(0, 6)
        )
        for (index in 1..rng.nextInt(0, 10)) base += LearningState(
            itemId = "sent-$index", skill = Skill.CLOZE, itemType = ItemType.SENTENCE, level = 1,
            stabilityDays = rng.nextDouble(.1, 20.0),
            dueAt = now.minus(rng.nextLong(1, 72), ChronoUnit.HOURS),
            lastReviewAt = now.minus(rng.nextLong(1, 30), ChronoUnit.DAYS)
        )
        val claims = (1..rng.nextInt(0, 12)).map {
            ClaimedCharacter(
                CharacterRef("char-c$it", 1, 1, it, 9), Claim.RECOGNISED,
                now.minus(rng.nextLong(1, 48), ChronoUnit.HOURS)
            )
        }
        val newCharacters = (1..10).map {
            CharacterRef("char-n$it", 1, if (rng.nextBoolean()) 1 else null, it, rng.nextInt(3, 16))
        }
        val newWords = (1..10).map { WordRef("vocab-n$it", 1, rng.nextInt(1, 4), rng.nextBoolean()) }
        val newSentences = (1..10).map { SentenceRef("sent-n$it", 1) }
        // La taille que le catalogue rendrait : c'est elle qui tarife une carte qui enseigne, à la
        // composition comme à la reprise, et les deux doivent tomber sur le même prix.
        val sizes = base.filter { it.itemType == ItemType.CHARACTER }.associate { it.itemId to rng.nextInt(3, 16) } +
            base.filter { it.itemType == ItemType.WORD }.associate { it.itemId to rng.nextInt(1, 4) } +
            newCharacters.associate { it.id to it.strokeCount } +
            newWords.associate { it.id to it.charCount }

        val states = base.associateBy { it.itemId to it.skill }.toMutableMap()
        val playedToday = mutableListOf<PlayedCard>()
        val answered = mutableSetOf<String>()

        fun compose(): List<Card> = planner.plan(
            PlannerInput(
                now = now, dayEnd = endOfDay, budgetSeconds = budget,
                newCharsPerDay = newCharsPerDay, newWordsPerDay = newWordsPerDay,
                newSentencesPerDay = newSentencesPerDay,
                targetLevel = 3, goalLevel = LevelProgression.LAST_LEVEL,
                states = states.values.toList(),
                unverifiedClaims = claims.filterNot { it.ref.id in answered },
                neverSeen = newCharacters.filterNot { it.id in answered },
                neverSeenWords = newWords.filterNot { it.id in answered },
                neverSeenSentences = newSentences.filterNot { it.id in answered },
                introducedToday = playedToday.count { it.phase == Phase.DISCOVERY && it.itemType == ItemType.CHARACTER },
                introducedWordsToday = playedToday.count { it.phase == Phase.DISCOVERY && it.itemType == ItemType.WORD },
                introducedSentencesToday = playedToday.count { it.phase == Phase.DISCOVERY && it.itemType == ItemType.SENTENCE },
                playedToday = playedToday.toList(),
                teachingSizes = sizes
            )
        ).cards

        var queue = compose()
        // Un objet ne se présente qu'une fois par séance : une seconde compétence du même
        // caractère, c'est le même caractère deux fois. Seuls le rattrapage et le « Retrouver »
        // d'une nouveauté y reviennent, et c'est précisément leur rôle.
        val firstPass = queue.filterNot { it.phase == Phase.RECOVERY || it.phase == Phase.RECALL }
        assertEquals(
            "graine $seed : un objet présenté deux fois",
            firstPass.map { it.itemId }.distinct(),
            firstPass.map { it.itemId }
        )
        var index = 0
        var failable = 0
        while (index < queue.size) {
            val card = queue[index]
            // On quitte ici, la carte à l'écran et rien d'enregistré pour elle. Au retour, c'est
            // elle qu'on doit retrouver, et à la même place.
            assertEquals(
                "graine $seed, rang $index : la carte sous les yeux en quittant",
                card,
                compose().firstOrNull()
            )
            // Comme le journal : la découverte d'un caractère ou d'un mot n'est pas notée, elle
            // laisse un état provisoire ; c'est son « Retrouver » qui donne la première note.
            val discovers = card.phase == Phase.DISCOVERY && card.itemType != ItemType.SENTENCE
            val rating = if (!discovers && fail(failable++)) Rating.AGAIN else Rating.GOOD
            val key = card.itemId to card.skill
            states[key] = if (discovers) {
                states[key] ?: LearningState(card.itemId, card.skill, card.itemType, 1, dueAt = now)
            } else {
                scheduler.review(
                    states[key] ?: LearningState(card.itemId, card.skill, card.itemType, 1), rating, now
                )
            }
            playedToday += PlayedCard(
                card.itemId, card.itemType, card.skill, card.phase,
                sizes[card.itemId] ?: 1, failed = rating == Rating.AGAIN
            )
            answered += card.itemId
            if (rating == Rating.AGAIN) queue = planner.requeueFailed(SessionPlan(queue), card, index).cards
            index++
        }
        // Chaque nouveauté découverte s'est fait retrouver plus loin dans la journée.
        playedToday.withIndex()
            .filter { (_, played) -> played.phase == Phase.DISCOVERY && played.itemType != ItemType.SENTENCE }
            .forEach { (at, played) ->
                assertTrue(
                    "graine $seed : ${played.itemId} découvert sans être retrouvé",
                    playedToday.drop(at + 1).any {
                        it.itemId == played.itemId && it.skill == played.skill && it.phase == Phase.RECALL
                    }
                )
            }
        return index
    }

    /**
     * Le cas nu : la carte ratée est la première qui pouvait l'être, on la quitte au moment même où
     * le rattrapage devrait l'attendre. C'est exactement ce que décrit l'utilisateur.
     */
    @Test
    fun `a failed card is still waiting after leaving the session`() {
        val played = playDay(seed = 1) { it == 0 }
        assertTrue("journée trop courte pour le test : $played", played > 4)
    }

    /** Et sur des journées entières tirées au hasard, avec des échecs à n'importe quel rang. */
    @Test
    fun `every interruption of a random day hands back the same card`() {
        for (seed in 1..200) {
            playDay(seed) { Random(seed * 7919 + it).nextInt(5) == 0 }
        }
    }

    /** Une journée sans faute n'a rien à rattraper, et ne doit rien inventer. */
    @Test
    fun `a flawless day owes no recovery`() {
        for (seed in 1..50) playDay(seed) { false }
    }
}
