package app.jarrabt.admin

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import kotlinx.coroutines.flow.MutableStateFlow
import app.jarrabt.data.SystemSection
import app.jarrabt.data.staffPreview
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import java.text.DateFormat
import java.util.Date

private enum class SystemPage { HUB, STAFF, AUDIT }

/**
 * «النظام» (design page 11): a hub with الموظفون (preview + «إضافة موظف»), التصنيفات والمدن، وضع الصيانة (switch) and سجل المراجعات.
 * Each row shows only if the role may use it ([systemSections]); staff and audit open their own page under a back button.
 */
@Composable
fun SystemTab(
    sections: List<SystemSection>,
    staffUid: String,
    snackbar: SnackbarHostState,
    onOpenTaxonomy: () -> Unit,
) {
    if (sections.isEmpty()) return
    // Only create the view models a role may use: each one loads (and would fail with permission-denied) as soon as it exists.
    val staffVm: StaffViewModel? = if (SystemSection.STAFF in sections) viewModel() else null
    val maintenanceVm: MaintenanceViewModel? = if (SystemSection.MAINTENANCE in sections) viewModel() else null
    val versionsVm: VersionsViewModel? = if (SystemSection.VERSIONS in sections) viewModel() else null
    var page by rememberSaveable { mutableStateOf(SystemPage.HUB.name) }
    val current = SystemPage.valueOf(page)
    BackHandler(enabled = current != SystemPage.HUB) { page = SystemPage.HUB.name }

    when (current) {
        SystemPage.STAFF -> SubPage(R.string.sys_staff, onBack = { page = SystemPage.HUB.name }) { if (staffVm != null) RolesSection(staffVm, snackbar) }
        SystemPage.AUDIT -> SubPage(R.string.sys_audit, onBack = { page = SystemPage.HUB.name }) { AuditSection() }
        SystemPage.HUB -> SystemHub(
            sections = sections, staffUid = staffUid, staffVm = staffVm, maintenanceVm = maintenanceVm, versionsVm = versionsVm, snackbar = snackbar,
            onOpenStaff = { page = SystemPage.STAFF.name }, onOpenAudit = { page = SystemPage.AUDIT.name }, onOpenTaxonomy = onOpenTaxonomy,
        )
    }
}

@Composable
private fun SubPage(@StringRes title: Int, onBack: () -> Unit, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.btn_back)) }
            Text(stringResource(title), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
        }
        Box(Modifier.weight(1f)) { content() }
    }
}

