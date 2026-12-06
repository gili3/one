package app.jarrabt.admin

import androidx.compose.material3.Icon
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.RateReview
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.RateReview
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Group
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.jarrabt.auth.AccountScreen
import app.jarrabt.data.systemSections
import app.jarrabt.auth.AuthState
import app.jarrabt.auth.AuthViewModel
import app.jarrabt.data.DashboardCard
import app.jarrabt.data.Event
import app.jarrabt.data.visibleDashboardCards
import app.jarrabt.data.Place

private enum class Tab { HOME, MODERATION, REVIEW, REPORTS, USERS, PLACES, EVENTS, TAXONOMY, SYSTEM, ACCOUNT }

private fun filledTabIcon(t: Tab): ImageVector = when (t) {
    Tab.HOME -> Icons.Filled.Home
    Tab.MODERATION -> Icons.Filled.VerifiedUser
    Tab.REVIEW -> Icons.Filled.RateReview
    Tab.REPORTS -> Icons.Filled.Flag
    Tab.USERS -> Icons.Filled.Group
    Tab.PLACES -> Icons.Filled.LocationOn
    Tab.EVENTS -> Icons.Filled.Event
    Tab.TAXONOMY -> Icons.Filled.Category
    Tab.SYSTEM -> Icons.Filled.Settings
    Tab.ACCOUNT -> Icons.Filled.Person
}

private fun outlinedTabIcon(t: Tab): ImageVector = when (t) {
    Tab.HOME -> Icons.Outlined.Home
    Tab.MODERATION -> Icons.Outlined.VerifiedUser
    Tab.REVIEW -> Icons.Outlined.RateReview
    Tab.REPORTS -> Icons.Outlined.Flag
    Tab.USERS -> Icons.Outlined.Group
    Tab.PLACES -> Icons.Outlined.LocationOn
    Tab.EVENTS -> Icons.Outlined.Event
    Tab.TAXONOMY -> Icons.Outlined.Category
    Tab.SYSTEM -> Icons.Outlined.Settings
    Tab.ACCOUNT -> Icons.Outlined.Person
}

/** The tab that handles a counter (null when it has none). */
private fun DashboardCard.targetTab(): Tab? = when (this) {
    DashboardCard.PENDING -> Tab.MODERATION
    DashboardCard.REPORTS -> Tab.REPORTS
    DashboardCard.EVENTS -> Tab.EVENTS
    DashboardCard.USERS -> Tab.USERS
}

