package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.example.BuildConfig
import com.example.core.FirebaseProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.util.UUID
import java.util.concurrent.TimeUnit

object SupabaseBuckets {
    const val PROFILE_IMAGES = "profile-images"
    const val COVER_IMAGES = "cover-images"
    const val POSTS_IMAGES = "posts-images"
    const val POSTS_VIDEOS = "posts-videos"
    const val STORIES_IMAGES = "stories-images"
    const val STORIES_VIDEOS = "stories-videos"
    const val CHAT_MEDIA = "chat-media"
    const val REELS_VIDEOS = "reels-videos"
    const val GROUP_MEDIA = "group-media"
    const val PAGE_MEDIA = "page-media"
    const val GIFT_ASSETS = "gift-assets"
    const val ADVERTISEMENT_MEDIA = "advertisement-media"
    const val IDENTITY_VERIFICATION_DOCS = "identity-verification-docs"
    const val APP_RELEASES = "app-releases"
}

sealed interface UploadProgressState {
    data class Uploading(val percent: Int) : UploadProgressState
    data class Success(val publicUrl: String, val objectPath: String) : UploadProgressState
    data class Error(val message: String) : UploadProgressState
}

data class SupabaseConnectionStatus(
    val connected: Boolean,
    val message: String,
    val endpoint: String = ""
)

