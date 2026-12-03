package app.jarrabt.user

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import app.jarrabt.data.PlaceSuggestion
import app.jarrabt.data.SuggestionStatus

/** The user's own suggestions with their state; a rejected one shows the reviewer's reason, an approved one opens the new place. */
@Composable
fun MySuggestionsScreen(session: AuthState.SignedIn, onBack: () -> Unit, onSuggest: () -> Unit, onOpenPlace: (String) -> Unit) {
    val vm: MySuggestionsViewModel = viewModel(key = "my-suggestions-${session.uid}") { MySuggestionsViewModel(session.uid) }
    val ui by vm.ui.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize().systemBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text(stringResource(R.string.btn_back)) }
            OutlinedButton(onClick = vm::load, enabled = !ui.loading) { Text(stringResource(R.string.retry)) }
        }
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item { Text(stringResource(R.string.sug_mine), style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary) }
            items(ui.items, key = { it.id }) { s -> SuggestionCard(s, onOpenPlace) }
            item {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    when {
                        ui.loading -> CircularProgressIndicator()
                        ui.error != null -> Text(stringResource(ui.error!!), color = MaterialTheme.colorScheme.error)
                        ui.items.isEmpty() -> {
                            Text(stringResource(R.string.sug_mine_empty))
                            Button(onClick = onSuggest) { Text(stringResource(R.string.sug_entry)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SuggestionCard(s: PlaceSuggestion, onOpenPlace: (String) -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(s.name, style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                AssistChip(
                    onClick = {},
                    label = {
                        Text(stringResource(when (s.status) {
                            SuggestionStatus.APPROVED -> R.string.sug_status_approved
                            SuggestionStatus.REJECTED -> R.string.sug_status_rejected
                            else -> R.string.sug_status_pending
                        }))
                    },
                )
                if (s.createdAtMillis > 0) Text(formatDate(s.createdAtMillis), style = MaterialTheme.typography.bodySmall)
            }
            if (s.status == SuggestionStatus.REJECTED && s.rejectReason.isNotBlank()) {
                Text(stringResource(R.string.sug_reject_reason, s.rejectReason), style = MaterialTheme.typography.bodyMedium)
            }
            if (s.status == SuggestionStatus.APPROVED && s.placeId.isNotBlank()) {
                OutlinedButton(onClick = { onOpenPlace(s.placeId) }) { Text(stringResource(R.string.sug_view_place)) }
            }
        }
    }
}
