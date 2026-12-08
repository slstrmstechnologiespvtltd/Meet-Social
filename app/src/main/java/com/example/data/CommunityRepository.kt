package com.example.data

import android.content.Context
import com.example.core.FirebaseProvider
import com.example.core.isValidFirebaseKey
import com.example.core.safeGetValue
import com.example.model.*
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.*
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.tasks.await

class CommunityRepository(private val context: Context) {
    private val auth: FirebaseAuth? get() = FirebaseProvider.authOrNull(context)
    private val rtdb: FirebaseDatabase? get() = FirebaseProvider.rtdbOrNull(context)
    fun currentUid(): String? = auth?.currentUser?.uid

    // --- PAGES ---

    fun observePageFollowers(pageId: String): Flow<Set<String>> {
        val db = rtdb ?: return flowOf(emptySet())
        return callbackFlow {
            val ref = db.getReference("page_followers/$pageId")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    trySend(snapshot.children.mapNotNull { it.key }.toSet())
                }
                override fun onCancelled(error: DatabaseError) { trySend(emptySet()) }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    fun observePageRoles(pageId: String): Flow<List<PageRoleEntry>> {
        val db = rtdb ?: return flowOf(emptyList())
        return callbackFlow {
            val ref = db.getReference("page_admins/$pageId")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    trySend(
                        snapshot.children.mapNotNull { child ->
                            child.safeGetValue<PageRoleEntry>()?.let { r ->
                                if (r.uid.isBlank()) r.copy(uid = child.key.orEmpty()) else r
                            }
                        }
                    )
                }
                override fun onCancelled(error: DatabaseError) { trySend(emptyList()) }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    fun observePageReviews(pageId: String): Flow<List<PageReview>> {
        val db = rtdb ?: return flowOf(emptyList())
        return callbackFlow {
            val ref = db.getReference("page_reviews/$pageId")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    trySend(
                        snapshot.children.mapNotNull { child ->
                            child.safeGetValue<PageReview>()?.let { r ->
                                if (r.reviewId.isBlank()) r.copy(reviewId = child.key.orEmpty()) else r
                            }
                        }.sortedByDescending { it.createdAt }
                    )
                }
                override fun onCancelled(error: DatabaseError) { trySend(emptyList()) }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    suspend fun createFullPage(page: PageItem): Result<String> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        val uid = currentUid() ?: error("Sign in required")
        val ref = db.getReference("pages").push()
        val id = ref.key ?: error("Missing pageId")
        val now = System.currentTimeMillis()
        ref.setValue(page.copy(pageId = id, ownerId = uid, createdAt = now)).await()
        db.getReference("page_admins/$id/$uid").setValue(
            PageRoleEntry(uid = uid, role = "ADMIN", assignedBy = uid, assignedAt = now)
        ).await()
        logActivity(uid, "PAGE_CREATED", "Created page ${page.name}")
        id
    }

    suspend fun toggleFollowPage(pageId: String, follow: Boolean): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        val uid = currentUid() ?: error("Sign in required")
        val ref = db.getReference("page_followers/$pageId/$uid")
        if (follow) ref.setValue(System.currentTimeMillis()).await() else ref.removeValue().await()
        val count = db.getReference("page_followers/$pageId").get().await().childrenCount.toInt()
        db.getReference("pages/$pageId/followersCount").setValue(count).await()
    }

    suspend fun likePage(pageId: String): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        db.getReference("pages/$pageId/likesCount").runTransaction(object : Transaction.Handler {
            override fun doTransaction(currentData: MutableData): Transaction.Result {
                currentData.value = (currentData.safeGetValue<Int>() ?: 0) + 1
                return Transaction.success(currentData)
            }
            override fun onComplete(error: DatabaseError?, committed: Boolean, currentData: DataSnapshot?) {}
        })
    }

