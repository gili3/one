package app.jarrabt.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.jarrabt.data.ReportAction
import app.jarrabt.data.ReportFilter
import app.jarrabt.data.ReportOutcome
import app.jarrabt.data.isReportOpen
import app.jarrabt.data.canClaimReport
import app.jarrabt.data.canReleaseReport
import app.jarrabt.data.isReportLockedByOther
import app.jarrabt.data.reportActions
import app.jarrabt.data.reportOutcome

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
private fun typeText(t: String): String = stringResource(
    when (t) {
        "comment" -> R.string.rep_type_comment
        "user" -> R.string.rep_type_user
        "experience" -> R.string.rep_type_experience
        "place" -> R.string.rep_type_place
        "event" -> R.string.rep_type_event
        else -> R.string.rep_type_other
    },
)

private fun outcomeText(o: ReportOutcome): Int = when (o) {
    ReportOutcome.OPEN -> R.string.rep_filter_open
    ReportOutcome.HIDDEN -> R.string.rep_outcome_hidden
    ReportOutcome.BANNED -> R.string.rep_outcome_banned
    ReportOutcome.RESOLVED -> R.string.rep_outcome_resolved
    ReportOutcome.DISMISSED -> R.string.rep_outcome_dismissed
}

@Composable
fun ReportsTab(
    canBan: Boolean, canHideExperience: Boolean, canHideComment: Boolean, isSuperAdmin: Boolean,
    snackbar: SnackbarHostState, vm: ReportsViewModel = viewModel(),
) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    ActionErrorSnackbar(ui.error, snackbar)
    var confirmBan by remember { mutableStateOf<ReportItem?>(null) }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.rep_title_all), style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
                OutlinedButton(onClick = vm::load, enabled = !ui.loading) { Text(stringResource(R.string.mod_refresh)) }
            }
            LazyRow(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(ReportFilter.entries) { f ->
                    FilterChip(
                        selected = ui.filter == f, onClick = { vm.select(f) },
                        label = {
                            Text(stringResource(when (f) {
                                ReportFilter.OPEN -> R.string.rep_filter_open
                                ReportFilter.PROCESSED -> R.string.rep_filter_done
                                ReportFilter.ALL -> R.string.rep_filter_all
                            }))
                        },
                    )
                }
            }
            ui.info?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp)) }
            ui.error?.takeIf { it == R.string.err_load }?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp)) }
        }
        items(ui.items, key = { it.report.id }) { item ->
            val r = item.report
            val idle = ui.busyId == null
            val t = item.target
            val lockedByOther = isReportLockedByOther(r.status, r.handledBy, vm.myUid)
            val actions = reportActions(r.status, r.targetType, targetReadable = t != null, hasAuthor = t?.authorId != null, canBan = canBan, lockedByOther = lockedByOther,
                canHideExperience = canHideExperience, canHideComment = canHideComment)
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${typeText(r.targetType)} · ${reasonText(r.reason)}", style = MaterialTheme.typography.titleSmall)
                    if (!isReportOpen(r.status)) {
                        Text(stringResource(outcomeText(reportOutcome(r.status, r.note))), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    }
                    if (r.status == "in_review") {
                        Text(
                            stringResource(if (lockedByOther) R.string.rep_in_review_other else R.string.rep_in_review_mine),
                            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.tertiary,
                        )
                    }
                    if (r.details.isNotBlank()) Text(r.details, style = MaterialTheme.typography.bodySmall)
                    if (t == null) Text(stringResource(R.string.rep_target_missing), style = MaterialTheme.typography.bodySmall)
                    else {
                        t.authorName?.let { Text(stringResource(R.string.rep_author, it), style = MaterialTheme.typography.bodySmall) }
                        if (t.preview.isNotBlank()) Text(t.preview)
                    }
                    // Outside `actions`: a Super Admin can give back a report that another moderator holds, which offers no other action.
                    if (canReleaseReport(r.status, r.handledBy, vm.myUid, isSuperAdmin)) {
                        OutlinedButton(onClick = { vm.release(item) }, enabled = idle) { Text(stringResource(R.string.rep_release)) }
                    }
                    if (actions.isNotEmpty()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (canClaimReport(r.status, lockedByOther)) OutlinedButton(onClick = { vm.claim(item) }, enabled = idle) { Text(stringResource(R.string.rep_claim)) }
                            if (ReportAction.RESOLVE in actions) Button(onClick = { vm.close(item, "resolved") }, enabled = idle) { Text(stringResource(R.string.rep_resolve)) }
                            if (ReportAction.DISMISS in actions) OutlinedButton(onClick = { vm.close(item, "rejected") }, enabled = idle) { Text(stringResource(R.string.rep_dismiss)) }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (ReportAction.HIDE in actions) OutlinedButton(onClick = { vm.hideAndResolve(item) }, enabled = idle) { Text(stringResource(R.string.rep_hide)) }
                            if (ReportAction.BAN in actions) {
                                OutlinedButton(onClick = { confirmBan = item }, enabled = idle) {
                                    Text(stringResource(R.string.rep_ban), color = MaterialTheme.colorScheme.error)
                                }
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
                    ui.items.isEmpty() && ui.error == null -> Text(stringResource(when (ui.filter) {
                        ReportFilter.OPEN -> R.string.rep_empty
                        ReportFilter.PROCESSED -> R.string.rep_empty_done
                        ReportFilter.ALL -> R.string.rep_empty_all
                    }))
                    ui.loadingMore -> CircularProgressIndicator()
                    !ui.endReached && ui.items.isNotEmpty() -> OutlinedButton(onClick = vm::loadMore) { Text(stringResource(R.string.btn_load_more)) }
                }
            }
        }
    }

    confirmBan?.let { item ->
        var hideContent by remember(item.report.id) { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { confirmBan = null },
            title = { Text(stringResource(R.string.rep_ban)) },
            text = {
                Column {
                    Text(stringResource(R.string.rep_ban_confirm, item.target?.authorName.orEmpty()))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = hideContent, onCheckedChange = { hideContent = it })
                        Text(stringResource(R.string.rep_ban_hide_content))
                    }
                }
            },
            confirmButton = { TextButton(onClick = { vm.banAndResolve(item, hideContent); confirmBan = null }) { Text(stringResource(R.string.rep_ban), color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirmBan = null }) { Text(stringResource(R.string.btn_cancel)) } },
        )
    }
}
