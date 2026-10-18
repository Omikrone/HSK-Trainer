package fr.hanzicoach.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Les réglages en mémoire, tenus dans un flux comme le vrai dépôt.
 *
 * [writes] compte les écritures : plusieurs comportements ne se lisent pas dans la valeur finale
 * mais dans le fait d'avoir écrit ou non. La résolution du jour, en particulier, ne doit toucher
 * aux réglages qu'une fois par journée et seulement s'ils changent — un flux qui se réécrit à
 * chaque lecture se rappellerait sans fin.
 */
class FakeSettingsRepository(initial: UserSettings = UserSettings()) : SettingsRepository {
    private val state = MutableStateFlow(initial)
    override val settings: Flow<UserSettings> = state
    var writes: Int = 0
        private set

    val current: UserSettings get() = state.value

    override suspend fun edit(transform: (UserSettings) -> UserSettings) {
        writes++
        state.value = transform(state.value)
    }
}

/** Une transaction qui n'en est pas une : les tests n'ont rien à isoler. */
val DirectTransactor = Transactor { block -> block() }
