package com.example.viewmodel

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.core.FirebaseProvider
import com.example.core.RuntimeConfigStore
import com.example.data.*
import com.example.model.*
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.util.UUID

fun defaultStarPackages(): List<StarPackage> = listOf(
    StarPackage("pack_starter", "Starter Pack", 50, 0, 49.0, "", true, 1),
    StarPackage("pack_popular", "Popular Pack", 120, 15, 99.0, "Popular", true, 2),
    StarPackage("pack_creator", "Creator Pack", 350, 50, 249.0, "Best Value", true, 3),
    StarPackage("pack_superfan", "Superfan Pack", 1000, 150, 649.0, "Pro", true, 4),
    StarPackage("pack_vip", "VIP Vault", 2500, 500, 1499.0, "VIP", true, 5)
)

fun defaultVirtualGifts(): List<VirtualGift> = listOf(
    VirtualGift("gift_rose", "Rose", "🌹", 5.0, 5, "", "FLOAT_UP", "REELS", true),
    VirtualGift("gift_fire_heart", "Fire Heart", "❤️‍🔥", 15.0, 15, "", "PULSE", "REELS", true),
    VirtualGift("gift_crown", "Royal Crown", "👑", 50.0, 50, "", "BURST", "REELS", true),
    VirtualGift("gift_trophy", "Diamond Trophy", "🏆", 150.0, 150, "", "CONFETTI", "REELS", true),
    VirtualGift("gift_rocket", "Super Rocket", "🚀", 300.0, 300, "", "ROCKET", "REELS", true)
)

