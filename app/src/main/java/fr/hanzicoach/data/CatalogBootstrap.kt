package fr.hanzicoach.data

import android.content.Context
import androidx.room.withTransaction
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CatalogBootstrap @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: HanziDatabase,
    private val catalog: CatalogDao
) {
    suspend fun install() = withContext(Dispatchers.IO) {
        val root = context.assets.open("catalog-v1.json").bufferedReader().use { JSONObject(it.readText()) }
        val version = root.getJSONObject("sourceVersions").toString()
        if (catalog.installedVersion() == version) return@withContext
        val characters = root.getJSONArray("characters").let { array -> (0 until array.length()).map { index -> array.getJSONObject(index).let { row ->
            CharacterEntity(row.getString("id"), row.getString("glyph"), row.getInt("level"), row.getString("pinyin"), row.getJSONArray("meanings").strings(), row.getJSONArray("strokes").toString(), row.getJSONArray("medians").toString())
        } } }
        val vocabulary = root.getJSONArray("vocabulary").let { array -> (0 until array.length()).map { index -> array.getJSONObject(index).let { row ->
            VocabularyEntity(row.getString("id"), row.getString("hanzi"), row.getInt("level"), row.getString("pinyin"), row.getJSONArray("meanings").strings(), row.getJSONArray("components").strings(","), row.getJSONArray("examples").toString())
        } } }
        database.withTransaction {
            catalog.clearVocabulary(); catalog.clearCharacters()
            characters.chunked(250).forEach { catalog.insertCharacters(it) }
            vocabulary.chunked(500).forEach { catalog.insertVocabulary(it) }
            catalog.saveMetadata(CatalogMetadataEntity(version = version))
        }
    }
    private fun org.json.JSONArray.strings(separator: String = ";") = (0 until length()).joinToString(separator) { getString(it) }
}
