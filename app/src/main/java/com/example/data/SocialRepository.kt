package com.example.data

import android.content.Context
import com.example.core.FirebaseProvider
import com.example.core.OperationType
import com.example.core.deduplicateFriendRequests
import com.example.core.deduplicatePosts
import com.example.core.handleFirestoreError
import com.example.core.isValidFirebaseKey
import com.example.core.resolveFriendRequestSenderUid
import com.example.core.safeGetValue
import com.example.model.*
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.*
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout

class SocialRepository(private val context: Context) {

    private val auth: FirebaseAuth? get() = FirebaseProvider.authOrNull(context)
    private val rtdb: FirebaseDatabase? get() = FirebaseProvider.rtdbOrNull(context)
    private val firestore: FirebaseFirestore? get() = FirebaseProvider.firestoreOrNull(context)

    fun currentUid(): String? = auth?.currentUser?.uid

    fun isConfigured(): Boolean = FirebaseProvider.isFirebaseReady(context)

    // --- USER PROFILE & PRESENCE ---

    fun observeUserProfile(uid: String): Flow<UserProfile?> {
        val db = rtdb ?: return flowOf(null)
        if (uid.isBlank()) return flowOf(null)
        return callbackFlow {
            val ref = db.getReference("users/$uid")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    trySend(snapshot.safeGetValue<UserProfile>())
                }
                override fun onCancelled(error: DatabaseError) {
                    trySend(null)
                }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    fun observeAllUsers(): Flow<List<UserProfile>> {
        val db = rtdb ?: return flowOf(emptyList())
        return callbackFlow {
            val ref = db.getReference("users")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val list = snapshot.children.mapNotNull { child ->
                        child.safeGetValue<UserProfile>()?.let { u ->
                            if (u.uid.isBlank()) u.copy(uid = child.key.orEmpty()) else u
                        }
                    }.filter { it.uid.isNotBlank() }
                    trySend(list)
                }
                override fun onCancelled(error: DatabaseError) {
                    trySend(emptyList())
                }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    suspend fun ensureUserProfileInitialized(
        uid: String,
        displayName: String,
        email: String?,
        photoUrl: String?
    ): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase Realtime Database not configured")
        val userRef = db.getReference("users/$uid")
        val snap = userRef.get().await()
        if (!snap.exists()) {
            val baseHandle = (email?.substringBefore("@") ?: displayName)
                .lowercase()
                .replace(Regex("[^a-z0-9_.]"), "")
                .take(18)
                .ifBlank { "user" }
            val username = "${baseHandle}_${uid.take(5).lowercase()}"
            val now = System.currentTimeMillis()
            val profile = UserProfile(
                uid = uid,
                fullName = displayName.ifBlank { "Meet User" },
                username = username,
                avatarUrl = photoUrl.orEmpty(),
                createdAt = now,
                updatedAt = now
            )
            userRef.setValue(profile).await()
            db.getReference("usernames/$username").setValue(uid).await()
            db.getReference("users_private/$uid").setValue(
                mapOf("email" to (email ?: ""), "accountPrivate" to false, "createdAt" to now)
            ).await()
        }
        updatePresence(uid, online = true)
    }

    suspend fun claimAndSaveProfile(profile: UserProfile, previousUsername: String): Result<Unit> = try {
        val db = rtdb ?: error("Firebase not configured")
        val uid = currentUid() ?: error("Must be signed in")
        val cleanHandle = profile.username.trim().lowercase()
        require(cleanHandle.matches(Regex("^[a-z0-9_.]{3,30}$"))) {
            "Username must be 3-30 lowercase letters, numbers, underscores, or dots."
        }
        if (cleanHandle != previousUsername) {
            val existingOwner = db.getReference("usernames/$cleanHandle").get().await().safeGetValue<String>()
            require(existingOwner == null || existingOwner == uid) { "Username @$cleanHandle is already taken." }
            db.getReference("usernames/$cleanHandle").setValue(uid).await()
            if (previousUsername.isNotBlank()) {
                db.getReference("usernames/$previousUsername").removeValue().await()
            }
        }
        val existingSnap = db.getReference("users/$uid").get().await()
        val serverVerified = existingSnap.child("verified").safeGetValue<Boolean>() ?: profile.verified
        val serverBadge = existingSnap.child("badgeType").safeGetValue<String>() ?: profile.badgeType
        val serverStatus = existingSnap.child("status").safeGetValue<String>() ?: profile.status
        val updated = profile.copy(
            uid = uid,
            username = cleanHandle,
            verified = serverVerified,
            badgeType = serverBadge,
            status = serverStatus,
            updatedAt = System.currentTimeMillis()
        )
        db.getReference("users/$uid").setValue(updated).await()
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    suspend fun updatePresence(uid: String, online: Boolean) {
        val db = rtdb ?: return
        if (uid.isBlank()) return
        runCatching {
            db.getReference("user_presence/$uid").setValue(
                mapOf("online" to online, "lastSeen" to System.currentTimeMillis())
            ).await()
        }
    }

    suspend fun deleteAccountData(uid: String): Result<Unit> = try {
        val db = rtdb ?: error("Firebase not configured")
        db.getReference("users/$uid").removeValue().await()
        db.getReference("users_private/$uid").removeValue().await()
        db.getReference("user_presence/$uid").removeValue().await()
        auth?.currentUser?.delete()?.await()
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    // --- FEED POSTS, REACTIONS, COMMENTS, SAVED ---

    fun observePosts(): Flow<List<PostItem>> {
        val db = rtdb ?: return flowOf(emptyList())
        return callbackFlow {
            val query = db.getReference("posts").orderByChild("createdAt").limitToLast(100)
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val items = snapshot.children.mapNotNull { child ->
                        child.safeGetValue<PostItem>()?.let { p ->
                            if (p.postId.isBlank()) p.copy(postId = child.key.orEmpty()) else p
                        }
                    }.sortedByDescending { it.createdAt }
                    trySend(deduplicatePosts(items))
                }
                override fun onCancelled(error: DatabaseError) {
                    close(error.toException())
                }
            }
            query.addValueEventListener(listener)
            awaitClose { query.removeEventListener(listener) }
        }
    }

    suspend fun fetchLatestPostsOnce(limit: Int = 100): Result<List<PostItem>> = try {
        val db = rtdb ?: error("Firebase Realtime Database not configured")
        val snapshot = withTimeout(10_000L) {
            db.getReference("posts").orderByChild("createdAt").limitToLast(limit).get().await()
        }
        val items = snapshot.children.mapNotNull { child ->
            child.safeGetValue<PostItem>()?.let { p ->
                if (p.postId.isBlank()) p.copy(postId = child.key.orEmpty()) else p
            }
        }.sortedByDescending { it.createdAt }
        Result.success(deduplicatePosts(items))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    fun observeAllPostReactions(): Flow<Map<String, Map<String, String>>> {
        val db = rtdb ?: return flowOf(emptyMap())
        return callbackFlow {
            val ref = db.getReference("post_reactions")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val result = HashMap<String, Map<String, String>>(snapshot.childrenCount.toInt())
                    snapshot.children.forEach { postNode ->
                        val pId = postNode.key.orEmpty()
                        if (isValidFirebaseKey(pId)) {
                            val map = postNode.children.associate {
                                (it.key ?: "") to (it.safeGetValue<String>() ?: "")
                            }.filterKeys { it.isNotBlank() }
                            if (map.isNotEmpty()) result[pId] = map
                        }
                    }
                    trySend(result)
                }
                override fun onCancelled(error: DatabaseError) {
                    trySend(emptyMap())
                }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    fun observePostReactions(postId: String): Flow<Map<String, String>> {
        val db = rtdb ?: return flowOf(emptyMap())
        if (!isValidFirebaseKey(postId)) return flowOf(emptyMap())
        return callbackFlow {
            val ref = db.getReference("post_reactions/$postId")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val map = snapshot.children.associate { (it.key ?: "") to (it.safeGetValue<String>() ?: "") }
                        .filterKeys { it.isNotBlank() }
                    trySend(map)
                }
                override fun onCancelled(error: DatabaseError) {
                    trySend(emptyMap())
                }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    suspend fun fetchPostById(postId: String): Result<PostItem?> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        if (!isValidFirebaseKey(postId)) return@runCatching null
        val snap = db.getReference("posts/$postId").get().await()
        if (!snap.exists()) return@runCatching null
        snap.safeGetValue<PostItem>()?.let { p ->
            if (p.postId.isBlank()) p.copy(postId = snap.key.orEmpty()) else p
        }
    }

    fun observeComments(postId: String): Flow<List<CommentItem>> {
        val db = rtdb ?: return flowOf(emptyList())
        if (!isValidFirebaseKey(postId)) return flowOf(emptyList())
        return callbackFlow {
            val ref = db.getReference("comments/$postId").orderByChild("createdAt")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val items = snapshot.children.mapNotNull { child ->
                        child.safeGetValue<CommentItem>()?.let { c ->
                            if (c.commentId.isBlank()) c.copy(commentId = child.key.orEmpty()) else c
                        }
                    }
                    trySend(items)
                }
                override fun onCancelled(error: DatabaseError) {
                    trySend(emptyList())
                }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    suspend fun resolveUsernamesToUids(handles: List<String>): List<String> {
        val db = rtdb ?: return emptyList()
        if (handles.isEmpty()) return emptyList()
        val resolved = mutableListOf<String>()
        for (raw in handles.distinct().take(12)) {
            val clean = raw.trim().lowercase()
            if (clean.isBlank() || !isValidFirebaseKey(clean)) continue
            val uid = runCatching {
                db.getReference("usernames/$clean").get().await().safeGetValue<String>()
            }.getOrNull()
            if (!uid.isNullOrBlank()) resolved.add(uid)
        }
        return resolved
    }

    suspend fun createPost(post: PostItem, backendApi: MeetBackendService? = null): Result<String> = try {
        val db = rtdb ?: error("Firebase not configured")
        val uid = currentUid() ?: error("Sign in required")
        val ref = if (post.clientRequestId.isNotBlank()) {
            db.getReference("posts/${post.clientRequestId}")
        } else {
            db.getReference("posts").push()
        }
        val id = ref.key ?: error("Failed to allocate postId")
        val now = System.currentTimeMillis()
        val payload = post.copy(postId = id, authorId = uid, createdAt = now, updatedAt = now)
        ref.setValue(payload).await()

        val authorLabel = post.authorName.ifBlank { "Someone" }
        val notified = mutableSetOf<String>()
        payload.mentionedUids.forEach { targetUid ->
            if (targetUid.isNotBlank() && targetUid != uid && notified.add(targetUid)) {
                writeNotification(
                    targetUid = targetUid,
                    notificationId = "mention_${id}_$targetUid",
                    actorUid = uid,
                    type = "MENTION",
                    title = "You were mentioned",
                    body = "$authorLabel mentioned you in a post.",
                    deepLink = "https://meetsocial.app/post/$id",
                    backendApi = backendApi
                )
            }
        }
        payload.taggedUids.forEach { targetUid ->
            if (targetUid.isNotBlank() && targetUid != uid && notified.add(targetUid)) {
                writeNotification(
                    targetUid = targetUid,
                    notificationId = "tag_${id}_$targetUid",
                    actorUid = uid,
                    type = "TAG",
                    title = "You were tagged",
                    body = "$authorLabel tagged you in a post.",
                    deepLink = "https://meetsocial.app/post/$id",
                    backendApi = backendApi
                )
            }
        }
        Result.success(id)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    suspend fun deletePost(postId: String): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        db.getReference("posts/$postId").removeValue().await()
    }

    suspend fun toggleReaction(
        postId: String,
        reaction: ReactionType,
        actor: UserProfile? = null,
        backendApi: MeetBackendService? = null
    ): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        val uid = currentUid() ?: error("Sign in required")
        val ref = db.getReference("post_reactions/$postId/$uid")
        val current = ref.get().await().safeGetValue<String>()
        if (current == reaction.name) {
            ref.removeValue().await()
        } else {
            ref.setValue(reaction.name).await()
            val authorUid = runCatching {
                db.getReference("posts/$postId/authorId").get().await().safeGetValue<String>()
            }.getOrNull().orEmpty()
            if (authorUid.isNotBlank() && authorUid != uid) {
                val actorName = actor?.fullName?.ifBlank { "Someone" } ?: "Someone"
                writeNotification(
                    targetUid = authorUid,
                    notificationId = "like_${postId}_$uid",
                    actorUid = uid,
                    type = "LIKE",
                    title = "New Reaction",
                    body = "$actorName reacted ${reaction.emoji} to your post.",
                    deepLink = "https://meetsocial.app/post/$postId",
                    backendApi = backendApi
                )
            }
        }
    }

    suspend fun addComment(
        postId: String,
        text: String,
        author: UserProfile,
        parentId: String = "",
        backendApi: MeetBackendService? = null
    ): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        val uid = currentUid() ?: error("Sign in required")
        val ref = db.getReference("comments/$postId").push()
        val commentId = ref.key ?: error("Missing comment key")
        val trimmed = text.trim()
        ref.setValue(
            CommentItem(
                commentId = commentId,
                postId = postId,
                authorId = uid,
                authorName = author.fullName,
                authorAvatarUrl = author.avatarUrl,
                authorVerified = author.verified,
                authorBadgeType = author.badgeType,
                text = trimmed,
                parentCommentId = parentId,
                createdAt = System.currentTimeMillis()
            )
        ).await()
        db.getReference("posts/$postId/commentsCount").runTransaction(object : Transaction.Handler {
            override fun doTransaction(currentData: MutableData): Transaction.Result {
                val cur = currentData.safeGetValue<Int>() ?: 0
                currentData.value = cur + 1
                return Transaction.success(currentData)
            }
            override fun onComplete(error: DatabaseError?, committed: Boolean, currentData: DataSnapshot?) {}
        })

        val authorName = author.fullName.ifBlank { "Someone" }
        val postAuthorUid = runCatching {
            db.getReference("posts/$postId/authorId").get().await().safeGetValue<String>()
        }.getOrNull().orEmpty()
        if (postAuthorUid.isNotBlank() && postAuthorUid != uid) {
            writeNotification(
                targetUid = postAuthorUid,
                notificationId = "cmt_${postId}_$commentId",
                actorUid = uid,
                type = "COMMENT",
                title = "New Comment",
                body = "$authorName commented: ${trimmed.take(80)}",
                deepLink = "https://meetsocial.app/post/$postId",
                backendApi = backendApi
            )
        }
        val handles = Regex("@([A-Za-z0-9_.]{1,30})").findAll(trimmed).map { it.groupValues[1].lowercase() }.toList()
        if (handles.isNotEmpty()) {
            val mentionUids = resolveUsernamesToUids(handles)
            mentionUids.forEach { targetUid ->
                if (targetUid != uid && targetUid != postAuthorUid) {
                    writeNotification(
                        targetUid = targetUid,
                        notificationId = "cmt_mention_${commentId}_$targetUid",
                        actorUid = uid,
                        type = "MENTION",
                        title = "Mentioned in a comment",
                        body = "$authorName mentioned you in a comment.",
                        deepLink = "https://meetsocial.app/post/$postId",
                        backendApi = backendApi
                    )
                }
            }
        }
    }

    suspend fun toggleSavePost(post: PostItem, save: Boolean): Result<Unit> = try {
        val db = rtdb ?: error("Firebase not configured")
        val uid = currentUid() ?: error("Sign in required")
        val rtdbRef = db.getReference("saved_posts/$uid/${post.postId}")
        if (save) {
            rtdbRef.setValue(true).await()
            firestore?.let { fs ->
                val path = "users/$uid/saved_posts/${post.postId}"
                try {
                    fs.document(path).set(
                        mapOf(
                            "userId" to uid,
                            "postId" to post.postId,
                            "title" to post.text.take(200),
                            "mediaUrl" to post.mediaUrls.firstOrNull().orEmpty(),
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                } catch (e: Exception) {
                    handleFirestoreError(e, OperationType.WRITE, path)
                }
            }
        } else {
            rtdbRef.removeValue().await()
            firestore?.document("users/$uid/saved_posts/${post.postId}")?.delete()?.await()
        }
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    suspend fun votePoll(postId: String, optionLabel: String): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        db.getReference("posts/$postId/pollVotes/$optionLabel").runTransaction(object : Transaction.Handler {
            override fun doTransaction(currentData: MutableData): Transaction.Result {
                val cur = currentData.safeGetValue<Int>() ?: 0
                currentData.value = cur + 1
                return Transaction.success(currentData)
            }
            override fun onComplete(error: DatabaseError?, committed: Boolean, currentData: DataSnapshot?) {}
        })
    }

    suspend fun submitReport(targetType: String, targetId: String, reason: String): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        val uid = currentUid() ?: error("Sign in required")
        val ref = db.getReference("reports").push()
        ref.setValue(
            mapOf(
                "reportId" to ref.key,
                "reporterUid" to uid,
                "targetType" to targetType,
                "targetId" to targetId,
                "reason" to reason.trim(),
                "createdAt" to System.currentTimeMillis()
            )
        ).await()
    }

    // --- STORIES (24-HOUR) ---

    fun observeActiveStories(): Flow<List<StoryItem>> {
        val db = rtdb ?: return flowOf(emptyList())
        return callbackFlow {
            val ref = db.getReference("stories")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val now = System.currentTimeMillis()
                    val stories = mutableListOf<StoryItem>()
                    snapshot.children.forEach { userNode ->
                        userNode.children.forEach { storyNode ->
                            val s = storyNode.safeGetValue<StoryItem>()?.let { raw ->
                                if (raw.storyId.isBlank()) raw.copy(storyId = storyNode.key.orEmpty()) else raw
                            }
                            if (s != null && !s.archived && (s.expiresAt == 0L || s.expiresAt > now)) {
                                stories.add(s)
                            }
                        }
                    }
                    trySend(stories.sortedByDescending { it.createdAt })
                }
                override fun onCancelled(error: DatabaseError) {
                    trySend(emptyList())
                }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    suspend fun createStory(story: StoryItem): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        val uid = currentUid() ?: error("Sign in required")
        val ref = db.getReference("stories/$uid").push()
        val now = System.currentTimeMillis()
        val twentyFourHours = 24L * 60L * 60L * 1000L
        ref.setValue(
            story.copy(
                storyId = ref.key.orEmpty(),
                authorId = uid,
                createdAt = now,
                expiresAt = now + twentyFourHours
            )
        ).await()
    }

    suspend fun markStoryViewed(storyId: String) {
        val db = rtdb ?: return
        val uid = currentUid() ?: return
        if (!isValidFirebaseKey(storyId)) return
        runCatching {
            db.getReference("story_views/$storyId/$uid").setValue(System.currentTimeMillis()).await()
        }
    }

    // --- REELS ---

    fun observeReels(): Flow<List<ReelItem>> {
        val db = rtdb ?: return flowOf(emptyList())
        return callbackFlow {
            val ref = db.getReference("reels").orderByChild("createdAt")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val items = snapshot.children.mapNotNull { child ->
                        child.safeGetValue<ReelItem>()?.let { r ->
                            if (r.reelId.isBlank()) r.copy(reelId = child.key.orEmpty()) else r
                        }
                    }.filter { it.reelId.isNotBlank() }
                        .distinctBy { it.reelId }
                        .sortedByDescending { it.createdAt }
                    trySend(items)
                }
                override fun onCancelled(error: DatabaseError) {
                    trySend(emptyList())
                }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    fun observeAllReelLikes(): Flow<Map<String, Set<String>>> {
        val db = rtdb ?: return flowOf(emptyMap())
        return callbackFlow {
            val ref = db.getReference("reel_likes")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val map = HashMap<String, Set<String>>(snapshot.childrenCount.toInt())
                    snapshot.children.forEach { reelNode ->
                        val rId = reelNode.key.orEmpty()
                        if (isValidFirebaseKey(rId)) {
                            val uids = reelNode.children.mapNotNull { it.key?.takeIf(::isValidFirebaseKey) }.toSet()
                            map[rId] = uids
                        }
                    }
                    trySend(map)
                }
                override fun onCancelled(error: DatabaseError) {
                    trySend(emptyMap())
                }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    suspend fun toggleReelLike(
        reelId: String,
        actorName: String = "Someone"
    ): Result<Boolean> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        val uid = currentUid() ?: error("Sign in required")
        require(isValidFirebaseKey(reelId)) { "Invalid reel ID." }
        val likeRef = db.getReference("reel_likes/$reelId/$uid")
        val currentlyLiked = likeRef.get().await().exists()
        val nextLiked = !currentlyLiked
        if (nextLiked) {
            likeRef.setValue(System.currentTimeMillis()).await()
            val authorUid = runCatching {
                db.getReference("reels/$reelId/authorId").get().await().safeGetValue<String>()
            }.getOrNull().orEmpty()
            if (authorUid.isNotBlank() && authorUid != uid) {
                writeNotification(
                    targetUid = authorUid,
                    notificationId = "reel_like_${reelId}_$uid",
                    actorUid = uid,
                    type = "LIKE",
                    title = "Reel Liked",
                    body = "${actorName.ifBlank { "Someone" }} liked your Reel.",
                    deepLink = com.example.core.RuntimeConfigStore.buildReelShareUrl(reelId)
                )
            }
        } else {
            likeRef.removeValue().await()
        }
        nextLiked
    }

    suspend fun fetchReelById(reelId: String): Result<ReelItem?> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        if (!isValidFirebaseKey(reelId)) return@runCatching null
        val snap = db.getReference("reels/$reelId").get().await()
        if (!snap.exists()) return@runCatching null
        snap.safeGetValue<ReelItem>()?.let { r ->
            if (r.reelId.isBlank()) r.copy(reelId = snap.key.orEmpty()) else r
        }
    }

    suspend fun publishReel(reel: ReelItem): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        val uid = currentUid() ?: error("Sign in required")
        val ref = db.getReference("reels").push()
        ref.setValue(
            reel.copy(
                reelId = ref.key.orEmpty(),
                authorId = uid,
                createdAt = System.currentTimeMillis()
            )
        ).await()
    }

    suspend fun trackValidatedReelView(
        reelId: String,
        watchedMs: Long,
        backendApi: MeetBackendService?
    ): Result<ReelViewResponse> = runCatching {
        if (backendApi == null || reelId.isBlank() || watchedMs < 500L) {
            return@runCatching ReelViewResponse(counted = false, reason = "UNAVAILABLE")
        }
        backendApi.trackValidatedReelView(reelId, ReelViewRequest(watchedMs = watchedMs))
    }

    // --- MESSENGER (REALTIME DATABASE) ---

    fun observeMessages(chatId: String): Flow<List<ChatMessage>> {
        val db = rtdb ?: return flowOf(emptyList())
        if (!isValidFirebaseKey(chatId)) return flowOf(emptyList())
        return callbackFlow {
            val ref = db.getReference("chats/$chatId/messages").orderByChild("createdAt")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val msgs = snapshot.children.mapNotNull { child ->
                        child.safeGetValue<ChatMessage>()?.let { m ->
                            if (m.messageId.isBlank()) m.copy(messageId = child.key.orEmpty()) else m
                        }
                    }
                    trySend(msgs)
                }
                override fun onCancelled(error: DatabaseError) {
                    trySend(emptyList())
                }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    suspend fun ensureDirectChat(peerUid: String): Result<String> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        val uid = currentUid() ?: error("Sign in required")
        require(isValidFirebaseKey(peerUid) && peerUid != uid) { "Invalid chat recipient." }
        val chatId = if (uid < peerUid) "${uid}_$peerUid" else "${peerUid}_$uid"
        db.getReference("chat_members/$chatId/$uid").setValue(true).await()
        db.getReference("chat_members/$chatId/$peerUid").setValue(true).await()
        chatId
    }

    suspend fun sendMessage(
        chatId: String,
        message: ChatMessage,
        peerUid: String = "",
        backendApi: MeetBackendService? = null
    ): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        val uid = currentUid() ?: error("Sign in required")
        val ref = db.getReference("chats/$chatId/messages").push()
        val msgId = ref.key.orEmpty()
        val now = System.currentTimeMillis()
        ref.setValue(
            message.copy(
                messageId = msgId,
                senderUid = uid,
                deliveredAt = now,
                createdAt = now
            )
        ).await()
        if (peerUid.isNotBlank() && peerUid != uid) {
            val sender = message.senderName.ifBlank { "Meet User" }
            val preview = if (message.mediaUrl.isNotBlank() && message.text.isBlank()) "Sent a photo" else message.text.take(80)
            writeNotification(
                targetUid = peerUid,
                notificationId = "msg_${chatId}_$msgId",
                actorUid = uid,
                type = "MESSAGE",
                title = "New message from $sender",
                body = preview,
                deepLink = "https://meetsocial.app/chat/$chatId?peerUid=$uid",
                backendApi = backendApi
            )
        }
    }

    suspend fun setTyping(chatId: String, typing: Boolean) {
        val db = rtdb ?: return
        val uid = currentUid() ?: return
        runCatching {
            db.getReference("chats/$chatId/typing/$uid").setValue(typing).await()
        }
    }

    // --- FRIENDS, FOLLOWERS, GROUPS, PAGES, NOTIFICATIONS, VERIFICATION & ADMIN ---

    fun observeFriendRequests(uid: String): Flow<List<FriendRequestItem>> {
        val db = rtdb ?: return flowOf(emptyList())
        if (!isValidFirebaseKey(uid)) return flowOf(emptyList())
        return callbackFlow {
            val ref = db.getReference("friend_requests/$uid")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val items = snapshot.children.mapNotNull { child ->
                        child.safeGetValue<FriendRequestItem>()?.let { raw ->
                            val key = child.key.orEmpty()
                            val sender = resolveFriendRequestSenderUid(raw, key)
                            raw.copy(
                                requestId = raw.requestId.ifBlank { key.ifBlank { sender } },
                                fromUid = sender
                            )
                        }
                    }
                    trySend(deduplicateFriendRequests(items))
                }
                override fun onCancelled(error: DatabaseError) {
                    trySend(emptyList())
                }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    fun observeSentFriendRequestUids(uid: String): Flow<Set<String>> {
        val db = rtdb ?: return flowOf(emptySet())
        if (!isValidFirebaseKey(uid)) return flowOf(emptySet())
        return callbackFlow {
            val ref = db.getReference("sent_friend_requests/$uid")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    trySend(snapshot.children.mapNotNull { it.key?.takeIf(::isValidFirebaseKey) }.toSet())
                }
                override fun onCancelled(error: DatabaseError) {
                    trySend(emptySet())
                }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    fun observeFriendIds(uid: String): Flow<Set<String>> {
        val db = rtdb ?: return flowOf(emptySet())
        if (!isValidFirebaseKey(uid)) return flowOf(emptySet())
        return callbackFlow {
            val ref = db.getReference("friends/$uid")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    trySend(snapshot.children.mapNotNull { it.key?.takeIf(::isValidFirebaseKey) }.toSet())
                }
                override fun onCancelled(error: DatabaseError) {
                    trySend(emptySet())
                }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    fun observeFollowingIds(uid: String): Flow<Set<String>> {
        val db = rtdb ?: return flowOf(emptySet())
        if (!isValidFirebaseKey(uid)) return flowOf(emptySet())
        return callbackFlow {
            val ref = db.getReference("following/$uid")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    trySend(snapshot.children.mapNotNull { it.key?.takeIf(::isValidFirebaseKey) }.toSet())
                }
                override fun onCancelled(error: DatabaseError) {
                    trySend(emptySet())
                }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    fun observeFollowersIds(uid: String): Flow<Set<String>> {
        val db = rtdb ?: return flowOf(emptySet())
        if (!isValidFirebaseKey(uid)) return flowOf(emptySet())
        return callbackFlow {
            val ref = db.getReference("followers/$uid")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    trySend(snapshot.children.mapNotNull { it.key?.takeIf(::isValidFirebaseKey) }.toSet())
                }
                override fun onCancelled(error: DatabaseError) {
                    trySend(emptySet())
                }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    private suspend fun writeNotification(
        targetUid: String,
        notificationId: String,
        actorUid: String,
        type: String,
        title: String,
        body: String,
        deepLink: String,
        backendApi: MeetBackendService? = null
    ) {
        val db = rtdb ?: return
        if (targetUid.isBlank() || targetUid == actorUid) return
        val notif = NotificationItem(
            notificationId = notificationId,
            actorUid = actorUid,
            type = type,
            title = title,
            body = body,
            deepLink = deepLink,
            read = false,
            createdAt = System.currentTimeMillis()
        )
        runCatching {
            db.getReference("notifications/$targetUid/$notificationId").setValue(notif).await()
        }
        if (backendApi != null) {
            runCatching {
                backendApi.dispatchNotification(
                    NotificationDispatchRequest(
                        targetUid = targetUid,
                        title = title,
                        body = body,
                        deepLink = deepLink,
                        type = type,
                        notificationId = notificationId
                    )
                )
            }
        }
    }

    suspend fun sendFriendRequest(
        targetUid: String,
        me: UserProfile,
        backendApi: MeetBackendService? = null
    ): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        val myUid = currentUid() ?: error("Sign in required")
        require(isValidFirebaseKey(targetUid) && targetUid != myUid) {
            "Cannot send friend request to yourself."
        }
        val alreadyFriends = db.getReference("friends/$myUid/$targetUid").get().await().exists()
        require(!alreadyFriends) { "You are already friends with this user." }

        val now = System.currentTimeMillis()
        val reqItem = FriendRequestItem(
            requestId = myUid,
            fromUid = myUid,
            fromName = me.fullName.ifBlank { "Meet User" },
            fromUsername = me.username,
            fromAvatarUrl = me.avatarUrl,
            createdAt = now
        )
        val updates = mapOf<String, Any?>(
            "friend_requests/$targetUid/$myUid" to reqItem,
            "sent_friend_requests/$myUid/$targetUid" to now
        )
        db.reference.updateChildren(updates).await()

        writeNotification(
            targetUid = targetUid,
            notificationId = "fr_${myUid}_$targetUid",
            actorUid = myUid,
            type = "FRIEND_REQUEST",
            title = "New Friend Request",
            body = "${reqItem.fromName} sent you a friend request.",
            deepLink = "https://meetsocial.app/friends",
            backendApi = backendApi
        )
    }

    suspend fun cancelFriendRequest(targetUid: String): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        val myUid = currentUid() ?: error("Sign in required")
        require(isValidFirebaseKey(targetUid) && targetUid != myUid) { "Invalid friend request target." }
        val updates = mapOf<String, Any?>(
            "friend_requests/$targetUid/$myUid" to null,
            "sent_friend_requests/$myUid/$targetUid" to null
        )
        db.reference.updateChildren(updates).await()
    }

    suspend fun acceptFriendRequest(
        request: FriendRequestItem,
        me: UserProfile,
        backendApi: MeetBackendService? = null
    ): Result<String> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        val uid = currentUid() ?: error("Sign in required")
        require(isValidFirebaseKey(uid)) { "Invalid user session." }

        val fromUid = resolveFriendRequestSenderUid(request)
        require(isValidFirebaseKey(fromUid) && fromUid != uid) {
            "Invalid friend request sender."
        }
        val cleanRequestId = request.requestId.trim()
        val displaySender = request.fromName.ifBlank { "this user" }

        val alreadyFriends = db.getReference("friends/$uid/$fromUid").get().await().exists()
        val requestBySenderExists = db.getReference("friend_requests/$uid/$fromUid").get().await().exists()
        val requestByIdExists = cleanRequestId.isNotBlank() &&
            cleanRequestId != fromUid &&
            isValidFirebaseKey(cleanRequestId) &&
            db.getReference("friend_requests/$uid/$cleanRequestId").get().await().exists()

        if (alreadyFriends) {
            val cleanup = mutableMapOf<String, Any?>(
                "friend_requests/$uid/$fromUid" to null,
                "sent_friend_requests/$fromUid/$uid" to null
            )
            if (cleanRequestId.isNotBlank() && isValidFirebaseKey(cleanRequestId)) {
                cleanup["friend_requests/$uid/$cleanRequestId"] = null
            }
            runCatching { db.reference.updateChildren(cleanup).await() }
            val friendsCount = runCatching {
                db.getReference("friends/$uid").get().await().childrenCount.toInt()
            }.getOrNull()
            if (friendsCount != null) {
                runCatching { db.getReference("users/$uid/friendsCount").setValue(friendsCount).await() }
            }
            return@runCatching "You are already friends with $displaySender"
        }

        if (!requestBySenderExists && !requestByIdExists) {
            error("This friend request is no longer active.")
        }

        val now = System.currentTimeMillis()
        val atomicUpdates = mutableMapOf<String, Any?>(
            "friends/$uid/$fromUid" to now,
            "friends/$fromUid/$uid" to now,
            "friend_requests/$uid/$fromUid" to null,
            "sent_friend_requests/$fromUid/$uid" to null
        )
        if (cleanRequestId.isNotBlank() && isValidFirebaseKey(cleanRequestId) && cleanRequestId != fromUid) {
            atomicUpdates["friend_requests/$uid/$cleanRequestId"] = null
        }

        db.reference.updateChildren(atomicUpdates).await()

        val friendsCount = runCatching {
            db.getReference("friends/$uid").get().await().childrenCount.toInt()
        }.getOrNull()
        if (friendsCount != null) {
            runCatching { db.getReference("users/$uid/friendsCount").setValue(friendsCount).await() }
        }

        writeNotification(
            targetUid = fromUid,
            notificationId = "fa_${uid}_$fromUid",
            actorUid = uid,
            type = "FRIEND_ACCEPTED",
            title = "Friend Request Accepted",
            body = "${me.fullName.ifBlank { "Someone" }} accepted your friend request.",
            deepLink = "https://meetsocial.app/profile/$uid",
            backendApi = backendApi
        )
        "You are now friends with $displaySender"
    }

    suspend fun rejectFriendRequest(request: FriendRequestItem): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        val uid = currentUid() ?: error("Sign in required")
        val fromUid = resolveFriendRequestSenderUid(request)
        val cleanRequestId = request.requestId.trim()
        val updates = mutableMapOf<String, Any?>()
        if (cleanRequestId.isNotBlank() && isValidFirebaseKey(cleanRequestId)) {
            updates["friend_requests/$uid/$cleanRequestId"] = null
        }
        if (isValidFirebaseKey(fromUid) && fromUid != uid) {
            updates["friend_requests/$uid/$fromUid"] = null
            updates["sent_friend_requests/$fromUid/$uid"] = null
        }
        if (updates.isNotEmpty()) {
            db.reference.updateChildren(updates).await()
        }
    }

    suspend fun removeFriend(friendUid: String): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        val uid = currentUid() ?: error("Sign in required")
        require(isValidFirebaseKey(friendUid) && friendUid != uid) { "Invalid friend identifier." }
        val updates = mapOf<String, Any?>(
            "friends/$uid/$friendUid" to null,
            "friends/$friendUid/$uid" to null
        )
        db.reference.updateChildren(updates).await()
        val friendsCount = runCatching { db.getReference("friends/$uid").get().await().childrenCount.toInt() }.getOrNull()
        if (friendsCount != null) {
            runCatching { db.getReference("users/$uid/friendsCount").setValue(friendsCount).await() }
        }
    }

    suspend fun followUser(
        targetUid: String,
        follow: Boolean,
        me: UserProfile,
        backendApi: MeetBackendService? = null
    ): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        val uid = currentUid() ?: error("Sign in required")
        require(targetUid.isNotBlank() && targetUid != uid) { "Cannot follow your own account." }
        if (follow) {
            val now = System.currentTimeMillis()
            db.getReference("followers/$targetUid/$uid").setValue(now).await()
            db.getReference("following/$uid/$targetUid").setValue(now).await()
            writeNotification(
                targetUid = targetUid,
                notificationId = "follow_${uid}_$targetUid",
                actorUid = uid,
                type = "FOLLOW",
                title = "New Follower",
                body = "${me.fullName.ifBlank { "Someone" }} started following you.",
                deepLink = "https://meetsocial.app/profile/$uid",
                backendApi = backendApi
            )
        } else {
            db.getReference("followers/$targetUid/$uid").removeValue().await()
            db.getReference("following/$uid/$targetUid").removeValue().await()
        }
        val followingCount = db.getReference("following/$uid").get().await().childrenCount.toInt()
        runCatching { db.getReference("users/$uid/followingCount").setValue(followingCount).await() }
    }

