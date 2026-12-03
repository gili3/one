package app.jarrabt.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import java.text.DateFormat
import java.util.Date

private enum class SystemSection { AUDIT, ROLES }

/** Audit log (needs `audit.read`) and staff roles (Super Admin only), shown as one bottom-bar tab. */
@Composable
fun SystemTab(canAudit: Boolean, canManageRoles: Boolean) {
    val sections = buildList {
        if (canAudit) add(SystemSection.AUDIT)
        if (canManageRoles) add(SystemSection.ROLES)
    }
    if (sections.isEmpty()) return
    var selected by rememberSaveable { mutableStateOf(sections.first().name) }
    val current = sections.firstOrNull { it.name == selected } ?: sections.first()

    Column(Modifier.fillMaxSize()) {
        if (sections.size > 1) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                sections.forEach { s ->
                    FilterChip(
                        selected = current == s, onClick = { selected = s.name },
                        label = { Text(stringResource(if (s == SystemSection.AUDIT) R.string.sys_audit else R.string.sys_roles)) },
                    )
                }
            }
        }
        when (current) {
            SystemSection.AUDIT -> AuditSection()
            SystemSection.ROLES -> RolesSection()
        }
    }
}

@Composable
fun auditActionText(action: String): String {
    val res = when (action) {
        "create" -> R.string.audit_create
        "update" -> R.string.audit_update
        "delete" -> R.string.audit_delete
        "experience_approved" -> R.string.audit_exp_approved
        "experience_rejected" -> R.string.audit_exp_rejected
        "experience_hidden" -> R.string.audit_exp_hidden
        "report_in_review", "report_resolved", "report_rejected" -> R.string.audit_report
        "ban_user" -> R.string.audit_ban
        "unban_user" -> R.string.audit_unban
        "set_admin_role" -> R.string.audit_set_role
        "remove_admin_role" -> R.string.audit_remove_role
        "delete_account" -> R.string.audit_delete_account
        else -> null
    }
    return if (res != null) stringResource(res) else action
}

@Composable
private fun AuditSection(vm: AuditViewModel = viewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.sys_audit), style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
                OutlinedButton(onClick = vm::load, enabled = !ui.loading) { Text(stringResource(R.string.mod_refresh)) }
            }
        }
        items(ui.entries, key = { it.id }) { e ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(auditActionText(e.action), style = MaterialTheme.typography.titleSmall)
                    Text("${e.collection}/${e.docId}", style = MaterialTheme.typography.bodySmall)
                    Text(stringResource(R.string.audit_actor, e.actorId), style = MaterialTheme.typography.bodySmall)
                    if (e.createdAtMillis > 0) Text(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(e.createdAtMillis)), style = MaterialTheme.typography.bodySmall)
                    if (e.note.isNotBlank()) Text(e.note, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        item {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    ui.loading -> CircularProgressIndicator()
                    ui.error != null -> {
                        Text(stringResource(ui.error!!), color = MaterialTheme.colorScheme.error)
                        Button(onClick = vm::load) { Text(stringResource(R.string.retry)) }
                    }
                    ui.entries.isEmpty() -> Text(stringResource(R.string.audit_empty))
                }
            }
        }
    }
}

@Composable
private fun roleText(role: String): String = stringResource(
    when (role) {
        "admin" -> R.string.role_admin
        "moderator" -> R.string.role_moderator
        "place_manager" -> R.string.role_place_manager
        "event_manager" -> R.string.role_event_manager
        else -> R.string.role_unknown
    },
)

@Composable
private fun RolesSection(vm: StaffViewModel = viewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    var email by rememberSaveable { mutableStateOf("") }
    var confirmRemove by remember { mutableStateOf<StaffMember?>(null) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.roles_add_title), style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    value = email, onValueChange = { email = it.trim().take(200) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.roles_email)) },
                )
                Button(onClick = { vm.search(email) }, enabled = email.isNotBlank() && !ui.busy) { Text(stringResource(R.string.roles_search)) }
                ui.info?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.primary) }
                ui.error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
            }
        }
        ui.found?.let { u ->
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(u.name.ifBlank { u.email }, style = MaterialTheme.typography.titleSmall)
                        Text(u.email, style = MaterialTheme.typography.bodySmall)
                        when {
                            u.isSuper -> Text(stringResource(R.string.roles_is_super))
                            else -> {
                                Text(stringResource(R.string.roles_pick), style = MaterialTheme.typography.bodySmall)
                                ASSIGNABLE_ROLES.forEach { r ->
                                    OutlinedButton(onClick = { vm.grant(u.uid, r) }, enabled = !ui.busy, modifier = Modifier.fillMaxWidth()) { Text(roleText(r)) }
                                }
                            }
                        }
                    }
                }
            }
        }
        item { Text(stringResource(R.string.roles_current, ui.staff.size), style = MaterialTheme.typography.titleMedium) }
        items(ui.staff, key = { it.uid }) { m ->
            Card(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(Modifier.weight(1f)) {
                        Text(m.name.ifBlank { m.uid }, style = MaterialTheme.typography.titleSmall)
                        Text(roleText(m.role), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                    TextButton(onClick = { confirmRemove = m }, enabled = !ui.busy) { Text(stringResource(R.string.roles_remove)) }
                }
            }
        }
        item {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                when {
                    ui.loading -> CircularProgressIndicator()
                    ui.staff.isEmpty() && ui.error == null -> Text(stringResource(R.string.roles_empty))
                }
            }
        }
    }

    confirmRemove?.let { m ->
        AlertDialog(
            onDismissRequest = { confirmRemove = null },
            title = { Text(stringResource(R.string.roles_remove)) },
            text = { Text(stringResource(R.string.roles_remove_confirm, m.name.ifBlank { m.uid })) },
            confirmButton = { TextButton(onClick = { vm.revoke(m.uid); confirmRemove = null }) { Text(stringResource(R.string.roles_remove)) } },
            dismissButton = { TextButton(onClick = { confirmRemove = null }) { Text(stringResource(R.string.btn_cancel)) } },
        )
    }
}
