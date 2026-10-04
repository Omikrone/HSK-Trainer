package fr.hanzicoach.domain

/**
 * Les gloses d'une entrée du catalogue, mises en forme pour être lues.
 *
 * Le catalogue les livre séparées par des points-virgules, avec des blancs et parfois des entrées
 * vides : `« oiseau; volatile;  »`. Chaque écran refaisait ce découpage à sa façon — six variantes
 * pour un seul format —, si bien que la même entrée s'écrivait différemment selon l'endroit d'où
 * on la regardait, et qu'une glose vide passait ici et pas là.
 */
object Meanings {

    /** Le séparateur du catalogue. */
    private const val SEPARATOR = ';'

    /** Ce qui joint les sens à l'affichage : assez visible pour séparer, assez léger pour se lire. */
    private const val JOINT = " · "

    /**
     * Les sens, nettoyés, dans l'ordre du catalogue.
     *
     * Les entrées vides tombent : le catalogue en produit sur les gloses qui se terminent par un
     * point-virgule, et elles se voyaient à l'écran sous la forme d'un séparateur en trop.
     */
    fun parts(meanings: String): List<String> =
        meanings.split(SEPARATOR).map { it.trim() }.filter { it.isNotEmpty() }

    /** Le premier sens seul, pour une vignette qui n'a la place que d'un mot. */
    fun first(meanings: String): String = parts(meanings).firstOrNull().orEmpty()

    /**
     * Les premiers sens sur une ligne.
     *
     * Bornée par défaut à trois : au-delà, la carte devient illisible, et les suivants sont des
     * nuances que le dictionnaire donnera mieux que la révision.
     */
    fun summary(meanings: String, max: Int = DEFAULT_SUMMARY): String =
        parts(meanings).take(max).joinToString(JOINT)

    /** Tous les sens sur une ligne : la fiche de détail, seule, a la place de les montrer. */
    fun all(meanings: String): String = parts(meanings).joinToString(JOINT)

    /**
     * Une glose de choix multiple, bornée en largeur.
     *
     * La largeur n'est pas qu'une question de mise en page : dans un choix multiple, la
     * proposition la plus longue se remarque, et si c'est toujours la bonne — ou toujours une
     * mauvaise — la carte se répond sans lire. Les gloses grammaticales de 了 ou 的 font à elles
     * seules quatre lignes là où « oiseau » en fait une.
     *
     * Le premier sens est gardé quoi qu'il arrive, quitte à être coupé : rendre une glose vide
     * ferait sauter la carte entière faute de réponse.
     */
    fun option(meanings: String, width: Int = OPTION_WIDTH): String {
        val parts = parts(meanings)
        val first = parts.firstOrNull() ?: return ""
        val kept = mutableListOf(first)
        var used = first.length
        for (part in parts.drop(1).take(DEFAULT_SUMMARY - 1)) {
            if (used + part.length > width) break
            kept += part
            used += part.length
        }
        val text = kept.joinToString(JOINT)
        return if (text.length <= width) text else text.take(width).trimEnd(' ', ',', ';') + "…"
    }

    /** Combien de sens tiennent sur une carte sans la rendre illisible. */
    const val DEFAULT_SUMMARY = 3

    /** Largeur d'une glose de carte de reconnaissance, en caractères. */
    const val OPTION_WIDTH = 64
}
