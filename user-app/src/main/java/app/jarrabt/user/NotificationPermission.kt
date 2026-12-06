package app.jarrabt.user

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat

/**
 * Returns an action that asks for the notification permission (Android 13+, once while this screen is shown, only when not yet
 * granted) and then runs [onDone] whatever the answer: nothing here may block on the permission, because without it the app only
 * loses the visible notification. Used by the experience form (T17: upload failure notice) and the notification switches (T25).
 */
@Composable
fun rememberNotificationPermissionAsk(onDone: () -> Unit): () -> Unit {
    val context = LocalContext.current
    var asked by remember { mutableStateOf(false) }
    val done by rememberUpdatedState(onDone)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { done() }
    return {
        val needAsk = Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (needAsk && !asked) { asked = true; launcher.launch(Manifest.permission.POST_NOTIFICATIONS) } else done()
    }
}
