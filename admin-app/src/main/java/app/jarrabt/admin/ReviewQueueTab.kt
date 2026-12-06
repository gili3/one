package app.jarrabt.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import java.text.DateFormat
import java.util.Date

/**
 * T26: comments and profile pictures that no moderator has looked at yet (post-publication review: they are already visible).
 * «إبقاء» marks what the moderator saw as reviewed; «إزالة» hides the comment or takes the picture off the profile, with a reason.
 */
@Composable
fun ReviewQueueTab(snackbar: SnackbarHostState, vm: ReviewQueueViewModel = viewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    ActionErrorSnackbar(ui.error, snackbar)
    var removing by remember { mutableStateOf<ReviewItem?>(null) }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.review_title, countLabel(ui.items.size, ui.endReached)),
                    style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary,
                )
                OutlinedButton(onClick = vm::load, enabled = !ui.loading) { Text(stringResource(R.string.mod_refresh)) }
            }
            Text(
                stringResource(R.string.review_hint), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp),
            )
            LazyRow(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(ReviewFilter.entries) { f ->
                    FilterChip(
                        selected = ui.filter == f, onClick = { vm.select(f) },
                        label = {
                            Text(stringResource(when (f) {
                                ReviewFilter.ALL -> R.string.review_filter_all
                                ReviewFilter.COMMENTS -> R.string.review_filter_comments
                                ReviewFilter.AVATARS -> R.string.review_filter_avatars
                            }))
                        },
                    )
                }
            }
            // A failed decision is shown as a Snackbar; a load failure stays inline.
            ui.error?.takeIf { it == R.string.err_load }?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp)) }
        }
        items(ui.items, key = { it.id }) { item ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val isComment = item.kind == REVIEW_KIND_COMMENT
                    Text(
                        stringResource(if (isComment) R.string.review_kind_comment else R.string.review_kind_avatar),
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        "${item.userName} · ${DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(item.queuedAtMillis))}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (isComment) {
                        Text(item.text)
                    } else if (item.photoUrl.isNotBlank()) {
                        AsyncImage(
                            model = item.photoUrl, contentDescription = stringResource(R.string.review_avatar_desc, item.userName),
                            contentScale = ContentScale.Crop, modifier = Modifier.size(120.dp).clip(CircleShape),
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (vm.isOwn(item)) {
                            Text(stringResource(R.string.review_own), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else {
                            Button(onClick = { vm.keep(item) }, enabled = ui.busyId == null) { Text(stringResource(R.string.review_keep)) }
                            OutlinedButton(onClick = { removing = item }, enabled = ui.busyId == null) { Text(stringResource(R.string.review_remove)) }
                        }
                        if (ui.busyId == item.id) CircularProgressIndicator(Modifier.height(20.dp).width(20.dp), strokeWidth = 2.dp)
                    }
                }
            }
        }
        item {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    ui.loading -> CircularProgressIndicator()
                    ui.error != null && ui.items.isEmpty() ->
                        Button(onClick = vm::load) { Text(stringResource(R.string.mod_refresh)) }
                    ui.error != null && !ui.endReached ->
                        OutlinedButton(onClick = vm::loadMore) { Text(stringResource(R.string.btn_load_more)) }
                    ui.items.isEmpty() -> Text(stringResource(R.string.review_empty))
                    ui.loadingMore -> CircularProgressIndicator()
                    !ui.endReached -> OutlinedButton(onClick = vm::loadMore) { Text(stringResource(R.string.btn_load_more)) }
                }
            }
        }
    }

    removing?.let { target ->
        var reason by remember(target.id) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text(stringResource(if (target.kind == REVIEW_KIND_COMMENT) R.string.review_remove_comment_title else R.string.review_remove_avatar_title)) },
            text = {
                OutlinedTextField(
                    value = reason, onValueChange = { reason = it.take(300) }, modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.mod_reason)) },
                )
            },
            confirmButton = {
                TextButton(enabled = reason.isNotBlank(), onClick = { vm.remove(target, reason); removing = null }) {
                    Text(stringResource(R.string.review_remove))
                }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text(stringResource(R.string.btn_cancel)) } },
        )
    }
}
