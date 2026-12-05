package app.jarrabt.user

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.jarrabt.auth.AuthState

@Composable
fun CommentsScreen(experienceId: String, session: AuthState.SignedIn, onBack: () -> Unit) {
    val vm: CommentsViewModel = viewModel(key = "comments-$experienceId") { CommentsViewModel(experienceId, session.uid) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val blocked by BlockList.ids.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize().systemBarsPadding().imePadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = onBack) { Text(stringResource(R.string.btn_back)) }
        Text(stringResource(R.string.comments_title), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)

        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(ui.comments.filter { it.userId !in blocked }, key = { it.id }) { c ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(c.userName, style = MaterialTheme.typography.titleSmall)
                            SafetyMenu("comment", c.id, c.userId, session)
                            if (c.userId == session.uid) {
                                TextButton(onClick = { vm.delete(c) }) { Text(stringResource(R.string.exp_delete), color = MaterialTheme.colorScheme.error) }
                            }
                        }
                        Text(c.text)
                        if (c.createdAtMillis > 0) Text(formatDate(c.createdAtMillis), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            item {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    when {
                        ui.loading -> CircularProgressIndicator()
                        ui.error != null -> {
                            Text(stringResource(ui.error!!), color = MaterialTheme.colorScheme.error)
                            Button(onClick = vm::load) { Text(stringResource(R.string.retry)) }
                        }
                        ui.comments.isEmpty() -> Text(stringResource(R.string.comments_empty))
                    }
                }
            }
        }

        if (session.isGuest) {
            Text(stringResource(R.string.comments_guest), style = MaterialTheme.typography.bodySmall)
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = ui.input, onValueChange = vm::setInput, modifier = Modifier.weight(1f),
                    label = { Text(stringResource(R.string.comments_hint)) }, maxLines = 3,
                )
                Button(onClick = vm::send, enabled = ui.input.isNotBlank() && !ui.sending) { Text(stringResource(R.string.comments_send)) }
            }
        }
    }
}
