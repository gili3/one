package app.jarrabt.auth

import android.content.Context
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.auth.EmailAuthProvider
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.UserProfileChangeRequest
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.functions.FirebaseFunctions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

/** Must match REGION in firebase/functions/src/common.ts. */
const val FUNCTIONS_REGION = "europe-west3"

class AuthRepository(
    private val auth: FirebaseAuth,
    private val db: FirebaseFirestore,
    private val functions: FirebaseFunctions,
) : AuthSource {
    constructor() : this(
        FirebaseAuth.getInstance(),
        FirebaseFirestore.getInstance(),
        FirebaseFunctions.getInstance(FUNCTIONS_REGION),
    )

    private val _state = MutableStateFlow<AuthState>(AuthState.Loading)
    override val state: StateFlow<AuthState> = _state.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @Volatile
    private var pendingName: String? = null
    private var authJob: Job? = null

    // Staff only: while signed in as staff we watch the person's own admin_users record, so a removed or changed role
    // takes effect at once instead of waiting for the token to expire (S-07 / P-01).
    private var staffWatch: ListenerRegistration? = null
    private var staffWatchUid: String? = null

    private fun watchStaff(uid: String?) {
        if (uid == staffWatchUid) return
        staffWatch?.remove()
        staffWatch = null
        staffWatchUid = uid
        if (uid == null) return
        var first = true // the first event is the current state, not a change
        staffWatch = db.collection("admin_users").document(uid).addSnapshotListener { _, _ ->
            if (first) { first = false; return@addSnapshotListener }
            scope.launch { runCatching { refresh() } }
        }
    }

    init {
        // Only the latest auth change may publish state (a slow compute() for a previous user must not overwrite a newer one).
        auth.addAuthStateListener { fb ->
            authJob?.cancel()
            authJob = scope.launch { _state.value = compute(fb.currentUser) }
        }
    }

    private suspend fun compute(user: FirebaseUser?): AuthState {
        if (user == null || user.isAnonymous) watchStaff(null)
        if (user == null) return AuthState.SignedOut
        val usesPassword = user.providerData.any { it.providerId == EmailAuthProvider.PROVIDER_ID }
        val kind = userKind(user.isAnonymous, usesPassword, user.isEmailVerified)
        if (kind == UserKind.GUEST) {
            // Guests browse only: no profile document, and rules block all writes (email_verified is absent).
            return AuthState.SignedIn(
                uid = user.uid, email = null, displayName = GUEST_NAME,
                isAdmin = false, isSuperAdmin = false, role = null, perms = emptyList(), isGuest = true,
            )
        }
        if (kind == UserKind.NEEDS_VERIFICATION) {
            runCatching { ensureUserDoc(user) }
            return AuthState.NeedsVerification(user.email.orEmpty())
        }
        val claims = runCatching { user.getIdToken(false).await().claims }.getOrDefault(emptyMap())
        runCatching { ensureUserDoc(user) }
        val staff = staffClaims(claims)
        watchStaff(if (staff.admin) user.uid else null)
        return AuthState.SignedIn(
            uid = user.uid,
            email = user.email,
            displayName = shownName(user.displayName, user.email),
            isAdmin = staff.admin,
            isSuperAdmin = staff.superAdmin,
            role = staff.role,
            perms = staff.perms,
        )
    }

    private suspend fun ensureUserDoc(user: FirebaseUser) {
        val ref = db.collection("users").document(user.uid)
        if (ref.get().await().exists()) return
        val name = newUserDocName(pendingName, user.displayName, user.email)
        val data = hashMapOf<String, Any>(
            "displayName" to name,
            "status" to "active",
            "createdAt" to FieldValue.serverTimestamp(),
        )
        user.photoUrl?.let { data["photoUrl"] = it.toString() }
        ref.set(data).await()
    }

    override suspend fun signInEmail(email: String, password: String) {
        auth.signInWithEmailAndPassword(email.trim(), password).await()
    }

    override suspend fun signUpEmail(name: String, email: String, password: String) {
        pendingName = name.trim()
        try {
            val user = auth.createUserWithEmailAndPassword(email.trim(), password).await().user
                ?: throw IllegalStateException("no user")
            user.updateProfile(UserProfileChangeRequest.Builder().setDisplayName(name.trim()).build()).await()
            user.sendEmailVerification().await()
            refresh()
        } finally {
            pendingName = null
        }
    }

    override suspend fun signInGoogle(context: Context) {
        val resId = context.resources.getIdentifier("default_web_client_id", "string", context.packageName)
        if (resId == 0) throw GoogleNotConfiguredException()
        val option = GetGoogleIdOption.Builder()
            .setServerClientId(context.getString(resId))
            .setFilterByAuthorizedAccounts(false)
            .build()
        val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
        val credential = CredentialManager.create(context).getCredential(context, request).credential
        if (credential is CustomCredential && credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
            val token = GoogleIdTokenCredential.createFrom(credential.data).idToken
            auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
        } else {
            throw GoogleNotConfiguredException()
        }
    }

    override suspend fun signInGuest() {
        auth.signInAnonymously().await()
    }

    override suspend fun sendReset(email: String) {
        auth.sendPasswordResetEmail(email.trim()).await()
    }

    override suspend fun resendVerification() {
        auth.currentUser?.sendEmailVerification()?.await()
    }

    /** Reloads the user and forces a fresh ID token so new claims / verification apply. */
    override suspend fun refresh() {
        val user = auth.currentUser
        if (user == null) { _state.value = AuthState.SignedOut; return }
        user.reload().await()
        val renewed = runCatching { user.getIdToken(true).await() }
        // A revoked session (role removed or changed, account disabled) cannot mint a new token: end it instead of keeping stale claims.
        if (endsSession(renewed.exceptionOrNull())) {
            auth.signOut()
            return
        }
        _state.value = compute(auth.currentUser)
    }

    override fun signOut() = auth.signOut()

    override suspend fun deleteAccount() {
        if (auth.currentUser?.isAnonymous == true) { auth.signOut(); return }
        functions.getHttpsCallable("deleteMyAccount").call().await()
        auth.signOut()
    }

    override suspend fun loadProfile(uid: String): Profile {
        val d = db.collection("users").document(uid).get().await()
        return Profile(d.getString("displayName").orEmpty(), d.getString("bio").orEmpty(), d.getString("photoUrl").orEmpty())
    }

    override suspend fun saveProfile(uid: String, name: String, bio: String) {
        db.collection("users").document(uid)
            .update(mapOf("displayName" to name.trim(), "bio" to bio.trim())).await()
        auth.currentUser?.updateProfile(UserProfileChangeRequest.Builder().setDisplayName(name.trim()).build())?.await()
    }
}
