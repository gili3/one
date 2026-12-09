package app.jarrabt.admin

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.jarrabt.data.ImageUtils
import app.jarrabt.data.Place
import app.jarrabt.data.MAX_PLACE_TAGS
import app.jarrabt.data.PlaceDraft
import app.jarrabt.data.decodeSchedule
import app.jarrabt.data.encode
import app.jarrabt.data.PLACE_AMENITY_KEYS
import app.jarrabt.data.PLACE_PRICE_MAX
import app.jarrabt.data.formatPlaceTags
import app.jarrabt.data.sanitizeAmenities
import app.jarrabt.data.parsePlaceTags
import app.jarrabt.data.Taxon
import app.jarrabt.maps.LocationPickerField
import coil3.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Form state that must survive the process being killed while the form is open (the system restores it from these savers).
private val UriListSaver = listSaver<List<Uri>, String>(save = { it.map(Uri::toString) }, restore = { it.map(Uri::parse) })
private val StringListSaver = listSaver<List<String>, String>(save = { it }, restore = { it })

@Composable
private fun StatusLine(ui: AdminUi, onRetry: (() -> Unit)? = null) {
    if (ui.busy || ui.loading) CircularProgressIndicator(Modifier.padding(4.dp))
    ui.error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
    if (onRetry != null && ui.error == R.string.err_load && !ui.loading) {
        OutlinedButton(onClick = onRetry) { Text(stringResource(R.string.retry)) }
    }
    ui.info?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.primary) }
}

@Composable
private fun statusLabel(s: String): String = stringResource(
    when (s) { "active" -> R.string.status_active; "draft" -> R.string.status_draft; else -> R.string.status_archived },
)

// ---------------------------------------------------------------- places list

