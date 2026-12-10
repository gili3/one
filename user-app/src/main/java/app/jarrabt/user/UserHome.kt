package app.jarrabt.user

import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Person
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.jarrabt.auth.AuthState
import app.jarrabt.auth.AuthViewModel
import app.jarrabt.data.ShareKind
import app.jarrabt.data.ShareTarget

@Composable
fun UserHome(session: AuthState.SignedIn, authVm: AuthViewModel, link: ShareTarget? = null, onLinkConsumed: () -> Unit = {}) {
    // Batch 6: an author's profile is an overlay above whatever is open (place, ratings...), so closing it returns exactly there.
    // Opening a place from it goes through the same path as a shared link, which also closes the screens it covered.
    var authorOpen by rememberSaveable { mutableStateOf<String?>(null) }
    var placeFromAuthor by androidx.compose.runtime.remember { mutableStateOf<ShareTarget?>(null) }
    androidx.compose.runtime.CompositionLocalProvider(LocalOpenAuthor provides { id: String -> authorOpen = id }) {
        Box(Modifier.fillMaxSize()) {
            UserHomeContent(
                session = session, authVm = authVm, link = placeFromAuthor ?: link,
                onLinkConsumed = { if (placeFromAuthor != null) placeFromAuthor = null else onLinkConsumed() },
            )
            authorOpen?.let { id ->
                androidx.compose.material3.Surface(Modifier.fillMaxSize()) {
                    AuthorProfileScreen(
                        authorId = id, session = session, onBack = { authorOpen = null },
                        onOpenPlace = { placeId -> authorOpen = null; placeFromAuthor = ShareTarget(ShareKind.PLACE, placeId) },
                    )
                }
            }
        }
    }
}

