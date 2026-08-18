package fr.hanzicoach.domain

enum class ExerciseType { CHINESE_TO_FRENCH, FRENCH_TO_CHINESE, CHINESE_TO_PINYIN, VERIFIED_CONTEXT }

object ExerciseEvaluator {
    fun french(answer: String, accepted: List<String>) = AnswerNormalizer.french(answer) in accepted.map(AnswerNormalizer::french)
    fun pinyin(answer: String, accepted: String): Boolean {
        val actual = AnswerNormalizer.pinyin(answer); val expected = AnswerNormalizer.pinyin(accepted)
        return actual.replace(" ", "") == expected.replace(" ", "") && expected.any { it in '1'..'5' }
    }
    fun chinese(answer: String, accepted: String) = answer.trim().replace(Regex("\\s+"), "") == accepted
}
