package app.jarrabt.user

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.jarrabt.auth.AccountScreen
import app.jarrabt.auth.AuthState
import app.jarrabt.auth.AuthViewModel
import app.jarrabt.core.designsystem.jarrabtGradient
import app.jarrabt.data.PROFILE_GRID_MAX
import app.jarrabt.data.ProfilePhoto
import app.jarrabt.data.avatarInitial
import coil3.compose.AsyncImage
import java.text.NumberFormat
import java.util.Locale

/**
 * «حسابي» (design page 7): avatar, name, short bio, three numbers (تجارب · محفوظات · تقييمات), a 3-column grid of the user's
 * own experience photos, then «تعديل الملف» and «المستخدمون المحظورون». Place suggestions (earlier addition) stay reachable below.
 * Guests get the sign-in prompt of [AccountScreen] instead.
 */
@Composable
fun ProfileScreen(
    session: AuthState.SignedIn,
    authVm: AuthViewModel,
    onEdit: () -> Unit,
    onBlocked: () -> Unit,
    onSuggest: () -> Unit,
    onMine: () -> Unit,
    onOpenPlace: (String) -> Unit,
) {
    if (session.isGuest) {
        AccountScreen(session = session, vm = authVm)
        return
    }
    val vm: ProfileViewModel = viewModel(key = "profile-${session.uid}") { ProfileViewModel(session.uid) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val profile by authVm.profile.collectAsStateWithLifecycle()
    // The view models outlive the tab: reload on every visit (a review may have been approved, a place saved or unsaved).
    LaunchedEffect(session.uid) { authVm.loadProfile(session.uid) }
    LaunchedEffect(Unit) { vm.load() }

    val name = profile?.displayName?.ifBlank { null } ?: session.displayName
    val bio = profile?.bio.orEmpty()
    val photoUrl = profile?.photoUrl.orEmpty()

    Column(
        Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Avatar(name, photoUrl)
        Text(name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center)
        if (bio.isNotBlank()) {
            Text(bio, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }

        val nf = NumberFormat.getIntegerInstance(Locale.getDefault())
        val stats = ui.stats
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatCard(stats?.experiences?.let { nf.format(it) } ?: "–", stringResource(R.string.prof_stat_experiences), Modifier.weight(1f))
            StatCard(stats?.saved?.let { nf.format(it) } ?: "–", stringResource(R.string.prof_stat_saved), Modifier.weight(1f))
            StatCard(stats?.published?.let { nf.format(it) } ?: "–", stringResource(R.string.prof_stat_ratings), Modifier.weight(1f))
        }

        when {
            ui.loading -> CircularProgressIndicator()
            ui.error != null -> {
                Text(stringResource(ui.error!!), color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
                Button(onClick = vm::load) { Text(stringResource(R.string.retry)) }
            }
            ui.photos.isEmpty() -> Text(
                stringResource(R.string.prof_photos_empty), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
            )
            else -> PhotoGrid(ui.photos, onOpenPlace)
        }

        OutlinedButton(onClick = onEdit, modifier = Modifier.fillMaxWidth().height(48.dp)) { Text(stringResource(R.string.prof_edit)) }
        FilledTonalButton(onClick = onBlocked, modifier = Modifier.fillMaxWidth().height(48.dp)) { Text(stringResource(R.string.blocked_title)) }
        OutlinedButton(onClick = onSuggest, modifier = Modifier.fillMaxWidth().height(48.dp)) { Text(stringResource(R.string.sug_entry)) }
        OutlinedButton(onClick = onMine, modifier = Modifier.fillMaxWidth().height(48.dp)) { Text(stringResource(R.string.sug_mine)) }
    }
}

@Composable
private fun Avatar(name: String, photoUrl: String) {
    Box(Modifier.size(84.dp).clip(CircleShape), contentAlignment = Alignment.Center) {
        if (photoUrl.isNotBlank()) {
            AsyncImage(model = photoUrl, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Box(Modifier.fillMaxSize().jarrabtGradient(), contentAlignment = Alignment.Center) {
                Text(avatarInitial(name), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@Composable
private fun StatCard(value: String, label: String, modifier: Modifier) {
    Card(modifier, shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.fillMaxWidth().padding(vertical = 14.dp, horizontal = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.primary)
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Up to nine square tiles, three per row; a tile opens the place its experience is about. */
@Composable
private fun PhotoGrid(photos: List<ProfilePhoto>, onOpenPlace: (String) -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        photos.take(PROFILE_GRID_MAX).chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { p ->
                    AsyncImage(
                        model = p.url, contentDescription = stringResource(R.string.prof_photo_desc), contentScale = ContentScale.Crop,
                        modifier = Modifier.weight(1f).aspectRatio(1f).clip(RoundedCornerShape(14.dp)).clickable { onOpenPlace(p.placeId) },
                    )
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/**
 * «تعديل الملف»: the shared account screen (name, bio, sign out, delete account) under a back button,
 * with the avatar on top; tapping it or «تغيير الصورة» opens the photo picker.
 */
@Composable
fun EditProfileScreen(session: AuthState.SignedIn, authVm: AuthViewModel, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val vm: ProfileViewModel = viewModel(key = "profile-${session.uid}") { ProfileViewModel(session.uid) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val profile by authVm.profile.collectAsStateWithLifecycle()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        vm.changeAvatar(context, uri) { url -> authVm.setPhotoUrl(url) }
    }
    val pick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    val name = profile?.displayName?.ifBlank { null } ?: session.displayName

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        IconButton(onClick = onBack, modifier = Modifier.padding(start = 4.dp, top = 4.dp)) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.btn_back))
        }
        Box(Modifier.weight(1f)) {
            AccountScreen(session = session, vm = authVm, header = {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(bottom = 16.dp)) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.clip(CircleShape).clickable(enabled = !ui.avatarBusy, onClick = pick)) {
                        Avatar(name, profile?.photoUrl.orEmpty())
                        if (ui.avatarBusy) CircularProgressIndicator()
                    }
                    TextButton(onClick = pick, enabled = !ui.avatarBusy) {
                        Icon(Icons.Filled.PhotoCamera, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.prof_avatar_change))
                    }
                    ui.avatarError?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center) }
                }
            })
        }
    }
}
