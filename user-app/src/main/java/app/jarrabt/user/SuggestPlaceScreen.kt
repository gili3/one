package app.jarrabt.user

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.jarrabt.data.MAX_SUGGESTION_DESCRIPTION
import app.jarrabt.data.SuggestionIssue
import app.jarrabt.data.Taxon
import app.jarrabt.maps.LocationPickerField

/** A signed-in (non-guest) user proposes a place that is missing; staff review it before it appears for everyone. */
@Composable
fun SuggestPlaceScreen(onBack: () -> Unit, onOpenMine: () -> Unit) {
    val vm: SuggestPlaceViewModel = viewModel(key = "suggest-place")
    val ui by vm.ui.collectAsStateWithLifecycle()
    val d = ui.draft

    Column(
        Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TextButton(onClick = { if (ui.sent) vm.reset(); onBack() }, enabled = !ui.submitting) { Text(stringResource(R.string.btn_back)) }

        if (ui.sent) {
            Text(stringResource(R.string.sug_sent_title), style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
            Text(stringResource(R.string.sug_sent_body))
            Button(onClick = { vm.reset(); onOpenMine() }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.sug_mine)) }
            OutlinedButton(onClick = vm::reset, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.sug_another)) }
            return@Column
        }

        Text(stringResource(R.string.sug_title), style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
        Text(stringResource(R.string.sug_intro), style = MaterialTheme.typography.bodyMedium)

        if (ui.loading) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            return@Column
        }
        if (ui.cities.isEmpty() || ui.categories.isEmpty()) {
            Text(stringResource(ui.error ?: R.string.sug_no_taxonomy), color = MaterialTheme.colorScheme.error)
            Button(onClick = vm::load) { Text(stringResource(R.string.retry)) }
            return@Column
        }

        val issue = if (ui.showIssue) ui.issue else null

        OutlinedTextField(
            value = d.name, onValueChange = vm::setName, singleLine = true, modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.sug_name)) }, isError = issue == SuggestionIssue.NAME,
        )
        TaxonPicker(stringResource(R.string.sug_category), ui.categories, d.categoryId, vm::setCategory, issue == SuggestionIssue.CATEGORY)
        // The launch market has one city; with several the user picks where the place is.
        if (ui.cities.size > 1) TaxonPicker(stringResource(R.string.sug_city), ui.cities, d.cityId, vm::setCity, issue == SuggestionIssue.CITY)

        LocationPickerField(lat = d.lat, lng = d.lng, onPick = vm::setLocation, searchHint = d.name)

        OutlinedTextField(
            value = d.address, onValueChange = vm::setAddress, modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.sug_address)) },
        )
        OutlinedTextField(
            value = d.phone, onValueChange = vm::setPhone, singleLine = true, modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.sug_phone)) },
        )
        OutlinedTextField(
            value = d.description, onValueChange = vm::setDescription, modifier = Modifier.fillMaxWidth().height(120.dp),
            label = { Text(stringResource(R.string.sug_desc)) },
            supportingText = { Text("${d.description.length}/$MAX_SUGGESTION_DESCRIPTION") },
        )

        Text(stringResource(R.string.sug_review_notice), style = MaterialTheme.typography.bodySmall)
        issue?.let { Text(stringResource(it.message()), color = MaterialTheme.colorScheme.error) }
        ui.error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }

        Button(onClick = vm::submit, enabled = !ui.submitting, modifier = Modifier.fillMaxWidth()) {
            if (ui.submitting) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text(stringResource(R.string.sug_submit))
        }
        TextButton(onClick = onOpenMine, enabled = !ui.submitting, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.sug_mine)) }
    }
}

/** Button + menu; a plain DropdownMenu keeps this free of experimental Material APIs (same approach as the report dialog). */
@Composable
private fun TaxonPicker(label: String, items: List<Taxon>, selectedId: String, onSelect: (String) -> Unit, isError: Boolean) {
    var open by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
        Box {
            OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
                Text(items.firstOrNull { it.id == selectedId }?.name ?: stringResource(R.string.sug_choose))
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                items.forEach { t ->
                    DropdownMenuItem(text = { Text(t.name) }, onClick = { onSelect(t.id); open = false })
                }
            }
        }
    }
}