@Composable
private fun SystemHub(
    sections: List<SystemSection>, staffUid: String, staffVm: StaffViewModel?, maintenanceVm: MaintenanceViewModel?, versionsVm: VersionsViewModel?, snackbar: SnackbarHostState,
    onOpenStaff: () -> Unit, onOpenAudit: () -> Unit, onOpenTaxonomy: () -> Unit,
) {
    var confirmOn by remember { mutableStateOf(false) }
    val staffUi by (staffVm?.ui ?: remember { MutableStateFlow(StaffUi(loading = false)) }).collectAsStateWithLifecycle()
    val mUi by (maintenanceVm?.ui ?: remember { MutableStateFlow(MaintenanceUi(loading = false)) }).collectAsStateWithLifecycle()
    val vUi by (versionsVm?.ui ?: remember { MutableStateFlow(VersionsUi(loading = false)) }).collectAsStateWithLifecycle()
    ActionErrorSnackbar(mUi.error, snackbar)
    ActionErrorSnackbar(vUi.error?.takeIf { it != R.string.sys_version_invalid }, snackbar)

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text(stringResource(R.string.tab_system), style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary) }
        sections.forEach { section ->
            item(key = section.name) {
                when (section) {
                    SystemSection.STAFF -> HubCard(stringResource(R.string.sys_staff)) {
                        val roles = staffUi.staff.map { m -> "${m.name.ifBlank { m.uid }} · ${roleText(m.role)}" }
                        when {
                            staffUi.loading && roles.isEmpty() -> CircularProgressIndicator()
                            staffUi.error != null -> {
                                Text(stringResource(staffUi.error!!), color = MaterialTheme.colorScheme.error)
                                OutlinedButton(onClick = { staffVm?.load() }) { Text(stringResource(R.string.retry)) }
                            }
                            roles.isEmpty() -> Text(stringResource(R.string.roles_empty), style = MaterialTheme.typography.bodyMedium)
                            else -> {
                                val (shown, more) = staffPreview(roles, roles)
                                shown.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
                                if (more > 0) Text(stringResource(R.string.sys_staff_more, more), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        Button(onClick = onOpenStaff, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.sys_staff_add)) }
                    }
                    SystemSection.TAXONOMY -> HubCard(stringResource(R.string.tab_taxonomy)) {
                        OutlinedButton(onClick = onOpenTaxonomy, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.sys_taxonomy_manage)) }
                    }
                    SystemSection.MAINTENANCE -> HubCard(stringResource(R.string.sys_maintenance)) {
                        Text(stringResource(R.string.sys_maintenance_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        when {
                            mUi.loading && mUi.enabled == null -> CircularProgressIndicator()
                            mUi.enabled == null -> OutlinedButton(onClick = { maintenanceVm?.load() }) { Text(stringResource(R.string.retry)) }
                            else -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    stringResource(if (mUi.enabled == true) R.string.sys_maintenance_on else R.string.sys_maintenance_off),
                                    style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f),
                                )
                                Switch(
                                    checked = mUi.enabled == true, enabled = !mUi.busy,
                                    onCheckedChange = { on -> if (on) confirmOn = true else maintenanceVm?.set(false, staffUid) },
                                )
                            }
                        }
                        mUi.error?.takeIf { it == R.string.err_load }?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
                    }
                    SystemSection.VERSIONS -> HubCard(stringResource(R.string.sys_version)) {
                        Text(stringResource(R.string.sys_version_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        when {
                            vUi.loading && vUi.current == null -> CircularProgressIndicator()
                            vUi.current == null -> {
                                Text(stringResource(R.string.err_load), color = MaterialTheme.colorScheme.error)
                                OutlinedButton(onClick = { versionsVm?.load() }) { Text(stringResource(R.string.retry)) }
                            }
                            else -> {
                                OutlinedTextField(
                                    value = vUi.input, onValueChange = { versionsVm?.onInput(it) }, singleLine = true, enabled = !vUi.busy,
                                    label = { Text(stringResource(R.string.sys_version_field)) },
                                    isError = vUi.error == R.string.sys_version_invalid,
                                    supportingText = { if (vUi.error == R.string.sys_version_invalid) Text(stringResource(R.string.sys_version_invalid)) },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Button(
                                    onClick = { versionsVm?.save(staffUid) }, enabled = !vUi.busy && vUi.input.trim() != vUi.current.toString(),
                                    modifier = Modifier.fillMaxWidth(),
                                ) { Text(stringResource(R.string.btn_save)) }
                            }
                        }
                    }
                    SystemSection.AUDIT -> HubCard(stringResource(R.string.sys_audit_log)) {
                        OutlinedButton(onClick = onOpenAudit, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.sys_audit_open)) }
                    }
                }
            }
        }
    }

    vUi.pendingConfirm?.let { code ->
        AlertDialog(
            onDismissRequest = { versionsVm?.cancelConfirm() },
            title = { Text(stringResource(R.string.sys_version)) },
            text = { Text(stringResource(R.string.sys_version_confirm, code)) },
            confirmButton = { TextButton(onClick = { versionsVm?.confirm(staffUid) }) { Text(stringResource(R.string.sys_version_apply)) } },
            dismissButton = { TextButton(onClick = { versionsVm?.cancelConfirm() }) { Text(stringResource(R.string.btn_cancel)) } },
        )
    }
    if (confirmOn) {
        AlertDialog(
            onDismissRequest = { confirmOn = false },
            title = { Text(stringResource(R.string.sys_maintenance)) },
            text = { Text(stringResource(R.string.sys_maintenance_confirm)) },
            confirmButton = { TextButton(onClick = { confirmOn = false; maintenanceVm?.set(true, staffUid) }) { Text(stringResource(R.string.sys_maintenance_enable)) } },
            dismissButton = { TextButton(onClick = { confirmOn = false }) { Text(stringResource(R.string.btn_cancel)) } },
        )
    }
}

