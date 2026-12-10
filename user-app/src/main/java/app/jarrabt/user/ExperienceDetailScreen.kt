package app.jarrabt.user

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
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.jarrabt.auth.AuthState
import app.jarrabt.data.Experience
import app.jarrabt.data.ShareKind
import coil3.compose.AsyncImage

/**
 * edit.md §4: one experience in full: photos, the whole text, author, date, the place (tappable), and the actions: like (the shared
 * [LikeButton], so the count matches every other screen), comments, save the experience, share (its own deep link).
 */
@Composable
fun ExperienceDetailScreen(
    experienceId: String, session: AuthState.SignedIn, onBack: () -> Unit,
    onOpenPlace: (String) -> Unit, onOpenComments: (String) -> Unit,
) {
    val vm: ExperienceDetailViewModel = viewModel(key = "experience-$experienceId-${session.uid}") {
        ExperienceDetailViewModel(experienceId, if (session.isGuest) "" else session.uid)
    }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val blocked by BlockList.ids.collectAsStateWithLifecycle()
    val exp = ui.experience?.takeIf { it.userId !in blocked } // a blocked author's content is hidden everywhere (the app only hides it)

    RefreshBox(loading = ui.loading, onRefresh = vm::load, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState())) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = onBack) { Text(stringResource(R.string.btn_back)) }
                if (exp != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ShareButton(ShareKind.EXPERIENCE, exp.id, exp.placeName, exp.userName)
                        SafetyMenu("experience", exp.id, exp.userId, session)
                    }
                }
            }
            when {
                ui.loading -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                ui.failed -> Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    LoadErrorText("experience.load")
                    Button(onClick = vm::load) { Text(stringResource(R.string.retry)) }
                }
                exp == null -> Text(stringResource(R.string.exp_detail_unavailable), modifier = Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error)
                else -> ExperienceDetailBody(
                    exp, session, saved = ui.saved, saveBusy = ui.saveBusy, saveFailed = ui.saveFailed,
                    onToggleSaved = vm::toggleSaved, onOpenPlace = { onOpenPlace(exp.placeId) }, onOpenComments = { onOpenComments(exp.id) },
                )
            }
        }
    }
}

@Composable
private fun ExperienceDetailBody(
    e: Experience, session: AuthState.SignedIn, saved: Boolean, saveBusy: Boolean, saveFailed: Boolean,
    onToggleSaved: () -> Unit, onOpenPlace: () -> Unit, onOpenComments: () -> Unit,
) {
    var viewing by remember { mutableStateOf<Int?>(null) }
    // Photos at a comfortable size, one under the other (a 1:1 frame each; a tap opens the zoomable viewer).
    e.photos.forEachIndexed { i, url ->
        AsyncImage(
            model = url, contentDescription = stringResource(R.string.exp_photo_n, i + 1), contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxWidth().aspectRatio(1f).clickable(onClickLabel = stringResource(R.string.viewer_open)) { viewing = i },
        )
    }
    viewing?.let { ImageViewerDialog(e.photos, it) { viewing = null } }
    if (VIDEO_ENABLED_IN_DETAIL) e.videos.forEachIndexed { i, url ->
        app.jarrabt.core.designsystem.InlineVideo(url, stringResource(R.string.video_play), stringResource(R.string.video_error), posterUrl = e.videoThumbs.getOrNull(i))
    }
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // The place name opens the place page.
        Text(
            e.placeName, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.heightIn(min = 48.dp).clickable(onClick = onOpenPlace),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            val openAuthor = LocalOpenAuthor.current
            if (openAuthor != null && e.userId.isNotBlank()) {
                Text(
                    e.userName, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.heightIn(min = 48.dp).clickable(onClickLabel = stringResource(R.string.author_open)) { openAuthor(e.userId) },
                )
            } else Text(e.userName, style = MaterialTheme.typography.titleSmall)
            // The star rating is the user's `ratings` document (a copy of it lives in the experience for display only).
            Stars(e.rating, size = 18)
        }
        if (e.createdAtMillis > 0) Text(stringResource(R.string.exp_detail_posted, formatDate(e.createdAtMillis)), style = MaterialTheme.typography.bodySmall)
        if (e.text.isNotBlank()) Text(e.text, style = MaterialTheme.typography.bodyLarge)
        val tagLabels = e.tags.mapNotNull { experienceTagLabelRes(it) }.map { stringResource(it) }
        if (tagLabels.isNotEmpty()) Text(tagLabels.joinToString(" · "), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            LikeButton(e.id, e.likeCount, session, authorId = e.userId)
            TextButton(onClick = onOpenComments) { Text(stringResource(R.string.comments_count, e.commentCount.toInt())) }
        }
        if (!session.isGuest) {
            if (saved) OutlinedButton(onClick = onToggleSaved, enabled = !saveBusy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.exp_unsave)) }
            else Button(onClick = onToggleSaved, enabled = !saveBusy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.exp_save)) }
            if (saveFailed) Text(stringResource(R.string.err_action), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** Video follows the same master switch as the cards (paused by decision, see `VIDEO_ENABLED`). */
private val VIDEO_ENABLED_IN_DETAIL get() = app.jarrabt.data.VIDEO_ENABLED
