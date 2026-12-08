package com.example.core

import android.content.Context
import android.util.Log
import com.example.BuildConfig
import com.example.R
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

object FirebaseProvider {
    private const val TAG = "FirebaseProvider"

    fun isFirebaseReady(context: Context): Boolean {
        return try {
            if (FirebaseApp.getApps(context).isEmpty()) {
                FirebaseApp.initializeApp(context) != null
            } else {
                true
            }
        } catch (e: Exception) {
            Log.w(TAG, "FirebaseApp not initialized: ${e.message}")
            false
        }
    }

    fun authOrNull(context: Context): FirebaseAuth? {
        return if (isFirebaseReady(context)) FirebaseAuth.getInstance() else null
    }

    fun rtdbOrNull(context: Context): FirebaseDatabase? {
        if (!isFirebaseReady(context)) return null
        val url = BuildConfig.FIREBASE_RTDB_URL.trim()
        return try {
            if (url.startsWith("https://") && !url.contains("YOUR_PROJECT_ID")) {
                FirebaseDatabase.getInstance(url)
            } else {
                FirebaseDatabase.getInstance()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to obtain FirebaseDatabase instance", e)
            null
        }
    }

    fun firestoreOrNull(context: Context): FirebaseFirestore? {
        if (!isFirebaseReady(context)) return null
        val dbId = BuildConfig.FIRESTORE_DATABASE_ID.ifBlank { "(default)" }
        return try {
            FirebaseFirestore.getInstance(dbId)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to obtain FirebaseFirestore instance", e)
            null
        }
    }

    fun webClientIdOrNull(context: Context): String? {
        val fromResources = try {
            context.getString(R.string.default_web_client_id).trim()
        } catch (_: Exception) {
            ""
        }
        if (fromResources.isNotBlank()) return fromResources
        val fromBuildConfig = BuildConfig.GOOGLE_WEB_CLIENT_ID.trim()
        return if (fromBuildConfig.isNotBlank() && !fromBuildConfig.startsWith("YOUR_")) fromBuildConfig else null
    }

    internal fun isConfiguredSupabaseCredentials(url: String, key: String): Boolean {
        val cleanUrl = url.trim().trim('"')
        val cleanKey = key.trim().trim('"')
        return cleanUrl.startsWith("https://") && !cleanUrl.contains("YOUR_PROJECT_REF") &&
            cleanKey.isNotBlank() && !cleanKey.startsWith("YOUR_")
    }

    internal fun isConfiguredValue(value: String, placeholderMarker: String): Boolean {
        val trimmed = value.trim().trim('"')
        return trimmed.isNotBlank() && !trimmed.contains(placeholderMarker)
    }

    fun isSupabaseConfigured(): Boolean {
        val effectiveUrl = RuntimeConfigStore.effectiveSupabaseUrl().ifBlank { BuildConfig.SUPABASE_URL }
        val effectiveKey = RuntimeConfigStore.effectiveSupabaseKey().ifBlank { BuildConfig.SUPABASE_ANON_KEY }
        return isConfiguredSupabaseCredentials(effectiveUrl, effectiveKey)
    }

    fun isBackendConfigured(): Boolean {
        val url = BuildConfig.BACKEND_API_BASE_URL.trim().trim('"')
        return (url.startsWith("https://") && !url.contains("YOUR_BACKEND_API_URL")) ||
            url.startsWith("http://localhost") || url.startsWith("http://10.0.2.2")
    }

    fun isRazorpayConfigured(): Boolean {
        return isConfiguredValue(BuildConfig.RAZORPAY_KEY_ID, "YOUR_KEY_ID")
    }
}

enum class OperationType(val value: String) {
    CREATE("create"),
    UPDATE("update"),
    DELETE("delete"),
    LIST("list"),
    GET("get"),
    WRITE("write"),
}

fun handleFirestoreError(exception: Throwable, operationType: OperationType, path: String?): String {
    val causes = generateSequence(exception) { it.cause }
    val rootError = causes.firstOrNull { it is FirebaseFirestoreException }
        ?: causes.firstOrNull { it !is CancellationException }
        ?: exception

    val currentUser = try {
        FirebaseAuth.getInstance().currentUser
    } catch (_: Exception) {
        null
    }

    val providerInfoList = currentUser?.providerData?.map { provider ->
        JSONObject().apply {
            put("providerId", provider.providerId)
            put("email", provider.email)
        }
    } ?: emptyList()

    val authInfoJson = JSONObject().apply {
        put("userId", currentUser?.uid)
        put("email", currentUser?.email)
        put("emailVerified", currentUser?.isEmailVerified)
        put("tenantId", currentUser?.tenantId)
        put("providerInfo", JSONArray(providerInfoList))
    }

    val errorInfoJson = JSONObject().apply {
        put("error", rootError.message ?: rootError.toString())
        put("operationType", operationType.value)
        put("path", path)
        put("authInfo", authInfoJson)
    }

    val jsonString = errorInfoJson.toString()
    Log.e("FirestoreError", "Firestore Error: $jsonString")
    return jsonString
}

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}
