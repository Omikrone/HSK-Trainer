package fr.hanzicoach.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GoalPlannerTest {

    private fun workload(
        chars: Int = 246,
        words: Int = 153,
        claims: Int = 0,
        strokes: Int = 7,
        wordChars: Int = 2,
        toDiscoverChars: Int = chars,
        toDiscoverWords: Int = words,
        // Par défaut tout se trace : c'est le HSK 3 et au-delà, et c'était la seule façon de
        // compter tant que l'application ignorait la liste 认读.
        toDiscoverRead: Int = 0
    ) = GoalWorkload(
        chars, words, toDiscoverChars - toDiscoverRead, toDiscoverRead, toDiscoverWords,
        claims, strokes, wordChars
    )

    @Test
    fun `what is already started is not billed as a discovery`() {
        // Deux cents caractères déclarés « je sais l'écrire » au triage ne sont pas validés, mais
        // ils ne seront jamais proposés en découverte : leur facturer le prix d'un caractère neuf
        // réclamait une séance sans commune mesure avec le travail réel.
        val fresh = workload(chars = 246, words = 153)
        val declared = workload(chars = 246, words = 153, toDiscoverChars = 46, toDiscoverWords = 153)
        assertTrue(
            GoalPlanner.recommendedMinutes(declared, 60) < GoalPlanner.recommendedMinutes(fresh, 60)
        )
    }

    @Test
    fun `the demanded pace counts introductions, not validations`() {
        val outlook = GoalPlanner.outlook(
            workload = workload(chars = 200, words = 0, toDiscoverChars = 60, toDiscoverWords = 0),
            goalLevel = 1,
            goalEpochDay = 20_060,
            today = 20_000,
            sessionMinutes = 15,
            intensity = Intensity.NORMAL,
            pace = 5
        )
        // 60 à introduire en 60 jours : un par jour, et non les 200 encore à valider.
        assertEquals(1, outlook.requiredCharPace)
        assertTrue(outlook.onTrack)
        assertFalse(outlook.done)
    }

    @Test
    fun `a nearer date demands a longer session`() {
        val load = workload()
        val far = GoalPlanner.recommendedMinutes(load, daysLeft = 180)
        val near = GoalPlanner.recommendedMinutes(load, daysLeft = 60)
        assertTrue("$near devrait dépasser $far", near > far)
    }

    @Test
    fun `a goal already reached asks for the shortest session, never zero`() {
        // Il reste des révisions à faire : une séance de zéro minute ne se règle pas, et la
        // borne basse du curseur est la seule réponse honnête.
        val done = workload(chars = 0, words = 0)
        assertEquals(GoalPlanner.MIN_MINUTES, GoalPlanner.recommendedMinutes(done, daysLeft = 30))
    }

    @Test
    fun `pending triage declarations impose their own session length`() {
        // Deux cents déclarations à confirmer en trois semaines coûtent une carte chacune. Ne
        // regarder que la découverte proposait une séance qui ne les absorbait jamais, et la
        // file de vérification grandissait d'un jour sur l'autre.
        val onlyClaims = workload(chars = 0, words = 0, claims = 200)
        val minutes = GoalPlanner.recommendedMinutes(onlyClaims, daysLeft = 21)
        assertTrue("$minutes devrait dépasser le minimum", minutes > GoalPlanner.MIN_MINUTES)
    }

    @Test
    fun `a deadline already past does not divide by zero`() {
        val minutes = GoalPlanner.recommendedMinutes(workload(), daysLeft = 0)
        assertEquals(GoalPlanner.MAX_MINUTES, minutes)
    }

    @Test
    fun `the recommendation stays inside the slider`() {
        val huge = workload(chars = 1940, words = 3000)
        val minutes = GoalPlanner.recommendedMinutes(huge, daysLeft = 7)
        assertTrue(minutes in GoalPlanner.MIN_MINUTES..GoalPlanner.MAX_MINUTES)
        assertEquals(0, minutes % 5)
    }

    @Test
    fun `daysNeeded agrees with recommendedMinutes`() {
        // Les deux fonctions inversent le même calcul : une date posée exactement au premier jour
        // tenable doit redemander une séance au maximum, et pas une de plus.
        val load = workload()
        val days = GoalPlanner.daysNeeded(load, GoalPlanner.MAX_MINUTES * 60)
        assertEquals(GoalPlanner.MAX_MINUTES, GoalPlanner.recommendedMinutes(load, days))
        assertTrue(GoalPlanner.recommendedMinutes(load, days + 30) < GoalPlanner.MAX_MINUTES)
    }

    @Test
    fun `daysNeeded is bounded when the budget is derisory`() {
        val days = GoalPlanner.daysNeeded(workload(), budgetSeconds = 0)
        assertTrue(days > 0)
    }

    @Test
    fun `an outlook behind schedule projects a later date`() {
        val outlook = GoalPlanner.outlook(
            workload = workload(chars = 200, words = 100),
            goalLevel = 1,
            goalEpochDay = 20_060,
            today = 20_000,
            sessionMinutes = 15,
            intensity = Intensity.NORMAL,
            pace = 2
        )
        assertEquals(60, outlook.daysLeft)
        // 200 caractères en 60 jours, c'est plus de trois par jour ; le rythme mesuré en tient deux.
        assertTrue(outlook.requiredCharPace > outlook.actualCharPace)
        assertFalse(outlook.onTrack)
        assertEquals(20_100, outlook.projectedEpochDay)
        assertEquals(40, outlook.lateDays)
    }

    @Test
    fun `an outlook ahead of schedule is on track`() {
        val outlook = GoalPlanner.outlook(
            workload = workload(chars = 30, words = 10),
            goalLevel = 1,
            goalEpochDay = 20_100,
            today = 20_000,
            sessionMinutes = 15,
            intensity = Intensity.NORMAL,
            pace = 5
        )
        assertTrue(outlook.onTrack)
        assertEquals(0, outlook.lateDays)
    }

    @Test
    fun `intensity is only suggested when its ceiling is the brake`() {
        // Quinze caractères par jour dépassent le plafond de « prudent » (huit) : allonger la
        // séance n'y changerait rien, c'est l'intensité qu'il faut monter.
        val cramped = GoalPlanner.outlook(
            workload = workload(chars = 150, words = 50),
            goalLevel = 1,
            goalEpochDay = 20_010,
            today = 20_000,
            sessionMinutes = 15,
            intensity = Intensity.PRUDENT,
            pace = 5
        )
        assertNotNull(cramped.suggestedIntensity)
        assertTrue(cramped.requiredCharPace > Intensity.PRUDENT.maxPace)

        val roomy = GoalPlanner.outlook(
            workload = workload(chars = 60, words = 20),
            goalLevel = 1,
            goalEpochDay = 20_100,
            today = 20_000,
            sessionMinutes = 15,
            intensity = Intensity.NORMAL,
            pace = 3
        )
        assertNull(roomy.suggestedIntensity)
    }

    @Test
    fun `an impossible date is reported as unreachable`() {
        val outlook = GoalPlanner.outlook(
            workload = workload(chars = 1940, words = 3000),
            goalLevel = 6,
            goalEpochDay = 20_005,
            today = 20_000,
            sessionMinutes = 15,
            intensity = Intensity.SOUTENU,
            pace = 5
        )
        assertFalse(outlook.reachable)
    }

    @Test
    fun `a finished goal is done and never late`() {
        val outlook = GoalPlanner.outlook(
            workload = workload(chars = 0, words = 0),
            goalLevel = 1,
            goalEpochDay = 20_050,
            today = 20_000,
            sessionMinutes = 15,
            intensity = Intensity.NORMAL,
            pace = 4
        )
        assertTrue(outlook.done)
        assertTrue(outlook.onTrack)
    }
}
