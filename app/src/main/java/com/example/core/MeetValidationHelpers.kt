package com.example.core

import com.example.model.FriendRequestItem
import com.example.model.PostItem

private val INVALID_FIREBASE_KEY_CHARS = charArrayOf('.', '#', '$', '[', ']', '/')

/**
 * Validates that a string can be safely used as a single Firebase Realtime Database path segment.
 */
fun isValidFirebaseKey(value: String): Boolean {
    val trimmed = value.trim()
    if (trimmed.isEmpty() || trimmed.length > 256) return false
    for (ch in trimmed) {
        if (ch.code < 32 || ch.code == 127 || ch in INVALID_FIREBASE_KEY_CHARS) {
            return false
        }
    }
    return true
}

/**
 * Resolves the sender UID for an incoming friend request, falling back safely to legacy key formats.
 */
fun resolveFriendRequestSenderUid(
    request: FriendRequestItem,
    fallbackKey: String = ""
): String {
    return request.fromUid.trim()
        .ifBlank { request.requestId.trim() }
        .ifBlank { fallbackKey.trim() }
}

/**
 * Normalizes and deduplicates incoming friend requests so LazyColumn keys and actions stay consistent.
 */
fun deduplicateFriendRequests(items: List<FriendRequestItem>): List<FriendRequestItem> {
    if (items.isEmpty()) return emptyList()
    val bySender = LinkedHashMap<String, FriendRequestItem>(items.size)
    for (raw in items) {
        val senderUid = resolveFriendRequestSenderUid(raw)
        if (!isValidFirebaseKey(senderUid)) continue
        val normalized = raw.copy(
            requestId = raw.requestId.trim().ifBlank { senderUid },
            fromUid = senderUid
        )
        val existing = bySender[senderUid]
        if (existing == null || normalized.createdAt >= existing.createdAt) {
            bySender[senderUid] = normalized
        }
    }
    return bySender.values.sortedByDescending { it.createdAt }
}

/**
 * Deduplicates posts while guaranteeing every item has a non-blank stable ID for Compose LazyColumn keys.
 */
fun deduplicatePosts(posts: List<PostItem>): List<PostItem> {
    if (posts.isEmpty()) return emptyList()
    val seen = LinkedHashSet<String>(posts.size)
    val result = ArrayList<PostItem>(posts.size)
    for ((index, post) in posts.withIndex()) {
        val stableId = post.postId.trim().ifBlank {
            "fallback_${post.authorId.ifBlank { "anon" }}_${post.createdAt}_$index"
        }
        if (seen.add(stableId)) {
            result.add(if (post.postId == stableId) post else post.copy(postId = stableId))
        }
    }
    return result
}
