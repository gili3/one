package app.jarrabt.user

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.jarrabt.core.designsystem.jarrabtGradient
import app.jarrabt.data.Experience
import app.jarrabt.data.Place
import coil3.compose.AsyncImage

/*
 * edit.md §9 shared components. One place for the card shape, the gaps and the heading style, so the home screen, the place page and
 * the «عرض الكل» lists look the same (edit.md §1: unified corner radius, section spacing and heading sizes).
 */

/** Gap between two sections, and between a section heading and its content. */
internal val SectionGap = 14.dp
internal val SectionContentGap = 10.dp

/** Widths of the horizontal cards. 1:1 and 16:9 images keep their ratio at any width, so they are never squeezed. */
internal val SquareCardWidth = 220.dp
internal val WideCardWidth = 280.dp

/** Section heading with the optional «عرض الكل» button at the end (RTL/LTR follow the layout direction). */
@Composable
internal fun SectionHeader(title: String, onViewAll: (() -> Unit)? = null, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        if (onViewAll != null) {
            TextButton(onClick = onViewAll, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.view_all)) }
        }
    }
}

/**
 * edit.md §2.1 `ExperienceCardSquare`: photo 1:1, the place name under it (opens the place), stars when the experience has them, author
 * and date, then one or two lines of text. Tapping the card opens the experience; the place name opens the place.
 */
@Composable
internal fun ExperienceCardSquare(
    e: Experience, onOpen: () -> Unit, onOpenPlace: () -> Unit, modifier: Modifier = Modifier.width(SquareCardWidth),
    /** Optional extra row under the text (the Explore list puts the like button here). */
    footer: (@Composable () -> Unit)? = null,
) {
    Card(modifier.clickable(onClick = onOpen)) {
        Column {
            AsyncImage(
                model = e.photos.firstOrNull { it.isNotBlank() }, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().aspectRatio(1f),
            )
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    e.placeName.ifBlank { stringResource(R.string.myexp_place_unknown) }, style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable(onClick = onOpenPlace).heightIn(min = 32.dp),
                )
                if (e.rating > 0) Stars(e.rating, size = 16)
                Text(authorLine(e), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (e.text.isNotBlank()) Text(e.text, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                footer?.invoke()
            }
        }
    }
}

@Composable
private fun authorLine(e: Experience): String =
    if (e.createdAtMillis > 0) "${e.userName} · ${formatDate(e.createdAtMillis)}" else e.userName

/**
 * edit.md §2.2 `PlaceCardWide`: image 16:9 (cover, else first official photo, else logo, else the first letter on the brand gradient),
 * name, category and, when [showRating], the stars with the average and count. A place with no ratings never gets stars: pass
 * `showRating = false` (the «أماكن جديدة» strip) and a «جديد» label shows instead.
 */
@Composable
internal fun PlaceCardWide(
    place: Place, categoryName: String?, showRating: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier.width(WideCardWidth),
) {
    val cover = place.coverUrl.ifBlank { place.photos.firstOrNull().orEmpty() }
    Card(modifier.clickable(onClick = onClick)) {
        Column {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
                when {
                    cover.isNotBlank() -> {
                        AsyncImage(model = cover, contentDescription = place.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        if (place.logoUrl.isNotBlank()) {
                            AsyncImage(
                                model = place.logoUrl, contentDescription = null, contentScale = ContentScale.Crop,
                                modifier = Modifier.align(Alignment.BottomStart).padding(10.dp).size(40.dp)
                                    .clip(CircleShape).background(MaterialTheme.colorScheme.surface).padding(2.dp).clip(CircleShape),
                            )
                        }
                    }
                    else -> Box(Modifier.fillMaxSize().jarrabtGradient(), contentAlignment = Alignment.Center) {
                        if (place.logoUrl.isNotBlank()) {
                            AsyncImage(
                                model = place.logoUrl, contentDescription = place.name, contentScale = ContentScale.Crop,
                                modifier = Modifier.size(72.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surface).padding(3.dp).clip(CircleShape),
                            )
                        } else {
                            Text(place.name.take(1), style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(place.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                categoryName?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                if (showRating && place.ratingCount > 0) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Stars(Math.round(place.ratingAvg).toInt().coerceIn(1, 5), size = 16)
                        Text(ratingText(place), style = MaterialTheme.typography.bodySmall)
                    }
                } else if (!showRating) {
                    Text(stringResource(R.string.home_new_badge), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.secondary)
                }
            }
        }
    }
}

/** edit.md §9 `EmptyState`: a centred message with up to two actions; used where a list can be empty and the screen must not look broken. */
@Composable
internal fun EmptyState(message: String, modifier: Modifier = Modifier, actions: @Composable () -> Unit = {}) {
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLowest) {
        Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            actions()
        }
    }
}
