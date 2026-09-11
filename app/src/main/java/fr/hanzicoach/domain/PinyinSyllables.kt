package fr.hanzicoach.domain

/**
 * Le découpage d'une prononciation en syllabes.
 *
 * Deux pièces en avaient besoin, et toutes deux s'en passaient faute de l'avoir :
 *
 * - **Le pavé de tons** posait l'accent sur la syllabe désignée par le curseur, mais appelait
 *   « syllabe » toute la suite de lettres qui l'entoure. `kanjian` n'en fait qu'une à ses yeux :
 *   taper `kan`, toucher le 4e ton, taper `jian`, toucher le 4e ton donnait `kànjian` — le second
 *   appui déplaçait le premier accent au lieu d'en poser un second. Les mots d'une seule syllabe
 *   marchaient, ceux de deux étaient refusés quoi qu'on fasse.
 * - **La correction** comparait la suite des tons sans savoir à quelle syllabe chacun appartient,
 *   si bien que `xiānsheng` et `xiansheng1` rendaient la même liste `[1]` : inverser les tons de
 *   先生 passait pour une réponse juste.
 *
 * **Pourquoi c'est décidable.** Le pinyin est conçu pour l'être : une syllabe qui commence par
 * `a`, `o` ou `e` prend une apostrophe quand elle suit une autre syllabe — `xī'ān` s'écrit ainsi
 * précisément pour ne pas se lire `xian`. Cette règle, plus l'inventaire fermé des syllabes du
 * mandarin, ne laisse qu'une lecture à `kanjian`, `fangjian` ou `xiansheng`. Là où il en reste
 * plusieurs, c'est le découpage le plus court qui l'emporte : `xian` est une syllabe, pas deux.
 *
 * **Ce qui n'est pas décidable** est rendu tel quel : `null`. Une saisie en cours de frappe, une
 * lecture que l'inventaire ne connaît pas — un nom propre, une interjection — ne doivent pas faire
 * refuser une réponse juste, et les appelants retombent alors sur ce qu'ils faisaient avant.
 */
object PinyinSyllables {

    /** Une syllabe, repérée par ses bornes dans la chaîne de lettres d'où elle est tirée. */
    data class Syllable(val start: Int, val end: Int, val erhua: Boolean = false) {
        val length: Int get() = end - start

        /** Cette lettre appartient à cette syllabe : c'est ce qui rattache un ton à sa syllabe. */
        operator fun contains(index: Int): Boolean = index in start until end
    }

    /**
     * Découpe une suite de lettres, ou rend `null` si aucun découpage ne la couvre entièrement.
     *
     * @param letters lettres seules, en minuscules, sans accent, `ü` écrit `v` — la forme que
     *   produisent [PinyinCheck] et [PinyinFormatter] avant toute comparaison.
     * @param breaks frontières déjà connues, en nombre de lettres depuis le début : ce que
     *   l'écriture donne explicitement — une espace, une apostrophe, un chiffre de ton. Elles
     *   tranchent ce que la seule orthographe laisserait ambigu, `xi1'an1` en particulier.
     */
    fun split(letters: String, breaks: Set<Int> = emptySet()): List<Syllable>? {
        if (letters.isEmpty()) return emptyList()
        val bounds = (breaks + 0 + letters.length).filter { it in 0..letters.length }.distinct().sorted()
        val syllables = mutableListOf<Syllable>()
        for (index in 0 until bounds.size - 1) {
            syllables += splitChunk(letters, bounds[index], bounds[index + 1]) ?: return null
        }
        return syllables
    }

    /**
     * Le même découpage, mais qui rend toujours quelque chose : ce qu'aucune syllabe ne couvre
     * forme un bloc à part.
     *
     * C'est ce qu'il faut au pavé de tons, qui travaille sur une réponse **en cours de frappe** :
     * `kanj` n'est pas du pinyin, mais le `j` qu'on vient de taper ne doit pas renvoyer l'accent
     * sur `kan`.
     */
    fun splitLeniently(letters: String): List<Syllable> {
        split(letters)?.let { return it }
        val syllables = mutableListOf<Syllable>()
        var start = 0
        while (start < letters.length) {
            var end = minOf(letters.length, start + LONGEST)
            while (end > start && kindOf(letters.substring(start, end)) == null) end--
            if (end == start) {
                syllables += Syllable(start, letters.length)
                return syllables
            }
            syllables += Syllable(start, end, kindOf(letters.substring(start, end)) == true)
            start = end
        }
        return syllables
    }

