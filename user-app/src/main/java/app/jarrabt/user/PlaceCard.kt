package app.jarrabt.user

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.jarrabt.core.designsystem.jarrabtGradient
import app.jarrabt.data.Place
import coil3.compose.AsyncImage
import java.util.Locale

@Composable
fun ratingText(place: Place): String =
    if (place.ratingCount == 0L) stringResource(R.string.no_rating)
    else stringResource(R.string.rating_fmt, String.format(Locale.US, "%.1f", place.ratingAvg), place.ratingCount.toInt())

/**
 * Discover / saved card. Top image: the official cover (falling back to the first official gallery photo);
 * with no cover at all, the logo (icon) is shown centred on the brand gradient, then the first letter of the name.
 * When both a cover and a logo exist, the logo also sits on the cover as a small round badge.
 */
@Composable
internal fun PlaceCard(place: Place, categoryName: String?, onClick: () -> Unit) {
    val cover = place.coverUrl.ifBlank { place.photos.firstOrNull().orEmpty() }
    Card(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Column {
            Box(Modifier.fillMaxWidth().height(160.dp)) {
                when {
                    cover.isNotBlank() -> {
                        AsyncImage(
                            model = cover, contentDescription = place.name, contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                        if (place.logoUrl.isNotBlank()) {
                            AsyncImage(
                                model = place.logoUrl, contentDescription = null, contentScale = ContentScale.Crop,
                                modifier = Modifier.align(Alignment.BottomStart).padding(10.dp).size(48.dp)
                                    .clip(CircleShape).background(MaterialTheme.colorScheme.surface).padding(2.dp).clip(CircleShape),
                            )
                        }
                    }
                    else -> Box(Modifier.fillMaxSize().jarrabtGradient(), contentAlignment = Alignment.Center) {
                        if (place.logoUrl.isNotBlank()) {
                            AsyncImage(
                                model = place.logoUrl, contentDescription = place.name, contentScale = ContentScale.Crop,
                                modifier = Modifier.size(96.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surface).padding(3.dp).clip(CircleShape),
                            )
                        } else {
                            Text(place.name.take(1), style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(place.name, style = MaterialTheme.typography.titleMedium)
                categoryName?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
                if (place.address.isNotBlank()) Text(place.address, style = MaterialTheme.typography.bodySmall)
                Text(ratingText(place), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
