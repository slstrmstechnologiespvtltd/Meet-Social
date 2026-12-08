package com.example.data

import android.content.Context
import android.net.Uri
import com.example.core.RuntimeConfigStore
import com.example.model.*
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

data class StarsOverviewResponse(
    val shareConfig: ShareUrlConfig,
    val starPackages: List<StarPackage>,
    val virtualGifts: List<VirtualGift>,
    val paymentSettings: ManualPaymentSettings,
    val wallet: StarsWallet,
    val transactions: List<StarTransaction>,
    val myPaymentRequests: List<ManualPaymentRequest>,
    val giftTransactions: List<ReelGiftTransaction>,
    val adminPaymentRequests: List<ManualPaymentRequest> = emptyList(),
    val adminGiftTransactions: List<ReelGiftTransaction> = emptyList()
)

data class SendGiftResult(
    val transactionId: String,
    val duplicate: Boolean,
    val senderNewBalance: Int,
    val starCost: Int,
    val giftName: String,
    val giftEmoji: String,
    val message: String
)

class SupabaseStarsClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build(),
    private val urlProvider: () -> String = { RuntimeConfigStore.effectiveSupabaseUrl() },
    private val keyProvider: () -> String = { RuntimeConfigStore.effectiveSupabaseKey() },
    private val tokenProvider: suspend () -> String? = { defaultFirebaseToken() }
) {
    suspend fun fetchOverview(includeAdmin: Boolean = false): Result<StarsOverviewResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val baseUrl = validatedBaseUrl()
            val token = requireFirebaseToken()
            val url = "$baseUrl/functions/v1/$FN_STARS_WALLET_API" + if (includeAdmin) "?admin=1" else ""
            val req = buildRequest(url, token).get().build()
            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                val json = parseObj(raw) ?: throw IllegalStateException("Invalid response from stars-wallet-api")
                if (!resp.isSuccessful || !json.optBoolean("ok", true)) {
                    throw IllegalStateException(json.optString("error").ifBlank { "HTTP ${resp.code}" })
                }
                parseOverview(json)
            }
        }
    }

    suspend fun uploadPaymentProofPrivate(
        context: Context,
        imageUri: Uri
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val mimeType = context.contentResolver.getType(imageUri)?.lowercase() ?: "image/jpeg"
            val bytes = context.contentResolver.openInputStream(imageUri)?.use { it.readBytes() }
                ?: error("Unable to read selected screenshot")
            require(bytes.size <= 10 * 1024 * 1024) { "Screenshot must be under 10 MB" }

            val signedJson = postAction(
                action = "create_proof_upload_url",
                extra = JSONObject().put("mimeType", mimeType)
            ).getOrThrow()

            val storagePath = signedJson.optString("storagePath")
            val signedUrl = signedJson.optString("signedUrl")
            require(storagePath.isNotBlank() && signedUrl.isNotBlank()) { "Failed to allocate private proof upload URL" }

            val putReq = Request.Builder()
                .url(signedUrl)
                .put(bytes.toRequestBody(mimeType.toMediaType()))
                .build()
            client.newCall(putReq).execute().use { resp ->
                if (!resp.isSuccessful) {
                    error("Failed to upload payment proof (HTTP ${resp.code})")
                }
            }
            storagePath
        }
    }

    suspend fun submitManualPayment(
        packageId: String,
        utrNumber: String,
        proofStoragePath: String,
        note: String,
        userName: String
    ): Result<String> = withContext(Dispatchers.IO) {
        postAction(
            action = "submit_manual_payment",
            extra = JSONObject().apply {
                put("packageId", packageId)
                put("utrNumber", utrNumber.trim())
                put("proofStoragePath", proofStoragePath)
                put("note", note.trim())
                put("userName", userName.trim())
            }
        ).map { it.optString("message").ifBlank { "Payment request submitted." } }
    }

    suspend fun sendReelGift(
        reelId: String,
        giftId: String,
        recipientUid: String,
        senderName: String,
        idempotencyKey: String
    ): Result<SendGiftResult> = withContext(Dispatchers.IO) {
        postAction(
            action = "send_reel_gift",
            extra = JSONObject().apply {
                put("reelId", reelId)
                put("giftId", giftId)
                put("recipientUid", recipientUid)
                put("senderName", senderName)
                put("idempotencyKey", idempotencyKey)
            }
        ).map { json ->
            SendGiftResult(
                transactionId = json.optString("transactionId"),
                duplicate = json.optBoolean("duplicate", false),
                senderNewBalance = json.optInt("senderBalanceStars", 0),
                starCost = json.optInt("starCost", 0),
                giftName = json.optString("giftName"),
                giftEmoji = json.optString("giftEmoji", "🎁"),
                message = json.optString("message").ifBlank { "Gift sent!" }
            )
        }
    }

    suspend fun updateShareConfig(baseDomain: String, sharingEnabled: Boolean): Result<ShareUrlConfig> =
        withContext(Dispatchers.IO) {
            postAction(
                action = "update_share_config",
                extra = JSONObject().apply {
                    put("baseDomain", baseDomain)
                    put("sharingEnabled", sharingEnabled)
                }
            ).map { parseShareConfig(it.optJSONObject("shareConfig")) }
        }

    suspend fun updatePaymentSettings(settings: ManualPaymentSettings): Result<ManualPaymentSettings> =
        withContext(Dispatchers.IO) {
            postAction(
                action = "update_payment_settings",
                extra = JSONObject().apply {
                    put("upiId", settings.upiId)
                    put("payeeName", settings.payeeName)
                    put("qrCodeUrl", settings.qrCodeUrl)
                    put("instructions", settings.instructions)
                    put("manualUpiEnabled", settings.manualUpiEnabled)
                    put("allowManualUpiInApp", settings.allowManualUpiInApp)
                }
            ).map { parsePaymentSettings(it.optJSONObject("paymentSettings")) }
        }

    suspend fun upsertStarPackage(pkg: StarPackage): Result<String> = withContext(Dispatchers.IO) {
        postAction(
            action = "upsert_star_package",
            extra = JSONObject().apply {
                put("id", pkg.packageId.ifBlank { "pack_${System.currentTimeMillis()}" })
                put("title", pkg.title)
                put("starsAmount", pkg.starsAmount)
                put("bonusStars", pkg.bonusStars)
                put("priceInr", pkg.priceInr)
                put("badgeLabel", pkg.badgeLabel)
                put("active", pkg.active)
            }
        ).map { it.optString("message").ifBlank { "Package saved" } }
    }

    suspend fun upsertVirtualGift(gift: VirtualGift): Result<String> = withContext(Dispatchers.IO) {
        postAction(
            action = "upsert_virtual_gift",
            extra = JSONObject().apply {
                put("id", gift.giftId.ifBlank { "gift_${System.currentTimeMillis()}" })
                put("name", gift.name)
                put("emoji", gift.emoji)
                put("iconUrl", gift.iconUrl)
                put("starCost", gift.starCost)
                put("animationType", gift.animationType)
                put("active", gift.active)
            }
        ).map { it.optString("message").ifBlank { "Gift saved" } }
    }

    suspend fun approveManualPayment(requestId: String): Result<String> = withContext(Dispatchers.IO) {
        postAction(
            action = "approve_manual_payment",
            extra = JSONObject().put("requestId", requestId)
        ).map { it.optString("message").ifBlank { "Payment approved" } }
    }

    suspend fun rejectManualPayment(requestId: String, reason: String): Result<String> = withContext(Dispatchers.IO) {
        postAction(
            action = "reject_manual_payment",
            extra = JSONObject().apply {
                put("requestId", requestId)
                put("reason", reason)
            }
        ).map { it.optString("message").ifBlank { "Payment rejected" } }
    }

    suspend fun adminAdjustStars(targetUid: String, delta: Int, reason: String): Result<String> =
        withContext(Dispatchers.IO) {
            postAction(
                action = "admin_adjust_stars",
                extra = JSONObject().apply {
                    put("targetUid", targetUid)
                    put("delta", delta)
                    put("reason", reason)
                }
            ).map { it.optString("message").ifBlank { "Wallet adjusted" } }
        }

    suspend fun toggleReelLikeRemote(reelId: String, liked: Boolean): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val baseUrl = validatedBaseUrl()
            val token = requireFirebaseToken()
            val payload = JSONObject().apply {
                put("action", "toggle_reel_like")
                put("reelId", reelId)
                put("liked", liked)
            }.toString()
            val req = buildRequest("$baseUrl/functions/v1/$FN_REELS_INTERACT", token)
                .post(payload.toRequestBody(JSON_MEDIA_TYPE))
                .build()
            client.newCall(req).execute().use { resp ->
                val json = parseObj(resp.body?.string().orEmpty()) ?: error("Invalid reels-interact response")
                if (!resp.isSuccessful || !json.optBoolean("ok", false)) {
                    error(json.optString("error").ifBlank { "HTTP ${resp.code}" })
                }
                json.optInt("likesCount", 0)
            }
        }
    }

    suspend fun syncFriendCountsRemote(peerUid: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val baseUrl = validatedBaseUrl()
            val token = requireFirebaseToken()
            val payload = JSONObject().apply {
                put("action", "sync_friend_counts")
                put("peerUid", peerUid)
            }.toString()
            val req = buildRequest("$baseUrl/functions/v1/$FN_REELS_INTERACT", token)
                .post(payload.toRequestBody(JSON_MEDIA_TYPE))
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
            }
        }
    }

    private suspend fun postAction(action: String, extra: JSONObject): Result<JSONObject> = runCatching {
        val baseUrl = validatedBaseUrl()
        val token = requireFirebaseToken()
        val payload = JSONObject(extra.toString()).put("action", action).toString()
        val req = buildRequest("$baseUrl/functions/v1/$FN_STARS_WALLET_API", token)
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()
        client.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            val json = parseObj(raw) ?: error("Invalid response from $FN_STARS_WALLET_API (HTTP ${resp.code})")
            if (!resp.isSuccessful || !json.optBoolean("ok", false)) {
                error(json.optString("error").ifBlank { "Server returned HTTP ${resp.code}" })
            }
            json
        }
    }

    private fun validatedBaseUrl(): String {
        val clean = urlProvider().trim().trim('"').trimEnd('/')
        if (!clean.startsWith("https://") || clean.contains("YOUR_PROJECT_REF")) {
            throw IllegalStateException("Supabase Project URL is not configured in Secrets.")
        }
        return clean
    }

    private suspend fun requireFirebaseToken(): String {
        val token = tokenProvider()?.trim().orEmpty()
        if (token.isBlank()) throw IllegalStateException("Sign in required.")
        return token
    }

    private fun buildRequest(url: String, firebaseIdToken: String): Request.Builder {
        val cleanKey = keyProvider().trim().trim('"').let { if (it.startsWith("YOUR_")) "" else it }
        return Request.Builder()
            .url(url)
            .addHeader("x-firebase-auth", "Bearer $firebaseIdToken")
            .apply {
                if (cleanKey.isNotBlank()) addHeader("apikey", cleanKey)
            }
    }

    private fun parseOverview(json: JSONObject): StarsOverviewResponse {
        val share = parseShareConfig(json.optJSONObject("shareConfig"))
        val packs = parsePackages(json.optJSONArray("starPackages"))
        val gifts = parseGifts(json.optJSONArray("virtualGifts"))
        val paySettings = parsePaymentSettings(json.optJSONObject("paymentSettings"))
        val walletObj = json.optJSONObject("wallet")
        val wallet = StarsWallet(
            uid = walletObj?.optString("uid").orEmpty(),
            balanceStars = walletObj?.optInt("balance_stars", 0) ?: 0,
            totalPurchasedStars = walletObj?.optInt("total_purchased_stars", 0) ?: 0,
            totalGiftedStars = walletObj?.optInt("total_gifted_stars", 0) ?: 0,
            totalReceivedStars = walletObj?.optInt("total_received_stars", 0) ?: 0
        )
        return StarsOverviewResponse(
            shareConfig = share,
            starPackages = packs,
            virtualGifts = gifts,
            paymentSettings = paySettings,
            wallet = wallet,
            transactions = parseTransactions(json.optJSONArray("transactions")),
            myPaymentRequests = parsePaymentRequests(json.optJSONArray("paymentRequests")),
            giftTransactions = parseGiftTransactions(json.optJSONArray("giftTransactions")),
            adminPaymentRequests = parsePaymentRequests(json.optJSONArray("adminPaymentRequests")),
            adminGiftTransactions = parseGiftTransactions(json.optJSONArray("adminGiftTransactions"))
        )
    }

    private fun parseShareConfig(obj: JSONObject?): ShareUrlConfig {
        if (obj == null) return ShareUrlConfig()
        return ShareUrlConfig(
            baseDomain = obj.optString("base_domain", obj.optString("baseDomain", "https://meetsocial.app")),
            sharingEnabled = if (obj.has("sharing_enabled")) obj.optBoolean("sharing_enabled", true) else obj.optBoolean("sharingEnabled", true),
            updatedByUid = obj.optString("updated_by_uid", "")
        )
    }

    private fun parsePaymentSettings(obj: JSONObject?): ManualPaymentSettings {
        if (obj == null) return ManualPaymentSettings()
        return ManualPaymentSettings(
            upiId = obj.optString("upi_id", obj.optString("upiId", "")),
            payeeName = obj.optString("payee_name", obj.optString("payeeName", "Meet Social Media")),
            qrCodeUrl = obj.optString("qr_code_url", obj.optString("qrCodeUrl", "")),
            instructions = obj.optString("instructions", ""),
            manualUpiEnabled = obj.optBoolean("manual_upi_enabled", true),
            allowManualUpiInApp = obj.optBoolean("allow_manual_upi_in_app", true),
            playBillingNotice = obj.optString("play_billing_notice", "")
        )
    }

    private fun parsePackages(arr: JSONArray?): List<StarPackage> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            StarPackage(
                packageId = o.optString("id"),
                title = o.optString("title"),
                starsAmount = o.optInt("stars_amount", 0),
                bonusStars = o.optInt("bonus_stars", 0),
                priceInr = o.optDouble("price_inr", 0.0),
                badgeLabel = o.optString("badge_label", ""),
                active = o.optBoolean("active", true),
                sortOrder = o.optInt("sort_order", i)
            )
        }.filter { it.packageId.isNotBlank() }
    }

    private fun parseGifts(arr: JSONArray?): List<VirtualGift> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val cost = o.optInt("star_cost", 10)
            VirtualGift(
                giftId = o.optString("id"),
                name = o.optString("name"),
                emoji = o.optString("emoji", "🎁"),
                priceInr = cost.toDouble(),
                starCost = cost,
                iconUrl = o.optString("icon_url", ""),
                animationType = o.optString("animation_type", "PULSE"),
                category = o.optString("category", "REELS"),
                active = o.optBoolean("active", true)
            )
        }.filter { it.giftId.isNotBlank() }
    }

    private fun parseTransactions(arr: JSONArray?): List<StarTransaction> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            StarTransaction(
                id = o.optString("id"),
                uid = o.optString("uid"),
                txType = o.optString("tx_type", "MANUAL_PURCHASE"),
                starsDelta = o.optInt("stars_delta", 0),
                balanceAfter = o.optInt("balance_after", 0),
                referenceId = o.optString("reference_id", ""),
                description = o.optString("description", ""),
                createdAt = parseIsoMillis(o.optString("created_at"))
            )
        }
    }

    private fun parsePaymentRequests(arr: JSONArray?): List<ManualPaymentRequest> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            ManualPaymentRequest(
                requestId = o.optString("id"),
                uid = o.optString("uid"),
                userName = o.optString("user_name", ""),
                packageId = o.optString("package_id", ""),
                packageTitle = o.optString("package_title", ""),
                starsCredited = o.optInt("stars_credited", 0),
                amountInr = o.optDouble("amount_inr", 0.0),
                utrNumber = o.optString("utr_number", ""),
                proofStoragePath = o.optString("proof_storage_path", ""),
                proofSignedUrl = o.optString("proof_signed_url", ""),
                note = o.optString("note", ""),
                status = o.optString("status", "PENDING"),
                rejectionReason = o.optString("rejection_reason", ""),
                reviewedByUid = o.optString("reviewed_by_uid", ""),
                reviewedAt = parseIsoMillis(o.optString("reviewed_at")),
                createdAt = parseIsoMillis(o.optString("created_at"))
            )
        }
    }

    private fun parseGiftTransactions(arr: JSONArray?): List<ReelGiftTransaction> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            ReelGiftTransaction(
                transactionId = o.optString("id"),
                reelId = o.optString("reel_id"),
                senderUid = o.optString("sender_uid"),
                senderName = o.optString("sender_name"),
                recipientUid = o.optString("recipient_uid"),
                recipientName = o.optString("recipient_name"),
                giftId = o.optString("gift_id"),
                giftName = o.optString("gift_name"),
                giftEmoji = o.optString("gift_emoji", "🎁"),
                starCost = o.optInt("star_cost", 0),
                creatorShareInr = o.optDouble("creator_share_inr", 0.0),
                createdAt = parseIsoMillis(o.optString("created_at"))
            )
        }
    }

    private fun parseIsoMillis(iso: String): Long =
        runCatching { java.time.Instant.parse(iso).toEpochMilli() }.getOrDefault(0L)

    companion object {
        const val FN_STARS_WALLET_API = "stars-wallet-api"
        const val FN_REELS_INTERACT = "reels-interact"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        internal fun parseObj(raw: String): JSONObject? =
            runCatching { if (raw.isBlank()) null else JSONObject(raw) }.getOrNull()

        private suspend fun defaultFirebaseToken(): String? = runCatching {
            FirebaseAuth.getInstance().currentUser?.getIdToken(false)?.await()?.token
        }.getOrNull()
    }
}
