package org.skepsun.kototoro.details.ui.compose

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Sort
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import org.skepsun.kototoro.cloudstream.runtime.CloudstreamMetadataCodec
import org.skepsun.kototoro.list.ui.model.ContentListModel
import org.skepsun.kototoro.parsers.model.Content
import org.skepsun.kototoro.parsers.model.ContentChapter

private enum class ProfileSortMode(val label: String) {
	SOURCE("Source order"),
	TITLE_ASC("Title A-Z"),
	TITLE_DESC("Title Z-A"),
	NEWEST("Newest first"),
	OLDEST("Oldest first"),
}

/**
 * Actress profile body for Cloudstream sources: her videos as poster cards (tapping one opens
 * that video's own page) with Filter + Sort controls on the Videos header row. Filters and
 * source sorts reload the profile in place; quick sorts reorder the loaded videos instantly.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ActressProfileSection(
	manga: Content,
	videos: List<ContentChapter>,
	filters: List<ContentListModel>,
	outerHorizontalPadding: Dp,
	onFilterClick: (ContentListModel) -> Unit,
	onVideoClick: (ContentChapter) -> Unit,
) {
	if (videos.isEmpty() && filters.isEmpty()) return
	var showFilters by remember { mutableStateOf(false) }
	var sortExpanded by remember { mutableStateOf(false) }
	var sortMode by remember { mutableStateOf(ProfileSortMode.SOURCE) }

	val filterItems = filters.filter { !it.manga.title.startsWith("Sort:", ignoreCase = true) }
	val sortItems = filters.filter { it.manga.title.startsWith("Sort:", ignoreCase = true) }
	val displayedVideos = remember(videos, sortMode) {
		when (sortMode) {
			ProfileSortMode.SOURCE -> videos
			ProfileSortMode.TITLE_ASC -> videos.sortedBy { it.title?.lowercase().orEmpty() }
			ProfileSortMode.TITLE_DESC -> videos.sortedByDescending { it.title?.lowercase().orEmpty() }
			ProfileSortMode.NEWEST -> videos.sortedByDescending { it.uploadDate }
			ProfileSortMode.OLDEST -> videos.sortedBy { it.uploadDate }
		}
	}

	Column(modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
		Row(
			modifier = Modifier
				.fillMaxWidth()
				.padding(horizontal = outerHorizontalPadding, vertical = 8.dp),
			verticalAlignment = Alignment.CenterVertically,
		) {
			Text(
				text = "Videos (${displayedVideos.size})",
				style = MaterialTheme.typography.titleMedium,
			)
			Spacer(modifier = Modifier.weight(1f))
			if (filters.isNotEmpty()) {
				AssistChip(
					onClick = { showFilters = !showFilters },
					label = { Text("Filter") },
					leadingIcon = {
						Icon(
							imageVector = Icons.Outlined.FilterList,
							contentDescription = null,
							modifier = Modifier.size(18.dp),
						)
					},
				)
				Spacer(modifier = Modifier.width(8.dp))
			}
			Box {
				AssistChip(
					onClick = { sortExpanded = true },
					label = { Text(sortMode.label) },
					leadingIcon = {
						Icon(
							imageVector = Icons.Outlined.Sort,
							contentDescription = null,
							modifier = Modifier.size(18.dp),
						)
					},
				)
				DropdownMenu(
					expanded = sortExpanded,
					onDismissRequest = { sortExpanded = false },
				) {
					ProfileSortMode.entries.forEach { mode ->
						DropdownMenuItem(
							text = { Text(mode.label) },
							leadingIcon = {
								if (mode == sortMode) {
									Icon(imageVector = Icons.Filled.Check, contentDescription = null)
								}
							},
							onClick = {
								sortMode = mode
								sortExpanded = false
							},
						)
					}
					if (sortItems.isNotEmpty()) {
						HorizontalDivider()
						sortItems.forEach { item ->
							DropdownMenuItem(
								text = { Text(item.manga.title.removePrefix("Sort:").trim()) },
								onClick = {
									sortExpanded = false
									onFilterClick(item)
								},
							)
						}
					}
				}
			}
		}

		if (showFilters && filters.isNotEmpty()) {
			if (filterItems.isNotEmpty()) {
				FilterChipGroup(label = "Filter", items = filterItems, outerHorizontalPadding = outerHorizontalPadding, onClick = onFilterClick)
			}
			if (sortItems.isNotEmpty()) {
				FilterChipGroup(label = "Sort", items = sortItems, outerHorizontalPadding = outerHorizontalPadding, onClick = onFilterClick)
			}
		}

		if (displayedVideos.isNotEmpty()) {
			displayedVideos.chunked(3).forEach { rowVideos ->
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
							onClick = { onVideoClick(chapter) },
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
private fun FilterChipGroup(
	label: String,
	items: List<ContentListModel>,
	outerHorizontalPadding: Dp,
	onClick: (ContentListModel) -> Unit,
) {
	Text(
		text = label,
		style = MaterialTheme.typography.titleSmall,
		modifier = Modifier.padding(horizontal = outerHorizontalPadding, vertical = 4.dp),
	)
	LazyRow(
		contentPadding = PaddingValues(horizontal = outerHorizontalPadding),
		horizontalArrangement = Arrangement.spacedBy(8.dp),
		modifier = Modifier.padding(top = 4.dp, bottom = 4.dp),
	) {
		items(items, key = { it.manga.publicUrl }) { item ->
			Surface(
				shape = RoundedCornerShape(50),
				color = MaterialTheme.colorScheme.surfaceVariant,
				modifier = Modifier.clickable { onClick(item) },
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
