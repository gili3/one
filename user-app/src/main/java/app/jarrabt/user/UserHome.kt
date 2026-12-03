package app.jarrabt.user

import androidx.compose.foundation.clickable
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.AddLocationAlt
import androidx.compose.material.icons.outlined.PinDrop
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.jarrabt.auth.AccountScreen
import app.jarrabt.auth.AuthState
import app.jarrabt.auth.AuthViewModel

@Composable
fun UserHome(session: AuthState.SignedIn, authVm: AuthViewModel) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var openPlace by rememberSaveable { mutableStateOf<String?>(null) }
    var writeFor by rememberSaveable { mutableStateOf<String?>(null) }
    androidx.compose.runtime.LaunchedEffect(session.uid) { if (!session.isGuest) BlockList.load(session.uid) }
    var blockedOpen by rememberSaveable { mutableStateOf(false) }
    var ratingsFor by rememberSaveable { mutableStateOf<String?>(null) }
    var openEvent by rememberSaveable { mutableStateOf<String?>(null) }
    BackHandler(enabled = blockedOpen) { blockedOpen = false }
    if (blockedOpen) {
        BlockedUsersScreen(session = session, onBack = { blockedOpen = false })
        return
    }
    // Place suggestions: the form and the user's own list (the list takes precedence; back from it returns to the form).
    var suggestOpen by rememberSaveable { mutableStateOf(false) }
    var mineOpen by rememberSaveable { mutableStateOf(false) }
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
    var commentsFor by rememberSaveable { mutableStateOf<String?>(null) }
    BackHandler(enabled = commentsFor != null) { commentsFor = null }
    BackHandler(enabled = ratingsFor != null && commentsFor == null) { ratingsFor = null }
    BackHandler(enabled = writeFor != null && commentsFor == null && ratingsFor == null) { writeFor = null }
    BackHandler(enabled = openPlace != null && writeFor == null && commentsFor == null && ratingsFor == null) { openPlace = null }
    // An event detail closes after the place it may have opened (place screens take precedence below).
    BackHandler(enabled = openEvent != null && openPlace == null && writeFor == null && commentsFor == null && ratingsFor == null) { openEvent = null }

    val commentsId = commentsFor
    if (commentsId != null) {
        CommentsScreen(experienceId = commentsId, session = session, onBack = { commentsFor = null })
        return
    }

    val ratingsId = ratingsFor
    if (ratingsId != null) {
        RatingsScreen(placeId = ratingsId, session = session, onBack = { ratingsFor = null }, onOpenComments = { commentsFor = it })
        return
    }

    val writeId = writeFor
    if (writeId != null) {
        ExperienceFormScreen(placeId = writeId, session = session, onBack = { writeFor = null })
        return
    }
    val openId = openPlace
    if (openId != null) {
        Scaffold(
            bottomBar = {
                UserNavBar(selected = tab, onSelect = { tab = it; openPlace = null; openEvent = null })
            },
        ) { padding ->
            PlaceDetailScreen(
                placeId = openId, session = session, onBack = { openPlace = null },
                onWriteExperience = { writeFor = openId }, onOpenComments = { commentsFor = it }, onOpenRatings = { ratingsFor = openId },
                // The event screen links back to the place, so the place is closed rather than stacked under it.
                onOpenEvent = { openPlace = null; openEvent = it },
                modifier = Modifier.padding(padding),
            )
        }
        return
    }
    val eventId = openEvent
    if (eventId != null) {
        EventDetailScreen(eventId = eventId, session = session, onBack = { openEvent = null }, onOpenPlace = { openPlace = it })
        return
    }

    Scaffold(
        bottomBar = {
            UserNavBar(selected = tab, onSelect = { tab = it })
        },
    ) { padding ->
        Box(Modifier.padding(padding)) {
            when (tab) {
                0 -> HomeScreen(userName = if (session.isGuest) "" else session.displayName, onOpen = { openPlace = it }, onSearch = { tab = 1 }, onOpenEvent = { openEvent = it })
                1 -> SearchScreen(
                    onOpen = { openPlace = it }, onOpenEvent = { openEvent = it },
                    onSuggest = if (session.isGuest) null else ({ suggestOpen = true }),
                )
                2 -> MapScreen(onOpen = { openPlace = it })
                3 -> SavedPlacesScreen(session = session, onOpen = { openPlace = it })
                else -> androidx.compose.foundation.layout.Column(Modifier.fillMaxSize()) {
                    if (!session.isGuest) {
                        androidx.compose.material3.ListItem(
                            modifier = Modifier.clickable { blockedOpen = true },
                            leadingContent = { Icon(Icons.Outlined.Block, contentDescription = null) },
                            headlineContent = { Text(stringResource(R.string.blocked_title)) },
                            trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                        )
                        androidx.compose.material3.ListItem(
                            modifier = Modifier.clickable { suggestOpen = true },
                            leadingContent = { Icon(Icons.Outlined.AddLocationAlt, contentDescription = null) },
                            headlineContent = { Text(stringResource(R.string.sug_entry)) },
                            trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                        )
                        androidx.compose.material3.ListItem(
                            modifier = Modifier.clickable { mineOpen = true },
                            leadingContent = { Icon(Icons.Outlined.PinDrop, contentDescription = null) },
                            headlineContent = { Text(stringResource(R.string.sug_mine)) },
                            trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                        )
                    }
                    Box(Modifier.weight(1f)) { AccountScreen(session = session, vm = authVm) }
                }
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
