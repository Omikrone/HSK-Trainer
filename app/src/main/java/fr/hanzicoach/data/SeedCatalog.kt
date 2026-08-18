package fr.hanzicoach.data

/** Small reviewed starter pack; the versioned HSK importer replaces it with the full corpus. */
object SeedCatalog {
    val characters = listOf(
        CharacterEntity("char-ni", "你", 1, "nǐ", "tu;vous", "[]", "[]"),
        CharacterEntity("char-hao", "好", 1, "hǎo", "bon;bien", "[]", "[]"),
        CharacterEntity("char-wo", "我", 1, "wǒ", "je;moi", "[]", "[]"),
        CharacterEntity("char-shi", "是", 1, "shì", "être;oui", "[]", "[]"),
        CharacterEntity("char-ren", "人", 1, "rén", "personne", "[]", "[]"),
        CharacterEntity("char-zhong", "中", 1, "zhōng", "milieu;Chine", "[]", "[]"),
        CharacterEntity("char-guo", "国", 1, "guó", "pays", "[]", "[]"),
        CharacterEntity("char-xie", "谢", 1, "xiè", "remercier", "[]", "[]")
    )
    val vocabulary = listOf(
        VocabularyEntity("vocab-nihao", "你好", 1, "nǐ hǎo", "bonjour;salut", "char-ni,char-hao"),
        VocabularyEntity("vocab-xiexie", "谢谢", 1, "xiè xie", "merci;remercier", "char-xie"),
        VocabularyEntity("vocab-zhongguo", "中国", 1, "zhōng guó", "Chine", "char-zhong,char-guo")
    )
}
