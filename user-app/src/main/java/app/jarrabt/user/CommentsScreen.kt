package app.jarrabt.user

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.jarrabt.auth.AuthState
import app.jarrabt.data.threadComments

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommentsScreen(experienceId: String, session: AuthState.SignedIn, onBack: () -> Unit) {
    val vm: CommentsViewModel = viewModel(key = "comments-$experienceId") { CommentsViewModel(experienceId, session.uid) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val blocked by BlockList.ids.collectAsStateWithLifecycle()
    val rows = remember(ui.comments, blocked) { threadComments(ui.comments, blocked) }

    Column(Modifier.fillMaxSize().systemBarsPadding().imePadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = onBack) { Text(stringResource(R.string.btn_back)) }
        Text(stringResource(R.string.comments_title), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)

        PullToRefreshBox(isRefreshing = ui.refreshing, onRefresh = vm::refresh, modifier = Modifier.weight(1f)) {
            LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!ui.endReached && ui.comments.isNotEmpty()) item(key = "older") {
                    OutlinedButton(onClick = vm::loadOlder, enabled = !ui.loadingOlder, modifier = Modifier.fillMaxWidth()) {
                        if (ui.loadingOlder) CircularProgressIndicator(Modifier.padding(2.dp)) else Text(stringResource(R.string.comments_older))
                    }
                }
                items(rows, key = { it.comment.id }) { row ->
                    val c = row.comment
                    val mine = c.userId == session.uid
                    Card(
                        Modifier.fillMaxWidth().padding(start = if (row.isReply) 24.dp else 0.dp),
                        colors = if (row.isReply) CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant) else CardDefaults.cardColors(),
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(c.userName, style = MaterialTheme.typography.titleSmall)
                                SafetyMenu("comment", c.id, c.userId, session)
                            }
                            if (ui.editingId == c.id) {
                                OutlinedTextField(value = ui.editText, onValueChange = vm::setEditText, modifier = Modifier.fillMaxWidth(), maxLines = 5)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(onClick = vm::saveEdit, enabled = ui.editText.isNotBlank() && !ui.saving) { Text(stringResource(R.string.comments_save)) }
                                    TextButton(onClick = vm::cancelEdit) { Text(stringResource(R.string.btn_cancel)) }
                                }
                            } else {
                                Text(c.text)
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    if (c.createdAtMillis > 0) Text(formatDate(c.createdAtMillis), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                    else Box(Modifier.weight(1f))
                                    if (!session.isGuest) TextButton(onClick = { vm.startReply(c) }) { Text(stringResource(R.string.comments_reply)) }
                                    if (mine) {
                                        TextButton(onClick = { vm.startEdit(c) }) { Text(stringResource(R.string.comments_edit)) }
                                        TextButton(onClick = { vm.delete(c) }) { Text(stringResource(R.string.comments_delete), color = MaterialTheme.colorScheme.error) }
                                    }
                                }
                            }
                        }
                    }
                }
                item(key = "footer") {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        when {
                            ui.loading -> CircularProgressIndicator()
                            ui.error != null -> {
                                LoadErrorText("comments.load", ui.error!!)
                                Button(onClick = vm::load) { Text(stringResource(R.string.retry)) }
                            }
                            rows.isEmpty() -> Text(stringResource(R.string.comments_empty))
                        }
                    }
                }
            }
        }

        ui.actionError?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }

        if (session.isGuest) {
            Text(stringResource(R.string.comments_guest), style = MaterialTheme.typography.bodySmall)
        } else {
            ui.replyTo?.let { r ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.comments_replying_to, r.userName), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    TextButton(onClick = vm::cancelReply) { Text(stringResource(R.string.btn_cancel)) }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = ui.input, onValueChange = vm::setInput, modifier = Modifier.weight(1f),
                    label = { Text(stringResource(if (ui.replyTo != null) R.string.comments_reply_hint else R.string.comments_hint)) }, maxLines = 3,
                )
                Button(onClick = vm::send, enabled = ui.input.isNotBlank() && !ui.sending) { Text(stringResource(R.string.comments_send)) }
            }
        }
    }
}
