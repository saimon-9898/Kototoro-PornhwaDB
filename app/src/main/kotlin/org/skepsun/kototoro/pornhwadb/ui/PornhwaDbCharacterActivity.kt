package org.skepsun.kototoro.pornhwadb.ui

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Environment
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import dagger.hilt.android.AndroidEntryPoint
import org.skepsun.kototoro.R
import org.skepsun.kototoro.core.nav.AppRouter
import org.skepsun.kototoro.core.nav.ReaderIntent
import org.skepsun.kototoro.core.ui.BaseComposeActivity
import org.skepsun.kototoro.core.ui.compose.AppLayoutTokens
import org.skepsun.kototoro.core.ui.compose.rememberSafePainter
import org.skepsun.kototoro.core.util.ext.takeIfUsableImageUri
import org.skepsun.kototoro.reader.ui.ReaderState

@AndroidEntryPoint
class PornhwaDbCharacterActivity : BaseComposeActivity() {
    private val viewModel by viewModels<PornhwaDbCharacterViewModel>()

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setComposeContent {
            val state by viewModel.state.collectAsStateWithLifecycle()
            val router = remember { AppRouter(this@PornhwaDbCharacterActivity) }
            CharacterScreen(
                state = state,
                onBack = ::finishAfterTransition,
                onReadScene = { chapterId ->
                    state.sourceManga?.let { manga ->
                        router.openReader(
                            ReaderIntent.Builder(this@PornhwaDbCharacterActivity)
                                .manga(manga)
                                .state(ReaderState(chapterId, 0, 0))
                                .build(),
                        )
                    }
                },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun CharacterScreen(
    state: CharacterUiState,
    onBack: () -> Unit,
    onReadScene: (Long) -> Unit,
) {
    // Every image the catalogue knows for this character: her portrait first, then the
    // covers of the works she appears in. Shown as a gallery and opened full screen.
    val galleryImages = remember(state.portraitUrl, state.appearances) {
        buildList {
            state.portraitUrl?.takeIfUsableImageUri()?.let { add(it) }
            state.appearances.forEach { appearance ->
                appearance.work.coverUrl?.takeIfUsableImageUri()?.let { if (it !in this) add(it) }
            }
        }
    }
    var galleryIndex by remember { mutableStateOf<Int?>(null) }

    // Built-in filter: any character or scene tag narrows the appearance list.
    val filterTags = remember(state) {
        (state.tags + state.appearances.flatMap { appearance -> appearance.scenes.flatMap { it.tags } })
            .distinct()
            .sorted()
    }
    var selectedTags by remember { mutableStateOf(emptyList<String>()) }
    val visibleAppearances = if (selectedTags.isEmpty()) {
        state.appearances
    } else {
        state.appearances.mapNotNull { appearance ->
            val scenes = appearance.scenes.filter { scene -> scene.tags.any(selectedTags::contains) }
            if (scenes.isEmpty()) null else appearance.copy(scenes = scenes)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = state.name.ifBlank { stringResource(R.string.entity_graph_type_character) },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = null)
                    }
                },
            )
        },
    ) { padding ->
        when {
            state.loading -> Box(
                modifier = Modifier
                    .padding(padding)
                    .fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator()
            }

            state.appearances.isEmpty() -> Box(
                modifier = Modifier
                    .padding(padding)
                    .fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        painter = rememberSafePainter(R.drawable.ic_empty_common),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(72.dp),
                    )
                    Text(
                        text = stringResource(R.string.nothing_found),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }

            else -> LazyColumn(
                modifier = Modifier
                    .padding(padding)
                    .fillMaxSize(),
                contentPadding = PaddingValues(
                    horizontal = AppLayoutTokens.screenHorizontalPadding,
                    vertical = 12.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item(key = "header") {
                    CharacterHeader(
                        state = state,
                        onPortraitClick = if (galleryImages.isNotEmpty()) {
                            { galleryIndex = 0 }
                        } else {
                            null
                        },
                    )
                }
                if (galleryImages.isNotEmpty()) {
                    item(key = "gallery") {
                        GallerySection(
                            images = galleryImages,
                            onOpen = { index -> galleryIndex = index },
                        )
                    }
                }
                if (filterTags.isNotEmpty()) {
                    item(key = "filters") {
                        TagFilterSection(
                            tags = filterTags,
                            selected = selectedTags,
                            onToggle = { tag ->
                                selectedTags = if (tag in selectedTags) {
                                    selectedTags - tag
                                } else {
                                    selectedTags + tag
                                }
                            },
                        )
                    }
                }
                item(key = "works") { WorksSectionHeader(visibleAppearances.size) }
                if (visibleAppearances.isEmpty()) {
                    item(key = "no_matches") {
                        Text(
                            text = stringResource(R.string.text_empty_holder_secondary_filtered),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                items(items = visibleAppearances, key = { it.work.id }) { appearance ->
                    CharacterAppearanceCard(appearance = appearance, onReadScene = onReadScene)
                }
            }
        }
    }

    galleryIndex?.let { index ->
        GalleryViewer(
            images = galleryImages,
            initialIndex = index,
            onDismiss = { galleryIndex = null },
        )
    }
}

@Composable
private fun GallerySection(images: List<String>, onOpen: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = stringResource(R.string.pornhwadb_gallery),
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(images) { index, image ->
                AsyncImage(
                    model = image,
                    contentDescription = null,
                    modifier = Modifier
                        .size(width = 96.dp, height = 132.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onOpen(index) },
                    contentScale = ContentScale.Crop,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TagFilterSection(tags: List<String>, selected: List<String>, onToggle: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = stringResource(R.string.pornhwadb_filter_tags),
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            tags.forEach { tag ->
                FilterChip(
                    selected = tag in selected,
                    onClick = { onToggle(tag) },
                    label = {
                        Text(
                            text = tag,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun GalleryViewer(images: List<String>, initialIndex: Int, onDismiss: () -> Unit) {
    var index by remember { mutableStateOf(initialIndex.coerceIn(0, images.lastIndex)) }
    val context = LocalContext.current
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(modifier = Modifier.fillMaxSize(), color = Color.Black) {
            Box(modifier = Modifier.fillMaxSize()) {
                AsyncImage(
                    model = images[index],
                    contentDescription = stringResource(R.string.pornhwadb_gallery_image),
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit,
                )
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp),
                ) {
                    IconButton(onClick = { downloadImage(context, images[index]) }) {
                        Icon(
                            painter = rememberSafePainter(R.drawable.ic_download),
                            contentDescription = stringResource(R.string.download),
                            tint = Color.White,
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Close, contentDescription = null, tint = Color.White)
                    }
                }
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = { if (index > 0) index-- },
                        enabled = index > 0,
                    ) {
                        Text(text = "‹", color = Color.White)
                    }
                    Text(
                        text = "${index + 1}/${images.size}",
                        style = MaterialTheme.typography.labelLarge,
                        color = Color.White,
                    )
                    TextButton(
                        onClick = { if (index < images.lastIndex) index++ },
                        enabled = index < images.lastIndex,
                    ) {
                        Text(text = "›", color = Color.White)
                    }
                }
            }
        }
    }
}

@Composable
private fun CharacterHeader(state: CharacterUiState, onPortraitClick: (() -> Unit)? = null) {
    val portraitModifier = Modifier
        .size(88.dp)
        .clip(CircleShape)
        .let { base -> if (onPortraitClick != null) base.clickable(onClick = onPortraitClick) else base }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val portrait = state.portraitUrl?.takeIfUsableImageUri()
        if (portrait == null) {
            Box(
                modifier = portraitModifier.background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = rememberSafePainter(R.drawable.ic_user),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(36.dp),
                )
            }
        } else {
            AsyncImage(
                model = portrait,
                contentDescription = state.name,
                modifier = portraitModifier,
                contentScale = ContentScale.Crop,
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = state.name,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            state.role?.takeIf { it.isNotBlank() }?.let { role ->
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                ) {
                    Text(
                        text = role,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
            }
            state.description?.takeIf { it.isNotBlank() }?.let { bio ->
                Text(
                    text = bio,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            if (state.alternativeNames.isNotEmpty()) {
                Text(
                    text = state.alternativeNames.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (state.tags.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    state.tags.forEach { tag ->
                        SuggestionChip(
                            onClick = {},
                            shape = RoundedCornerShape(8.dp),
                            label = {
                                Text(
                                    text = tag,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WorksSectionHeader(count: Int) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.stats_works),
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
        ) {
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun CharacterAppearanceCard(
    appearance: PornhwaDbCharacterAppearance,
    onReadScene: (Long) -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.82f),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val cover = appearance.work.coverUrl?.takeIfUsableImageUri()
                if (cover == null) {
                    Box(
                        modifier = Modifier
                            .width(72.dp)
                            .aspectRatio(0.72f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = rememberSafePainter(R.drawable.ic_placeholder),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                } else {
                    AsyncImage(
                        model = cover,
                        contentDescription = appearance.work.title,
                        modifier = Modifier
                            .width(72.dp)
                            .aspectRatio(0.72f)
                            .clip(RoundedCornerShape(12.dp)),
                        contentScale = ContentScale.Crop,
                    )
                }
                Text(
                    text = appearance.work.title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            appearance.scenes.forEach { scene ->
                val chapterId = appearance.readableSceneChapters[scene.id]
                SceneRow(
                    scene = scene,
                    onRead = chapterId?.let { id -> { onReadScene(id) } },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SceneRow(
    scene: org.skepsun.kototoro.pornhwadb.data.PornhwaDbChapterInfo,
    onRead: (() -> Unit)?,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = scene.rangeLabel,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f),
            )
            if (onRead != null) {
                TextButton(onClick = onRead) {
                    Text(text = stringResource(R.string.read))
                }
            }
            scene.description?.takeIf { it.isNotBlank() }?.let { description ->
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (scene.tags.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                scene.tags.forEach { tag ->
                    SuggestionChip(
                        onClick = {},
                        shape = RoundedCornerShape(8.dp),
                        label = {
                            Text(
                                text = tag,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                }
            }
        }
    }
}

/**
 * Hands one gallery image to the system download manager, so it lands in the public
 * Downloads folder and shows a progress notification - the same path the app update
 * flow uses. No storage permission is needed on API 29+; on older releases the
 * manifest already declares WRITE_EXTERNAL_STORAGE for this purpose.
 */
private fun downloadImage(context: Context, url: String) {
    // 1DM first: it handles http(s) links through ACTION_VIEW or a shared link.
    if (handTo1Dm(context, url)) return
    val extension = url.substringBefore('?').substringAfterLast('/', "")
        .substringAfterLast('.', "")
        .lowercase()
        .takeIf { it in setOf("jpg", "jpeg", "png", "webp", "gif") } ?: "jpg"
    val request = DownloadManager.Request(url.toUri())
        .setTitle("PornhwaDB gallery")
        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
        .setDestinationInExternalPublicDir(
            Environment.DIRECTORY_DOWNLOADS,
            "pornhwadb_${System.currentTimeMillis()}.$extension",
        )
    runCatching {
        (context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(request)
    }
}

private const val ONE_DM_PACKAGE = "idm.internet.download.manager"

/** Hands [url] to 1DM if it is installed and accepts it. */
private fun handTo1Dm(context: Context, url: String): Boolean {
    val candidates = listOf(
        Intent(Intent.ACTION_VIEW, url.toUri()).setPackage(ONE_DM_PACKAGE),
        Intent(Intent.ACTION_SEND)
            .setPackage(ONE_DM_PACKAGE)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, url),
    )
    for (intent in candidates) {
        if (intent.resolveActivity(context.packageManager) == null) continue
        val launched = runCatching {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.isSuccess
        if (launched) return true
    }
    return false
}
