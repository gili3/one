package app.jarrabt.admin

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.jarrabt.data.UserDetail
import app.jarrabt.data.UserFilter
import app.jarrabt.data.UserRow
import app.jarrabt.data.userTitle
import coil3.compose.AsyncImage
import java.text.DateFormat
import java.util.Date

private fun dateText(millis: Long?, style: Int = DateFormat.MEDIUM): String =
    millis?.let { DateFormat.getDateInstance(style).format(Date(it)) }.orEmpty()

/**
 * T27: the people of the app. Search one account by its whole e-mail, browse the newest or only the banned, open an account to
 * see what it wrote and the staff actions on it, and ban or unban it with a reason (`users.ban`; the server decides).
 */
@Composable
fun UsersTab(snackbar: SnackbarHostState, vm: UsersViewModel = viewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    ActionErrorSnackbar(ui.error, snackbar)

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.users_title, countLabel(ui.rows.size, ui.endReached || ui.searchedEmail != null)),
                    style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary,
                )
                OutlinedButton(onClick = vm::load, enabled = !ui.loading) { Text(stringResource(R.string.mod_refresh)) }
            }
            Text(
                stringResource(R.string.users_hint), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp),
            )
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = ui.query, onValueChange = vm::setQuery, modifier = Modifier.weight(1f), singleLine = true,
                    label = { Text(stringResource(R.string.users_search_label)) },
                    isError = ui.invalidEmail,
                    supportingText = if (ui.invalidEmail) { { Text(stringResource(R.string.users_invalid_email)) } } else null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { vm.search() }),
                )
                Button(onClick = vm::search, enabled = !ui.loading) { Text(stringResource(R.string.users_search)) }
            }
            LazyRow(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(UserFilter.entries) { f ->
                    FilterChip(
                        selected = ui.filter == f && ui.searchedEmail == null, onClick = { vm.select(f) },
                        label = { Text(stringResource(if (f == UserFilter.ALL) R.string.users_filter_all else R.string.users_filter_banned)) },
                    )
                }
            }
            // A failed ban is a Snackbar; a load failure stays inline.
            ui.error?.takeIf { it == R.string.err_load }?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp)) }
        }
        items(ui.rows, key = { it.uid }) { row -> UserCard(row, onClick = { vm.open(row) }) }
        item {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    ui.loading -> CircularProgressIndicator()
                    ui.error != null && ui.rows.isEmpty() -> Button(onClick = vm::load) { Text(stringResource(R.string.mod_refresh)) }
                    ui.error != null && !ui.endReached && ui.searchedEmail == null -> OutlinedButton(onClick = vm::loadMore) { Text(stringResource(R.string.btn_load_more)) }
                    ui.rows.isEmpty() -> Text(
                        stringResource(
                            when {
                                ui.searchedEmail != null -> R.string.users_empty_search
                                ui.filter == UserFilter.BANNED -> R.string.users_empty_banned
                                else -> R.string.users_empty
                            },
                        ),
                    )
                    ui.loadingMore -> CircularProgressIndicator()
                    !ui.endReached && ui.searchedEmail == null -> OutlinedButton(onClick = vm::loadMore) { Text(stringResource(R.string.btn_load_more)) }
                }
            }
        }
    }

    ui.opened?.let { row -> UserDetailDialog(ui, row, vm) }
}

@Composable
private fun UserCard(row: UserRow, onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (row.photoUrl.isNotBlank()) {
                AsyncImage(
                    model = row.photoUrl, contentDescription = stringResource(R.string.review_avatar_desc, userTitle(row)),
                    contentScale = ContentScale.Crop, modifier = Modifier.size(48.dp).clip(CircleShape),
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(userTitle(row), style = MaterialTheme.typography.titleMedium)
                row.email?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                val joined = dateText(row.createdAtMillis)
                if (joined.isNotEmpty()) Text(stringResource(R.string.users_joined, joined), style = MaterialTheme.typography.bodySmall)
                UserBadges(row)
            }
        }
    }
}

