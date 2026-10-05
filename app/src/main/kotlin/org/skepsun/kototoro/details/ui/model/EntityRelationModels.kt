package org.skepsun.kototoro.details.ui.model

import androidx.annotation.StringRes
import org.skepsun.kototoro.scrobbling.common.domain.model.ScrobblerService
import org.skepsun.kototoro.tracking.discovery.domain.EntityType

data class EntityRelationSection(
    @StringRes val titleRes: Int? = null,
    val title: String? = null,
    val items: List<EntityRelationItem>,
)

/**
 * The reading-source context a relation item was rendered from.
 *
 * Catalogue ids alone cannot open pages: this carries enough of the originating manga to resolve
 * the same readable chapter the details screen would open.
 */
data class PornhwaDbReadingTarget(
    val mangaId: Long,
    val workId: Long,
    val branch: String?,
)

data class EntityRelationItem(
    val stableKey: String,
    val name: String,
    val coverUrl: String?,
    val type: EntityType? = null,
    val subtitle: String? = null,
    val supportingText: String? = null,
    val detailLines: List<String> = emptyList(),
    val trackingService: ScrobblerService? = null,
    val remoteId: Long? = null,
    val url: String? = null,
    /**
     * PornhwaDB character id, set only for items backed by the local catalogue rather than a
     * tracking provider. Drives the appearances screen when [trackingService] is null.
     */
    val characterId: Long? = null,
)