    /**
     * Le découpage le plus court d'un morceau sans frontière connue, par programmation dynamique.
     *
     * Le prix compte les syllabes, et ajoute une unité à la finale rétroflexe : `èr` est la
     * syllabe `er`, pas un `e` suivi d'un suffixe, et les deux lectures coûteraient autrement
     * aussi cher l'une que l'autre.
     */
    private fun splitChunk(letters: String, from: Int, to: Int): List<Syllable>? {
        val size = to - from
        if (size <= 0) return emptyList()
        val cost = IntArray(size + 1) { UNREACHABLE }
        val previous = IntArray(size + 1) { -1 }
        val erhua = BooleanArray(size + 1)
        cost[0] = 0
        for (end in 1..size) {
            for (start in maxOf(0, end - LONGEST) until end) {
                if (cost[start] == UNREACHABLE) continue
                // Une syllabe qui commence par une voyelle ne s'attache pas à celle qui précède :
                // le pinyin l'interdit sans apostrophe, et c'est ce qui rend `fangan` lisible
                // comme fan-gan et non fang-an.
                if (start > 0 && letters[from + start] in VOWEL_HEADS) continue
                val kind = kindOf(letters.substring(from + start, from + end)) ?: continue
                val price = cost[start] + 1 + if (kind) ERHUA_PRICE else 0
                if (price < cost[end]) {
                    cost[end] = price
                    previous[end] = start
                    erhua[end] = kind
                }
            }
        }
        if (cost[size] == UNREACHABLE) return null
        val syllables = mutableListOf<Syllable>()
        var end = size
        while (end > 0) {
            val start = previous[end]
            syllables += Syllable(from + start, from + end, erhua[end])
            end = start
        }
        return syllables.reversed()
    }

    /** `null` si ce n'est pas une syllabe, `true` si c'en est une suivie de la finale rétroflexe. */
    private fun kindOf(piece: String): Boolean? = when {
        piece in SYLLABLES -> false
        piece.endsWith("r") && piece.dropLast(1) in SYLLABLES -> true
        else -> null
    }

    private const val UNREACHABLE = Int.MAX_VALUE

    /** Une syllabe de plus vaut mieux qu'une finale rétroflexe supposée : voir [splitChunk]. */
    private const val ERHUA_PRICE = 1

    /** La plus longue syllabe du mandarin — `zhuang`, `chuang`, `shuang` — et son `r` éventuel. */
    private const val LONGEST = 7

    /** Les initiales impossibles en cours de mot sans apostrophe. */
    private const val VOWEL_HEADS = "aoe"

    /**
     * L'inventaire des syllabes du mandarin, sans ton, `ü` écrit `v`.
     *
     * `r` y figure pour lui-même : c'est la lecture que le catalogue officiel donne au caractère
     * 儿, celle du suffixe. Les syllabes d'interjection — `m`, `ng`, `hm` — en sont absentes à
     * dessein : elles n'apparaissent dans aucun mot du programme, et les admettre ouvrirait des
     * découpages absurdes là où le reste de l'inventaire suffit.
     */
    private val SYLLABLES: Set<String> = (
        "a ai an ang ao e ei en eng er o ou r " +
        "ya yan yang yao ye yi yin ying yo yong you yu yuan yue yun " +
        "wa wai wan wang wei wen weng wo wu " +
        "ba bai ban bang bao bei ben beng bi bian biao bie bin bing bo bu " +
        "pa pai pan pang pao pei pen peng pi pian piao pie pin ping po pou pu " +
        "ma mai man mang mao me mei men meng mi mian miao mie min ming miu mo mou mu " +
        "fa fan fang fei fen feng fo fou fu " +
        "da dai dan dang dao de dei den deng di dia dian diao die ding diu dong dou du duan dui dun duo " +
        "ta tai tan tang tao te tei teng ti tian tiao tie ting tong tou tu tuan tui tun tuo " +
        "na nai nan nang nao ne nei nen neng ni nian niang niao nie nin ning niu nong nou nu nuan nun nuo nv nve " +
        "la lai lan lang lao le lei leng li lia lian liang liao lie lin ling liu lo long lou lu luan lun luo lv lve " +
        "ga gai gan gang gao ge gei gen geng gong gou gu gua guai guan guang gui gun guo " +
        "ka kai kan kang kao ke kei ken keng kong kou ku kua kuai kuan kuang kui kun kuo " +
        "ha hai han hang hao he hei hen heng hong hou hu hua huai huan huang hui hun huo " +
        "ji jia jian jiang jiao jie jin jing jiong jiu ju juan jue jun " +
        "qi qia qian qiang qiao qie qin qing qiong qiu qu quan que qun " +
        "xi xia xian xiang xiao xie xin xing xiong xiu xu xuan xue xun " +
        "zha zhai zhan zhang zhao zhe zhei zhen zheng zhi zhong zhou zhu zhua zhuai zhuan zhuang zhui zhun zhuo " +
        "cha chai chan chang chao che chen cheng chi chong chou chu chua chuai chuan chuang chui chun chuo " +
        "sha shai shan shang shao she shei shen sheng shi shou shu shua shuai shuan shuang shui shun shuo " +
        "ran rang rao re ren reng ri rong rou ru rua ruan rui run ruo " +
        "za zai zan zang zao ze zei zen zeng zi zong zou zu zuan zui zun zuo " +
        "ca cai can cang cao ce cei cen ceng ci cong cou cu cuan cui cun cuo " +
        "sa sai san sang sao se sen seng si song sou su suan sui sun suo"
        ).split(" ").toSet()
}
