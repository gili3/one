package app.jarrabt.user

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.jarrabt.auth.AuthState
import app.jarrabt.core.designsystem.jarrabtGradient
import app.jarrabt.data.Experience
import app.jarrabt.data.authorDisplayName
import app.jarrabt.data.authorInitial
import coil3.compose.AsyncImage

/**
 * Batch 6: opens an author's public profile from a tapped name. Provided by [UserHome]; `null` where no profile screen exists
 * (the name is then plain text).
 */
val LocalOpenAuthor = staticCompositionLocalOf<((String) -> Unit)?> { null }

/**
 * An author's public profile: picture (only a moderator-kept one), name, bio, member since, published count and their published
 * experiences (newest first), with report / block through the usual menu. Never shows an email: none is stored on the profile.
 */
@Composable
fun AuthorProfileScreen(authorId: String, session: AuthState.SignedIn, onBack: () -> Unit, onOpenPlace: (String) -> Unit) {
    BackHandler(onBack = onBack)
    val vm: AuthorProfileViewModel = viewModel(key = "author-$authorId") { AuthorProfileViewModel(authorId) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val blocked by BlockList.ids.collectAsStateWithLifecycle()
    val isBlocked = authorId in blocked

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.btn_back))
            }
            Text(stringResource(R.string.author_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f))
            SafetyMenu("user", authorId, authorId, session)
        }
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val profile = ui.profile
            if (profile != null) item(key = "header") { AuthorHeader(profile, ui.publishedCount) }
            when {
                ui.loading -> item(key = "loading") { Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
                ui.error != null && ui.items.isEmpty() -> item(key = "error") {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        LoadErrorText("author.load")
                        OutlinedButton(onClick = vm::load, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.retry)) }
                    }
                }
                ui.notFound -> item(key = "none") { Text(stringResource(R.string.author_not_found), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                isBlocked -> item(key = "blocked") { Text(stringResource(R.string.author_blocked_note), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                ui.items.isEmpty() -> item(key = "empty") { Text(stringResource(R.string.author_empty), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                else -> {
                    items(ui.items, key = { "a-" + it.id }) { e -> AuthorExperienceRow(e, onOpenPlace) }
                    item(key = "more") {
                        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            when {
                                ui.loadingMore -> CircularProgressIndicator()
                                ui.error != null -> {
                                    LoadErrorText("author.more")
                                    OutlinedButton(onClick = vm::loadMore, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.retry)) }
                                }
                                !ui.endReached -> OutlinedButton(onClick = vm::loadMore, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.load_more)) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AuthorHeader(p: app.jarrabt.data.AuthorProfile, published: Int?) {
    val name = authorDisplayName(p.displayName) ?: stringResource(R.string.myexp_place_unknown)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(72.dp).clip(CircleShape), contentAlignment = Alignment.Center) {
            if (p.avatarUrl != null) {
                AsyncImage(model = p.avatarUrl, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                Box(Modifier.fillMaxSize().jarrabtGradient(), contentAlignment = Alignment.Center) {
                    Text(authorInitial(name), style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            if (p.memberSinceMillis > 0) Text(stringResource(R.string.author_member_since, formatDate(p.memberSinceMillis)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (published != null) Text(stringResource(R.string.author_published_count, published), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (p.bio.isNotBlank()) Text(p.bio, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp))
}

@Composable
private fun AuthorExperienceRow(e: Experience, onOpenPlace: (String) -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            TextButton(onClick = { onOpenPlace(e.placeId) }, contentPadding = PaddingValues(0.dp), modifier = Modifier.heightIn(min = 48.dp)) {
                Text(e.placeName.ifBlank { stringResource(R.string.myexp_place_unknown) }, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Stars(e.rating, size = 16)
                if (e.createdAtMillis > 0) Text(formatDate(e.createdAtMillis), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (e.text.isNotBlank()) Text(e.text, style = MaterialTheme.typography.bodyMedium, maxLines = 4, overflow = TextOverflow.Ellipsis)
            e.photos.firstOrNull()?.let { url ->
                AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().heightIn(max = 160.dp).clip(MaterialTheme.shapes.medium))
            }
        }
    }
}
