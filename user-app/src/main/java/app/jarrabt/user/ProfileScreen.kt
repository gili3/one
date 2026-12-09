package app.jarrabt.user

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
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
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.jarrabt.auth.AccountScreen
import app.jarrabt.auth.AuthState
import app.jarrabt.auth.AuthViewModel
import app.jarrabt.core.designsystem.JarrabtColors
import app.jarrabt.core.designsystem.jarrabtGradient
import app.jarrabt.data.PROFILE_GRID_MAX
import app.jarrabt.data.ProfilePhoto
import app.jarrabt.data.avatarInitial
import coil3.compose.AsyncImage
import java.text.NumberFormat
import java.util.Locale

/**
 * «حسابي» (design page 7): a teal gradient header with the title and the settings gear, the 104dp avatar overlapping it with a small
 * «تغيير الصورة» button, name and bio, ONE card with three numbers (تجارب · محفوظات · تقييمات), a wide filled «تعديل الملف» button
 * and the 3-column grid «صور تجاربي». No lists here: suggestions, blocked users, privacy, sign out and delete account live in the settings screen.
 * Guests get the sign-in prompt of [AccountScreen] instead.
 */
@Composable
fun ProfileScreen(
    session: AuthState.SignedIn,
    authVm: AuthViewModel,
    onEdit: () -> Unit,
    onSettings: () -> Unit,
    onOpenPlace: (String) -> Unit,
    onMyExperiences: () -> Unit = {},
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
    val pickAvatar = rememberAvatarPicker(vm, authVm)

    val name = profile?.displayName?.ifBlank { null } ?: session.displayName
    val bio = profile?.bio.orEmpty()
    val photoUrl = profile?.photoUrl.orEmpty()
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val headerHeight = statusTop + 112.dp

    RefreshBox(loading = ui.loading, onRefresh = vm::load, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Box(Modifier.fillMaxWidth()) {
                Box(
                    Modifier.fillMaxWidth().height(headerHeight)
                        .background(Brush.verticalGradient(listOf(JarrabtColors.DeepTeal, JarrabtColors.DeepTealDark))),
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(top = statusTop).padding(horizontal = 16.dp).height(56.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            stringResource(R.string.tab_account), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold,
                            color = JarrabtColors.SoftIvory, modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = onSettings, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.settings_title), tint = JarrabtColors.SoftIvory)
                        }
                    }
                }
                Column(
                    Modifier.fillMaxWidth().padding(top = headerHeight - AVATAR_SIZE / 2).padding(horizontal = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(Modifier.size(AVATAR_SIZE)) {
                        Avatar(name, photoUrl, AVATAR_SIZE)
                        if (ui.avatarBusy) CircularProgressIndicator(Modifier.align(Alignment.Center))
                        // 44dp touch target around a small 32dp badge.
                        Box(
                            Modifier.align(Alignment.BottomEnd).size(44.dp).clip(CircleShape).clickable(enabled = !ui.avatarBusy, onClick = pickAvatar),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(Modifier.size(32.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.Filled.PhotoCamera, contentDescription = stringResource(R.string.prof_avatar_change),
                                    tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                    ui.avatarError?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center) }
                    Text(name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center)
                    if (bio.isNotBlank()) {
                        Text(bio, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                    }

                    val nf = NumberFormat.getIntegerInstance(Locale.getDefault())
                    val stats = ui.stats
                    StatsCard(
                        listOf(
                            (stats?.experiences?.let { nf.format(it) } ?: "–") to stringResource(R.string.prof_stat_experiences),
                            (stats?.saved?.let { nf.format(it) } ?: "–") to stringResource(R.string.prof_stat_saved),
                            (stats?.published?.let { nf.format(it) } ?: "–") to stringResource(R.string.prof_stat_ratings),
                        ),
                    )

                    Button(onClick = onEdit, modifier = Modifier.fillMaxWidth().height(48.dp)) { Text(stringResource(R.string.prof_edit)) }

                    MyExperiencesEntry(rejected = ui.rejected, onClick = onMyExperiences)

                    Text(
                        stringResource(R.string.prof_photos_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    when {
                        ui.loading -> CircularProgressIndicator()
                        ui.error != null -> {
                            LoadErrorText("profile.load", ui.error!!, TextAlign.Center)
                            OutlinedButton(onClick = vm::load) { Text(stringResource(R.string.retry)) }
                        }
                        ui.photos.isEmpty() -> Text(
                            stringResource(R.string.prof_photos_empty), style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
                        )
                        else -> PhotoGrid(ui.photos, onOpenPlace)
                    }
                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }
}

private val AVATAR_SIZE = 104.dp

/** Launches the system photo picker and, on a result, crops/uploads it through [ProfileViewModel.changeAvatar]; shared by «حسابي» and «تعديل الملف». */
@Composable
private fun rememberAvatarPicker(vm: ProfileViewModel, authVm: AuthViewModel): () -> Unit {
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        vm.changeAvatar(context, uri) { url -> authVm.setPhotoUrl(url) }
    }
    return { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
}

@Composable
private fun Avatar(name: String, photoUrl: String, size: Dp = 84.dp) {
    Box(Modifier.size(size).clip(CircleShape), contentAlignment = Alignment.Center) {
        if (photoUrl.isNotBlank()) {
            AsyncImage(model = photoUrl, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Box(Modifier.fillMaxSize().jarrabtGradient(), contentAlignment = Alignment.Center) {
                Text(avatarInitial(name), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

/** One card, three numbers side by side with thin dividers. */
@Composable
private fun StatsCard(items: List<Pair<String, String>>) {
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
        Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            items.forEachIndexed { i, (value, label) ->
                if (i > 0) Box(Modifier.width(1.dp).height(36.dp).background(MaterialTheme.colorScheme.outlineVariant))
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.primary)
                    Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** Row that opens «تجاربي»; when some of the latest experiences were not published it says so, in the error colour. */
@Composable
private fun MyExperiencesEntry(rejected: Int, onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick), shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(R.string.myexp_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            if (rejected > 0) {
                Text(stringResource(R.string.myexp_attention), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            } else {
                Text(stringResource(R.string.myexp_entry_sub), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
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
    val vm: ProfileViewModel = viewModel(key = "profile-${session.uid}") { ProfileViewModel(session.uid) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val profile by authVm.profile.collectAsStateWithLifecycle()
    val pick = rememberAvatarPicker(vm, authVm)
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
