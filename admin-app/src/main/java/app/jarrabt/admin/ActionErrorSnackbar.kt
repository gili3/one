package app.jarrabt.admin

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.res.stringResource

/**
 * T22: shows a failed action (approve, hide, release...) as a Snackbar so it is visible wherever the list is scrolled.
 * A load failure (`err_load`) is excluded: it keeps its inline message and retry button.
 */
@Composable
fun ActionErrorSnackbar(error: Int?, host: SnackbarHostState) {
    val failure = error?.takeIf { it != R.string.err_load }
    if (failure != null) {
        val message = stringResource(failure)
        LaunchedEffect(failure) { host.showSnackbar(message) }
    }
}