class StarsWalletViewModel(
    private val currentUserId: String,
    private val storage: SupabaseStorageRepository,
    private val backendApi: MeetBackendService?,
    private val starsClient: SupabaseStarsClient = SupabaseStarsClient()
) : ViewModel() {

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    private val _submitting = MutableStateFlow(false)
    val submitting: StateFlow<Boolean> = _submitting.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _isError = MutableStateFlow(false)
    val isError: StateFlow<Boolean> = _isError.asStateFlow()

    private val _overview = MutableStateFlow<StarsOverviewResponse?>(null)

    private val _celebrationGift = MutableStateFlow<SendGiftResult?>(null)
    val celebrationGift: StateFlow<SendGiftResult?> = _celebrationGift.asStateFlow()

    private val _insufficientStarsEvent = MutableStateFlow<String?>(null)
    val insufficientStarsEvent: StateFlow<String?> = _insufficientStarsEvent.asStateFlow()

    private val rtdb: FirebaseDatabase? by lazy {
        runCatching {
            val url = BuildConfig.FIREBASE_RTDB_URL.trim()
            if (url.startsWith("https://") && !url.contains("YOUR_PROJECT_ID")) {
                FirebaseDatabase.getInstance(url)
            } else {
                FirebaseDatabase.getInstance()
            }
        }.getOrNull()
    }

    private val rtdbShareConfig: Flow<ShareUrlConfig?> = callbackFlow {
        val ref = rtdb?.getReference("share_config")
        if (ref == null) { trySend(null); close(); return@callbackFlow }
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val cfg = snapshot.getValue(ShareUrlConfig::class.java)
                if (cfg != null) RuntimeConfigStore.updateShareConfig(cfg)
                trySend(cfg)
            }
            override fun onCancelled(error: DatabaseError) { trySend(null) }
        }
        ref.addValueEventListener(listener)
        awaitClose { ref.removeEventListener(listener) }
    }

    private val rtdbWallet: Flow<StarsWallet?> = callbackFlow {
        val ref = if (currentUserId.isNotBlank()) rtdb?.getReference("stars_wallets/$currentUserId") else null
        if (ref == null) { trySend(null); close(); return@callbackFlow }
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                trySend(snapshot.getValue(StarsWallet::class.java))
            }
            override fun onCancelled(error: DatabaseError) { trySend(null) }
        }
        ref.addValueEventListener(listener)
        awaitClose { ref.removeEventListener(listener) }
    }

    private val rtdbPaymentSettings: Flow<ManualPaymentSettings?> = callbackFlow {
        val ref = rtdb?.getReference("manual_payment_settings")
        if (ref == null) { trySend(null); close(); return@callbackFlow }
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                trySend(snapshot.getValue(ManualPaymentSettings::class.java))
            }
            override fun onCancelled(error: DatabaseError) { trySend(null) }
        }
        ref.addValueEventListener(listener)
        awaitClose { ref.removeEventListener(listener) }
    }

    private val rtdbPackages: Flow<List<StarPackage>> = callbackFlow {
        val ref = rtdb?.getReference("star_packages")
        if (ref == null) { trySend(emptyList()); close(); return@callbackFlow }
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val list = snapshot.children.mapNotNull { c ->
                    c.getValue(StarPackage::class.java)?.let { p ->
                        if (p.packageId.isBlank()) p.copy(packageId = c.key.orEmpty()) else p
                    }
                }.filter { it.packageId.isNotBlank() }
                trySend(list)
            }
            override fun onCancelled(error: DatabaseError) { trySend(emptyList()) }
        }
        ref.addValueEventListener(listener)
        awaitClose { ref.removeEventListener(listener) }
    }

    private val rtdbGifts: Flow<List<VirtualGift>> = callbackFlow {
        val ref = rtdb?.getReference("virtual_gifts")
        if (ref == null) { trySend(emptyList()); close(); return@callbackFlow }
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val list = snapshot.children.mapNotNull { c ->
                    c.getValue(VirtualGift::class.java)?.let { g ->
                        if (g.giftId.isBlank()) g.copy(giftId = c.key.orEmpty()) else g
                    }
                }.filter { it.giftId.isNotBlank() }
                trySend(list)
            }
            override fun onCancelled(error: DatabaseError) { trySend(emptyList()) }
        }
        ref.addValueEventListener(listener)
        awaitClose { ref.removeEventListener(listener) }
    }

    val shareConfig: StateFlow<ShareUrlConfig> = combine(_overview, rtdbShareConfig) { ov, rtdbCfg ->
        val chosen = ov?.shareConfig ?: rtdbCfg ?: RuntimeConfigStore.shareConfig.value
        RuntimeConfigStore.updateShareConfig(chosen)
        chosen
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), RuntimeConfigStore.shareConfig.value)

    val wallet: StateFlow<StarsWallet> = combine(_overview, rtdbWallet) { ov, rw ->
        rw ?: ov?.wallet ?: StarsWallet(uid = currentUserId)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), StarsWallet(uid = currentUserId))

    val paymentSettings: StateFlow<ManualPaymentSettings> = combine(_overview, rtdbPaymentSettings) { ov, rp ->
        ov?.paymentSettings ?: rp ?: ManualPaymentSettings()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), ManualPaymentSettings())

    val starPackages: StateFlow<List<StarPackage>> = combine(_overview, rtdbPackages) { ov, rp ->
        val raw = when {
            ov != null && ov.starPackages.isNotEmpty() -> ov.starPackages
            rp.isNotEmpty() -> rp
            else -> defaultStarPackages()
        }
        raw.distinctBy { it.packageId }.sortedBy { it.sortOrder }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), defaultStarPackages())

    val virtualGifts: StateFlow<List<VirtualGift>> = combine(_overview, rtdbGifts) { ov, rg ->
        val raw = when {
            ov != null && ov.virtualGifts.isNotEmpty() -> ov.virtualGifts
            rg.isNotEmpty() -> rg
            else -> defaultVirtualGifts()
        }
        raw.distinctBy { it.giftId }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), defaultVirtualGifts())

    val transactions: StateFlow<List<StarTransaction>> = _overview
        .map { it?.transactions.orEmpty().distinctBy { tx -> tx.id } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val myPaymentRequests: StateFlow<List<ManualPaymentRequest>> = _overview
        .map { it?.myPaymentRequests.orEmpty().distinctBy { req -> req.requestId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val giftTransactions: StateFlow<List<ReelGiftTransaction>> = _overview
        .map { it?.giftTransactions.orEmpty().distinctBy { g -> g.transactionId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val adminPaymentRequests: StateFlow<List<ManualPaymentRequest>> = _overview
        .map { it?.adminPaymentRequests.orEmpty().distinctBy { req -> req.requestId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val adminGiftTransactions: StateFlow<List<ReelGiftTransaction>> = _overview
        .map { it?.adminGiftTransactions.orEmpty().distinctBy { g -> g.transactionId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    init {
        if (currentUserId.isNotBlank()) {
            refreshOverview(includeAdmin = false, silent = true)
        }
    }

    fun clearMessage() {
        _statusMessage.value = null
        _isError.value = false
    }

    fun clearCelebrationGift() {
        _celebrationGift.value = null
    }

    fun clearInsufficientStarsEvent() {
        _insufficientStarsEvent.value = null
    }

    fun refreshOverview(includeAdmin: Boolean = false, silent: Boolean = false) {
        viewModelScope.launch {
            if (!silent) _loading.value = true
            starsClient.fetchOverview(includeAdmin = includeAdmin)
                .onSuccess { ov ->
                    _overview.value = ov
                    RuntimeConfigStore.updateShareConfig(ov.shareConfig)
                }
                .onFailure { err ->
                    if (!silent) {
                        setError(err.localizedMessage ?: "Could not load wallet details")
                    }
                }
            if (!silent) _loading.value = false
        }
    }

    fun submitManualPayment(
        context: Context,
        packageItem: StarPackage,
        utrNumber: String,
        proofUri: Uri?,
        note: String,
        userName: String,
        onSuccess: () -> Unit
    ) {
        val cleanUtr = normalizeUtr(utrNumber)
        if (!isValidUtr(cleanUtr)) {
            setError("Enter a valid alphanumeric UTR / Transaction ID (8-30 characters).")
            return
        }
        if (proofUri == null) {
            setError("Please attach a payment screenshot proof.")
            return
        }
        viewModelScope.launch {
            _submitting.value = true
            val uploadResult = starsClient.uploadPaymentProofPrivate(context, proofUri)
            val storagePath = uploadResult.getOrElse {
                _submitting.value = false
                setError(it.localizedMessage ?: "Failed to upload payment proof")
                return@launch
            }
            starsClient.submitManualPayment(
                packageId = packageItem.packageId,
                utrNumber = cleanUtr,
                proofStoragePath = storagePath,
                note = note,
                userName = userName
            ).onSuccess { msg ->
                setSuccess(msg)
                refreshOverview(includeAdmin = false, silent = true)
                onSuccess()
            }.onFailure { err ->
                setError(err.localizedMessage ?: "Failed to submit payment request")
            }
            _submitting.value = false
        }
    }

    fun sendGiftToReel(
        reel: ReelItem,
        gift: VirtualGift,
        senderName: String,
        onSent: () -> Unit = {}
    ) {
        if (reel.authorId == currentUserId) {
            setError("You cannot send a gift to your own Reel.")
            return
        }
        val currentBalance = wallet.value.balanceStars
        val cost = gift.starCost.coerceAtLeast(1)
        if (currentBalance < cost) {
            _insufficientStarsEvent.value = "You need $cost Stars for ${gift.emoji} ${gift.name} (balance: $currentBalance ⭐)."
            return
        }
        if (_submitting.value) return
        viewModelScope.launch {
            _submitting.value = true
            val idempotencyKey = "gift_${currentUserId}_${reel.reelId}_${gift.giftId}_${UUID.randomUUID()}"
            starsClient.sendReelGift(
                reelId = reel.reelId,
                giftId = gift.giftId,
                recipientUid = reel.authorId,
                senderName = senderName,
                idempotencyKey = idempotencyKey
            ).onSuccess { res ->
                _celebrationGift.value = res
                setSuccess(res.message)
                refreshOverview(includeAdmin = false, silent = true)
                onSent()
            }.onFailure { err ->
                val raw = err.localizedMessage ?: "Could not send gift"
                if (raw.contains("INSUFFICIENT_STARS", ignoreCase = true)) {
                    _insufficientStarsEvent.value = raw.substringAfter("INSUFFICIENT_STARS:").trim()
                } else {
                    setError(raw)
                }
            }
            _submitting.value = false
        }
    }

    fun saveShareConfig(baseDomain: String, sharingEnabled: Boolean) {
        viewModelScope.launch {
            _submitting.value = true
            starsClient.updateShareConfig(baseDomain, sharingEnabled)
                .onSuccess { saved ->
                    RuntimeConfigStore.updateShareConfig(saved)
                    setSuccess("Share domain saved: ${saved.baseDomain}")
                    refreshOverview(includeAdmin = true, silent = true)
                }
                .onFailure { err ->
                    // Fallback direct admin RTDB write if user is Firebase RTDB Admin
                    val normalized = RuntimeConfigStore.normalizeShareDomain(baseDomain)
                    rtdb?.getReference("share_config")?.setValue(
                        ShareUrlConfig(
                            baseDomain = normalized,
                            sharingEnabled = sharingEnabled,
                            updatedByUid = currentUserId,
                            updatedAt = System.currentTimeMillis()
                        )
                    )?.addOnSuccessListener {
                        RuntimeConfigStore.updateShareConfig(ShareUrlConfig(normalized, sharingEnabled))
                        setSuccess("Share domain saved to Firebase RTDB (deploy Edge Function for SQL sync)")
                    }?.addOnFailureListener {
                        setError(err.localizedMessage ?: "Failed to save share URL settings")
                    } ?: setError(err.localizedMessage ?: "Failed to save share URL settings")
                }
            _submitting.value = false
        }
    }

    fun savePaymentSettings(
        upiId: String,
        payeeName: String,
        existingQrUrl: String,
        newQrUri: Uri?,
        instructions: String,
        manualUpiEnabled: Boolean,
        allowManualUpiInApp: Boolean
    ) {
        viewModelScope.launch {
            _submitting.value = true
            var qrUrl = existingQrUrl.trim()
            if (newQrUri != null) {
                var uploadErr: String? = null
                storage.uploadMedia(SupabaseBuckets.PAGE_MEDIA, currentUserId, newQrUri, false, backendApi).collect { st ->
                    if (st is UploadProgressState.Success) qrUrl = st.publicUrl
                    if (st is UploadProgressState.Error) uploadErr = st.message
                }
                if (uploadErr != null) {
                    _submitting.value = false
                    setError(uploadErr!!)
                    return@launch
                }
            }
            val cfg = ManualPaymentSettings(
                upiId = upiId.trim(),
                payeeName = payeeName.trim().ifBlank { "Meet Social Media" },
                qrCodeUrl = qrUrl,
                instructions = instructions.trim(),
                manualUpiEnabled = manualUpiEnabled,
                allowManualUpiInApp = allowManualUpiInApp,
                updatedAt = System.currentTimeMillis()
            )
            starsClient.updatePaymentSettings(cfg)
                .onSuccess {
                    setSuccess("Manual UPI settings saved")
                    refreshOverview(includeAdmin = true, silent = true)
                }
                .onFailure { err -> setError(err.localizedMessage ?: "Failed to save payment settings") }
            _submitting.value = false
        }
    }

    fun saveStarPackage(pkg: StarPackage) {
        viewModelScope.launch {
            _submitting.value = true
            starsClient.upsertStarPackage(pkg)
                .onSuccess { msg ->
                    setSuccess(msg)
                    refreshOverview(includeAdmin = true, silent = true)
                }
                .onFailure { err -> setError(err.localizedMessage ?: "Failed to save Star package") }
            _submitting.value = false
        }
    }

    fun saveVirtualGift(gift: VirtualGift) {
        viewModelScope.launch {
            _submitting.value = true
            starsClient.upsertVirtualGift(gift)
                .onSuccess { msg ->
                    setSuccess(msg)
                    refreshOverview(includeAdmin = true, silent = true)
                }
                .onFailure { err -> setError(err.localizedMessage ?: "Failed to save Virtual Gift") }
            _submitting.value = false
        }
    }

    fun approvePaymentRequest(requestId: String) {
        viewModelScope.launch {
            _submitting.value = true
            starsClient.approveManualPayment(requestId)
                .onSuccess { msg ->
                    setSuccess(msg)
                    refreshOverview(includeAdmin = true, silent = true)
                }
                .onFailure { err -> setError(err.localizedMessage ?: "Failed to approve payment") }
            _submitting.value = false
        }
    }

    fun rejectPaymentRequest(requestId: String, reason: String) {
        if (reason.isBlank()) {
            setError("Provide a rejection reason before rejecting.")
            return
        }
        viewModelScope.launch {
            _submitting.value = true
            starsClient.rejectManualPayment(requestId, reason)
                .onSuccess { msg ->
                    setSuccess(msg)
                    refreshOverview(includeAdmin = true, silent = true)
                }
                .onFailure { err -> setError(err.localizedMessage ?: "Failed to reject payment") }
            _submitting.value = false
        }
    }

    fun adminAdjustStars(targetUid: String, delta: Int, reason: String) {
        viewModelScope.launch {
            _submitting.value = true
            starsClient.adminAdjustStars(targetUid, delta, reason)
                .onSuccess { msg ->
                    setSuccess(msg)
                    refreshOverview(includeAdmin = true, silent = true)
                }
                .onFailure { err -> setError(err.localizedMessage ?: "Failed to adjust stars") }
            _submitting.value = false
        }
    }

    private fun setSuccess(msg: String) {
        _isError.value = false
        _statusMessage.value = msg
    }

    private fun setError(msg: String) {
        _isError.value = true
        _statusMessage.value = msg
    }

    companion object {
        fun normalizeUtr(raw: String): String =
            raw.trim().uppercase().replace(Regex("\\s+"), "")

        fun isValidUtr(normalized: String): Boolean =
            Regex("^[A-Z0-9]{8,30}$").matches(normalized)
    }
}
