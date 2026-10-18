package fr.hanzicoach.domain

import java.io.Serializable

import kotlin.math.max
import kotlin.math.min

/** Verdict rendu sur un caractère tracé d'un bout à l'autre, au moment où on demande à vérifier. */
sealed interface CharacterVerdict : Serializable {

    /**
     * Le caractère ressemble assez au modèle.
     *
     * [orderErrors] et [reversedStrokes] sont des remarques, pas des échecs : l'ordre et le sens
     * s'apprennent au tracé guidé, et refuser ici un caractère juste parce qu'il a été écrit dans
     * un ordre personnel reviendrait à sanctionner la seule chose qu'on cherchait à obtenir.
     */
    data class Accepted(val score: Float, val orderErrors: Int, val reversedStrokes: Int) : CharacterVerdict

    /** Le nombre de traits ne correspond pas : c'est la seule erreur qui se corrige en comptant. */
    data class WrongStrokeCount(val drawn: Int, val expected: Int) : CharacterVerdict

    /** Les traits sont au bon nombre, mais [misplacedStrokes] d'entre eux tombent à côté. */
    data class Rejected(val score: Float, val misplacedStrokes: Int) : CharacterVerdict
}

/**
 * Valide un caractère écrit d'une traite, sur sa ressemblance d'ensemble.
 *
 * Le tracé guidé juge chaque trait au lever du doigt : c'est ce qu'il faut pour enseigner l'ordre,
 * mais c'est intenable quand on écrit de mémoire — le geste est interrompu à chaque trait, et un
 * trait refusé bloque tant qu'il n'est pas repris. Ici on laisse écrire le caractère entier, puis
 * on le compare au modèle comme le ferait un correcteur humain : les traits y sont-ils, au bon
 * endroit, à la bonne forme ?
 *
 * Deux conséquences suivent de ce point de vue. D'abord l'appariement est **libre** : chaque trait
 * tracé est rapproché du trait du modèle qui lui ressemble le plus, quel que soit son rang, si bien
 * qu'un caractère juste écrit dans un ordre inhabituel est accepté et l'écart d'ordre seulement
 * signalé. Ensuite le tracé est **recalé** globalement avant comparaison : écrire un peu plus petit
 * ou décentré n'est pas une faute d'écriture, alors que sans recalage chaque trait passerait pour
 * mal placé.
 */
