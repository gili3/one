package app.jarrabt.admin

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.jarrabt.data.PlaceSuggestion
import app.jarrabt.data.SuggestionStatus
import java.text.DateFormat
import java.util.Date

/**
 * Review queue for places suggested by users. Approving creates an active place (staff can refine it afterwards in the
 * places list); rejecting needs a reason that the author sees. [onApproved] lets the places list refresh.
 */
@Composable
fun SuggestionsScreen(onClose: () -> Unit, onApproved: () -> Unit, vm: SuggestionsViewModel = viewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var rejecting by remember { mutableStateOf<PlaceSuggestion?>(null) }

    LaunchedEffect(ui.approvedCount) { if (ui.approvedCount > 0) onApproved() }

    Column(Modifier.fillMaxSize().systemBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onClose) { Text(stringResource(R.string.btn_back)) }
            OutlinedButton(onClick = vm::load, enabled = !ui.loading) { Text(stringResource(R.string.mod_refresh)) }
        }
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Text(stringResource(R.string.sugr_title), style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
                ui.error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 4.dp)) }
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SuggestionFilter.entries.forEach { f ->
                        FilterChip(
                            selected = ui.filter == f, onClick = { vm.select(f) },
                            label = {
                                Text(stringResource(when (f) {
                                    SuggestionFilter.PENDING -> R.string.mod_filter_pending
                                    SuggestionFilter.APPROVED -> R.string.sugr_filter_approved
                                    SuggestionFilter.REJECTED -> R.string.sugr_filter_rejected
                                }))
                            },
                        )
                    }
                }
            }
            items(ui.items, key = { it.id }) { s ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(s.name, style = MaterialTheme.typography.titleMedium)
                        Text(
                            stringResource(
                                R.string.sugr_meta, ui.categoryNames[s.categoryId].orEmpty(), ui.cityNames[s.cityId].orEmpty(), s.userName,
                            ) + if (s.createdAtMillis > 0) " · ${DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(s.createdAtMillis))}" else "",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        if (s.address.isNotBlank()) Text(s.address)
                        if (s.phone.isNotBlank()) Text(s.phone, style = MaterialTheme.typography.bodySmall)
                        if (s.description.isNotBlank()) Text(s.description)
                        if (s.status == SuggestionStatus.REJECTED && s.rejectReason.isNotBlank()) {
                            Text(stringResource(R.string.sugr_reason_shown, s.rejectReason), color = MaterialTheme.colorScheme.error)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedButton(onClick = { openOnMap(context, s) }) { Text(stringResource(R.string.sugr_open_map)) }
                            if (s.status == SuggestionStatus.PENDING) {
                                Button(onClick = { vm.approve(s) }, enabled = ui.busyId == null) { Text(stringResource(R.string.mod_approve)) }
                                OutlinedButton(onClick = { rejecting = s }, enabled = ui.busyId == null) { Text(stringResource(R.string.mod_reject)) }
                            }
                            if (ui.busyId == s.id) CircularProgressIndicator(Modifier.height(20.dp).width(20.dp), strokeWidth = 2.dp)
                        }
                    }
                }
            }
            item {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    when {
                        ui.loading -> CircularProgressIndicator()
                        ui.items.isEmpty() && ui.error == null ->
                            Text(stringResource(if (ui.filter == SuggestionFilter.PENDING) R.string.sugr_empty else R.string.sugr_empty_other))
                        ui.error != null && ui.items.isEmpty() ->
                            Button(onClick = vm::load) { Text(stringResource(R.string.mod_refresh)) }
                    }
                }
            }
        }
    }

    rejecting?.let { target ->
        var reason by remember(target.id) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { rejecting = null },
            title = { Text(stringResource(R.string.mod_reject_title)) },
            text = {
                OutlinedTextField(
                    value = reason, onValueChange = { reason = it.take(300) }, modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.sugr_reason_label)) },
                )
            },
            confirmButton = {
                TextButton(enabled = reason.isNotBlank(), onClick = { vm.reject(target, reason); rejecting = null }) { Text(stringResource(R.string.mod_reject)) }
            },
            dismissButton = { TextButton(onClick = { rejecting = null }) { Text(stringResource(R.string.btn_cancel)) } },
        )
    }
}

/** Lets the reviewer check that the pin is where the user says (any maps app handles geo:). */
private fun openOnMap(context: android.content.Context, s: PlaceSuggestion) {
    val uri = Uri.parse("geo:${s.lat},${s.lng}?q=${s.lat},${s.lng}(${Uri.encode(s.name)})")
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, uri))
    } catch (_: ActivityNotFoundException) {
        // No maps app installed: nothing to open.
    }
}
