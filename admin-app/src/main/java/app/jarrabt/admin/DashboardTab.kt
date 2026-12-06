package app.jarrabt.admin

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.jarrabt.data.DashboardCard
import app.jarrabt.data.countText
import java.text.DateFormat
import java.util.Date

/**
 * Admin home: four counters and the latest audit entries. Tapping a counter opens the tab that handles it
 * (null target = nothing to open, e.g. users).
 */
@Composable
fun DashboardTab(
    ui: DashboardUi,
    cards: List<DashboardCard>,
    canSeeActivity: Boolean,
    onRefresh: () -> Unit,
    onOpen: (DashboardCard) -> Unit,
    canOpen: (DashboardCard) -> Boolean,
    onOpenAudit: () -> Unit,
) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text(stringResource(R.string.home_subtitle), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(stringResource(R.string.tab_home), style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
            }
            if (ui.loading) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
            else OutlinedButton(onClick = onRefresh) { Text(stringResource(R.string.mod_refresh)) }
        }

        cards.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                pair.forEach { card ->
                    CounterCard(
                        label = stringResource(cardLabel(card)), value = countText(ui.counts[card]),
                        failed = card in ui.failed, onClick = if (canOpen(card)) ({ onOpen(card) }) else null,
                        modifier = Modifier.weight(1f),
                    )
                }
                if (pair.size == 1) Column(Modifier.weight(1f)) {}
            }
        }
        if (ui.failed.isNotEmpty()) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text(stringResource(R.string.err_load), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                TextButton(onClick = onRefresh) { Text(stringResource(R.string.retry)) }
            }
        }

        if (canSeeActivity) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.home_activity), style = MaterialTheme.typography.titleMedium)
                        TextButton(onClick = onOpenAudit) { Text(stringResource(R.string.home_all_activity)) }
                    }
                    when {
                        ui.activityFailed -> Text(stringResource(R.string.err_load), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        ui.loading && ui.activity.isEmpty() -> Text(stringResource(R.string.home_loading), style = MaterialTheme.typography.bodySmall)
                        ui.activity.isEmpty() -> Text(stringResource(R.string.audit_empty), style = MaterialTheme.typography.bodyMedium)
                        else -> ui.activity.forEach { e ->
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(auditActionText(e.action), style = MaterialTheme.typography.titleSmall)
                                val whenText = if (e.createdAtMillis > 0) DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(e.createdAtMillis)) else ""
                                Text(
                                    listOf("${e.collection}/${e.docId}", whenText).filter { it.isNotBlank() }.joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (e.note.isNotBlank()) Text(e.note, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CounterCard(label: String, value: String, failed: Boolean, onClick: (() -> Unit)?, modifier: Modifier) {
    Card(modifier.then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                value, style = MaterialTheme.typography.headlineMedium,
                color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            )
        }
    }
}

private fun cardLabel(card: DashboardCard): Int = when (card) {
    DashboardCard.PENDING -> R.string.home_pending
    DashboardCard.REPORTS -> R.string.home_reports
    DashboardCard.USERS -> R.string.home_users
    DashboardCard.EVENTS -> R.string.home_events
}