class SupabaseStorageRepository(
    private val context: Context,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()
) {
    init {
        com.example.core.RuntimeConfigStore.init(context)
    }

    private fun supabaseUrl(): String = com.example.core.RuntimeConfigStore.effectiveSupabaseUrl()
    private fun supabaseAnonKey(): String = com.example.core.RuntimeConfigStore.effectiveSupabaseKey()

    internal fun shouldSendBearerToken(key: String): Boolean {
        val clean = key.trim().trim('"')
        return clean.isNotBlank() &&
            !clean.startsWith("sb_publishable_") &&
            !clean.startsWith("sb_secret_") &&
            clean.count { it == '.' } == 2
    }

    private fun Request.Builder.addSupabaseAuthHeaders(key: String): Request.Builder {
        addHeader("apikey", key)
        if (shouldSendBearerToken(key)) {
            addHeader("Authorization", "Bearer $key")
        }
        return this
    }

    suspend fun testConnection(
        overrideUrl: String? = null,
        overrideKey: String? = null
    ): SupabaseConnectionStatus = withContext(Dispatchers.IO) {
        val baseUrl = (overrideUrl ?: supabaseUrl()).trim().trim('"').trimEnd('/')
        val key = (overrideKey ?: supabaseAnonKey()).trim().trim('"')
        if (!FirebaseProvider.isConfiguredSupabaseCredentials(baseUrl, key)) {
            return@withContext SupabaseConnectionStatus(
                connected = false,
                message = "Missing SUPABASE_URL or SUPABASE_ANON_KEY.",
                endpoint = baseUrl
            )
        }
        return@withContext try {
            val req = Request.Builder()
                .url("$baseUrl/storage/v1/bucket")
                .addSupabaseAuthHeaders(key)
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                val bodyText = resp.body?.string().orEmpty()
                when {
                    resp.isSuccessful -> {
                        val trimmed = bodyText.trim()
                        if (trimmed == "[]" || trimmed.isBlank()) {
                            SupabaseConnectionStatus(
                                connected = false,
                                message = "Connected to Supabase ($baseUrl), but 0 storage buckets are visible. Run supabase/storage_policies.sql in Supabase SQL Editor.",
                                endpoint = baseUrl
                            )
                        } else {
                            SupabaseConnectionStatus(
                                connected = true,
                                message = "Connected to Supabase Storage ($baseUrl)",
                                endpoint = baseUrl
                            )
                        }
                    }
                    resp.code == 400 || resp.code == 401 || resp.code == 403 -> SupabaseConnectionStatus(
                        connected = false,
                        message = "Supabase reachable, but API key or Storage RLS rejected access (${resp.code}). Verify SUPABASE_ANON_KEY in AI Studio Secrets and run supabase/storage_policies.sql.",
                        endpoint = baseUrl
                    )
                    else -> SupabaseConnectionStatus(
                        connected = false,
                        message = "Supabase responded with HTTP ${resp.code}: ${bodyText.take(120)}",
                        endpoint = baseUrl
                    )
                }
            }
        } catch (e: Exception) {
            SupabaseConnectionStatus(
                connected = false,
                message = "Unable to reach Supabase ($baseUrl): ${e.localizedMessage ?: "Network error"}",
                endpoint = baseUrl
            )
        }
    }

    fun uploadMedia(
        bucket: String,
        uid: String,
        uri: Uri,
        isVideo: Boolean = false,
        backendApi: MeetBackendService? = null
    ): Flow<UploadProgressState> = flow {
        if (!FirebaseProvider.isSupabaseConfigured() && backendApi == null) {
            emit(UploadProgressState.Error("Supabase Storage is not configured. Set SUPABASE_URL and SUPABASE_ANON_KEY in AI Studio Secrets."))
            return@flow
        }

        emit(UploadProgressState.Uploading(10))
        val bytesAndMime = readAndCompressMedia(uri, isVideo)
        if (bytesAndMime == null) {
            emit(UploadProgressState.Error("Unable to read selected media file."))
            return@flow
        }

        val (bytes, mimeType, ext) = bytesAndMime
        if (bytes.size > 100 * 1024 * 1024) {
            emit(UploadProgressState.Error("File exceeds maximum 100MB limit."))
            return@flow
        }

        emit(UploadProgressState.Uploading(35))
        val objectPath = "$uid/${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}.$ext"
        val baseUrl = supabaseUrl()
        val key = supabaseAnonKey()

        // Prefer backend signed-upload URL if backend is configured & reachable
        if (backendApi != null) {
            try {
                val signed = backendApi.getSignedUploadUrl(SignedUploadUrlRequest(bucket, objectPath))
                if (signed.signedUploadUrl.isNotBlank()) {
                    emit(UploadProgressState.Uploading(65))
                    val req = Request.Builder()
                        .url(signed.signedUploadUrl)
                        .addHeader("Content-Type", mimeType)
                        .put(bytes.toRequestBody(mimeType.toMediaType()))
                        .build()
                    client.newCall(req).execute().use { resp ->
                        if (resp.isSuccessful) {
                            val finalUrl = signed.publicUrl.ifBlank {
                                "$baseUrl/storage/v1/object/public/$bucket/$objectPath"
                            }
                            emit(UploadProgressState.Uploading(100))
                            emit(UploadProgressState.Success(finalUrl, objectPath))
                            return@flow
                        }
                    }
                }
            } catch (_: Exception) {
                // Fall back cleanly to direct Supabase Storage upload below
            }
        }

        if (bucket == SupabaseBuckets.IDENTITY_VERIFICATION_DOCS) {
            emit(UploadProgressState.Error("Private KYC document upload requires a reachable backend server with Supabase Service Role access."))
            return@flow
        }

        if (!FirebaseProvider.isSupabaseConfigured()) {
            emit(UploadProgressState.Error("Supabase Storage credentials missing and backend signed upload failed."))
            return@flow
        }

        val uploadUrl = "$baseUrl/storage/v1/object/$bucket/$objectPath"
        var lastError = "Upload failed"
        for (attempt in 1..3) {
            try {
                emit(UploadProgressState.Uploading(40 + attempt * 18))
                val req = Request.Builder()
                    .url(uploadUrl)
                    .addSupabaseAuthHeaders(key)
                    .addHeader("x-upsert", "true")
                    .post(bytes.toRequestBody(mimeType.toMediaType()))
                    .build()

                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val publicUrl = "$baseUrl/storage/v1/object/public/$bucket/$objectPath"
                        emit(UploadProgressState.Uploading(100))
                        emit(UploadProgressState.Success(publicUrl, objectPath))
                        return@flow
                    } else {
                        val bodyText = resp.body?.string()?.take(200).orEmpty()
                        lastError = when (resp.code) {
                            400, 401, 403 -> "Supabase upload denied (${resp.code}). Run supabase/storage_policies.sql in Supabase SQL Editor and check SUPABASE_ANON_KEY in AI Studio Secrets."
                            404 -> "Supabase bucket '$bucket' not found (404). Run supabase/storage_policies.sql to create all required buckets."
                            else -> "Supabase upload error (${resp.code}): $bodyText"
                        }
                    }
                }
            } catch (e: Exception) {
                lastError = "Supabase network error: ${e.localizedMessage ?: "Connection failed"}"
            }
            if (attempt < 3) delay(700L * attempt)
        }
        emit(UploadProgressState.Error(lastError))
    }.flowOn(Dispatchers.IO)

    private fun readAndCompressMedia(uri: Uri, isVideo: Boolean): Triple<ByteArray, String, String>? {
        val resolver = context.contentResolver
        val rawMime = resolver.getType(uri) ?: if (isVideo) "video/mp4" else "image/jpeg"

        if (isVideo || !rawMime.startsWith("image/")) {
            val bytes = resolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
            val ext = if (rawMime.contains("webm")) "webm" else if (isVideo) "mp4" else "bin"
            return Triple(bytes, rawMime, ext)
        }

        val original = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) } ?: return null
        val maxDim = 1440
        val scale = minOf(1f, maxDim.toFloat() / maxOf(original.width, original.height))
        val target = if (scale < 1f) {
            Bitmap.createScaledBitmap(
                original,
                (original.width * scale).toInt().coerceAtLeast(1),
                (original.height * scale).toInt().coerceAtLeast(1),
                true
            )
        } else {
            original
        }
        val out = ByteArrayOutputStream()
        target.compress(Bitmap.CompressFormat.JPEG, 82, out)
        if (target !== original) target.recycle()
        original.recycle()
        return Triple(out.toByteArray(), "image/jpeg", "jpg")
    }
}
