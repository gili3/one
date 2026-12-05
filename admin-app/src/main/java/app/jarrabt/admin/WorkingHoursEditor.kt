package app.jarrabt.admin

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.jarrabt.core.designsystem.BrandChip
import app.jarrabt.core.designsystem.JarrabtColors
import app.jarrabt.data.ARABIC_DAY_NAMES
import app.jarrabt.data.DayHours
import app.jarrabt.data.OPEN_TIME_CHOICES
import app.jarrabt.data.WEEK_ORDER
import app.jarrabt.data.WeeklySchedule
import app.jarrabt.data.closeChoicesFor
import app.jarrabt.data.formatClock

/** Longest free-text hours the rules accept (see firestore.rules). */
const val MAX_HOURS_TEXT = 400

/**
 * Design page 5 "ساعات العمل": per day a toggle (open/closed) and opening/closing times in half-hour steps.
 * [schedule] == null means structured hours are off; the free-text [legacyText] is then used (for odd cases such as
 * "حسب الطلب" and for places saved before this editor existed).
 */
@Composable
fun WorkingHoursEditor(
    schedule: WeeklySchedule?,
    legacyText: String,
    onScheduleChange: (WeeklySchedule?) -> Unit,
    onLegacyChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.hours_title), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Switch(
                checked = schedule != null,
                onCheckedChange = { on -> onScheduleChange(if (on) WeeklySchedule.default() else null) },
            )
            Text(stringResource(R.string.hours_structured))
        }

        if (schedule == null) {
            OutlinedTextField(
                value = legacyText,
                onValueChange = { onLegacyChange(it.take(MAX_HOURS_TEXT)) },
                label = { Text(stringResource(R.string.f_hours)) },
                minLines = 1, maxLines = 3, modifier = Modifier.fillMaxWidth(),
            )
            return@Column
        }

        Surface(
            shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainerLowest,
            border = BorderStroke(1.dp, JarrabtColors.CardBorder), modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                WEEK_ORDER.forEach { day ->
                    DayRow(
                        name = ARABIC_DAY_NAMES.getValue(day),
                        hours = schedule.day(day),
                        onChange = { onScheduleChange(schedule.withDay(day, it)) },
                    )
                }
            }
        }

        val firstOpen = WEEK_ORDER.firstOrNull { schedule.day(it).open }
        if (firstOpen == null) {
            Text(stringResource(R.string.hours_need_one_day), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        } else {
            OutlinedButton(
                onClick = { onScheduleChange(schedule.copyHoursToOpenDays(firstOpen)) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text(stringResource(R.string.hours_copy_to_open, ARABIC_DAY_NAMES.getValue(firstOpen))) }
            Text(
                stringResource(R.string.hours_preview, schedule.toText()),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun DayRow(name: String, hours: DayHours, onChange: (DayHours) -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 44.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            BrandChip(
                selected = hours.open, label = name,
                onClick = { onChange(hours.copy(open = !hours.open)) },
                modifier = Modifier.defaultMinSize(minWidth = 76.dp),
            )
            if (hours.open) {
                TimeChip(
                    label = formatClock(hours.openMin),
                    choices = OPEN_TIME_CHOICES,
                    onPick = { onChange(hours.withOpen(it)) },
                    description = stringResource(R.string.hours_open_time, name),
                )
                Text(stringResource(R.string.hours_to), color = MaterialTheme.colorScheme.onSurfaceVariant)
                TimeChip(
                    label = formatClock(hours.closeMin),
                    choices = closeChoicesFor(hours),
                    onPick = { onChange(hours.withCloseOfDay(it)) },
                    description = stringResource(R.string.hours_close_time, name),
                )
            } else {
                Text(stringResource(R.string.hours_closed), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (hours.open && hours.hasSecond) {
            // Second shift (e.g. after an afternoon break), indented under its day.
            Row(
                Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(start = 82.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                TimeChip(
                    label = formatClock(hours.secondOpenMin!!),
                    choices = hours.secondOpenChoices(),
                    onPick = { onChange(hours.withSecondOpen(it)) },
                    description = stringResource(R.string.hours_second_open_time, name),
                )
                Text(stringResource(R.string.hours_to), color = MaterialTheme.colorScheme.onSurfaceVariant)
                TimeChip(
                    label = formatClock(hours.secondCloseMin!!),
                    choices = hours.secondCloseChoices(),
                    onPick = { onChange(hours.withSecondCloseOfDay(it)) },
                    description = stringResource(R.string.hours_second_close_time, name),
                )
                TextButton(
                    onClick = { onChange(hours.withoutSecond()) },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.hours_remove_second)) }
            }
        } else if (hours.open && hours.withSecondShift().hasSecond) {
            TextButton(
                onClick = { onChange(hours.withSecondShift()) },
                modifier = Modifier.padding(start = 76.dp).heightIn(min = 48.dp),
            ) { Text(stringResource(R.string.hours_add_second, name)) }
        }
    }
}

/** A compact pill (design: padding 0 10px) that opens a menu of clock times. */
@Composable
private fun TimeChip(label: String, choices: List<Int>, onPick: (Int) -> Unit, description: String) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        Surface(
            modifier = Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(22.dp))
                .semantics { contentDescription = description }
                .clickable(role = Role.Button) { expanded = true },
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            border = BorderStroke(1.5.dp, JarrabtColors.ChipBorder),
        ) {
            Box(Modifier.heightIn(min = 44.dp).padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
                Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            choices.forEach { m ->
                DropdownMenuItem(
                    text = { Text(formatClock(m)) },
                    onClick = { expanded = false; onPick(m) },
                )
            }
        }
    }
}
