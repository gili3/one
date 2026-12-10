package app.jarrabt.user

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.jarrabt.auth.AuthState

/**
 * edit.md §9 `LikeButton`: the heart with its count. The tap is instant (optimistic) and goes back if the server refuses; the count
 * comes from the shared [LikeStore] state, so the same experience shows the same number on the home screen, the place page and the
 * detail screen. [serverCount] is the count of the experience as this screen loaded it.
 */
@Composable
fun LikeButton(experienceId: String, serverCount: Long, session: AuthState.SignedIn, modifier: Modifier = Modifier, authorId: String = "") {
    // edit.md §6: nobody likes their own experience (the rules refuse it too); the author just sees the count.
    val own = authorId.isNotBlank() && authorId == session.uid
    val like: LikeViewModel = viewModel(key = "like-$experienceId") { LikeViewModel(experienceId, session.uid, session.isGuest) }
    val l by like.ui.collectAsStateWithLifecycle()
    val count = l.countFor(serverCount)
    val label = stringResource(R.string.a11y_like_count, count.toInt())
    val state = stringResource(if (l.liked) R.string.a11y_liked else R.string.a11y_not_liked)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        TextButton(onClick = { like.toggle(serverCount) }, enabled = !own, modifier = Modifier.semantics { contentDescription = label; stateDescription = state }) {
            Icon(if (l.liked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("$count")
        }
        l.error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    }
}
