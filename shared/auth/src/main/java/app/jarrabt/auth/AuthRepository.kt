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
private const val DEFAULT_NAME = "مستخدم"
private const val GUEST_NAME = "ضيف"

class AuthRepository(
    private val auth: FirebaseAuth,
    private val db: FirebaseFirestore,
    private val functions: FirebaseFunctions,
) {
    constructor() : this(
        FirebaseAuth.getInstance(),
        FirebaseFirestore.getInstance(),
        FirebaseFunctions.getInstance(FUNCTIONS_REGION),
    )

    private val _state = MutableStateFlow<AuthState>(AuthState.Loading)
    val state: StateFlow<AuthState> = _state.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @Volatile
    private var pendingName: String? = null
    private var authJob: Job? = null

    init {
        // Only the latest auth change may publish state (a slow compute() for a previous user must not overwrite a newer one).
        auth.addAuthStateListener { fb ->
            authJob?.cancel()
            authJob = scope.launch { _state.value = compute(fb.currentUser) }
        }
    }

    private suspend fun compute(user: FirebaseUser?): AuthState {
        if (user == null) return AuthState.SignedOut
        if (user.isAnonymous) {
            // Guests browse only: no profile document, and rules block all writes (email_verified is absent).
            return AuthState.SignedIn(
                uid = user.uid, email = null, displayName = GUEST_NAME,
                isAdmin = false, isSuperAdmin = false, role = null, perms = emptyList(), isGuest = true,
            )
        }
        val usesPassword = user.providerData.any { it.providerId == EmailAuthProvider.PROVIDER_ID }
        if (usesPassword && !user.isEmailVerified) {
            runCatching { ensureUserDoc(user) }
            return AuthState.NeedsVerification(user.email.orEmpty())
        }
        val claims = runCatching { user.getIdToken(false).await().claims }.getOrDefault(emptyMap())
        runCatching { ensureUserDoc(user) }
        val admin = claims["admin"] == true
        return AuthState.SignedIn(
            uid = user.uid,
            email = user.email,
            displayName = user.displayName ?: user.email?.substringBefore('@') ?: DEFAULT_NAME,
            isAdmin = admin,
            isSuperAdmin = admin && claims["superAdmin"] == true,
            role = claims["role"] as? String,
            perms = (claims["perms"] as? List<*>)?.filterIsInstance<String>().orEmpty(),
        )
    }

    private suspend fun ensureUserDoc(user: FirebaseUser) {
        val ref = db.collection("users").document(user.uid)
        if (ref.get().await().exists()) return
        val name = (pendingName ?: user.displayName ?: user.email?.substringBefore('@') ?: DEFAULT_NAME)
            .trim().take(50).ifBlank { DEFAULT_NAME }
        val data = hashMapOf<String, Any>(
            "displayName" to name,
            "status" to "active",
            "createdAt" to FieldValue.serverTimestamp(),
        )
        user.photoUrl?.let { data["photoUrl"] = it.toString() }
        ref.set(data).await()
    }

    suspend fun signInEmail(email: String, password: String) {
        auth.signInWithEmailAndPassword(email.trim(), password).await()
    }

    suspend fun signUpEmail(name: String, email: String, password: String) {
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

    suspend fun signInGoogle(context: Context) {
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

    suspend fun signInGuest() {
        auth.signInAnonymously().await()
    }

    suspend fun sendReset(email: String) {
        auth.sendPasswordResetEmail(email.trim()).await()
    }

    suspend fun resendVerification() {
        auth.currentUser?.sendEmailVerification()?.await()
    }

    /** Reloads the user and forces a fresh ID token so new claims / verification apply. */
    suspend fun refresh() {
        val user = auth.currentUser
        if (user == null) { _state.value = AuthState.SignedOut; return }
        user.reload().await()
        runCatching { user.getIdToken(true).await() }
        _state.value = compute(auth.currentUser)
    }

    fun signOut() = auth.signOut()

    suspend fun deleteAccount() {
        if (auth.currentUser?.isAnonymous == true) { auth.signOut(); return }
        functions.getHttpsCallable("deleteMyAccount").call().await()
        auth.signOut()
    }

    suspend fun loadProfile(uid: String): Profile {
        val d = db.collection("users").document(uid).get().await()
        return Profile(d.getString("displayName").orEmpty(), d.getString("bio").orEmpty(), d.getString("photoUrl").orEmpty())
    }

    suspend fun saveProfile(uid: String, name: String, bio: String) {
        db.collection("users").document(uid)
            .update(mapOf("displayName" to name.trim(), "bio" to bio.trim())).await()
        auth.currentUser?.updateProfile(UserProfileChangeRequest.Builder().setDisplayName(name.trim()).build())?.await()
    }
}
