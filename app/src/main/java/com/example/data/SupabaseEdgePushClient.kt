package com.example.data

import com.example.core.RuntimeConfigStore
import com.example.model.PushDeliveryLog
import com.example.model.PushProviderConfig
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class EdgePushStateResponse(
    val config: PushProviderConfig,
    val logs: List<PushDeliveryLog>,
    val message: String = ""
)

data class EdgeTestPushResponse(
    val ok: Boolean,
    val provider: String,
    val status: String,
    val delivered: Int,
    val failed: Int,
    val message: String
)

class SupabaseEdgePushClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build(),
    private val urlProvider: () -> String = { RuntimeConfigStore.effectiveSupabaseUrl() },
    private val keyProvider: () -> String = { RuntimeConfigStore.effectiveSupabaseKey() },
    private val tokenProvider: suspend () -> String? = { defaultFirebaseIdToken() }
) {
    suspend fun fetchPushProviderState(): Result<EdgePushStateResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val baseUrl = validatedBaseUrl()
            val idToken = requireAdminIdToken()
            val req = buildRequest(
                url = buildFunctionUrl(baseUrl, FN_PUSH_PROVIDER_CONFIG),
                supabaseKey = cleanSupabaseKey(),
                firebaseIdToken = idToken
            ).get().build()

            client.newCall(req).execute().use { resp ->
                val rawBody = resp.body?.string().orEmpty()
                val json = parseJsonObject(rawBody)
                if (!resp.isSuccessful || json?.optBoolean("ok", true) == false) {
                    throw IllegalStateException(parseErrorMessage(resp.code, rawBody, FN_PUSH_PROVIDER_CONFIG))
                }
                val body = json ?: throw IllegalStateException("Invalid response from push-provider-config")
                parseStateResponse(body)
            }
        }
    }

    suspend fun updatePushProvider(
        activeProvider: String,
        oneSignalAppId: String,
        oneSignalRestApiKey: String
    ): Result<EdgePushStateResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val normalizedProvider = normalizeProvider(activeProvider)
            val cleanAppId = oneSignalAppId.trim()
            val cleanSecret = oneSignalRestApiKey.trim()
            if (normalizedProvider == "ONESIGNAL" && cleanAppId.isBlank()) {
                throw IllegalArgumentException("OneSignal App ID is required to activate OneSignal.")
            }

            val baseUrl = validatedBaseUrl()
            val idToken = requireAdminIdToken()
            val payload = JSONObject().apply {
                put("activeProvider", normalizedProvider)
                put("oneSignalAppId", cleanAppId)
                if (cleanSecret.isNotEmpty()) {
                    put("oneSignalRestApiKey", cleanSecret)
                }
            }.toString()

            val req = buildRequest(
                url = buildFunctionUrl(baseUrl, FN_PUSH_PROVIDER_CONFIG),
                supabaseKey = cleanSupabaseKey(),
                firebaseIdToken = idToken
            ).post(payload.toRequestBody(JSON_MEDIA_TYPE)).build()

            client.newCall(req).execute().use { resp ->
                val rawBody = resp.body?.string().orEmpty()
                val json = parseJsonObject(rawBody)
                if (!resp.isSuccessful || json?.optBoolean("ok", false) != true || json.optBoolean("saved", true).not()) {
                    throw IllegalStateException(parseErrorMessage(resp.code, rawBody, FN_PUSH_PROVIDER_CONFIG))
                }
                parseStateResponse(json)
            }
        }
    }

    suspend fun sendTestPush(
        targetUid: String,
        title: String? = null,
        body: String? = null
    ): Result<EdgeTestPushResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val baseUrl = validatedBaseUrl()
            val idToken = requireAdminIdToken()
            val payload = JSONObject().apply {
                if (targetUid.isNotBlank()) put("targetUid", targetUid.trim())
                if (!title.isNullOrBlank()) put("title", title.trim())
                if (!body.isNullOrBlank()) put("body", body.trim())
            }.toString()

            val req = buildRequest(
                url = buildFunctionUrl(baseUrl, FN_SEND_TEST_PUSH),
                supabaseKey = cleanSupabaseKey(),
                firebaseIdToken = idToken
            ).post(payload.toRequestBody(JSON_MEDIA_TYPE)).build()

            client.newCall(req).execute().use { resp ->
                val rawBody = resp.body?.string().orEmpty()
                val json = parseJsonObject(rawBody)
                if (!resp.isSuccessful || json?.optBoolean("ok", false) != true) {
                    throw IllegalStateException(parseErrorMessage(resp.code, rawBody, FN_SEND_TEST_PUSH))
                }
                val status = json.optString("status", "SENT")
                if (status != "SENT") {
                    val err = json.optString("error").ifBlank { "Test push did not confirm delivery." }
                    throw IllegalStateException(err)
                }
                EdgeTestPushResponse(
                    ok = true,
                    provider = normalizeProvider(json.optString("provider", "FIREBASE")),
                    status = status,
                    delivered = json.optInt("delivered", 0),
                    failed = json.optInt("failed", 0),
                    message = json.optString("message").ifBlank {
                        "Test push confirmed (${json.optString("provider", "FIREBASE")})."
                    }
                )
            }
        }
    }

    private fun validatedBaseUrl(): String {
        val clean = urlProvider().trim().trim('"').trimEnd('/')
        if (!clean.startsWith("https://") || clean.contains("YOUR_PROJECT_REF")) {
            throw IllegalStateException("Supabase Project URL is not configured in Admin Storage Config or .env Secrets.")
        }
        return clean
    }

    private fun cleanSupabaseKey(): String {
        val clean = keyProvider().trim().trim('"')
        return if (clean.startsWith("YOUR_")) "" else clean
    }

    private suspend fun requireAdminIdToken(): String {
        val token = tokenProvider()?.trim().orEmpty()
        if (token.isBlank()) {
            throw IllegalStateException("Signed-in Firebase admin session required.")
        }
        return token
    }

    private fun buildRequest(
        url: String,
        supabaseKey: String,
        firebaseIdToken: String
    ): Request.Builder {
        return Request.Builder()
            .url(url)
            .addHeader("x-firebase-auth", "Bearer $firebaseIdToken")
            .apply {
                if (supabaseKey.isNotBlank()) {
                    addHeader("apikey", supabaseKey)
                }
            }
    }

    internal fun parseStateResponse(json: JSONObject): EdgePushStateResponse {
        val activeProvider = normalizeProvider(json.optString("activeProvider", "FIREBASE"))
        val firebaseEnabled = if (json.has("firebaseEnabled")) {
            json.optBoolean("firebaseEnabled", activeProvider == "FIREBASE")
        } else {
            activeProvider == "FIREBASE"
        }
        val oneSignalEnabled = if (json.has("oneSignalEnabled")) {
            json.optBoolean("oneSignalEnabled", activeProvider == "ONESIGNAL")
        } else {
            activeProvider == "ONESIGNAL"
        }
        val cfg = PushProviderConfig(
            activeProvider = activeProvider,
            firebaseEnabled = firebaseEnabled && !oneSignalEnabled,
            oneSignalEnabled = oneSignalEnabled && !firebaseEnabled,
            oneSignalAppId = json.optString("oneSignalAppId", ""),
            hasOneSignalSecret = json.optBoolean("hasOneSignalSecret", false),
            oneSignalSecretSource = json.optString("oneSignalSecretSource", "none"),
            hasFirebaseServiceAccount = json.optBoolean("hasFirebaseServiceAccount", false),
            updatedByEmail = json.optString("updatedByEmail", ""),
            updatedAt = json.optLong("updatedAt", 0L)
        )
        val logs = parseLogsArray(json.optJSONArray("logs"))
        val msg = json.optString("message", "")
        return EdgePushStateResponse(config = cfg, logs = logs, message = msg)
    }

    private fun parseLogsArray(arr: JSONArray?): List<PushDeliveryLog> {
        if (arr == null) return emptyList()
        val result = ArrayList<PushDeliveryLog>(arr.length())
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            result.add(
                PushDeliveryLog(
                    id = item.optString("id", ""),
                    provider = normalizeProvider(item.optString("provider", "FIREBASE")),
                    targetUid = item.optString("targetUid", ""),
                    type = item.optString("type", "GENERAL"),
                    title = item.optString("title", ""),
                    status = item.optString("status", "SENT"),
                    deliveredCount = item.optInt("deliveredCount", 0),
                    failedCount = item.optInt("failedCount", 0),
                    error = item.optString("error", ""),
                    createdAt = item.optLong("createdAt", 0L)
                )
            )
        }
        return result.sortedByDescending { it.createdAt }
    }

    companion object {
        const val FN_PUSH_PROVIDER_CONFIG = "push-provider-config"
        const val FN_SEND_TEST_PUSH = "send-test-push"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        internal fun normalizeProvider(raw: String): String =
            if (raw.trim().equals("ONESIGNAL", ignoreCase = true)) "ONESIGNAL" else "FIREBASE"

        internal fun buildFunctionUrl(baseUrl: String, functionName: String): String =
            "${baseUrl.trim().trimEnd('/')}/functions/v1/$functionName"

        internal fun parseJsonObject(raw: String): JSONObject? =
            runCatching { if (raw.isBlank()) null else JSONObject(raw) }.getOrNull()

        internal fun parseErrorMessage(httpCode: Int, rawBody: String, functionName: String): String {
            val json = parseJsonObject(rawBody)
            val jsonErr = json?.optString("error").orEmpty().trim()
            if (jsonErr.isNotBlank()) return jsonErr
            val jsonMsg = json?.optString("message").orEmpty().ifBlank { json?.optString("msg").orEmpty() }.trim()
            if (httpCode == 404 || jsonMsg.contains("not found", ignoreCase = true)) {
                return "Supabase Edge Function '$functionName' is not deployed on the Supabase project yet. Deploy supabase/functions/$functionName."
            }
            if (jsonMsg.isNotBlank()) return jsonMsg
            return "Push backend returned HTTP $httpCode"
        }

        private suspend fun defaultFirebaseIdToken(): String? = runCatching {
            FirebaseAuth.getInstance().currentUser?.getIdToken(false)?.await()?.token
        }.getOrNull()
    }
}
