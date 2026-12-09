package app.jarrabt.user

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.functions.FirebaseFunctionsException
import com.google.firebase.storage.StorageException
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * A short, user-safe code for why a load failed (Batch 1 of the user-app plan). It names the failure class only, never the
 * message, so it can be shown under the generic error text and read out to support without leaking data.
 * Typical values: PERMISSION_DENIED (rules), FAILED_PRECONDITION (missing index), UNAVAILABLE / NETWORK (connection).
 */
fun errorCodeOf(e: Throwable): String = when (e) {
    is FirebaseFirestoreException -> e.code.name
    is FirebaseFunctionsException -> "FN_" + e.code.name
    is StorageException -> "STORAGE_${e.errorCode}"
    is FirebaseNetworkException, is IOException -> "NETWORK"
    else -> e::class.java.simpleName.ifBlank { "UNKNOWN" }
}

/** Last failure code per screen tag, so each error message can show its reason without every state class carrying one. */
object ErrorReason {
    private val _codes = MutableStateFlow<Map<String, String>>(emptyMap())
    val codes: StateFlow<Map<String, String>> = _codes.asStateFlow()

    /** Records [e] under [tag] (also sent to Crashlytics as a non-fatal event) and returns its code. */
    fun record(tag: String, e: Throwable): String {
        val code = errorCodeOf(e)
        _codes.update { it + (tag to code) }
        CrashReport.record(tag, e)
        return code
    }

    fun clear(tag: String) = _codes.update { it - tag }
}

/** The generic load-error text with a small reason line under it once a failure has been recorded under [tag]. */
@Composable
fun LoadErrorText(tag: String, @StringRes message: Int = R.string.err_load, textAlign: TextAlign? = null) {
    val codes by ErrorReason.codes.collectAsStateWithLifecycle()
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(stringResource(message), color = MaterialTheme.colorScheme.error, textAlign = textAlign)
        codes[tag]?.let { code ->
            Text(
                stringResource(R.string.err_reason, code),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = textAlign,
            )
        }
    }
}