    suspend fun assignPageRole(pageId: String, targetUid: String, role: String): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        val uid = currentUid() ?: error("Sign in required")
        db.getReference("page_admins/$pageId/$targetUid").setValue(
            PageRoleEntry(uid = targetUid, role = role, assignedBy = uid, assignedAt = System.currentTimeMillis())
        ).await()
    }

    suspend fun submitPageReview(pageId: String, authorName: String, rating: Int, recommends: Boolean, text: String): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        val uid = currentUid() ?: error("Sign in required")
        val ref = db.getReference("page_reviews/$pageId").push()
        ref.setValue(
            PageReview(
                reviewId = ref.key.orEmpty(),
                pageId = pageId,
                authorUid = uid,
                authorName = authorName,
                rating = rating.coerceIn(1, 5),
                recommends = recommends,
                text = text.trim(),
                createdAt = System.currentTimeMillis()
            )
        ).await()
    }

    // --- BUSINESS MANAGER ---

    fun observeBusinesses(): Flow<List<BusinessProfile>> {
        val db = rtdb ?: return flowOf(emptyList())
        return callbackFlow {
            val ref = db.getReference("businesses")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    trySend(
                        snapshot.children.mapNotNull { child ->
                            child.safeGetValue<BusinessProfile>()?.let { b ->
                                if (b.businessId.isBlank()) b.copy(businessId = child.key.orEmpty()) else b
                            }
                        }.sortedByDescending { it.createdAt }
                    )
                }
                override fun onCancelled(error: DatabaseError) { trySend(emptyList()) }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    fun observeBusinessProducts(businessId: String): Flow<List<BusinessProduct>> {
        val db = rtdb ?: return flowOf(emptyList())
        return callbackFlow {
            val ref = db.getReference("business_products/$businessId")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    trySend(
                        snapshot.children.mapNotNull { child ->
                            child.safeGetValue<BusinessProduct>()?.let { p ->
                                if (p.productId.isBlank()) p.copy(productId = child.key.orEmpty()) else p
                            }
                        }.sortedByDescending { it.createdAt }
                    )
                }
                override fun onCancelled(error: DatabaseError) { trySend(emptyList()) }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    fun observeBusinessReviews(businessId: String): Flow<List<BusinessReview>> {
        val db = rtdb ?: return flowOf(emptyList())
        return callbackFlow {
            val ref = db.getReference("business_reviews/$businessId")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    trySend(
                        snapshot.children.mapNotNull { child ->
                            child.safeGetValue<BusinessReview>()?.let { r ->
                                if (r.reviewId.isBlank()) r.copy(reviewId = child.key.orEmpty()) else r
                            }
                        }.sortedByDescending { it.createdAt }
                    )
                }
                override fun onCancelled(error: DatabaseError) { trySend(emptyList()) }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    suspend fun createBusiness(profile: BusinessProfile): Result<String> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        val uid = currentUid() ?: error("Sign in required")
        val ref = db.getReference("businesses").push()
        val id = ref.key ?: error("Missing businessId")
        ref.setValue(profile.copy(businessId = id, ownerId = uid, createdAt = System.currentTimeMillis())).await()
        db.getReference("business_admins/$id/$uid").setValue("OWNER").await()
        id
    }

    suspend fun addBusinessProduct(businessId: String, product: BusinessProduct): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        val ref = db.getReference("business_products/$businessId").push()
        ref.setValue(product.copy(productId = ref.key.orEmpty(), businessId = businessId, createdAt = System.currentTimeMillis())).await()
    }

    suspend fun addBusinessReview(businessId: String, authorName: String, rating: Int, comment: String): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        val uid = currentUid() ?: error("Sign in required")
        val ref = db.getReference("business_reviews/$businessId").push()
        ref.setValue(
            BusinessReview(
                reviewId = ref.key.orEmpty(),
                businessId = businessId,
                authorUid = uid,
                authorName = authorName,
                rating = rating.coerceIn(1, 5),
                comment = comment.trim(),
                createdAt = System.currentTimeMillis()
            )
        ).await()
    }

    // --- EVENTS ---

    fun observeEvents(): Flow<List<EventItem>> {
        val db = rtdb ?: return flowOf(emptyList())
        return callbackFlow {
            val ref = db.getReference("events")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    trySend(
                        snapshot.children.mapNotNull { child ->
                            child.safeGetValue<EventItem>()?.let { ev ->
                                if (ev.eventId.isBlank()) ev.copy(eventId = child.key.orEmpty()) else ev
                            }
                        }.sortedByDescending { it.createdAt }
                    )
                }
                override fun onCancelled(error: DatabaseError) { trySend(emptyList()) }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    fun observeEventRsvps(eventId: String): Flow<Map<String, String>> {
        val db = rtdb ?: return flowOf(emptyMap())
        return callbackFlow {
            val ref = db.getReference("event_attendees/$eventId")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    trySend(snapshot.children.associate { (it.key ?: "") to (it.safeGetValue<String>() ?: "") }.filterKeys { it.isNotBlank() })
                }
                override fun onCancelled(error: DatabaseError) { trySend(emptyMap()) }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    suspend fun createEvent(event: EventItem): Result<String> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        val uid = currentUid() ?: error("Sign in required")
        val ref = db.getReference("events").push()
        val id = ref.key ?: error("Missing eventId")
        val now = System.currentTimeMillis()
        ref.setValue(event.copy(eventId = id, organizerUid = uid, goingCount = 1, createdAt = now)).await()
        db.getReference("event_attendees/$id/$uid").setValue("GOING").await()
        id
    }

    suspend fun setEventRsvp(eventId: String, status: String): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        val uid = currentUid() ?: error("Sign in required")
        db.getReference("event_attendees/$eventId/$uid").setValue(status).await()
        val snap = db.getReference("event_attendees/$eventId").get().await()
        var going = 0
        var interested = 0
        snap.children.forEach {
            when (it.safeGetValue<String>()) {
                "GOING" -> going++
                "INTERESTED" -> interested++
            }
        }
        db.getReference("events/$eventId").updateChildren(mapOf("goingCount" to going, "interestedCount" to interested)).await()
    }

    suspend fun inviteToEvent(eventId: String, targetUid: String): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        val uid = currentUid() ?: error("Sign in required")
        db.getReference("event_invitations/$eventId/$targetUid").setValue(mapOf("invitedBy" to uid, "createdAt" to System.currentTimeMillis())).await()
    }

    // --- GROUPS UPGRADE ---

    fun observeGroupMembers(groupId: String): Flow<Map<String, String>> {
        val db = rtdb ?: return flowOf(emptyMap())
        return callbackFlow {
            val ref = db.getReference("group_members/$groupId")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    trySend(snapshot.children.associate { (it.key ?: "") to (it.safeGetValue<String>() ?: "MEMBER") }.filterKeys { it.isNotBlank() })
                }
                override fun onCancelled(error: DatabaseError) { trySend(emptyMap()) }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    fun observeGroupJoinRequests(groupId: String): Flow<List<GroupJoinRequest>> {
        val db = rtdb ?: return flowOf(emptyList())
        return callbackFlow {
            val ref = db.getReference("group_join_requests/$groupId")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    trySend(
                        snapshot.children.mapNotNull { child ->
                            child.safeGetValue<GroupJoinRequest>()?.let { req ->
                                if (req.uid.isBlank()) req.copy(uid = child.key.orEmpty()) else req
                            }
                        }.filter { isValidFirebaseKey(it.uid) }
                    )
                }
                override fun onCancelled(error: DatabaseError) { trySend(emptyList()) }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    suspend fun createFullGroup(group: GroupItem): Result<String> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        val uid = currentUid() ?: error("Sign in required")
        val ref = db.getReference("groups").push()
        val id = ref.key ?: error("Missing groupId")
        ref.setValue(group.copy(groupId = id, ownerId = uid, memberCount = 1, createdAt = System.currentTimeMillis())).await()
        db.getReference("group_members/$id/$uid").setValue("ADMIN").await()
        id
    }

    suspend fun requestOrJoinGroup(group: GroupItem, me: UserProfile): Result<String> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        val uid = currentUid() ?: error("Sign in required")
        if (group.requireApproval || group.privacy == "PRIVATE") {
            db.getReference("group_join_requests/${group.groupId}/$uid").setValue(
                GroupJoinRequest(uid, me.fullName, me.username, me.avatarUrl, System.currentTimeMillis())
            ).await()
            "Join request submitted for admin approval"
        } else {
            db.getReference("group_members/${group.groupId}/$uid").setValue("MEMBER").await()
            val cnt = db.getReference("group_members/${group.groupId}").get().await().childrenCount.toInt()
            db.getReference("groups/${group.groupId}/memberCount").setValue(cnt).await()
            "Joined ${group.name}"
        }
    }

    suspend fun leaveGroup(groupId: String): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        val uid = currentUid() ?: error("Sign in required")
        db.getReference("group_members/$groupId/$uid").removeValue().await()
    }

    suspend fun reviewGroupJoinRequest(groupId: String, targetUid: String, approve: Boolean): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        db.getReference("group_join_requests/$groupId/$targetUid").removeValue().await()
        if (approve) {
            db.getReference("group_members/$groupId/$targetUid").setValue("MEMBER").await()
            val cnt = db.getReference("group_members/$groupId").get().await().childrenCount.toInt()
            db.getReference("groups/$groupId/memberCount").setValue(cnt).await()
        }
    }

    suspend fun setGroupAnnouncementAndPin(groupId: String, announcement: String, pinnedPostId: String? = null): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        val updates = mutableMapOf<String, Any>("announcement" to announcement.trim())
        if (pinnedPostId != null) updates["pinnedPostId"] = pinnedPostId
        db.getReference("groups/$groupId").updateChildren(updates).await()
    }

    suspend fun setGroupMemberRole(groupId: String, targetUid: String, role: String?): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        val ref = db.getReference("group_members/$groupId/$targetUid")
        if (role == null) ref.removeValue().await() else ref.setValue(role).await()
    }

    // --- GROUP CHAT MESSENGER ---

    fun observeGroupChats(uid: String): Flow<List<GroupChatRoom>> {
        val db = rtdb ?: return flowOf(emptyList())
        return callbackFlow {
            val ref = db.getReference("group_chats")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val rooms = snapshot.children.mapNotNull { child ->
                        child.safeGetValue<GroupChatRoom>()?.let { r ->
                            if (r.chatId.isBlank()) r.copy(chatId = child.key.orEmpty()) else r
                        }
                    }
                        .filter { it.chatId.isNotBlank() }
                        .sortedByDescending { it.lastMessageAt.coerceAtLeast(it.createdAt) }
                    trySend(rooms)
                }
                override fun onCancelled(error: DatabaseError) { trySend(emptyList()) }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    fun observeGroupChatMessages(chatId: String): Flow<List<ChatMessage>> {
        val db = rtdb ?: return flowOf(emptyList())
        return callbackFlow {
            val ref = db.getReference("group_chats/$chatId/messages").orderByChild("createdAt")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    trySend(
                        snapshot.children.mapNotNull { child ->
                            child.safeGetValue<ChatMessage>()?.let { m ->
                                if (m.messageId.isBlank()) m.copy(messageId = child.key.orEmpty()) else m
                            }
                        }
                    )
                }
                override fun onCancelled(error: DatabaseError) { trySend(emptyList()) }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    fun observeGroupChatMembers(chatId: String): Flow<Map<String, String>> {
        val db = rtdb ?: return flowOf(emptyMap())
        return callbackFlow {
            val ref = db.getReference("group_chat_members/$chatId")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    trySend(snapshot.children.associate { (it.key ?: "") to (it.safeGetValue<String>() ?: "MEMBER") }.filterKeys { it.isNotBlank() })
                }
                override fun onCancelled(error: DatabaseError) { trySend(emptyMap()) }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    suspend fun createGroupChat(name: String, avatarUrl: String, participantUids: List<String>): Result<String> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        val uid = currentUid() ?: error("Sign in required")
        val ref = db.getReference("group_chats").push()
        val chatId = ref.key ?: error("Missing group chatId")
        val now = System.currentTimeMillis()
        val uniqueMembers = (participantUids + uid).distinct()
        ref.setValue(
            GroupChatRoom(
                chatId = chatId,
                name = name.trim(),
                avatarUrl = avatarUrl,
                creatorUid = uid,
                lastMessage = "Group conversation created",
                lastMessageAt = now,
                memberCount = uniqueMembers.size,
                createdAt = now
            )
        ).await()
        uniqueMembers.forEach { memberUid ->
            db.getReference("group_chat_members/$chatId/$memberUid")
                .setValue(if (memberUid == uid) "ADMIN" else "MEMBER")
                .await()
        }
        chatId
    }

    suspend fun sendGroupChatMessage(chatId: String, msg: ChatMessage): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        val uid = currentUid() ?: error("Sign in required")
        val ref = db.getReference("group_chats/$chatId/messages").push()
        val now = System.currentTimeMillis()
        val payload = msg.copy(
            messageId = ref.key.orEmpty(),
            senderUid = uid,
            deliveredAt = now,
            createdAt = now
        )
        ref.setValue(payload).await()
        val preview = if (msg.text.isNotBlank()) msg.text.take(80) else "[${msg.type}]"
        db.getReference("group_chats/$chatId").updateChildren(
            mapOf("lastMessage" to "${msg.senderName}: $preview", "lastMessageAt" to now)
        ).await()
    }

    suspend fun reactToGroupMessage(chatId: String, messageId: String, emoji: String): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        val uid = currentUid() ?: error("Sign in required")
        db.getReference("group_chats/$chatId/messages/$messageId/reactions/$uid").setValue(emoji).await()
    }

    suspend fun editGroupMessage(chatId: String, messageId: String, newText: String): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        db.getReference("group_chats/$chatId/messages/$messageId").updateChildren(
            mapOf("text" to newText.trim(), "edited" to true)
        ).await()
    }

    suspend fun deleteGroupMessage(chatId: String, messageId: String): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        db.getReference("group_chats/$chatId/messages/$messageId").updateChildren(
            mapOf("text" to "This message was deleted", "deleted" to true, "mediaUrl" to "")
        ).await()
    }

    suspend fun pinGroupMessage(chatId: String, msg: ChatMessage): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        db.getReference("group_chats/$chatId").updateChildren(
            mapOf("pinnedMessageId" to msg.messageId, "pinnedMessageText" to msg.text.ifBlank { "[Media]" })
        ).await()
        db.getReference("group_chats/$chatId/messages/${msg.messageId}/pinned").setValue(true).await()
    }

    suspend fun updateGroupChatMember(chatId: String, targetUid: String, add: Boolean): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        val ref = db.getReference("group_chat_members/$chatId/$targetUid")
        if (add) ref.setValue("MEMBER").await() else ref.removeValue().await()
    }

    // --- FEED PREFERENCES & SOCIAL DISCOVERY ---

    fun observeFeedPreferences(uid: String): Flow<FeedPreferences> {
        val db = rtdb ?: return flowOf(FeedPreferences())
        return callbackFlow {
            val ref = db.getReference("feed_preferences/$uid")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    trySend(snapshot.safeGetValue<FeedPreferences>() ?: FeedPreferences())
                }
                override fun onCancelled(error: DatabaseError) { trySend(FeedPreferences()) }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    suspend fun updateFeedPreferenceFlag(node: String, targetId: String, value: Any?): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        val uid = currentUid() ?: error("Sign in required")
        val ref = db.getReference("feed_preferences/$uid/$node/$targetId")
        if (value == null) ref.removeValue().await() else ref.setValue(value).await()
    }

    fun observeMarketplace(): Flow<List<MarketplaceListing>> {
        val db = rtdb ?: return flowOf(emptyList())
        return callbackFlow {
            val ref = db.getReference("marketplace")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    trySend(
                        snapshot.children.mapNotNull { child ->
                            child.safeGetValue<MarketplaceListing>()?.let { m ->
                                if (m.listingId.isBlank()) m.copy(listingId = child.key.orEmpty()) else m
                            }
                        }.sortedByDescending { it.createdAt }
                    )
                }
                override fun onCancelled(error: DatabaseError) { trySend(emptyList()) }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    suspend fun createMarketplaceListing(item: MarketplaceListing): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        val uid = currentUid() ?: error("Sign in required")
        val ref = db.getReference("marketplace").push()
        ref.setValue(item.copy(listingId = ref.key.orEmpty(), sellerUid = uid, createdAt = System.currentTimeMillis())).await()
    }

    fun observeJobs(): Flow<List<JobPosting>> {
        val db = rtdb ?: return flowOf(emptyList())
        return callbackFlow {
            val ref = db.getReference("jobs")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    trySend(
                        snapshot.children.mapNotNull { child ->
                            child.safeGetValue<JobPosting>()?.let { j ->
                                if (j.jobId.isBlank()) j.copy(jobId = child.key.orEmpty()) else j
                            }
                        }.sortedByDescending { it.createdAt }
                    )
                }
                override fun onCancelled(error: DatabaseError) { trySend(emptyList()) }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    suspend fun createJobPosting(job: JobPosting): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        val uid = currentUid() ?: error("Sign in required")
        val ref = db.getReference("jobs").push()
        ref.setValue(job.copy(jobId = ref.key.orEmpty(), posterUid = uid, createdAt = System.currentTimeMillis())).await()
    }

    fun observeFundraisers(): Flow<List<FundraiserCampaign>> {
        val db = rtdb ?: return flowOf(emptyList())
        return callbackFlow {
            val ref = db.getReference("fundraisers")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    trySend(
                        snapshot.children.mapNotNull { child ->
                            child.safeGetValue<FundraiserCampaign>()?.let { f ->
                                if (f.fundraiserId.isBlank()) f.copy(fundraiserId = child.key.orEmpty()) else f
                            }
                        }.sortedByDescending { it.createdAt }
                    )
                }
                override fun onCancelled(error: DatabaseError) { trySend(emptyList()) }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    suspend fun createFundraiser(item: FundraiserCampaign): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        val uid = currentUid() ?: error("Sign in required")
        val ref = db.getReference("fundraisers").push()
        ref.setValue(item.copy(fundraiserId = ref.key.orEmpty(), organizerUid = uid, createdAt = System.currentTimeMillis())).await()
    }

    suspend fun donateToFundraiser(fundraiserId: String, amountInr: Double, donorName: String): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        val uid = currentUid() ?: error("Sign in required")
        val ref = db.getReference("donations/$fundraiserId").push()
        ref.setValue(
            mapOf(
                "donationId" to ref.key,
                "donorUid" to uid,
                "donorName" to donorName,
                "amountInr" to amountInr,
                "createdAt" to System.currentTimeMillis()
            )
        ).await()
        db.getReference("fundraisers/$fundraiserId").runTransaction(object : Transaction.Handler {
            override fun doTransaction(currentData: MutableData): Transaction.Result {
                val raised = currentData.child("raisedAmountInr").safeGetValue<Double>() ?: 0.0
                val donors = currentData.child("donorsCount").safeGetValue<Int>() ?: 0
                currentData.child("raisedAmountInr").value = raised + amountInr
                currentData.child("donorsCount").value = donors + 1
                return Transaction.success(currentData)
            }
            override fun onComplete(error: DatabaseError?, committed: Boolean, currentData: DataSnapshot?) {}
        })
    }

    fun observeActivityLogs(uid: String): Flow<List<ActivityLogItem>> {
        val db = rtdb ?: return flowOf(emptyList())
        return callbackFlow {
            val ref = db.getReference("activity_logs/$uid").orderByChild("createdAt").limitToLast(50)
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    trySend(
                        snapshot.children.mapNotNull { child ->
                            child.safeGetValue<ActivityLogItem>()?.let { a ->
                                if (a.logId.isBlank()) a.copy(logId = child.key.orEmpty()) else a
                            }
                        }.sortedByDescending { it.createdAt }
                    )
                }
                override fun onCancelled(error: DatabaseError) { trySend(emptyList()) }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    suspend fun logActivity(uid: String, action: String, detail: String) {
        val db = rtdb ?: return
        runCatching {
            val ref = db.getReference("activity_logs/$uid").push()
            ref.setValue(
                ActivityLogItem(
                    logId = ref.key.orEmpty(),
                    action = action,
                    detail = detail,
                    createdAt = System.currentTimeMillis()
                )
            ).await()
        }
    }

    suspend fun recordWatchHistory(uid: String, itemId: String, title: String) {
        val db = rtdb ?: return
        runCatching {
            db.getReference("watch_history/$uid/$itemId").setValue(
                mapOf("itemId" to itemId, "title" to title.take(80), "watchedAt" to System.currentTimeMillis())
            ).await()
        }
    }
}