@Composable
fun PlacesTab(
    ui: AdminUi, canDelete: Boolean, onAdd: () -> Unit, onEdit: (Place) -> Unit, onDelete: (Place) -> Unit,
    onSuggestions: () -> Unit, onLoadMore: () -> Unit, onRetry: () -> Unit,
) {
    val cityNames = ui.cities.associate { it.id to it.name }
    var confirmDelete by remember { mutableStateOf<Place?>(null) }
    confirmDelete?.let { p ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text(stringResource(R.string.dlg_delete_place_title)) },
            text = { Text(stringResource(R.string.dlg_delete_place_body, p.name)) },
            confirmButton = {
                TextButton(onClick = { confirmDelete = null; onDelete(p) }) {
                    Text(stringResource(R.string.btn_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text(stringResource(R.string.btn_cancel)) } },
        )
    }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onAdd, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.btn_add_place)) }
                OutlinedButton(onClick = onSuggestions, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.sugr_entry)) }
                StatusLine(ui, onRetry)
            }
        }
        if (ui.places.isEmpty() && !ui.loading && ui.error == null) item { Text(stringResource(R.string.empty_list)) }
        items(ui.places, key = { it.id }) { p ->
            Card(Modifier.fillMaxWidth().clickable { onEdit(p) }) {
                Column(Modifier.padding(12.dp)) {
                    Text(p.name, style = MaterialTheme.typography.titleMedium)
                    Text(
                        stringResource(R.string.place_meta, cityNames[p.cityId].orEmpty(), statusLabel(p.status)),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    // T07: only staff with places.delete see the button; the server still re-checks the permission.
                    if (canDelete) {
                        TextButton(onClick = { confirmDelete = p }, enabled = !ui.busy) {
                            Text(stringResource(R.string.btn_delete), color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
        if (!ui.placesEnd && ui.places.isNotEmpty()) item {
            if (ui.loadingMore) CircularProgressIndicator(Modifier.padding(4.dp))
            else OutlinedButton(onClick = onLoadMore, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.btn_load_more)) }
        }
    }
}

// ---------------------------------------------------------------- place form

@Composable
fun PlaceFormScreen(
    ui: AdminUi,
    initial: Place?,
    onSave: (PlaceDraft, List<Uri>, Uri?, Uri?) -> Unit,
    onClose: () -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(initial?.name.orEmpty()) }
    var description by rememberSaveable { mutableStateOf(initial?.description.orEmpty()) }
    var address by rememberSaveable { mutableStateOf(initial?.address.orEmpty()) }
    var phone by rememberSaveable { mutableStateOf(initial?.phone.orEmpty()) }
    // Structured weekly hours (design page 5) are kept as a string so they survive rotation; "" = structured hours off.
    var scheduleCode by rememberSaveable { mutableStateOf(initial?.schedule?.encode().orEmpty()) }
    val schedule = remember(scheduleCode) { decodeSchedule(scheduleCode) }
    var hours by rememberSaveable { mutableStateOf(initial?.workingHours.orEmpty()) }
    var tagsText by rememberSaveable { mutableStateOf(formatPlaceTags(initial?.tags.orEmpty())) }
    var website by rememberSaveable { mutableStateOf(initial?.website.orEmpty()) }
    var instagram by rememberSaveable { mutableStateOf(initial?.instagram.orEmpty()) }
    var facebook by rememberSaveable { mutableStateOf(initial?.facebook.orEmpty()) }
    var priceLevel by rememberSaveable { mutableStateOf(initial?.priceLevel ?: 0) }
    var amenities by rememberSaveable { mutableStateOf(initial?.amenities.orEmpty().joinToString(",")) }
    // Location comes from the map picker. A stored (0, 0) means "never set" (the model's default), not a real place.
    val hasInitialLocation = initial != null && !(initial.lat == 0.0 && initial.lng == 0.0)
    var lat by rememberSaveable { mutableStateOf<Double?>(if (hasInitialLocation) initial?.lat else null) }
    var lng by rememberSaveable { mutableStateOf<Double?>(if (hasInitialLocation) initial?.lng else null) }
    var categoryId by rememberSaveable { mutableStateOf(initial?.categoryId.orEmpty()) }
    var cityId by rememberSaveable { mutableStateOf(initial?.cityId.orEmpty()) }
    var status by rememberSaveable { mutableStateOf(initial?.status ?: "active") }
    var featured by rememberSaveable { mutableStateOf(initial?.featured ?: false) }
    // Image state is saveable too: a form restored after the process was killed keeps the removed/added images instead of
    // silently going back to the stored ones. Picked images are always local files (crop output or a cache copy), never picker grants.
    var kept by rememberSaveable(stateSaver = StringListSaver) { mutableStateOf(initial?.photos.orEmpty()) }
    var picked by rememberSaveable(stateSaver = UriListSaver) { mutableStateOf<List<Uri>>(emptyList()) }
    // Official logo / cover: the stored URL stays until removed or replaced by a newly picked image.
    var logoUrl by rememberSaveable { mutableStateOf(initial?.logoUrl.orEmpty()) }
    var coverUrl by rememberSaveable { mutableStateOf(initial?.coverUrl.orEmpty()) }
    var newLogo by rememberSaveable { mutableStateOf<Uri?>(null) }
    var newCover by rememberSaveable { mutableStateOf<Uri?>(null) }
    // The version of the place this form was opened on; a save over a newer one is refused (someone else edited meanwhile).
    // Saved, not re-read from [initial], so a list reload while the form is open cannot silently move it forward.
    val baseSeconds by rememberSaveable { mutableStateOf(initial?.updatedAtSeconds ?: 0L) }
    val baseNanos by rememberSaveable { mutableStateOf(initial?.updatedAtNanos ?: 0) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // Every picked image goes through the crop dialog first (logo / cover) or a crop queue (gallery).
    var cropLogoSrc by remember { mutableStateOf<Uri?>(null) }
    var cropCoverSrc by remember { mutableStateOf<Uri?>(null) }
    var galleryQueue by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var galleryTotal by remember { mutableStateOf(0) }
    val logoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) cropLogoSrc = uri }
    val coverPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) cropCoverSrc = uri }
    val imageOnly = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(5)) { uris ->
        // Rules cap the official gallery at 10 photos in total (kept + new).
        val room = minOf(5 - picked.size, 10 - kept.size - picked.size).coerceAtLeast(0)
        val fresh = uris.filter { it !in picked }.take(room)
        galleryQueue = fresh
        galleryTotal = fresh.size
    }

    cropLogoSrc?.let { src ->
        ImageCropDialog(
            uri = src, preset = CropPreset.LOGO, title = stringResource(R.string.crop_logo_title),
            onDone = { newLogo = it; cropLogoSrc = null },
            onCancel = { cropLogoSrc = null },
        )
    }
    cropCoverSrc?.let { src ->
        ImageCropDialog(
            uri = src, preset = CropPreset.COVER, title = stringResource(R.string.crop_cover_title),
            onDone = { newCover = it; cropCoverSrc = null },
            onCancel = { cropCoverSrc = null },
        )
    }
    galleryQueue.firstOrNull()?.let { src ->
        ImageCropDialog(
            uri = src, preset = CropPreset.GALLERY,
            title = stringResource(R.string.crop_gallery_title, galleryTotal - galleryQueue.size + 1, galleryTotal),
            onDone = { picked = (picked + it).take(5); galleryQueue = galleryQueue.drop(1) },
            onUseOriginal = {
                galleryQueue = galleryQueue.drop(1)
                // Copied into the app cache first: the picker's grant would not survive a process restart.
                scope.launch {
                    val local = withContext(Dispatchers.IO) { runCatching { ImageUtils.copyToCache(context, src) }.getOrNull() }
                    if (local != null) picked = (picked + local).distinct().take(5)
                }
            },
            onCancel = { galleryQueue = galleryQueue.drop(1) },
        )
    }

    Column(
        Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TextButton(onClick = onClose) { Text(stringResource(R.string.btn_back)) }
        Text(stringResource(R.string.place_form_title), style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)

        OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.f_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(description, { description = it }, label = { Text(stringResource(R.string.f_description)) }, minLines = 3, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(address, { address = it }, label = { Text(stringResource(R.string.f_address)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(
            phone, { phone = it }, label = { Text(stringResource(R.string.f_phone)) }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), modifier = Modifier.fillMaxWidth(),
        )
        WorkingHoursEditor(
            schedule = schedule, legacyText = hours,
            onScheduleChange = { scheduleCode = it?.encode().orEmpty() },
            onLegacyChange = { hours = it },
        )
        OutlinedTextField(
            tagsText, { tagsText = it }, label = { Text(stringResource(R.string.f_tags)) },
            supportingText = { Text(stringResource(R.string.f_tags_hint, MAX_PLACE_TAGS)) },
            singleLine = true, modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            website, { website = it }, label = { Text(stringResource(R.string.f_website)) }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(instagram, { instagram = it }, label = { Text(stringResource(R.string.f_instagram)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(facebook, { facebook = it }, label = { Text(stringResource(R.string.f_facebook)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Text(stringResource(R.string.f_price))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            (0..PLACE_PRICE_MAX).forEach { level ->
                FilterChip(selected = priceLevel == level, onClick = { priceLevel = level }, label = { Text(stringResource(priceLabelRes(level))) })
            }
        }
        Text(stringResource(R.string.f_amenities))
        val amenitySet = remember(amenities) { amenities.split(',').filter { it.isNotEmpty() }.toSet() }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PLACE_AMENITY_KEYS.forEach { key ->
                FilterChip(
                    selected = key in amenitySet,
                    onClick = { amenities = sanitizeAmenities(if (key in amenitySet) amenitySet - key else amenitySet + key).joinToString(",") },
                    label = { Text(stringResource(amenityLabelRes(key))) },
                )
            }
        }
        LocationPickerField(
            lat = lat, lng = lng, modifier = Modifier.fillMaxWidth(),
            onPick = { la, lo -> lat = la; lng = lo },
            searchHint = name,
        )

        Text(stringResource(R.string.f_category))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ui.categories.filter { it.active || it.id == categoryId }.forEach { c ->
                FilterChip(selected = categoryId == c.id, onClick = { categoryId = c.id }, label = { Text(c.name) })
            }
        }
        Text(stringResource(R.string.f_city))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ui.cities.filter { it.active || it.id == cityId }.forEach { c ->
                FilterChip(selected = cityId == c.id, onClick = { cityId = c.id }, label = { Text(c.name) })
            }
        }
        Text(stringResource(R.string.f_status))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("active", "draft", "archived").forEach { s ->
                FilterChip(selected = status == s, onClick = { status = s }, label = { Text(statusLabel(s)) })
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Switch(checked = featured, onCheckedChange = { featured = it })
            Text(stringResource(R.string.f_featured))
        }

        Text(stringResource(R.string.official_images_title), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        Text(stringResource(R.string.official_images_hint), style = MaterialTheme.typography.bodySmall)
        OfficialImageRow(
            label = stringResource(R.string.f_logo), shown = newLogo?.toString() ?: logoUrl.ifBlank { null },
            preset = CropPreset.LOGO,
            onPick = { logoPicker.launch(imageOnly) },
            onRemove = { newLogo = null; logoUrl = "" },
        )
        OfficialImageRow(
            label = stringResource(R.string.f_cover), shown = newCover?.toString() ?: coverUrl.ifBlank { null },
            preset = CropPreset.COVER,
            onPick = { coverPicker.launch(imageOnly) },
            onRemove = { newCover = null; coverUrl = "" },
        )
        Text(stringResource(R.string.f_gallery))
        kept.forEach { url ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AsyncImage(
                    model = url, contentDescription = null, contentScale = ContentScale.Crop,
                    modifier = Modifier.width(110.dp).aspectRatio(CropPreset.GALLERY.aspect).clip(MaterialTheme.shapes.small),
                )
                TextButton(onClick = { kept = kept - url }) { Text(stringResource(R.string.btn_remove)) }
            }
        }
        if (picked.isNotEmpty()) Text(stringResource(R.string.photos_new, picked.size))
        OutlinedButton(
            onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.btn_pick_photos)) }

        StatusLine(ui)
        Button(
            enabled = !ui.busy, modifier = Modifier.fillMaxWidth(),
            onClick = {
                val draft = PlaceDraft(
                    id = initial?.id, name = name, categoryId = categoryId, cityId = cityId,
                    description = description, address = address, phone = phone, workingHours = hours,
                    schedule = schedule,
                    lat = lat ?: Double.NaN,
                    lng = lng ?: Double.NaN,
                    status = status, featured = featured, keptPhotos = kept,
                    logoUrl = logoUrl, coverUrl = coverUrl, tags = parsePlaceTags(tagsText),
                    website = website, instagram = instagram, facebook = facebook, priceLevel = priceLevel,
                    amenities = sanitizeAmenities(amenitySet),
                    expectedUpdatedAtSeconds = baseSeconds, expectedUpdatedAtNanos = baseNanos,
                )
                onSave(draft, picked, newLogo, newCover)
            },
        ) { Text(stringResource(R.string.btn_save)) }
    }
}

@Composable
internal fun OfficialImageRow(label: String, shown: String?, preset: CropPreset, onPick: () -> Unit, onRemove: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (shown != null) {
            // Preview in the same shape/ratio the visitors will see (round logo, 9:5 cover).
            val shape = if (preset.circle) CircleShape else MaterialTheme.shapes.small
            AsyncImage(
                model = shown, contentDescription = label, contentScale = ContentScale.Crop,
                modifier = Modifier.width(if (preset.circle) 72.dp else 144.dp).aspectRatio(preset.aspect).clip(shape),
            )
        }
        Column(Modifier.weight(1f)) {
            Text(label)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onPick) { Text(stringResource(if (shown == null) R.string.btn_pick_one else R.string.btn_replace)) }
                if (shown != null) TextButton(onClick = onRemove) { Text(stringResource(R.string.btn_remove)) }
            }
        }
    }
}

