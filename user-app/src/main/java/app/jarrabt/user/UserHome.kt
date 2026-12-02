package app.jarrabt.user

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
    var savedOpen by rememberSaveable { mutableStateOf(false) }
    var ratingsFor by rememberSaveable { mutableStateOf<String?>(null) }
    BackHandler(enabled = blockedOpen) { blockedOpen = false }
    if (blockedOpen) {
        BlockedUsersScreen(session = session, onBack = { blockedOpen = false })
        return
    }
    var commentsFor by rememberSaveable { mutableStateOf<String?>(null) }
    BackHandler(enabled = commentsFor != null) { commentsFor = null }
    BackHandler(enabled = ratingsFor != null && commentsFor == null) { ratingsFor = null }
    BackHandler(enabled = writeFor != null && commentsFor == null && ratingsFor == null) { writeFor = null }
    BackHandler(enabled = openPlace != null && writeFor == null && commentsFor == null && ratingsFor == null) { openPlace = null }
    // Saved list sits above the place detail it opens, so it closes last-in-first-out with it.
    BackHandler(enabled = savedOpen && openPlace == null) { savedOpen = false }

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
        PlaceDetailScreen(placeId = openId, session = session, onBack = { openPlace = null }, onWriteExperience = { writeFor = openId }, onOpenComments = { commentsFor = it }, onOpenRatings = { ratingsFor = openId })
        return
    }
    if (savedOpen) {
        SavedPlacesScreen(session = session, onBack = { savedOpen = false }, onOpen = { openPlace = it })
        return
    }

    Scaffold(
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = tab == 0, onClick = { tab = 0 },
                    icon = { Text("🧭") }, label = { Text(stringResource(R.string.tab_discover)) },
                )
                NavigationBarItem(
                    selected = tab == 1, onClick = { tab = 1 },
                    icon = { Text("📝") }, label = { Text(stringResource(R.string.tab_feed)) },
                )
                NavigationBarItem(
                    selected = tab == 2, onClick = { tab = 2 },
                    icon = { Text("🗺️") }, label = { Text(stringResource(R.string.tab_map)) },
                )
                NavigationBarItem(
                    selected = tab == 3, onClick = { tab = 3 },
                    icon = { Text("👤") }, label = { Text(stringResource(R.string.tab_account)) },
                )
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding)) {
            when (tab) {
                0 -> DiscoverScreen(onOpen = { openPlace = it })
                1 -> FeedScreen(session = session, onOpenPlace = { openPlace = it }, onOpenComments = { commentsFor = it })
                2 -> MapScreen(onOpen = { openPlace = it })
                else -> androidx.compose.foundation.layout.Column(Modifier.fillMaxSize()) {
                    if (!session.isGuest) {
                        androidx.compose.material3.TextButton(onClick = { savedOpen = true }) { Text(stringResource(R.string.saved_title)) }
                        androidx.compose.material3.TextButton(onClick = { blockedOpen = true }) { Text(stringResource(R.string.blocked_title)) }
                    }
                    Box(Modifier.weight(1f)) { AccountScreen(session = session, vm = authVm) }
                }
            }
        }
    }
}