@Composable
private fun HubCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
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
private fun permText(perm: String): String = stringResource(
    when (perm) {
        "places.write" -> R.string.perm_places_write
        "places.delete" -> R.string.perm_places_delete
        "taxonomy.write" -> R.string.perm_taxonomy_write
        "experiences.moderate" -> R.string.perm_experiences_moderate
        "comments.moderate" -> R.string.perm_comments_moderate
        "reports.manage" -> R.string.perm_reports_manage
        "users.ban" -> R.string.perm_users_ban
        "settings.write" -> R.string.perm_settings_write
        "audit.read" -> R.string.perm_audit_read
        else -> R.string.perm_events_write
    },
)

@Composable
private fun RolesSection(vm: StaffViewModel, snackbar: SnackbarHostState) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    ActionErrorSnackbar(ui.error, snackbar)
    var email by rememberSaveable { mutableStateOf("") }
    var confirmRemove by remember { mutableStateOf<StaffMember?>(null) }
    var editingPerms by remember { mutableStateOf<StaffMember?>(null) }
    var pendingGrant by remember { mutableStateOf<Pair<FoundUser, String>?>(null) }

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
                ui.error?.takeIf { it == R.string.err_load }?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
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
                                    OutlinedButton(onClick = { pendingGrant = u to r }, enabled = !ui.busy, modifier = Modifier.fillMaxWidth()) { Text(roleText(r)) }
                                }
                            }
                        }
                    }
                }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = { vm.checkSignIn() }, enabled = !ui.busy, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.staff_audit_button)) }
                ui.audit?.let { a ->
                    if (a.enabled) Text(stringResource(R.string.staff_audit_enabled), style = MaterialTheme.typography.bodySmall)
                    if (a.safeToEnable) {
                        Text(stringResource(R.string.staff_audit_safe), color = MaterialTheme.colorScheme.primary)
                    } else {
                        val names = a.withoutGoogle.joinToString("، ") { uid -> ui.staff.firstOrNull { it.uid == uid }?.name?.ifBlank { null } ?: uid }
                        Text(stringResource(R.string.staff_audit_unsafe, names), color = MaterialTheme.colorScheme.error)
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
                    TextButton(onClick = { editingPerms = m }, enabled = !ui.busy) { Text(stringResource(R.string.perms_edit)) }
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

    // One touch is not enough to give someone the keys: show what the role allows first (P-12).
    pendingGrant?.let { (u, role) ->
        AlertDialog(
            onDismissRequest = { pendingGrant = null },
            title = { Text(stringResource(R.string.roles_grant_title, roleText(role))) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.roles_grant_body, u.name.ifBlank { u.email }, roleText(role)))
                    ROLE_PRESETS[role].orEmpty().forEach { perm -> Text("• " + permText(perm)) }
                }
            },
            confirmButton = { TextButton(onClick = { vm.grant(u.uid, role); pendingGrant = null }) { Text(stringResource(R.string.roles_grant_confirm)) } },
            dismissButton = { TextButton(onClick = { pendingGrant = null }) { Text(stringResource(R.string.btn_cancel)) } },
        )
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

    editingPerms?.let { m ->
        var selected by remember(m.uid) { mutableStateOf(m.perms.filter { it in ASSIGNABLE_PERMS }.toSet()) }
        val changed = selected != m.perms.toSet()
        AlertDialog(
            onDismissRequest = { editingPerms = null },
            title = { Text(stringResource(R.string.perms_dialog_title, m.name.ifBlank { m.uid })) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(stringResource(R.string.perms_dialog_hint), style = MaterialTheme.typography.bodySmall)
                    ASSIGNABLE_PERMS.forEach { perm ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = perm in selected,
                                onCheckedChange = { on -> selected = if (on) selected + perm else selected - perm },
                            )
                            Text(permText(perm))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = changed && selected.isNotEmpty() && !ui.busy,
                    // Keep the stored order of the catalogue so the saved list is stable.
                    onClick = { vm.updatePerms(m, ASSIGNABLE_PERMS.filter { it in selected }); editingPerms = null },
                ) { Text(stringResource(R.string.btn_save)) }
            },
            dismissButton = { TextButton(onClick = { editingPerms = null }) { Text(stringResource(R.string.btn_cancel)) } },
        )
    }
}
