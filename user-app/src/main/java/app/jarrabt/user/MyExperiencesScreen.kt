package app.jarrabt.user

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.jarrabt.auth.AuthState
import app.jarrabt.data.Experience
import app.jarrabt.data.MyExperienceState
import app.jarrabt.data.canDeleteMine
import app.jarrabt.data.canEditMine
import app.jarrabt.data.myExperienceState
import app.jarrabt.data.visibleRejectReason

/**
 * «تجاربي»: every experience the user wrote with its state (قيد المراجعة · منشورة · لم تُنشر · مخفية). A rejected one shows the
 * reviewer's reason and offers «تعديل وإعادة إرسال» (an edit goes back to review); the place name opens the place.
 */
@Composable
fun MyExperiencesScreen(
    session: AuthState.SignedIn,
    onBack: () -> Unit,
    onOpenPlace: (String) -> Unit,
    onEdit: (String) -> Unit,
) {
    val vm: MyExperiencesViewModel = viewModel(key = "my-experiences-${session.uid}") { MyExperiencesViewModel(session.uid) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    // The view model outlives the screen: reload on every visit (coming back from the form after an edit or delete).
    LaunchedEffect(Unit) { vm.load() }
    var confirm by remember { mutableStateOf<Experience?>(null) }

    Column(Modifier.fillMaxSize().systemBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.btn_back)) }
            OutlinedButton(onClick = vm::load, enabled = !ui.loading, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.retry)) }
        }
        RefreshBox(loading = ui.loading, onRefresh = vm::load, modifier = Modifier.weight(1f)) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item { Text(stringResource(R.string.myexp_title), style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary) }
                ui.actionError?.let { msg -> item { Text(stringResource(msg), color = MaterialTheme.colorScheme.error) } }
                items(ui.items, key = { it.id }) { e ->
                    ExperienceRow(e, busy = ui.deletingId == e.id, onOpenPlace = onOpenPlace, onEdit = onEdit, onDelete = { confirm = e })
                }
                item {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        when {
                            ui.loading || ui.loadingMore -> CircularProgressIndicator()
                            ui.error != null -> {
                                LoadErrorText("myexp.load", ui.error!!)
                                OutlinedButton(onClick = { if (ui.items.isEmpty()) vm.load() else vm.loadMore() }, modifier = Modifier.heightIn(min = 48.dp)) {
                                    Text(stringResource(R.string.retry))
                                }
                            }
                            ui.items.isEmpty() -> Text(stringResource(R.string.myexp_empty), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            !ui.endReached -> OutlinedButton(onClick = vm::loadMore, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                                Text(stringResource(R.string.myexp_load_more))
                            }
                        }
                    }
                }
            }
        }
    }

    confirm?.let { e ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(stringResource(R.string.exp_delete)) },
            text = { Text(stringResource(R.string.exp_delete_confirm)) },
            confirmButton = { TextButton(onClick = { confirm = null; vm.delete(e) }) { Text(stringResource(R.string.btn_ok)) } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text(stringResource(R.string.btn_cancel)) } },
        )
    }
}

@Composable
private fun ExperienceRow(e: Experience, busy: Boolean, onOpenPlace: (String) -> Unit, onEdit: (String) -> Unit, onDelete: () -> Unit) {
    val state = myExperienceState(e.status)
    val reason = visibleRejectReason(e.status, e.rejectReason)
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            TextButton(onClick = { onOpenPlace(e.placeId) }, contentPadding = PaddingValues(0.dp), modifier = Modifier.heightIn(min = 48.dp)) {
                Text(e.placeName.ifBlank { stringResource(R.string.myexp_place_unknown) }, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Stars(e.rating, size = 18)
                StateBadge(state)
                if (e.createdAtMillis > 0) Text(formatDate(e.createdAtMillis), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (e.text.isNotBlank()) Text(e.text, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            when (state) {
                MyExperienceState.REJECTED -> Text(
                    if (reason != null) stringResource(R.string.exp_reject_reason, reason) else stringResource(R.string.myexp_rejected_no_reason),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error,
                )
                MyExperienceState.PENDING -> Text(stringResource(R.string.myexp_pending_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                MyExperienceState.HIDDEN -> Text(stringResource(R.string.myexp_hidden_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                MyExperienceState.PUBLISHED -> Unit
            }
            if (canEditMine(e.status) || canDeleteMine(e.status)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (canEditMine(e.status)) {
                        val label = if (state == MyExperienceState.REJECTED) R.string.myexp_edit_resend else R.string.myexp_edit
                        if (state == MyExperienceState.REJECTED) {
                            Button(onClick = { onEdit(e.placeId) }, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(label)) }
                        } else {
                            OutlinedButton(onClick = { onEdit(e.placeId) }, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(label)) }
                        }
                    }
                    if (canDeleteMine(e.status)) {
                        TextButton(onClick = onDelete, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) {
                            if (busy) CircularProgressIndicator(Modifier.padding(end = 4.dp), strokeWidth = 2.dp)
                            Text(stringResource(R.string.myexp_delete), color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StateBadge(state: MyExperienceState) {
    val (label, container, content) = when (state) {
        MyExperienceState.PUBLISHED -> Triple(R.string.myexp_state_published, MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
        MyExperienceState.REJECTED -> Triple(R.string.myexp_state_rejected, MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)
        MyExperienceState.HIDDEN -> Triple(R.string.myexp_state_hidden, MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant)
        MyExperienceState.PENDING -> Triple(R.string.myexp_state_pending, MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer)
    }
    Surface(color = container, shape = RoundedCornerShape(50)) {
        Text(stringResource(label), color = content, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
    }
}
