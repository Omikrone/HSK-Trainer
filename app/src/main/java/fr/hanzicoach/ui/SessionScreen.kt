package fr.hanzicoach.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Celebration
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import fr.hanzicoach.data.VocabularyEntity
import fr.hanzicoach.domain.*
import org.json.JSONArray

@Composable
fun SessionScreen(vm: AppViewModel, nav: NavHostController) {
    val ui by vm.state.collectAsStateWithLifecycle(); val plan = remember { vm.plan() }
    val persistedIndex by vm.sessionIndex.collectAsStateWithLifecycle()
    var index by remember { mutableIntStateOf(persistedIndex.coerceAtMost(plan.questions.size)) }; var answer by remember { mutableStateOf("") }; var checked by remember { mutableStateOf<Boolean?>(null) }; var questionStarted by remember { mutableLongStateOf(System.currentTimeMillis()) }
    if (index >= plan.questions.size) { FinishedSession(nav) { vm.finishSession() }; return }
    val original = plan.questions[index]; val characterSummary = ui.characters.firstOrNull { it.id == original.item.id }; val vocab = ui.vocabulary.firstOrNull { it.id == original.item.id }
    if (characterSummary != null) {
        val character by remember(original.item.id) { vm.character(original.item.id) }.collectAsStateWithLifecycle(null)
        if (character == null) { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }; return }
        CharacterRecallCard(character!!) { initialSuccess, corrected ->
            val writingQuestion = original.copy(skill = Skill.CHARACTER_WRITING)
            vm.answer(writingQuestion, initialSuccess, if (initialSuccess) "tracé accepté" else "passé", System.currentTimeMillis() - questionStarted, corrected)
            vm.advanceSession(); index++; questionStarted = System.currentTimeMillis()
        }
        return
    }
    val hasContext = vocab?.verifiedExamplesJson != null && vocab.verifiedExamplesJson != "[]"
    val exercise = when (original.skill) { Skill.VOCAB_PINYIN -> ExerciseType.CHINESE_TO_PINYIN; Skill.VOCAB_CONTEXT -> if (hasContext) ExerciseType.VERIFIED_CONTEXT else ExerciseType.CHINESE_TO_FRENCH; Skill.VOCAB_MEANING -> if (index % 2 == 0) ExerciseType.CHINESE_TO_FRENCH else ExerciseType.FRENCH_TO_CHINESE; Skill.CHARACTER_RECOGNITION, Skill.CHARACTER_WRITING -> ExerciseType.CHINESE_TO_FRENCH }
    val question = original
    val acceptedMeanings = vocab?.meanings.orEmpty().split(';').filter(String::isNotBlank)
    val choices = remember(vocab?.id, ui.vocabulary.size) { vocab?.let { correct -> (ui.vocabulary.filter { it.level == correct.level && it.id != correct.id }.shuffled().take(3) + correct).shuffled() } ?: emptyList() }
    fun evaluate(): Boolean = when (exercise) {
        ExerciseType.CHINESE_TO_FRENCH -> ExerciseEvaluator.french(answer, acceptedMeanings)
        ExerciseType.FRENCH_TO_CHINESE -> ExerciseEvaluator.chinese(answer, vocab?.hanzi.orEmpty())
        ExerciseType.CHINESE_TO_PINYIN -> ExerciseEvaluator.pinyin(answer, vocab?.pinyin.orEmpty())
        ExerciseType.VERIFIED_CONTEXT -> ExerciseEvaluator.chinese(answer, vocab?.hanzi.orEmpty())
    }
    fun next(corrected: Boolean = false) { vm.answer(question, checked == true, answer, System.currentTimeMillis() - questionStarted, corrected); vm.advanceSession(); index++; answer = ""; checked = null; questionStarted = System.currentTimeMillis() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        LinearProgressIndicator(progress = { index.toFloat() / plan.questions.size }, Modifier.fillMaxWidth()); Spacer(Modifier.height(24.dp))
        QuizPrompt(exercise, null, vocab, acceptedMeanings)
        if (exercise == ExerciseType.FRENCH_TO_CHINESE) choices.forEach { choice -> OutlinedButton({ answer = choice.hanzi; checked = null }, Modifier.fillMaxWidth(), colors = if (answer == choice.hanzi) ButtonDefaults.outlinedButtonColors(containerColor = MaterialTheme.colorScheme.secondaryContainer) else ButtonDefaults.outlinedButtonColors()) { Text(choice.hanzi, fontSize = 24.sp) } }
        else OutlinedTextField(answer, { answer = it; checked = null }, label = { Text(if (exercise == ExerciseType.CHINESE_TO_PINYIN) "Pinyin avec les tons" else "Réponse") }, enabled = checked == null, modifier = Modifier.fillMaxWidth())
        checked?.let { ok -> Spacer(Modifier.height(12.dp)); val expected = when (exercise) { ExerciseType.CHINESE_TO_PINYIN -> vocab?.pinyin; ExerciseType.FRENCH_TO_CHINESE, ExerciseType.VERIFIED_CONTEXT -> vocab?.hanzi; else -> acceptedMeanings.joinToString(" ; ") }; Text(if (ok) "Bonne réponse" else "Réponse attendue : $expected", color = if (ok) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error, textAlign = TextAlign.Center) }
        Spacer(Modifier.height(16.dp)); if (checked == null) Button({ checked = evaluate() }, enabled = answer.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text("Valider") } else {
            if (checked == false && exercise != ExerciseType.FRENCH_TO_CHINESE) TextButton({ next(corrected = true) }) { Text("J’avais bon") }
            Button({ next() }, Modifier.fillMaxWidth()) { Text("Continuer") }
        }
    }
}

@Composable private fun QuizPrompt(type: ExerciseType, glyph: String?, vocab: VocabularyEntity?, meanings: List<String>) {
    when (type) {
        ExerciseType.CHINESE_TO_FRENCH -> { Text("Que signifie… ?", style = MaterialTheme.typography.titleMedium); Text(glyph ?: vocab?.hanzi.orEmpty(), fontSize = 64.sp) }
        ExerciseType.FRENCH_TO_CHINESE -> { Text("Choisissez le mot chinois", style = MaterialTheme.typography.titleMedium); Text(meanings.firstOrNull().orEmpty(), fontSize = 30.sp, textAlign = TextAlign.Center); Spacer(Modifier.height(12.dp)) }
        ExerciseType.CHINESE_TO_PINYIN -> { Text("Écrivez le pinyin avec les tons", style = MaterialTheme.typography.titleMedium); Text(vocab?.hanzi.orEmpty(), fontSize = 64.sp) }
        ExerciseType.VERIFIED_CONTEXT -> { val examples = vocab?.verifiedExamplesJson?.let(::JSONArray); Text(examples?.optJSONObject(0)?.optString("text").orEmpty(), style = MaterialTheme.typography.headlineSmall) }
    }
}

@Composable private fun FinishedSession(nav: NavHostController, finish: () -> Unit) = Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) { Column(horizontalAlignment = Alignment.CenterHorizontally) { Icon(Icons.Outlined.Celebration, null, Modifier.size(64.dp)); Text("Séance terminée", style = MaterialTheme.typography.headlineMedium); Spacer(Modifier.height(16.dp)); Button({ finish(); nav.popBackStack() }) { Text("Retour à l’accueil") } } }
