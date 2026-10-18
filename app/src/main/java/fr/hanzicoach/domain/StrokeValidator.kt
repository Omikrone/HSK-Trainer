package fr.hanzicoach.domain

import java.io.Serializable
import kotlin.math.max

/** Point en coordonnées normalisées : (0,0) en haut à gauche, (1,1) en bas à droite. */
data class Point(val x: Float, val y: Float)

/** Verdict rendu sur un trait, au moment où le doigt se lève. */
sealed interface StrokeVerdict : Serializable {
    /** Le trait attendu a été tracé correctement. */
    data object Accepted : StrokeVerdict

    /** Le tracé ressemble à un autre trait du caractère : l'ordre est faux. */
    data class WrongOrder(val matchedStrokeIndex: Int) : StrokeVerdict

    /** La forme est bonne mais parcourue à l'envers. */
    data object WrongDirection : StrokeVerdict

    /** Le tracé ne correspond à rien de reconnaissable à cet endroit. */
    data object TooFar : StrokeVerdict
}

/**
 * Valide un trait à la fois, contre la médiane attendue.
 *
 * C'est le validateur du tracé guidé, celui qui enseigne : chaque trait est jugé dès qu'il est
 * levé, ce qui permet de nommer l'erreur — mauvais sens, mauvais ordre — et de la corriger sur
 * le champ. Quand l'utilisateur écrit de mémoire, c'est [CharacterValidator] qui prend le
 * relais : on ne l'interrompt plus, on juge le caractère une fois écrit.
 *
 * Les tolérances sont proportionnelles à la longueur du trait attendu : un point isolé comme
 * celui de 主 se juge au pixel près, alors que le grand balayage de 一 supporte plusieurs pour
 * cent d'écart. Une tolérance absolue rendrait l'un impossible ou l'autre trop permissif — d'où
 * le plancher, sans lequel les traits les plus courts deviendraient intraçables.
 */
class StrokeValidator(
    /** Écart toléré aux extrémités, en fraction de la longueur du trait. */
    private val endpointFactor: Float = .34f,
    /** Écart moyen toléré le long du tracé, en fraction de la longueur du trait. */
    private val shapeFactor: Float = .22f,
    /** Plancher commun, en fraction du carré d'écriture. */
    private val floor: Float = .10f
) {

    /**
     * @param expected médianes de tous les traits du caractère, dans l'ordre officiel
     * @param index rang du trait attendu maintenant
     * @param drawn points échantillonnés du geste qui vient d'être levé
     */
    fun validate(expected: List<List<Point>>, index: Int, drawn: List<Point>): StrokeVerdict {
        val target = expected.getOrNull(index) ?: return StrokeVerdict.TooFar
        if (drawn.size < 2 || target.size < 2) return StrokeVerdict.TooFar

        if (matches(target, drawn)) return StrokeVerdict.Accepted

        // Un trait à l'envers est une erreur d'apprentissage à signaler comme telle : le sens du
        // geste fait partie de ce qu'on enseigne, au même titre que sa forme.
        if (matches(target, drawn.asReversed())) return StrokeVerdict.WrongDirection

        // Le tracé ressemble-t-il davantage à un autre trait du caractère ? Si oui, c'est une
        // erreur d'ordre — information bien plus utile qu'un « trop loin du modèle ».
        val closest = expected.indices
            .filter { it != index }
            .filter { matches(expected[it], drawn) || matches(expected[it], drawn.asReversed()) }
            .minByOrNull { shapeDistance(expected[it], drawn) }
        if (closest != null) return StrokeVerdict.WrongOrder(closest)

        return StrokeVerdict.TooFar
    }

    /** Un tracé correspond s'il part et finit au bon endroit *et* suit la bonne forme. */
    private fun matches(target: List<Point>, drawn: List<Point>): Boolean {
        val length = polylineLength(target)
        val endpointTolerance = max(floor, length * endpointFactor)
        val shapeTolerance = max(floor, length * shapeFactor)
        return endpointDistance(target, drawn) <= endpointTolerance &&
            shapeDistance(target, drawn) <= shapeTolerance &&
            coversLength(target, drawn, floor)
    }
}
