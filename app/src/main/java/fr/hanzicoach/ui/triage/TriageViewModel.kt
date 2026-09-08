package fr.hanzicoach.ui.triage

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import fr.hanzicoach.data.catalog.CharacterCell

enum class TriageMark { UNKNOWN, RECOGNISED, WRITTEN }

data class TriageUiState(
    val loading: Boolean = true,
    val level: Int = 1,
    val cells: List<CharacterCell> = emptyList(),
    val strokeCounts: Map<String, Int> = emptyMap(),
    val marks: Map<String, TriageMark> = emptyMap(),
    val saving: Boolean = false
) {
    val recognisedCount: Int get() = marks.values.count { it != TriageMark.UNKNOWN }
    val writtenCount: Int get() = marks.values.count { it == TriageMark.WRITTEN }
}
