package com.example.auth

import android.app.Activity
import android.content.Context
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import com.example.core.FirebaseProvider
import com.example.core.MeetAuthValidator
import com.example.data.SocialRepository
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.userProfileChangeRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

object AuthHelpers {
    private const val TAG = "Auth"

    const val DEBUG_SHA1 = "BB:A0:35:8D:21:E4:E8:EF:27:C7:F5:38:5A:F7:90:CE:C0:FE:02:2B"

    fun attemptAutoSignIn(
        context: Context,
        credentialManager: CredentialManager,
        scope: CoroutineScope,
        onAuthSuccess: () -> Unit,
        onUnauthenticated: () -> Unit
    ) {
        val auth = FirebaseProvider.authOrNull(context)
        if (auth == null) {
            onUnauthenticated()
            return
        }
        if (auth.currentUser != null) {
            onAuthSuccess()
            return
        }
        val clientId = FirebaseProvider.webClientIdOrNull(context)
        if (clientId == null) {
            onUnauthenticated()
            return
        }

        val googleIdOption = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(true)
            .setServerClientId(clientId)
            .setAutoSelectEnabled(true)
            .build()

        val request = GetCredentialRequest.Builder()
            .addCredentialOption(googleIdOption)
            .build()

        scope.launch {
            try {
                val cred = credentialManager.getCredential(context, request).credential
                if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                    val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                    auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                    onAuthSuccess()
                } else {
                    onUnauthenticated()
                }
            } catch (_: Exception) {
                onUnauthenticated()
            }
        }
    }

    fun signInWithEmail(
        context: Context,
        scope: CoroutineScope,
        email: String,
        password: String,
        onAuthSuccess: () -> Unit,
        onAuthError: (String) -> Unit
    ) {
        val auth = FirebaseProvider.authOrNull(context)
        if (auth == null) {
            onAuthError("Firebase is not initialized yet. Add app/google-services.json and rebuild.")
            return
        }
        val emailErr = MeetAuthValidator.validateEmail(email)
        if (emailErr != null) {
            onAuthError(emailErr)
            return
        }
        val passErr = MeetAuthValidator.validatePassword(password, isSignUp = false)
        if (passErr != null) {
            onAuthError(passErr)
            return
        }

        val cleanEmail = email.trim()
        scope.launch {
            try {
                auth.signInWithEmailAndPassword(cleanEmail, password).await()
                onAuthSuccess()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Email sign-in failed: ${e.message}")
                onAuthError(normalizeFirebaseAuthError(e))
            }
        }
    }

    fun createAccountWithEmail(
        context: Context,
        scope: CoroutineScope,
        fullName: String,
        email: String,
        password: String,
        confirmPassword: String,
        onAuthSuccess: () -> Unit,
        onAuthError: (String) -> Unit
    ) {
        val auth = FirebaseProvider.authOrNull(context)
        if (auth == null) {
            onAuthError("Firebase is not initialized yet. Add app/google-services.json and rebuild.")
            return
        }
        val nameErr = MeetAuthValidator.validateFullName(fullName)
        if (nameErr != null) {
            onAuthError(nameErr)
            return
        }
        val emailErr = MeetAuthValidator.validateEmail(email)
        if (emailErr != null) {
            onAuthError(emailErr)
            return
        }
        val passErr = MeetAuthValidator.validatePassword(password, isSignUp = true)
        if (passErr != null) {
            onAuthError(passErr)
            return
        }
        val confirmErr = MeetAuthValidator.validateConfirmPassword(password, confirmPassword)
        if (confirmErr != null) {
            onAuthError(confirmErr)
            return
        }

        val cleanName = fullName.trim()
        val cleanEmail = email.trim()
        scope.launch {
            try {
                val result = auth.createUserWithEmailAndPassword(cleanEmail, password).await()
                val user = result.user
                if (user != null) {
                    runCatching {
                        user.updateProfile(
                            userProfileChangeRequest { displayName = cleanName }
                        ).await()
                    }
                    runCatching {
                        SocialRepository(context).ensureUserProfileInitialized(
                            uid = user.uid,
                            displayName = cleanName,
                            email = cleanEmail,
                            photoUrl = null
                        )
                    }
                    runCatching { user.sendEmailVerification().await() }
                }
                onAuthSuccess()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Email account creation failed: ${e.message}")
                onAuthError(normalizeFirebaseAuthError(e))
            }
        }
    }

    fun sendPasswordReset(
        context: Context,
        scope: CoroutineScope,
        email: String,
        onSuccess: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        val auth = FirebaseProvider.authOrNull(context)
        if (auth == null) {
            onError("Firebase is not initialized yet.")
            return
        }
        val emailErr = MeetAuthValidator.validateEmail(email)
        if (emailErr != null) {
            onError(emailErr)
            return
        }
        val cleanEmail = email.trim()
        scope.launch {
            try {
                auth.sendPasswordResetEmail(cleanEmail).await()
                onSuccess("Password reset link sent to $cleanEmail")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onError(normalizeFirebaseAuthError(e))
            }
        }
    }

    private fun normalizeFirebaseAuthError(e: Exception): String {
        return when (e) {
            is FirebaseAuthWeakPasswordException ->
                "Password is too weak. Use at least 6 characters with letters and numbers."
            is FirebaseAuthUserCollisionException ->
                "An account with this email already exists. Try signing in instead."
            is FirebaseAuthInvalidUserException ->
                "No account found for this email address."
            is FirebaseAuthInvalidCredentialsException ->
                "Incorrect email or password. Please check your credentials."
            is FirebaseNetworkException ->
                "Network connection issue. Please check your internet and try again."
            is FirebaseAuthException -> when (e.errorCode) {
                "ERROR_OPERATION_NOT_ALLOWED" ->
                    "Email/Password sign-in is not enabled in Firebase Console (Authentication -> Sign-in method)."
                "ERROR_TOO_MANY_REQUESTS" ->
                    "Too many attempts. Please wait a moment and try again."
                else -> e.localizedMessage?.takeIf { it.isNotBlank() } ?: "Authentication failed."
            }
            else -> e.localizedMessage?.takeIf { it.isNotBlank() } ?: "Authentication failed."
        }
    }

    fun onGoogleSignInClicked(
        context: Context,
        credentialManager: CredentialManager,
        scope: CoroutineScope,
        onAuthSuccess: () -> Unit,
        onAuthError: (String) -> Unit,
        onAuthCancelled: () -> Unit = {}
    ) {
        val auth = FirebaseProvider.authOrNull(context)
        if (auth == null) {
            onAuthError("Firebase is not initialized yet. Add app/google-services.json and rebuild.")
            return
        }
        val clientId = FirebaseProvider.webClientIdOrNull(context)
        if (clientId == null) {
            onAuthError("Google Web Client ID is not configured. Set GOOGLE_WEB_CLIENT_ID in Secrets.")
            return
        }

        val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(signInOption)
            .build()

        scope.launch {
            try {
                val activity = context as? Activity
                if (activity == null) {
                    onAuthError("Activity context required for Google Sign-In")
                    return@launch
                }
                val cred = credentialManager.getCredential(activity, request).credential
                if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                    val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                    auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                    onAuthSuccess()
                } else {
                    onAuthError("Unexpected credential type returned.")
                }
            } catch (e: GetCredentialCancellationException) {
                Log.w(TAG, "Google Sign-In flow cancelled or dismissed: ${e.message}", e)
                onAuthCancelled()
            } catch (e: NoCredentialException) {
                Log.w(TAG, "No Google account/credential found on device: ${e.message}", e)
                onAuthError("No Google account found on this device. Add a Google account in device Settings or sign in with email & password.")
            } catch (e: Exception) {
                Log.e(TAG, "Google Sign-In failed", e)
                val msg = e.localizedMessage.orEmpty()
                if (msg.contains("DEVELOPER_ERROR", ignoreCase = true) || msg.contains("10:") || msg.contains("reconfig", ignoreCase = true)) {
                    onAuthError("Google Sign-In SHA-1 mismatch. Register SHA-1 ($DEBUG_SHA1) for com.slstrms.meetsocial in Firebase Console.")
                } else {
                    onAuthError(msg.ifBlank { "Google Sign-In failed" })
                }
            }
        }
    }

    fun signOut(
        context: Context,
        credentialManager: CredentialManager,
        scope: CoroutineScope,
        onCleanupBeforeSignOut: suspend () -> Unit = {},
        onSignOutComplete: () -> Unit = {}
    ) {
        scope.launch {
            withContext(NonCancellable) {
                try {
                    onCleanupBeforeSignOut()
                    credentialManager.clearCredentialState(ClearCredentialStateRequest())
                } catch (e: Exception) {
                    Log.w(TAG, "Cleanup warning during sign-out: ${e.message}")
                } finally {
                    FirebaseProvider.authOrNull(context)?.signOut()
                    onSignOutComplete()
                }
            }
        }
    }
}