class CharacterValidator(
    /** Écart de forme toléré par trait, en fraction de la longueur du trait attendu. */
    private val shapeFactor: Float = .34f,
    /** Plancher commun, en fraction du carré d'écriture : sans lui, les traits courts seraient intraçables. */
    private val floor: Float = .12f,
    /** Ressemblance moyenne exigée, entre 0 (à la limite du tolérable) et 1 (sur le modèle). */
    private val acceptedScore: Float = .45f
) {

    /**
     * @param expected médianes de tous les traits du caractère, dans l'ordre officiel
     * @param drawn traits tracés par l'utilisateur, dans l'ordre où il les a écrits
     */
    fun validate(expected: List<List<Point>>, drawn: List<List<Point>>): CharacterVerdict {
        val strokes = drawn.filter { it.isNotEmpty() }
        if (expected.isEmpty()) return CharacterVerdict.WrongStrokeCount(strokes.size, 0)
        if (strokes.size != expected.size) return CharacterVerdict.WrongStrokeCount(strokes.size, expected.size)

        // Un tracé qu'il faudrait agrandir au-delà de ce que le recalage s'autorise n'est pas une
        // écriture un peu petite : c'est un caractère inachevé. L'agrandir quand même jusqu'à la
        // borne faisait passer 人 et 一 aux traits arrêtés à mi-course — un demi-trait recalé de
        // 40 % en couvre 70 % — pour justes du premier coup.
        if (fitScale(strokes, expected) > MAX_FIT_SCALE) return CharacterVerdict.Rejected(0f, strokes.size)

        val fitted = fit(strokes, expected)
        val pairing = pair(expected, fitted)

        val score = pairing.map { it.similarity }.average().toFloat()
        val misplaced = pairing.count { it.similarity <= 0f }
        if (misplaced > 0 || score < acceptedScore) return CharacterVerdict.Rejected(score, misplaced)

        return CharacterVerdict.Accepted(
            score = score,
            orderErrors = pairing.count { it.drawnIndex != it.expectedIndex },
            reversedStrokes = pairing.count { it.reversed }
        )
    }

    /** Un trait tracé rapproché du trait du modèle auquel il ressemble le plus. */
    private data class Match(
        val drawnIndex: Int,
        val expectedIndex: Int,
        /** 1 quand le trait est sur le modèle, 0 quand il est à la limite de la tolérance. */
        val similarity: Float,
        val reversed: Boolean
    )

    /**
     * Apparie traits tracés et traits du modèle, un pour un, du couple le plus ressemblant au
     * moins ressemblant. L'appariement glouton n'est pas optimal au sens strict, mais sur une
     * poignée de traits dont les formes sont franchement distinctes il donne le même résultat
     * qu'une affectation optimale, pour une fraction de sa complexité.
     */
    private fun pair(expected: List<List<Point>>, drawn: List<List<Point>>): List<Match> {
        val candidates = drawn.indices.flatMap { d ->
            expected.indices.map { e -> Match(d, e, similarity(expected[e], drawn[d]), reversed(expected[e], drawn[d])) }
        }.sortedByDescending { it.similarity }

        val takenDrawn = HashSet<Int>()
        val takenExpected = HashSet<Int>()
        val matches = ArrayList<Match>(drawn.size)
        for (candidate in candidates) {
            if (!takenDrawn.add(candidate.drawnIndex)) continue
            if (!takenExpected.add(candidate.expectedIndex)) {
                takenDrawn.remove(candidate.drawnIndex)
                continue
            }
            matches += candidate
        }
        return matches
    }

    /** Ressemblance d'un trait à un modèle : 1 dessus, 0 à la tolérance, jamais négative. */
    private fun similarity(target: List<Point>, drawn: List<Point>): Float {
        if (!coversLength(target, drawn, floor)) return 0f
        val tolerance = max(floor, polylineLength(target) * shapeFactor)
        return (1f - shapeDistance(target, drawn) / tolerance).coerceIn(0f, 1f)
    }

    private fun reversed(target: List<Point>, drawn: List<Point>): Boolean =
        endpointDistance(target, drawn.asReversed()) < endpointDistance(target, drawn)

    /**
     * Recale le tracé sur le modèle : même centre, même envergure.
     *
     * L'échelle est bornée pour que le recalage corrige une écriture un peu petite ou décalée
     * sans aller jusqu'à faire passer un gribouillis de coin de carré pour un caractère : au-delà
     * de ces bornes, ce n'est plus une variation de main, c'est un autre geste.
     */
    /** L'échelle qui donnerait au tracé l'envergure du modèle, avant toute borne. */
    private fun fitScale(drawn: List<List<Point>>, expected: List<List<Point>>): Float {
        val from = bounds(drawn.flatten()) ?: return 1f
        val to = bounds(expected.flatten()) ?: return 1f
        if (from.extent <= 0f || to.extent <= 0f) return 1f
        return to.extent / from.extent
    }

    private fun fit(drawn: List<List<Point>>, expected: List<List<Point>>): List<List<Point>> {
        val from = bounds(drawn.flatten()) ?: return drawn
        val to = bounds(expected.flatten()) ?: return drawn
        if (from.extent <= 0f || to.extent <= 0f) return drawn
        val scale = (to.extent / from.extent).coerceIn(MIN_FIT_SCALE, MAX_FIT_SCALE)
        return drawn.map { stroke ->
            stroke.map {
                Point(
                    to.centerX + (it.x - from.centerX) * scale,
                    to.centerY + (it.y - from.centerY) * scale
                )
            }
        }
    }

    private data class Bounds(val minX: Float, val minY: Float, val maxX: Float, val maxY: Float) {
        val centerX get() = (minX + maxX) / 2f
        val centerY get() = (minY + maxY) / 2f
        /** Envergure du plus grand côté : une seule échelle, pour ne pas déformer le tracé. */
        val extent get() = max(maxX - minX, maxY - minY)
    }

    private fun bounds(points: List<Point>): Bounds? {
        if (points.isEmpty()) return null
        var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
        for (point in points) {
            minX = min(minX, point.x); minY = min(minY, point.y)
            maxX = max(maxX, point.x); maxY = max(maxY, point.y)
        }
        return Bounds(minX, minY, maxX, maxY)
    }

    private companion object {
        const val MIN_FIT_SCALE = .8f
        const val MAX_FIT_SCALE = 1.4f
    }
}
