package app.jarrabt.user

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.jarrabt.auth.AuthState
import app.jarrabt.data.REPORT_REASONS
import app.jarrabt.data.SafetyRepository
import kotlinx.coroutines.launch

@Composable
private fun reasonLabel(r: String): String = stringResource(
    when (r) {
        "abusive" -> R.string.reason_abusive
        "spam" -> R.string.reason_spam
        "misleading_rating" -> R.string.reason_misleading
        "bad_image" -> R.string.reason_bad_image
        "incorrect_place" -> R.string.reason_incorrect_place
        "fake_event" -> R.string.reason_fake_event
        else -> R.string.reason_wrong_info
    },
)

/**
 * "⋯" menu on content written by someone else: report it, or block its author. Hidden for guests and for own content.
 * Content with no user author (events) passes [canBlock] = false and its own [reasons].
 */
@Composable
fun SafetyMenu(
    targetType: String, targetId: String, authorId: String, session: AuthState.SignedIn,
    reasons: List<String> = REPORT_REASONS, canBlock: Boolean = true,
) {
    if (session.isGuest || authorId == session.uid) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repo = remember { SafetyRepository() }
    var menu by remember { mutableStateOf(false) }
    var reporting by remember { mutableStateOf(false) }
    var blocking by remember { mutableStateOf(false) }

    val moreLabel = stringResource(R.string.a11y_more_actions)
    TextButton(
        onClick = { menu = true },
        modifier = Modifier.minimumInteractiveComponentSize().semantics { contentDescription = moreLabel },
    ) { Text("⋯") }
    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
        DropdownMenuItem(text = { Text(stringResource(R.string.report_action)) }, onClick = { menu = false; reporting = true })
        if (canBlock) DropdownMenuItem(text = { Text(stringResource(R.string.block_action)) }, onClick = { menu = false; blocking = true })
    }

    if (reporting) {
        var reason by remember { mutableStateOf(reasons.first()) }
        var details by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { reporting = false },
            title = { Text(stringResource(R.string.report_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    reasons.forEach { r ->
                        Row(Modifier.fillMaxWidth().clickable { reason = r }, verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = reason == r, onClick = { reason = r })
                            Text(reasonLabel(r))
                        }
                    }
                    OutlinedTextField(
                        value = details, onValueChange = { details = it.take(500) }, modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.report_details)) },
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    reporting = false
                    scope.launch {
                        val failure = runCatching { repo.report(session.uid, targetType, targetId, reason, details) }.exceptionOrNull()
                        Toast.makeText(context, if (failure == null) R.string.report_sent else actionErrorFor(failure), Toast.LENGTH_SHORT).show()
                    }
                }) { Text(stringResource(R.string.report_send)) }
            },
            dismissButton = { TextButton(onClick = { reporting = false }) { Text(stringResource(R.string.btn_cancel)) } },
        )
    }

    if (blocking) {
        AlertDialog(
            onDismissRequest = { blocking = false },
            title = { Text(stringResource(R.string.block_action)) },
            text = { Text(stringResource(R.string.block_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    blocking = false
                    scope.launch {
                        val ok = runCatching { BlockList.block(session.uid, authorId) }.isSuccess
                        Toast.makeText(context, if (ok) R.string.block_done else R.string.err_action, Toast.LENGTH_SHORT).show()
                    }
                }) { Text(stringResource(R.string.btn_ok)) }
            },
            dismissButton = { TextButton(onClick = { blocking = false }) { Text(stringResource(R.string.btn_cancel)) } },
        )
    }
}
