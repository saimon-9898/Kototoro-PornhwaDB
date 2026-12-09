package org.skepsun.kototoro.details.ui.compose

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import coil3.compose.AsyncImage
import org.skepsun.kototoro.cloudstream.runtime.CloudstreamMetadataCodec
import org.skepsun.kototoro.core.nav.router
import org.skepsun.kototoro.core.util.ext.findActivity
import org.skepsun.kototoro.list.ui.model.ContentListModel
import org.skepsun.kototoro.parsers.model.Content
import org.skepsun.kototoro.parsers.model.ContentChapter

/**
 * Actress profile body for Cloudstream sources: her videos as poster cards (each opens the
 * player for that video) and the source's own filters as chips. The episode pane stays as the
 * playback queue, but everything is visible without opening it.
 */
@Composable
internal fun ActressProfileSection(
	manga: Content,
	videos: List<ContentChapter>,
	filters: List<ContentListModel>,
	outerHorizontalPadding: Dp,
	onFilterClick: (ContentListModel) -> Unit,
) {
	if (videos.isEmpty() && filters.isEmpty()) return
	val activity = LocalContext.current.findActivity() as? FragmentActivity
	Column(modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
		if (filters.isNotEmpty()) {
			Text(
				text = "Filters",
				style = MaterialTheme.typography.titleMedium,
				modifier = Modifier.padding(horizontal = outerHorizontalPadding),
			)
			LazyRow(
				contentPadding = PaddingValues(horizontal = outerHorizontalPadding),
				horizontalArrangement = Arrangement.spacedBy(8.dp),
				modifier = Modifier.padding(top = 8.dp),
			) {
				items(filters, key = { it.manga.publicUrl }) { item ->
					Surface(
						shape = RoundedCornerShape(50),
						color = MaterialTheme.colorScheme.surfaceVariant,
						modifier = Modifier.clickable { onFilterClick(item) },
					) {
						Text(
							text = item.manga.title,
							style = MaterialTheme.typography.labelLarge,
							maxLines = 1,
							overflow = TextOverflow.Ellipsis,
							modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
						)
					}
				}
			}
		}
		if (videos.isNotEmpty()) {
			Text(
				text = "Videos (${videos.size})",
				style = MaterialTheme.typography.titleMedium,
				modifier = Modifier.padding(horizontal = outerHorizontalPadding, vertical = 8.dp),
			)
			videos.chunked(3).forEach { rowVideos ->
				Row(
					modifier = Modifier
						.fillMaxWidth()
						.padding(horizontal = outerHorizontalPadding, vertical = 4.dp),
					horizontalArrangement = Arrangement.spacedBy(8.dp),
				) {
					rowVideos.forEach { chapter ->
						VideoPosterCard(
							chapter = chapter,
							modifier = Modifier.weight(1f),
							onClick = { activity?.router?.openVideo(manga, chapter.id) },
						)
					}
					repeat(3 - rowVideos.size) {
						Spacer(modifier = Modifier.weight(1f))
					}
				}
			}
		}
	}
}

@Composable
private fun VideoPosterCard(
	chapter: ContentChapter,
	modifier: Modifier = Modifier,
	onClick: () -> Unit,
) {
	val poster = CloudstreamMetadataCodec.decodeEpisode(chapter.sourceData)?.posterUrl
	Column(modifier = modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick)) {
		AsyncImage(
			model = poster,
			contentDescription = chapter.title.orEmpty(),
			contentScale = ContentScale.Crop,
			modifier = Modifier
				.fillMaxWidth()
				.height(120.dp)
				.clip(RoundedCornerShape(8.dp)),
		)
		Text(
			text = chapter.title.orEmpty(),
			style = MaterialTheme.typography.bodySmall,
			maxLines = 2,
			overflow = TextOverflow.Ellipsis,
			modifier = Modifier.padding(top = 4.dp),
		)
	}
}
