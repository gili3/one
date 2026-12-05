package app.jarrabt.user

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.jarrabt.core.designsystem.BrandChip
import app.jarrabt.data.EXPERIENCE_TAG_KEYS

/** The visitor's quick tags (design: «خدمة جيدة · مزدحم · طعام رائع»). Selecting is capped by `toggleExperienceTag`. */
@Composable
internal fun TagChips(selected: List<String>, onToggle: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        EXPERIENCE_TAG_KEYS.forEach { key ->
            val label = experienceTagLabelRes(key) ?: return@forEach
            BrandChip(selected = key in selected, label = stringResource(label), onClick = { onToggle(key) })
        }
    }
}
