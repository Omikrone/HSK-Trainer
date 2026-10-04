package fr.hanzicoach.ui.characters

import fr.hanzicoach.data.progress.MasteryRow
import fr.hanzicoach.domain.Skill
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * La couleur d'une case de la grille.
 *
 * Ces cas viennent d'une observation réelle : une dizaine de caractères affichés « Maîtrisé » le
 * soir d'une séance, dont une partie repassée en « Solide » le lendemain **sans qu'aucune carte
 * n'ait été jouée entre-temps**. La stabilité FSRS ne diminuant jamais toute seule, la couleur ne
 * pouvait avoir bougé que parce que la compétence de référence, elle, avait changé : l'objectif
 * était passé du HSK 1 au HSK 2, et 来, 大, 年… y deviennent des caractères à tracer.
 *
 * Ce que ces tests fixent, c'est que ce basculement est bien une conséquence de l'objectif, et
 * rien d'autre — de quoi distinguer, la prochaine fois, un affichage qui rattrape un réglage
 * d'un oubli réellement constaté.
 */
class MasteryTest {

    private fun row(skill: Skill, stability: Double, lapses: Int = 0, lastMissed: Boolean = false) =
        MasteryRow("char-6765", skill.name, stability, lapses, 0L, lastMissed)

    /** 来 : su de vue depuis trois semaines, tracé depuis une seule. */
    private val row来 = listOf(
        row(Skill.RECOGNITION, 23.0),
        row(Skill.WRITING, 8.3),
        row(Skill.TONE, 8.4)
    )

    @Test
    fun `un caractere seulement a lire est maitrise des que sa reconnaissance tient`() {
        val demand = mapOf("char-6765" to Skill.RECOGNITION)
        assertEquals(Mastery.MASTERED, row来.toMastery(demand)["char-6765"])
    }

    /**
     * Le même caractère, le même jour, avec le même savoir : viser le HSK 2 le fait redescendre,
     * parce que le programme en demande désormais le tracé, et que le tracé, lui, n'a qu'une
     * semaine. Ce n'est pas un oubli — c'est une exigence qui monte.
     */
    @Test
    fun `viser plus haut fait redescendre un caractere que le programme fait desormais tracer`() {
        val demand = mapOf("char-6765" to Skill.WRITING)
        assertEquals(Mastery.SOLID, row来.toMastery(demand)["char-6765"])
    }

    /** Savoir tracer vaut savoir lire : le tracé satisfait à lui seul une exigence de lecture. */
    @Test
    fun `l ecriture satisfait une exigence de lecture`() {
        val rows = listOf(row(Skill.WRITING, 30.0), row(Skill.RECOGNITION, 2.0))
        val demand = mapOf("char-6765" to Skill.RECOGNITION)
        assertEquals(Mastery.MASTERED, rows.toMastery(demand)["char-6765"])
    }

    /**
     * Exigé à l'écrit, jamais tracé : le reconnaître depuis un mois ne le fait pas maîtriser. Jugé
     * sur sa reconnaissance, il passait vert sans même être validé, et la barre du niveau annonçait
     * plus de maîtrisés que de validés.
     */
    @Test
    fun `un caractere a tracer jamais trace reste en cours`() {
        val rows = listOf(row(Skill.RECOGNITION, 30.0), row(Skill.TONE, 25.0))
        val demand = mapOf("char-6765" to Skill.WRITING)
        assertEquals(Mastery.LEARNING, rows.toMastery(demand)["char-6765"])
    }

    /**
     * Une difficulté en cours passe devant tout le reste, si solide soit-il : savoir lire 来 sans
     * pouvoir en dire le ton, c'est une case qui a quelque chose à signaler.
     */
    @Test
    fun `les rechutes passent avant la stabilite`() {
        val rows = listOf(row(Skill.RECOGNITION, 40.0), row(Skill.TONE, 1.0, lapses = 2, lastMissed = true))
        val demand = mapOf("char-6765" to Skill.RECOGNITION)
        assertEquals(Mastery.STRUGGLING, rows.toMastery(demand)["char-6765"])
    }

    /**
     * Le rouge n'est pas une condamnation : il s'efface dès que le caractère est repris.
     *
     * Le compteur d'oublis de FSRS ne redescend jamais. La case ne regardant que lui, un caractère
     * oublié deux fois en début d'apprentissage restait « en difficulté » pour toujours — y compris
     * une fois revenu à trois semaines de stabilité, donc maîtrisé au sens de tout le reste de
     * l'application.
     *
     * Le corriger par un seuil de stabilité — une semaine — ne suffisait pas : la plage du rouge
     * recouvrait alors exactement celle de l'orange, et il fallait trois ou quatre révisions justes
     * étalées sur une dizaine de jours pour en sortir. Réussir la carte ne changeait donc toujours
     * rien de visible, ce qui est le reproche qu'on faisait au rouge à vie.
     */
    @Test
    fun `un caractere repris quitte le rouge`() {
        val demand = mapOf("char-6765" to Skill.RECOGNITION)
        // Deux oublis anciens, mais la reconnaissance tient depuis un mois.
        val recovered = listOf(row(Skill.RECOGNITION, 30.0, lapses = 2), row(Skill.TONE, 12.0, lapses = 2))
        assertEquals(Mastery.MASTERED, recovered.toMastery(demand)["char-6765"])
        // Manqué au dernier passage, après deux oublis : c'est une difficulté, et elle est actuelle.
        val missed = listOf(row(Skill.RECOGNITION, .4, lapses = 2, lastMissed = true))
        assertEquals(Mastery.STRUGGLING, missed.toMastery(demand)["char-6765"])
        // La reprise suivante est juste : la case redevient ce qu'elle est — un apprentissage en
        // cours —, sans attendre la semaine de stabilité qui la ferait passer au vert.
        val retaken = listOf(row(Skill.RECOGNITION, 1.5, lapses = 2))
        assertEquals(Mastery.LEARNING, retaken.toMastery(demand)["char-6765"])
    }

    /**
     * Un seul oubli n'est pas une difficulté, c'est l'apprentissage : sans quoi toute nouveauté
     * ratée une fois passerait au rouge le soir même de sa découverte.
     */
    @Test
    fun `un seul oubli ne peint pas la case en rouge`() {
        val demand = mapOf("char-6765" to Skill.RECOGNITION)
        val once = listOf(row(Skill.RECOGNITION, .3, lapses = 1, lastMissed = true))
        assertEquals(Mastery.LEARNING, once.toMastery(demand)["char-6765"])
    }

    /** Sans état du tout, la case est vierge — et non « en cours ». */
    @Test
    fun `aucun etat laisse la case non vue`() {
        assertEquals(emptyMap<String, Mastery>(), emptyList<MasteryRow>().toMastery(emptyMap()))
    }
}
