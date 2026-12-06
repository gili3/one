package app.jarrabt.user

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel

/**
 * Holds one ViewModelStore per signed-in account (U-01). Screen ViewModels live in the activity's store and would otherwise
 * outlive a sign-out: the next account would see the previous one's own review, likes and lists. Switching to another uid
 * clears the previous store. Being an activity ViewModel itself, it survives rotation, so the same account keeps its state.
 */
class AccountScopeViewModel : ViewModel() {
    private var uid: String? = null
    private var store = ViewModelStore()

    fun storeFor(uid: String): ViewModelStore {
        if (uid != this.uid) {
            store.clear()
            store = ViewModelStore()
            this.uid = uid
        }
        return store
    }

    public override fun onCleared() = store.clear()
}

/** Everything inside gets its ViewModels from the store of [uid]. */
@Composable
fun AccountScope(uid: String, content: @Composable () -> Unit) {
    val scopes: AccountScopeViewModel = viewModel()
    val owner = remember(uid) {
        val store = scopes.storeFor(uid)
        object : ViewModelStoreOwner { override val viewModelStore: ViewModelStore = store }
    }
    CompositionLocalProvider(LocalViewModelStoreOwner provides owner, content = content)
}