    fun observeGroups(): Flow<List<GroupItem>> {
        val db = rtdb ?: return flowOf(emptyList())
        return callbackFlow {
            val ref = db.getReference("groups")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    trySend(
                        snapshot.children.mapNotNull { child ->
                            child.safeGetValue<GroupItem>()?.let { g ->
                                if (g.groupId.isBlank()) g.copy(groupId = child.key.orEmpty()) else g
                            }
                        }.filter { it.groupId.isNotBlank() }
                    )
                }
                override fun onCancelled(error: DatabaseError) {
                    trySend(emptyList())
                }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    suspend fun createGroup(name: String, description: String, privacy: String, rules: String): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        val uid = currentUid() ?: error("Sign in required")
        val ref = db.getReference("groups").push()
        val id = ref.key.orEmpty()
        ref.setValue(
            GroupItem(
                groupId = id,
                name = name.trim(),
                description = description.trim(),
                ownerId = uid,
                privacy = privacy,
                rules = rules.trim(),
                createdAt = System.currentTimeMillis()
            )
        ).await()
        db.getReference("group_members/$id/$uid").setValue("ADMIN").await()
    }

    suspend fun joinGroup(groupId: String): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        val uid = currentUid() ?: error("Sign in required")
        db.getReference("group_members/$groupId/$uid").setValue("MEMBER").await()
    }

    fun observePages(): Flow<List<PageItem>> {
        val db = rtdb ?: return flowOf(emptyList())
        return callbackFlow {
            val ref = db.getReference("pages")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    trySend(
                        snapshot.children.mapNotNull { child ->
                            child.safeGetValue<PageItem>()?.let { p ->
                                if (p.pageId.isBlank()) p.copy(pageId = child.key.orEmpty()) else p
                            }
                        }.filter { it.pageId.isNotBlank() }
                    )
                }
                override fun onCancelled(error: DatabaseError) {
                    trySend(emptyList())
                }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    suspend fun createPage(name: String, category: String, bio: String, website: String): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        val uid = currentUid() ?: error("Sign in required")
        val ref = db.getReference("pages").push()
        ref.setValue(
            PageItem(
                pageId = ref.key.orEmpty(),
                name = name.trim(),
                category = category.trim(),
                bio = bio.trim(),
                ownerId = uid,
                websiteUrl = website.trim(),
                createdAt = System.currentTimeMillis()
            )
        ).await()
    }

    fun observeNotifications(uid: String): Flow<List<NotificationItem>> {
        val db = rtdb ?: return flowOf(emptyList())
        if (!isValidFirebaseKey(uid)) return flowOf(emptyList())
        return callbackFlow {
            val ref = db.getReference("notifications/$uid").orderByChild("createdAt")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val items = snapshot.children.mapNotNull { child ->
                        child.safeGetValue<NotificationItem>()?.let {
                            if (it.notificationId.isBlank()) it.copy(notificationId = child.key.orEmpty()) else it
                        }
                    }.filter { it.notificationId.isNotBlank() }.sortedByDescending { it.createdAt }
                    trySend(items)
                }
                override fun onCancelled(error: DatabaseError) {
                    trySend(emptyList())
                }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    suspend fun markNotificationRead(uid: String, notificationId: String) {
        val db = rtdb ?: return
        if (notificationId.isBlank()) return
        runCatching {
            db.getReference("notifications/$uid/$notificationId/read").setValue(true).await()
        }
    }

    suspend fun markAllNotificationsRead(uid: String, notificationIds: List<String>) {
        val db = rtdb ?: return
        if (notificationIds.isEmpty()) return
        runCatching {
            val updates = notificationIds.filter { it.isNotBlank() }.associate { "$it/read" to true }
            if (updates.isNotEmpty()) {
                db.getReference("notifications/$uid").updateChildren(updates).await()
            }
        }
    }

    // --- VERIFIED BADGE & ADMIN CONSOLE ---

    fun observeIsAdmin(uid: String): Flow<Boolean> {
        val db = rtdb ?: return flowOf(false)
        if (uid.isBlank()) return flowOf(false)
        val emailAdmin = auth?.currentUser?.email.equals("slstrmstechnologies@gmail.com", ignoreCase = true)
        return callbackFlow {
            val ref = db.getReference("admins/$uid")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    trySend(snapshot.exists() || emailAdmin)
                }
                override fun onCancelled(error: DatabaseError) {
                    trySend(emailAdmin)
                }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    fun observeMyVerificationRequest(uid: String): Flow<VerificationRequest?> {
        val db = rtdb ?: return flowOf(null)
        if (uid.isBlank()) return flowOf(null)
        return callbackFlow {
            val ref = db.getReference("verification_requests/$uid")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    trySend(snapshot.safeGetValue<VerificationRequest>())
                }
                override fun onCancelled(error: DatabaseError) {
                    trySend(null)
                }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    fun observeAllVerificationRequests(): Flow<List<VerificationRequest>> {
        val db = rtdb ?: return flowOf(emptyList())
        return callbackFlow {
            val ref = db.getReference("verification_requests")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val list = snapshot.children.mapNotNull { child ->
                        child.safeGetValue<VerificationRequest>()?.let { vr ->
                            if (vr.uid.isBlank()) vr.copy(uid = child.key.orEmpty()) else vr
                        }
                    }
                        .filter { it.uid.isNotBlank() }
                        .sortedWith(compareBy<VerificationRequest> { it.status != "PENDING" }.thenByDescending { it.createdAt })
                    trySend(list)
                }
                override fun onCancelled(error: DatabaseError) {
                    trySend(emptyList())
                }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    fun observeReports(): Flow<List<Map<String, String>>> {
        val db = rtdb ?: return flowOf(emptyList())
        return callbackFlow {
            val ref = db.getReference("reports")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val items = snapshot.children.mapNotNull { child ->
                        val key = child.key ?: return@mapNotNull null
                        mapOf(
                            "reportId" to key,
                            "targetType" to (child.child("targetType").safeGetValue<String>() ?: ""),
                            "targetId" to (child.child("targetId").safeGetValue<String>() ?: ""),
                            "reason" to (child.child("reason").safeGetValue<String>() ?: ""),
                            "reporterUid" to (child.child("reporterUid").safeGetValue<String>() ?: "")
                        )
                    }
                    trySend(items)
                }
                override fun onCancelled(error: DatabaseError) {
                    trySend(emptyList())
                }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    suspend fun submitVerificationRequest(
        me: UserProfile,
        category: String,
        reason: String,
        referenceUrl: String
    ): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        val uid = currentUid() ?: error("Sign in required")
        val req = VerificationRequest(
            requestId = uid,
            uid = uid,
            fullName = me.fullName.ifBlank { "Meet User" },
            username = me.username,
            avatarUrl = me.avatarUrl,
            category = category.trim().ifBlank { "Creator" },
            reason = reason.trim(),
            referenceUrl = referenceUrl.trim(),
            status = "PENDING",
            createdAt = System.currentTimeMillis()
        )
        db.getReference("verification_requests/$uid").setValue(req).await()
    }

    suspend fun adminReviewVerificationRequest(
        targetUid: String,
        approved: Boolean,
        reviewNote: String,
        backendApi: MeetBackendService? = null
    ): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        val adminUid = currentUid() ?: error("Sign in required")
        val now = System.currentTimeMillis()
        val newStatus = if (approved) "APPROVED" else "REJECTED"

        db.getReference("users/$targetUid/verified").setValue(approved).await()
        db.getReference("verification_requests/$targetUid").updateChildren(
            mapOf(
                "status" to newStatus,
                "reviewNote" to reviewNote.trim(),
                "reviewedBy" to adminUid,
                "reviewedAt" to now
            )
        ).await()

        writeNotification(
            targetUid = targetUid,
            notificationId = "verify_${targetUid}_$newStatus",
            actorUid = adminUid,
            type = "VERIFICATION_UPDATE",
            title = if (approved) "Verified Badge Approved" else "Verification Request Update",
            body = if (approved) {
                "Congratulations! Your blue verified badge is now active on Meet Social Media."
            } else {
                "Verification request status: $newStatus. ${reviewNote.trim()}"
            },
            deepLink = "https://meetsocial.app/profile/$targetUid",
            backendApi = backendApi
        )
    }

    suspend fun adminSetUserVerified(
        targetUid: String,
        verified: Boolean,
        backendApi: MeetBackendService? = null
    ): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        val adminUid = currentUid() ?: error("Sign in required")
        db.getReference("users/$targetUid/verified").setValue(verified).await()
        writeNotification(
            targetUid = targetUid,
            notificationId = "badge_${targetUid}_${if (verified) "on" else "off"}",
            actorUid = adminUid,
            type = "VERIFICATION_UPDATE",
            title = if (verified) "Verified Badge Granted" else "Verified Badge Updated",
            body = if (verified) {
                "An administrator has verified your Meet Social Media profile."
            } else {
                "Your verification badge status was updated by an administrator."
            },
            deepLink = "https://meetsocial.app/profile/$targetUid",
            backendApi = backendApi
        )
    }

    suspend fun adminSetUserStatus(targetUid: String, status: String): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        require(status in listOf("ACTIVE", "SUSPENDED", "BANNED"))
        db.getReference("users/$targetUid/status").setValue(status).await()
    }

    suspend fun adminDismissReport(reportId: String): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        db.getReference("reports/$reportId").removeValue().await()
    }

    suspend fun adminReviewAdCampaign(campaignId: String, approved: Boolean): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        db.getReference("ad_campaigns/$campaignId/status")
            .setValue(if (approved) "ACTIVE" else "REJECTED")
            .await()
    }

    // --- MONETIZATION & ADS ---

    fun observeCreatorAccount(uid: String): Flow<CreatorAccount?> {
        val db = rtdb ?: return flowOf(null)
        if (!isValidFirebaseKey(uid)) return flowOf(null)
        return callbackFlow {
            val ref = db.getReference("creator_accounts/$uid")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    trySend(snapshot.safeGetValue<CreatorAccount>())
                }
                override fun onCancelled(error: DatabaseError) {
                    trySend(null)
                }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    fun observeWithdrawals(uid: String): Flow<List<WithdrawalRecord>> {
        val db = rtdb ?: return flowOf(emptyList())
        if (!isValidFirebaseKey(uid)) return flowOf(emptyList())
        return callbackFlow {
            val ref = db.getReference("withdrawals/$uid")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val list = snapshot.children.mapNotNull { child ->
                        child.safeGetValue<WithdrawalRecord>()?.let { w ->
                            if (w.withdrawalId.isBlank()) w.copy(withdrawalId = child.key.orEmpty()) else w
                        }
                    }.filter { it.withdrawalId.isNotBlank() }.sortedByDescending { it.createdAt }
                    trySend(list)
                }
                override fun onCancelled(error: DatabaseError) {
                    trySend(emptyList())
                }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    fun observeAdCampaigns(): Flow<List<AdCampaign>> {
        val db = rtdb ?: return flowOf(emptyList())
        return callbackFlow {
            val ref = db.getReference("ad_campaigns")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    trySend(
                        snapshot.children.mapNotNull { child ->
                            child.safeGetValue<AdCampaign>()?.let { c ->
                                if (c.campaignId.isBlank()) c.copy(campaignId = child.key.orEmpty()) else c
                            }
                        }.filter { it.campaignId.isNotBlank() }
                    )
                }
                override fun onCancelled(error: DatabaseError) {
                    trySend(emptyList())
                }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    suspend fun submitAdCampaign(campaign: AdCampaign): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        val uid = currentUid() ?: error("Sign in required")
        val ref = db.getReference("ad_campaigns").push()
        ref.setValue(
            campaign.copy(
                campaignId = ref.key.orEmpty(),
                advertiserUid = uid,
                status = "PENDING_APPROVAL",
                createdAt = System.currentTimeMillis()
            )
        ).await()
    }
}
