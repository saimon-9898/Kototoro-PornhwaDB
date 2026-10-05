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
import org.skepsun.kototoro.core.parser.ContentDataRepository
import org.skepsun.kototoro.parsers.model.Content
import org.skepsun.kototoro.parsers.util.runCatchingCancellable
import org.skepsun.kototoro.pornhwadb.data.PornhwaDbCatalogue
import org.skepsun.kototoro.pornhwadb.data.PornhwaDbChapterInfo
import org.skepsun.kototoro.pornhwadb.data.PornhwaDbWorkDetails
import org.skepsun.kototoro.pornhwadb.domain.readableSceneChapters
import javax.inject.Inject

/**
 * One work where the character appears, carrying only the chapter ranges that actually feature them.
 *
 * [scenes] can be empty: a work can list a character in its cast without any tagged scene.
 */
data class PornhwaDbCharacterAppearance(
    val work: PornhwaDbWorkDetails,
    val scenes: List<PornhwaDbChapterInfo>,
    /** Scene id to readable source chapter id, present only for the originating work's matches. */
    val readableSceneChapters: Map<Long, Long> = emptyMap(),
)

data class CharacterUiState(
    val loading: Boolean = true,
    val name: String = "",
    val portraitUrl: String? = null,
    val role: String? = null,
    val description: String? = null,
    val alternativeNames: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val sourceManga: Content? = null,
    val appearances: List<PornhwaDbCharacterAppearance> = emptyList(),
)

/**
 * Shows every work a PornhwaDB character appears in, with the chapter ranges and their scene tags.
 *
 * The catalogue has no global character table, so the name, portrait and role travel as intent
 * extras from the details screen that opened this one; the works, bio and appearance tags are
 * resolved from the index.
 */
@HiltViewModel
class PornhwaDbCharacterViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val catalogue: PornhwaDbCatalogue,
    private val contentRepository: ContentDataRepository,
) : ViewModel() {

    private val characterId = savedStateHandle.get<Long>(AppRouter.KEY_ID) ?: 0L
    private val name = savedStateHandle.get<String>(AppRouter.KEY_TITLE).orEmpty()
    private val portraitUrl = savedStateHandle.get<String>(AppRouter.KEY_IMAGE_PATH)
    private val role = savedStateHandle.get<String>(AppRouter.KEY_ROLE)
    private val sourceMangaId = savedStateHandle.get<Long>(AppRouter.KEY_SOURCE_MANGA_ID) ?: 0L
    private val sourceWorkId = savedStateHandle.get<Long>(AppRouter.KEY_SOURCE_WORK_ID) ?: 0L
    private val sourceBranch = savedStateHandle.get<String>(AppRouter.KEY_SOURCE_BRANCH)

    val state: StateFlow<CharacterUiState> = flow {
        val works = catalogue.getIndex().findCharacterAppearances(characterId, name)
        val sourceManga = if (sourceMangaId > 0L) {
            runCatchingCancellable {
                contentRepository.findContentById(sourceMangaId, withChapters = true)
            }.getOrNull()
        } else {
            null
        }
        val appearances = works.map { work ->
            PornhwaDbCharacterAppearance(
                work = work,
                scenes = work.chapters.filter { scene -> scene.features(characterId, name) },
                readableSceneChapters = work.readableSceneChapters(sourceManga, sourceBranch, sourceWorkId),
            )
        }
        // The work-level cast is the only place the catalogue carries a bio and appearance tags;
        // scene casts carry nothing but a name, so read them from there.
        val ref = works.firstNotNullOfOrNull { work ->
            work.characters.firstOrNull { it.id == characterId || it.name.equals(name, ignoreCase = true) }
        }
        emit(
            CharacterUiState(
                loading = false,
                name = name,
                portraitUrl = portraitUrl,
                role = role,
                description = ref?.description,
                alternativeNames = ref?.alternativeNames.orEmpty(),
                tags = ref?.tags.orEmpty(),
                sourceManga = sourceManga,
                appearances = appearances,
            ),
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = CharacterUiState(name = name, portraitUrl = portraitUrl, role = role),
    )
}

/** Same match as the catalogue lookup: id first, name as the fallback. */
private fun PornhwaDbChapterInfo.features(characterId: Long, name: String): Boolean =
    characters.any { it.id == characterId || it.name.equals(name, ignoreCase = true) }