@Composable
private fun UserHomeContent(session: AuthState.SignedIn, authVm: AuthViewModel, link: ShareTarget?, onLinkConsumed: () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    // The second tab holds Explore (edit.md §5) and the search; 0 = Explore, 1 = search. The home search box opens the search.
    var discoverMode by rememberSaveable { mutableIntStateOf(0) }
    var openPlace by rememberSaveable { mutableStateOf<String?>(null) }
    var writeFor by rememberSaveable { mutableStateOf<String?>(null) }
    // T28-5: set when the experience form was opened from an event: its id and title (separated by a tab, which saves as one string).
    var writeEvent by rememberSaveable { mutableStateOf<String?>(null) }
    androidx.compose.runtime.remember(session.uid) { BlockList.switchTo(session.uid); LikeStore.switchTo(session.uid); session.uid } // before anything is drawn: never another account's list (U-01); returns the uid, not Unit (RememberReturnType)
    androidx.compose.runtime.LaunchedEffect(session.uid) { if (!session.isGuest) BlockList.load(session.uid) }
    // T25: registers this device for the account's notifications and follows the events topics (failures are retried at the next start).
    val appContext = androidx.compose.ui.platform.LocalContext.current.applicationContext
    androidx.compose.runtime.LaunchedEffect(session.uid) { if (!session.isGuest) NotificationSync(appContext).sync(session.uid) }
    var blockedOpen by rememberSaveable { mutableStateOf(false) }
    var ratingsFor by rememberSaveable { mutableStateOf<String?>(null) }
    var openEvent by rememberSaveable { mutableStateOf<String?>(null) }
    // edit.md §4: the experience detail; it is drawn above the place page (or the home) it was opened from, so back returns there.
    var openExperience by rememberSaveable { mutableStateOf<String?>(null) }
    // edit.md §2.5: the open «عرض الكل» list of the home screen (a HomeList name) and the city the home was showing.
    var viewAll by rememberSaveable { mutableStateOf<String?>(null) }
    var viewAllCity by rememberSaveable { mutableStateOf<String?>(null) }
    var editOpen by rememberSaveable { mutableStateOf(false) }
    // «الإعدادات»: حسابي ← إعدادات ← شاشة فرعية. The sub-screens below take precedence, so back from one returns here.
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    var suggestOpen by rememberSaveable { mutableStateOf(false) }
    var mineOpen by rememberSaveable { mutableStateOf(false) }
    // Batch 3: «تجاربي» (the author's experiences). Edit opens the form, a place opens its page; back from either returns here.
    var myExpOpen by rememberSaveable { mutableStateOf(false) }
    var commentsFor by rememberSaveable { mutableStateOf<String?>(null) }
    var notifsOpen by rememberSaveable { mutableStateOf(false) }
    val inboxTick by NoticeInbox.changes.collectAsState()
    val unread = androidx.compose.runtime.remember(inboxTick, session.uid) { if (session.isGuest) 0 else NoticeInbox.unread(appContext, session.uid) }
    // T24: a shared link closes whatever sub-screen is open and shows its place or event. Declared before any early return below.
    androidx.compose.runtime.LaunchedEffect(link) {
        if (link == null) return@LaunchedEffect
        editOpen = false; blockedOpen = false; settingsOpen = false; suggestOpen = false; mineOpen = false; notifsOpen = false; myExpOpen = false
        writeFor = null; ratingsFor = null; commentsFor = null
        openExperience = null; viewAll = null
        when (link.kind) {
            ShareKind.PLACE -> { openEvent = null; openPlace = link.id }
            ShareKind.EVENT -> { openPlace = null; openEvent = link.id }
            ShareKind.EXPERIENCE -> { openPlace = null; openEvent = null; openExperience = link.id }
        }
        onLinkConsumed()
    }
    if (editOpen) {
        EditProfileScreen(session = session, authVm = authVm, onBack = { editOpen = false })
        return
    }
    BackHandler(enabled = notifsOpen) { notifsOpen = false }
    if (notifsOpen) {
        NotificationsScreen(
            session = session, onBack = { notifsOpen = false },
            onOpen = { kind, id ->
                notifsOpen = false
                openExperience = null; viewAll = null
                when (kind) {
                    ShareKind.PLACE -> { openEvent = null; openPlace = id }
                    ShareKind.EVENT -> { openPlace = null; openEvent = id }
                    ShareKind.EXPERIENCE -> { openPlace = null; openEvent = null; openExperience = id }
                }
            },
        )
        return
    }
    BackHandler(enabled = blockedOpen) { blockedOpen = false }
    if (blockedOpen) {
        BlockedUsersScreen(session = session, onBack = { blockedOpen = false })
        return
    }
    BackHandler(enabled = myExpOpen) { myExpOpen = false }
    // Place suggestions: the form and the user's own list (the list takes precedence; back from it returns to the form).
    BackHandler(enabled = mineOpen) { mineOpen = false }
    BackHandler(enabled = suggestOpen && !mineOpen) { suggestOpen = false }
    if (mineOpen) {
        MySuggestionsScreen(
            session = session, onBack = { mineOpen = false },
            onSuggest = { mineOpen = false; suggestOpen = true },
            onOpenPlace = { mineOpen = false; suggestOpen = false; openPlace = it },
        )
        return
    }
    if (suggestOpen) {
        SuggestPlaceScreen(onBack = { suggestOpen = false }, onOpenMine = { mineOpen = true })
        return
    }
    BackHandler(enabled = commentsFor != null) { commentsFor = null }
    BackHandler(enabled = ratingsFor != null && commentsFor == null) { ratingsFor = null }
    BackHandler(enabled = writeFor != null && commentsFor == null && ratingsFor == null) { writeFor = null }
    BackHandler(enabled = openExperience != null && commentsFor == null) { openExperience = null }
    BackHandler(enabled = openPlace != null && openExperience == null && writeFor == null && commentsFor == null && ratingsFor == null) { openPlace = null }
    // An event detail closes after the place it may have opened (place screens take precedence below).
    BackHandler(enabled = viewAll != null && openPlace == null && openExperience == null && openEvent == null && commentsFor == null && ratingsFor == null && writeFor == null) { viewAll = null }
    BackHandler(enabled = openEvent != null && openPlace == null && openExperience == null && writeFor == null && commentsFor == null && ratingsFor == null) { openEvent = null }

    val commentsId = commentsFor
    if (commentsId != null) {
        CommentsScreen(experienceId = commentsId, session = session, onBack = { commentsFor = null })
        return
    }

    val ratingsId = ratingsFor
    if (ratingsId != null) {
        RatingsScreen(placeId = ratingsId, session = session, onBack = { ratingsFor = null }, onOpenComments = { commentsFor = it }, onOpenExperience = { openExperience = it })
        return
    }

    val writeId = writeFor
    if (writeId != null) {
        val ev = writeEvent?.split('\t', limit = 2)
        ExperienceFormScreen(
            placeId = writeId, session = session, onBack = { writeFor = null; writeEvent = null },
            eventId = ev?.getOrNull(0).orEmpty(), eventTitle = ev?.getOrNull(1).orEmpty(),
        )
        return
    }
    val experienceId = openExperience
    if (experienceId != null) {
        ExperienceDetailScreen(
            experienceId = experienceId, session = session, onBack = { openExperience = null },
            // The place is opened from the detail: the detail closes, the place shows (back from it returns to where the detail was opened).
            onOpenPlace = { openExperience = null; openPlace = it }, onOpenComments = { commentsFor = it },
        )
        return
    }
    val openId = openPlace
    if (openId != null) {
        Scaffold(
            bottomBar = {
                UserNavBar(selected = tab, onSelect = { tab = it; openPlace = null; openEvent = null; settingsOpen = false; viewAll = null })
            },
        ) { padding ->
            PlaceDetailScreen(
                placeId = openId, session = session, onBack = { openPlace = null },
                onWriteExperience = { writeFor = openId }, onOpenComments = { commentsFor = it }, onOpenRatings = { ratingsFor = openId },
                // The event screen links back to the place, so the place is closed rather than stacked under it.
                onOpenEvent = { openPlace = null; openEvent = it },
                modifier = Modifier.padding(padding), onOpenExperience = { openExperience = it },
            )
        }
        return
    }
    val eventId = openEvent
    if (eventId != null) {
        EventDetailScreen(eventId = eventId, session = session, onBack = { openEvent = null }, onOpenPlace = { openPlace = it },
            onShareExperience = { placeId, evId, title -> writeEvent = evId + '\t' + title; writeFor = placeId },
        )
        return
    }

    // «عرض الكل»: drawn below the place / experience / event it opens, so back from those returns to the list.
    val listKind = viewAll?.let { name -> HomeList.entries.firstOrNull { it.name == name } }
    if (listKind != null) {
        Scaffold(bottomBar = { UserNavBar(selected = tab, onSelect = { tab = it; viewAll = null }) }) { padding ->
            Box(Modifier.padding(padding)) {
                when (listKind) {
                    HomeList.LATEST -> LatestExperiencesScreen(onBack = { viewAll = null }, onOpenExperience = { openExperience = it }, onOpenPlace = { openPlace = it })
                    else -> HomePlacesListScreen(listKind, viewAllCity, onBack = { viewAll = null }, onOpenPlace = { openPlace = it })
                }
            }
        }
        return
    }

    if (myExpOpen && !session.isGuest) {
        MyExperiencesScreen(
            session = session, onBack = { myExpOpen = false },
            onOpenPlace = { openPlace = it }, onEdit = { writeFor = it },
        )
        return
    }

    if (settingsOpen && !session.isGuest) {
        SettingsScreen(
            session = session, authVm = authVm, onBack = { settingsOpen = false },
            onSuggest = { suggestOpen = true }, onMine = { mineOpen = true }, onBlocked = { blockedOpen = true },
        )
        return
    }

    Scaffold(
        bottomBar = {
            UserNavBar(selected = tab, onSelect = { tab = it })
        },
    ) { padding ->
        Box(Modifier.padding(padding)) {
            when (tab) {
                0 -> HomeScreen(userName = if (session.isGuest) "" else session.displayName, onOpen = { openPlace = it }, onSearch = { discoverMode = 1; tab = 1 }, onOpenEvent = { openEvent = it },
                    onOpenExperience = { openExperience = it }, onViewAll = { kind, city -> viewAllCity = city; viewAll = kind.name },
                    onNotifications = if (session.isGuest) null else ({ notifsOpen = true }), unread = unread)
                1 -> androidx.compose.foundation.layout.Column(Modifier.fillMaxSize()) {
                    androidx.compose.foundation.layout.Row(
                        Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
                    ) {
                        app.jarrabt.core.designsystem.BrandChip(selected = discoverMode == 0, label = stringResource(R.string.discover_explore), onClick = { discoverMode = 0 }, compact = true)
                        app.jarrabt.core.designsystem.BrandChip(selected = discoverMode == 1, label = stringResource(R.string.discover_search), onClick = { discoverMode = 1 }, compact = true)
                    }
                    Box(Modifier.weight(1f)) {
                        if (discoverMode == 0) ExploreScreen(session = session, onOpenExperience = { openExperience = it }, onOpenPlace = { openPlace = it })
                        else SearchScreen(
                            onOpen = { openPlace = it }, onOpenEvent = { openEvent = it }, onOpenExperience = { openExperience = it },
                            historyOwner = session.uid,
                            onSuggest = if (session.isGuest) null else ({ suggestOpen = true }),
                        )
                    }
                }
                2 -> MapScreen(onOpen = { openPlace = it })
                3 -> SavedPlacesScreen(session = session, onOpen = { openPlace = it }, onOpenEvent = { openEvent = it })
                else -> ProfileScreen(
                    session = session, authVm = authVm,
                    onEdit = { editOpen = true }, onSettings = { settingsOpen = true },
                    onOpenPlace = { openPlace = it }, onMyExperiences = { myExpOpen = true },
                )
            }
        }
    }
}

