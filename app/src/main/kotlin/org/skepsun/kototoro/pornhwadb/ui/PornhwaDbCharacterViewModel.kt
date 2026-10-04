package org.skepsun.kototoro.pornhwadb.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import org.skepsun.kototoro.core.nav.AppRouter
import org.skepsun.kototoro.pornhwadb.data.PornhwaDbCatalogue
import org.skepsun.kototoro.pornhwadb.data.PornhwaDbChapterInfo
import org.skepsun.kototoro.pornhwadb.data.PornhwaDbWorkDetails
import javax.inject.Inject

/**
 * One work where the character appears, carrying only the chapter ranges that actually feature them.
 *
 * [scenes] can be empty: a work can list a character in its cast without any tagged scene.
 */
data class PornhwaDbCharacterAppearance(
    val work: PornhwaDbWorkDetails,
    val scenes: List<PornhwaDbChapterInfo>,
)

data class CharacterUiState(
    val loading: Boolean = true,
    val name: String = "",
    val portraitUrl: String? = null,
    val role: String? = null,
    val appearances: List<PornhwaDbCharacterAppearance> = emptyList(),
)

/**
 * Shows every work a PornhwaDB character appears in, with the chapter ranges and their scene tags.
 *
 * The catalogue has no global character table, so the name, portrait and role travel as intent
 * extras from the details screen that opened this one; the works are resolved from the index.
 */
@HiltViewModel
class PornhwaDbCharacterViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val catalogue: PornhwaDbCatalogue,
) : ViewModel() {

    private val characterId = savedStateHandle.get<Long>(AppRouter.KEY_ID) ?: 0L
    private val name = savedStateHandle.get<String>(AppRouter.KEY_TITLE).orEmpty()
    private val portraitUrl = savedStateHandle.get<String>(AppRouter.KEY_IMAGE_PATH)
    private val role = savedStateHandle.get<String>(AppRouter.KEY_ROLE)

    val state: StateFlow<CharacterUiState> = flow {
        val appearances = catalogue.getIndex()
            .findCharacterAppearances(characterId)
            .map { work ->
                PornhwaDbCharacterAppearance(
                    work = work,
                    scenes = work.chapters.filter { scene -> scene.characters.any { it.id == characterId } },
                )
            }
        emit(
            CharacterUiState(
                loading = false,
                name = name,
                portraitUrl = portraitUrl,
                role = role,
                appearances = appearances,
            ),
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = CharacterUiState(name = name, portraitUrl = portraitUrl, role = role),
    )
}
