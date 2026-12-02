package app.jarrabt.admin

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.jarrabt.auth.AccountScreen
import app.jarrabt.auth.AuthState
import app.jarrabt.auth.AuthViewModel
import app.jarrabt.data.Place

private enum class Tab { MODERATION, REPORTS, PLACES, TAXONOMY, SYSTEM, ACCOUNT }

@Composable
fun AdminHome(session: AuthState.SignedIn, authVm: AuthViewModel, vm: AdminViewModel = viewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current

    fun can(perm: String) = session.isSuperAdmin || perm in session.perms
    val tabs = buildList {
        if (can("experiences.moderate")) add(Tab.MODERATION)
        if (can("reports.manage")) add(Tab.REPORTS)
        if (can("places.write")) add(Tab.PLACES)
        if (can("taxonomy.write")) add(Tab.TAXONOMY)
        if (can("audit.read") || session.isSuperAdmin) add(Tab.SYSTEM)
        add(Tab.ACCOUNT)
    }
    var index by rememberSaveable { mutableIntStateOf(0) }
    val current = tabs[index.coerceIn(0, tabs.lastIndex)]

    var formOpen by rememberSaveable { mutableStateOf(false) }
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    BackHandler(enabled = formOpen) { formOpen = false }

    if (formOpen) {
        val initial: Place? = editingId?.let { id -> ui.places.firstOrNull { it.id == id } }
        PlaceFormScreen(
            ui = ui, initial = initial,
            onSave = { draft, uris -> vm.savePlace(context, session.uid, draft, uris) { formOpen = false } },
            onClose = { formOpen = false; vm.clearMessages() },
        )
        return
    }

    Scaffold(
        bottomBar = {
            NavigationBar {
                tabs.forEachIndexed { i, t ->
                    NavigationBarItem(
                        selected = current == t, onClick = { index = i },
                        icon = { Text(when (t) { Tab.MODERATION -> "✅"; Tab.REPORTS -> "🚩"; Tab.PLACES -> "📍"; Tab.TAXONOMY -> "🗂️"; Tab.SYSTEM -> "⚙️"; Tab.ACCOUNT -> "👤" }) },
                        label = {
                            Text(stringResource(when (t) {
                                Tab.MODERATION -> R.string.tab_moderation
                                Tab.REPORTS -> R.string.tab_reports
                                Tab.PLACES -> R.string.tab_places
                                Tab.TAXONOMY -> R.string.tab_taxonomy
                                Tab.SYSTEM -> R.string.tab_system
                                Tab.ACCOUNT -> R.string.tab_account
                            }))
                        },
                    )
                }
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding)) {
            when (current) {
                Tab.MODERATION -> ModerationTab()
                Tab.REPORTS -> ReportsTab(canBan = can("users.ban"))
                Tab.PLACES -> PlacesTab(
                    ui = ui,
                    onAdd = { editingId = null; formOpen = true },
                    onEdit = { editingId = it.id; formOpen = true },
                )
                Tab.TAXONOMY -> TaxonomyTab(ui) { collection, id, name, active, order ->
                    vm.saveTaxon(collection, session.uid, id, name, active, order)
                }
                Tab.SYSTEM -> SystemTab(canAudit = can("audit.read"), canManageRoles = session.isSuperAdmin)
                Tab.ACCOUNT -> AccountScreen(session = session, vm = authVm, showAdminInfo = true)
            }
        }
    }
}
