package app.jarrabt.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel

@Composable
private fun reasonText(r: String): String = stringResource(
    when (r) {
        "abusive" -> R.string.reason_abusive
        "spam" -> R.string.reason_spam
        "misleading_rating" -> R.string.reason_misleading
        "bad_image" -> R.string.reason_bad_image
        "incorrect_place" -> R.string.reason_incorrect_place
        "fake_event" -> R.string.reason_fake_event
        else -> R.string.reason_wrong_info
    },
)

@Composable
fun ReportsTab(canBan: Boolean, vm: ReportsViewModel = viewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    var confirmBan by remember { mutableStateOf<ReportItem?>(null) }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.rep_title, ui.items.size), style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
                OutlinedButton(onClick = vm::load, enabled = !ui.loading) { Text(stringResource(R.string.mod_refresh)) }
            }
            ui.info?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.primary) }
        }
        items(ui.items, key = { it.report.id }) { item ->
            val r = item.report
            val hideable = r.targetType == "experience" || r.targetType == "comment"
            val idle = ui.busyId == null
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${stringResource(R.string.rep_type, r.targetType)} · ${reasonText(r.reason)}", style = MaterialTheme.typography.titleSmall)
                    if (r.details.isNotBlank()) Text(r.details, style = MaterialTheme.typography.bodySmall)
                    val t = item.target
                    if (t == null) Text(stringResource(R.string.rep_target_missing), style = MaterialTheme.typography.bodySmall)
                    else {
                        t.authorName?.let { Text(stringResource(R.string.rep_author, it), style = MaterialTheme.typography.bodySmall) }
                        if (t.preview.isNotBlank()) Text(t.preview)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { vm.close(item, "resolved") }, enabled = idle) { Text(stringResource(R.string.rep_resolve)) }
                        OutlinedButton(onClick = { vm.close(item, "rejected") }, enabled = idle) { Text(stringResource(R.string.rep_dismiss)) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (hideable && t != null) OutlinedButton(onClick = { vm.hideAndResolve(item) }, enabled = idle) { Text(stringResource(R.string.rep_hide)) }
                        if (canBan && t?.authorId != null) {
                            OutlinedButton(onClick = { confirmBan = item }, enabled = idle) {
                                Text(stringResource(R.string.rep_ban), color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                    if (ui.busyId == r.id) CircularProgressIndicator(Modifier.padding(4.dp))
                }
            }
        }
        item {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    ui.loading -> CircularProgressIndicator()
                    ui.error != null -> Text(stringResource(ui.error!!), color = MaterialTheme.colorScheme.error)
                    ui.items.isEmpty() -> Text(stringResource(R.string.rep_empty))
                }
            }
        }
    }

    confirmBan?.let { item ->
        AlertDialog(
            onDismissRequest = { confirmBan = null },
            title = { Text(stringResource(R.string.rep_ban)) },
            text = { Text(stringResource(R.string.rep_ban_confirm, item.target?.authorName.orEmpty())) },
            confirmButton = { TextButton(onClick = { vm.banAndResolve(item); confirmBan = null }) { Text(stringResource(R.string.rep_ban), color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirmBan = null }) { Text(stringResource(R.string.btn_cancel)) } },
        )
    }
}