// ---------------------------------------------------------------- taxonomy

@Composable
fun TaxonomyTab(ui: AdminUi, onSave: (collection: String, id: String?, name: String, active: Boolean, order: Int, timeZone: String?) -> Unit) {
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { StatusLine(ui) }
        item { TaxonSection(stringResource(R.string.section_categories), "categories", ui.categories, onSave) }
        item { TaxonSection(stringResource(R.string.section_cities), "cities", ui.cities, onSave) }
    }
}

@Composable
private fun TaxonSection(
    title: String,
    collection: String,
    items: List<Taxon>,
    onSave: (String, String?, String, Boolean, Int, String?) -> Unit,
) {
    // T30: only cities carry a time zone (IANA id); null in onSave means "leave the field alone" (categories, and the active switch).
    val withZone = collection == "cities"
    var newName by rememberSaveable(collection) { mutableStateOf("") }
    var newZone by rememberSaveable(collection) { mutableStateOf("") }
    var editing by remember { mutableStateOf<Taxon?>(null) }
    var editName by remember { mutableStateOf("") }
    var editZone by remember { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        if (items.isEmpty()) Text(stringResource(R.string.empty_list))
        items.forEach { t ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = { editing = t; editName = t.name; editZone = t.timeZone }) {
                    Text(if (withZone) "${t.name} · ${t.timeZone.ifBlank { stringResource(R.string.tz_device) }}" else t.name)
                }
                Switch(checked = t.active, onCheckedChange = { onSave(collection, t.id, t.name, it, t.order, null) })
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                newName, { newName = it }, singleLine = true, modifier = Modifier.weight(1f),
                label = { Text(stringResource(R.string.new_name_hint)) },
            )
            Button(onClick = {
                onSave(collection, null, newName, true, (items.maxOfOrNull { it.order } ?: 0) + 1, if (withZone) newZone else null)
                newName = ""; newZone = ""
            }) { Text(stringResource(R.string.btn_add)) }
        }
        if (withZone) OutlinedTextField(
            newZone, { newZone = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.tz_field)) },
            supportingText = { Text(stringResource(R.string.tz_hint)) },
        )
    }

    val target = editing
    if (target != null) {
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(stringResource(R.string.rename_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(editName, { editName = it }, singleLine = true)
                    if (withZone) OutlinedTextField(
                        editZone, { editZone = it }, singleLine = true,
                        label = { Text(stringResource(R.string.tz_field)) },
                        supportingText = { Text(stringResource(R.string.tz_hint)) },
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onSave(collection, target.id, editName, target.active, target.order, if (withZone) editZone else null); editing = null
                }) { Text(stringResource(R.string.btn_save)) }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text(stringResource(R.string.btn_cancel)) } },
        )
    }
}