@Composable
fun AdminHome(
    session: AuthState.SignedIn, authVm: AuthViewModel,
    vm: AdminViewModel = viewModel(), eventsVm: EventsViewModel = viewModel(),
    dashboardVm: DashboardViewModel = viewModel(),
) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val eventsUi by eventsVm.ui.collectAsStateWithLifecycle()
    val dashboardUi by dashboardVm.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current

    fun can(perm: String) = session.isSuperAdmin || perm in session.perms
    val sysSections = systemSections(session.isSuperAdmin, session.perms.toSet())
    val tabs = buildList {
        add(Tab.HOME)
        if (can("experiences.moderate")) add(Tab.MODERATION)
        if (can("comments.moderate")) add(Tab.REVIEW)
        if (can("reports.manage")) add(Tab.REPORTS)
        if (can("users.ban")) add(Tab.USERS)
        if (can("places.write")) add(Tab.PLACES)
        if (can("events.write")) add(Tab.EVENTS)
        if (can("taxonomy.write")) add(Tab.TAXONOMY)
        if (sysSections.isNotEmpty()) add(Tab.SYSTEM)
        add(Tab.ACCOUNT)
    }
    var index by rememberSaveable { mutableIntStateOf(0) }
    val current = tabs[index.coerceIn(0, tabs.lastIndex)]

    // Counters are refreshed every time the home tab is shown, so they are never stale after working in another tab.
    val dashboardCards = visibleDashboardCards(::can)
    val canSeeActivity = can("audit.read")
    LaunchedEffect(current, session.uid) { if (current == Tab.HOME) dashboardVm.load(dashboardCards, canSeeActivity) }
    fun tabIndex(t: Tab) = tabs.indexOf(t)

    var formOpen by rememberSaveable { mutableStateOf(false) }
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    BackHandler(enabled = formOpen) { formOpen = false }

    var eventFormOpen by rememberSaveable { mutableStateOf(false) }
    var editingEventId by rememberSaveable { mutableStateOf<String?>(null) }
    BackHandler(enabled = eventFormOpen) { eventFormOpen = false; eventsVm.clearMessages() }
    // Events are only loaded for roles that may manage them (other roles would just get permission errors).
    LaunchedEffect(session.uid) { if (can("events.write")) eventsVm.reload() }

    var suggestionsOpen by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = suggestionsOpen) { suggestionsOpen = false }

    if (suggestionsOpen) {
        // An approval creates a place, so the places list is refreshed when it happens.
        SuggestionsScreen(onClose = { suggestionsOpen = false }, onApproved = vm::reload)
        return
    }

    if (formOpen) {
        val initial: Place? = editingId?.let { id -> ui.places.firstOrNull { it.id == id } }
        if (editingId != null && initial == null) {
            // Editing a place that is not loaded yet (the form was restored after the process was killed): fetch it first, never
            // show the form without it, or a save would create a new place instead of updating this one.
            val id = editingId!!
            LaunchedEffect(id, ui.loading) { if (!ui.loading) vm.ensurePlace(id) { formOpen = false } }
            Box(Modifier.fillMaxSize().systemBarsPadding(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            return
        }
        PlaceFormScreen(
            ui = ui, initial = initial,
            onSave = { draft, uris, logo, cover -> vm.savePlace(context, session.uid, draft, uris, logo, cover) { formOpen = false } },
            onClose = { formOpen = false; vm.clearMessages() },
        )
        return
    }

    if (eventFormOpen) {
        val initialEvent: Event? = editingEventId?.let { id -> eventsUi.events.firstOrNull { it.id == id } }
        EventFormScreen(
            ui = eventsUi, initial = initialEvent,
            onSave = { draft, cover -> eventsVm.save(context, session.uid, draft, cover) { eventFormOpen = false } },
            onDelete = { event -> eventsVm.delete(event) { eventFormOpen = false } },
            onClose = { eventFormOpen = false; eventsVm.clearMessages() },
        )
        return
    }

    // T22: failures of places/events writes also show as a Snackbar, because the inline message can be scrolled out of view.
    // (A load failure keeps its inline message + retry button.) Moderation and reports do the same via ActionErrorSnackbar; system tab too (staff and maintenance actions).
    val snackbar = remember { SnackbarHostState() }
    val failure = ui.error?.takeIf { it != R.string.err_load } ?: eventsUi.error?.takeIf { it != R.string.err_load }
    if (failure != null) {
        val message = stringResource(failure)
        LaunchedEffect(failure) { snackbar.showSnackbar(message) }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            NavigationBar {
                tabs.forEachIndexed { i, t ->
                    NavigationBarItem(
                        selected = current == t, onClick = { index = i },
                        icon = { Icon(if (current == t) filledTabIcon(t) else outlinedTabIcon(t), contentDescription = null) },
                        label = {
                            Text(stringResource(when (t) {
                                Tab.HOME -> R.string.tab_home
                                Tab.MODERATION -> R.string.tab_moderation
                                Tab.REVIEW -> R.string.tab_review
                                Tab.REPORTS -> R.string.tab_reports
                                Tab.USERS -> R.string.tab_users
                                Tab.PLACES -> R.string.tab_places
                                Tab.EVENTS -> R.string.tab_events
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
                Tab.HOME -> DashboardTab(
                    ui = dashboardUi, cards = dashboardCards, canSeeActivity = canSeeActivity,
                    onRefresh = { dashboardVm.load(dashboardCards, canSeeActivity) },
                    canOpen = { card -> card.targetTab()?.let { it in tabs } == true },
                    onOpen = { card -> card.targetTab()?.let { t -> tabIndex(t).takeIf { it >= 0 }?.let { index = it } } },
                    onOpenAudit = { tabIndex(Tab.SYSTEM).takeIf { it >= 0 }?.let { index = it } },
                )
                Tab.MODERATION -> ModerationTab(snackbar)
                Tab.REVIEW -> ReviewQueueTab(snackbar)
                Tab.REPORTS -> ReportsTab(
                    canBan = can("users.ban"),
                    canHideExperience = can("experiences.moderate"),
                    canHideComment = can("comments.moderate"),
                    isSuperAdmin = session.isSuperAdmin,
                    snackbar = snackbar,
                )
                Tab.USERS -> UsersTab(snackbar)
                Tab.PLACES -> PlacesTab(
                    ui = ui,
                    canDelete = can("places.delete"),
                    onAdd = { editingId = null; formOpen = true },
                    onEdit = { editingId = it.id; formOpen = true },
                    onDelete = { vm.deletePlace(it.id) },
                    onSuggestions = { suggestionsOpen = true },
                    onLoadMore = vm::loadMorePlaces,
                    onRetry = vm::reload,
                )
                Tab.EVENTS -> EventsTab(
                    ui = eventsUi,
                    onAdd = { editingEventId = null; eventsVm.clearMessages(); eventFormOpen = true },
                    onEdit = { editingEventId = it.id; eventsVm.clearMessages(); eventFormOpen = true },
                    onRetry = eventsVm::reload,
                )
                Tab.TAXONOMY -> TaxonomyTab(ui) { collection, id, name, active, order, timeZone ->
                    vm.saveTaxon(collection, session.uid, id, name, active, order, timeZone)
                }
                Tab.SYSTEM -> SystemTab(
                    sections = sysSections, staffUid = session.uid,
                    snackbar = snackbar,
                    onOpenTaxonomy = { tabIndex(Tab.TAXONOMY).takeIf { it >= 0 }?.let { index = it } },
                )
                Tab.ACCOUNT -> AccountScreen(session = session, vm = authVm, showAdminInfo = true)
            }
        }
    }
}