@Composable
private fun UserBadges(row: UserRow) {
    val badges = buildList {
        if (row.banned) add(R.string.users_badge_banned to MaterialTheme.colorScheme.error)
        if (row.staff) add(R.string.users_badge_staff to MaterialTheme.colorScheme.primary)
        if (row.inconsistent) add(R.string.users_badge_inconsistent to MaterialTheme.colorScheme.error)
    }
    if (badges.isNotEmpty()) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            badges.forEach { (label, color) -> Text(stringResource(label), style = MaterialTheme.typography.labelMedium, color = color) }
        }
    }
}

@Composable
private fun UserDetailDialog(ui: UsersUi, row: UserRow, vm: UsersViewModel) {
    var banning by remember(row.uid) { mutableStateOf(false) }
    val canBan = vm.canBan(row)
    AlertDialog(
        onDismissRequest = vm::close,
        title = { Text(userTitle(row)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                row.email?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                Text(row.uid, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                UserBadges(row)
                if (row.inconsistent) Text(stringResource(R.string.users_inconsistent_hint), style = MaterialTheme.typography.bodySmall)
                if (row.staff) Text(stringResource(R.string.users_staff_hint), style = MaterialTheme.typography.bodySmall)
                when {
                    ui.detailLoading && ui.detail == null -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                    ui.detailFailed -> {
                        Text(stringResource(R.string.err_load_detail), color = MaterialTheme.colorScheme.error)
                        OutlinedButton(onClick = vm::retryDetail) { Text(stringResource(R.string.mod_refresh)) }
                    }
                    ui.detail != null -> DetailBody(ui.detail)
                }
            }
        },
        confirmButton = {
            if (canBan) {
                TextButton(enabled = !ui.busy, onClick = { banning = true }) {
                    Text(stringResource(if (row.banned) R.string.users_unban else R.string.users_ban), color = if (row.banned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                }
            }
        },
        dismissButton = { TextButton(onClick = vm::close) { Text(stringResource(R.string.users_close)) } },
    )

    if (banning) {
        var reason by remember(row.uid) { mutableStateOf("") }
        var hide by remember(row.uid) { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { banning = false },
            title = { Text(stringResource(if (row.banned) R.string.users_unban_title else R.string.users_ban_title, userTitle(row))) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!row.banned) Text(stringResource(R.string.users_ban_hint), style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        value = reason, onValueChange = { reason = it.take(300) }, modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(if (row.banned) R.string.users_reason_optional else R.string.mod_reason)) },
                    )
                    if (!row.banned) {
                        Row(Modifier.clickable { hide = !hide }, verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = hide, onCheckedChange = { hide = it })
                            Text(stringResource(R.string.rep_ban_hide_content), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !ui.busy && (row.banned || reason.isNotBlank()),
                    onClick = { if (row.banned) vm.unban(reason) else vm.ban(reason, hide); banning = false },
                ) { Text(stringResource(if (row.banned) R.string.users_unban else R.string.users_ban)) }
            },
            dismissButton = { TextButton(onClick = { banning = false }) { Text(stringResource(R.string.btn_cancel)) } },
        )
    }
}

@Composable
private fun DetailBody(detail: UserDetail) {
    val c = detail.counts
    Text(stringResource(R.string.users_detail_experiences, c.experiences, c.hiddenExperiences), style = MaterialTheme.typography.bodyMedium)
    Text(stringResource(R.string.users_detail_comments, c.comments, c.hiddenComments), style = MaterialTheme.typography.bodyMedium)
    Text(stringResource(R.string.users_history), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
    if (detail.history.isEmpty()) {
        Text(stringResource(R.string.users_history_empty), style = MaterialTheme.typography.bodySmall)
    } else {
        detail.history.forEach { h ->
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("${auditActionText(h.action)} · ${dateText(h.atMillis, DateFormat.SHORT)}", style = MaterialTheme.typography.bodySmall)
                if (h.note.isNotBlank()) Text(stringResource(R.string.mod_reason_shown, h.note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