/** The five bottom tabs; also shown under the place page (design page 4) where choosing a tab leaves the place. */
@Composable
private fun UserNavBar(selected: Int, onSelect: (Int) -> Unit) {
    NavigationBar {
        NavigationBarItem(
            selected = selected == 0, onClick = { onSelect(0) },
            icon = { Icon(if (selected == 0) Icons.Filled.Home else Icons.Outlined.Home, contentDescription = null) }, label = { Text(stringResource(R.string.tab_home)) },
        )
        NavigationBarItem(
            selected = selected == 1, onClick = { onSelect(1) },
            icon = { Icon(if (selected == 1) Icons.Filled.Search else Icons.Outlined.Search, contentDescription = null) }, label = { Text(stringResource(R.string.tab_discover)) },
        )
        NavigationBarItem(
            selected = selected == 2, onClick = { onSelect(2) },
            icon = { Icon(if (selected == 2) Icons.Filled.Map else Icons.Outlined.Map, contentDescription = null) }, label = { Text(stringResource(R.string.tab_map)) },
        )
        NavigationBarItem(
            selected = selected == 3, onClick = { onSelect(3) },
            icon = { Icon(if (selected == 3) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder, contentDescription = null) }, label = { Text(stringResource(R.string.tab_saved)) },
        )
        NavigationBarItem(
            selected = selected == 4, onClick = { onSelect(4) },
            icon = { Icon(if (selected == 4) Icons.Filled.Person else Icons.Outlined.Person, contentDescription = null) }, label = { Text(stringResource(R.string.tab_account)) },
        )
    }
}
