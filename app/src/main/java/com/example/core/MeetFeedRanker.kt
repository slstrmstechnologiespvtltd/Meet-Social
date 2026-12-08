package com.example.core

import com.example.model.PostItem
import kotlin.random.Random

/**
 * Tracks how many times a post has been shown to the current user and when it was last seen.
 */
data class PostExposure(
    val viewCount: Int = 0,
    val lastSeenAt: Long = 0L
)

/**
 * Randomized, non-consecutive, non-repeating home feed ranking engine:
 * 1. Prioritizes unseen posts ahead of previously seen posts, and pushes posts just shown at the top
 *    on the previous refresh down so the same posts do not keep repeating in front.
 * 2. Uses a SplitMix64-seeded random score per refresh seed instead of strict chronological sorting,
 *    allowing any post (old or new) to surface at the top randomly.
 * 3. Interleaves candidates to avoid consecutive posts by the same creator (or immediate back-to-back runs).
 */
object MeetFeedRanker {

    fun nextRefreshSeed(previousSeed: Long? = null): Long {
        var candidate = System.nanoTime() xor Random.nextLong()
        if (previousSeed != null && candidate == previousSeed) {
            candidate = mix64(previousSeed + 0x9E3779B97F4A7C15UL.toLong())
        }
        return if (candidate == 0L) 0x517cc1b727220a95L else candidate
    }

    fun rankAndDiversifyPosts(
        posts: List<PostItem>,
        feedSeed: Long,
        exposureMap: Map<String, PostExposure> = emptyMap(),
        recentlyFrontedIds: Set<String> = emptySet(),
        previousFirstPostId: String? = null,
        friendIds: Set<String> = emptySet(),
        closeFriendUids: Set<String> = emptySet(),
        currentUserId: String = "",
        nowMs: Long = System.currentTimeMillis()
    ): List<PostItem> {
        val unique = deduplicatePosts(posts)
        if (unique.size <= 1) return unique

        val justPublishedCutoffMs = 15_000L

        val scored = unique.map { post ->
            val exposure = exposureMap[post.postId]
            val viewCount = exposure?.viewCount ?: 0
            val wasJustFronted = post.postId in recentlyFrontedIds
            val isMyBrandNewPost = currentUserId.isNotBlank() &&
                post.authorId == currentUserId &&
                post.createdAt > 0L &&
                (nowMs - post.createdAt) in 0L..justPublishedCutoffMs &&
                viewCount == 0 &&
                !wasJustFronted

            val tier = when {
                isMyBrandNewPost -> 4
                viewCount == 0 && !wasJustFronted -> 3 // Completely unseen posts always surface first
                !wasJustFronted -> 2                   // Seen in older sessions, not just on top
                else -> 1                              // Recently at the top before this refresh
            }

            val randomUnit = seededUnitDouble(feedSeed, post.postId)
            val repeatPenalty = minOf(viewCount, 12) * 0.25
            val mildAffinity = when {
                post.authorId in closeFriendUids -> 0.10
                post.authorId in friendIds -> 0.06
                else -> 0.0
            }
            // Random component [0.0..1.0) dominates within each tier so any post can lead randomly.
            val score = randomUnit - repeatPenalty + mildAffinity

            Triple(post, tier, score)
        }.sortedWith(
            compareByDescending<Triple<PostItem, Int, Double>> { it.second }
                .thenByDescending { it.third }
                .thenBy { it.first.postId }
        ).map { it.first }

        val diversified = diversifyByAuthor(scored, windowSize = 2)

        // Guarantee pulling to refresh does not leave the exact same #1 post at the top when >= 2 posts exist
        if (previousFirstPostId != null && diversified.size > 1 && diversified.first().postId == previousFirstPostId) {
            val swapIdx = diversified.indexOfFirst { candidate ->
                candidate.postId != previousFirstPostId &&
                    (diversified.size <= 2 || candidate.authorId != diversified[1].authorId)
            }.takeIf { it > 0 } ?: 1

            val reordered = diversified.toMutableList()
            val chosen = reordered.removeAt(swapIdx)
            reordered.add(0, chosen)
            return diversifyByAuthor(reordered, windowSize = 1, preserveFirst = true)
        }

        return diversified
    }

    /**
     * Reorders posts greedily so consecutive posts do not share the same author (and ideally
     * avoids repeating authors within the trailing window of [windowSize] items).
     */
    fun diversifyByAuthor(
        posts: List<PostItem>,
        windowSize: Int = 2,
        preserveFirst: Boolean = false
    ): List<PostItem> {
        if (posts.size <= 1) return posts
        val remaining = posts.toMutableList()
        val result = ArrayList<PostItem>(posts.size)
        if (preserveFirst && remaining.isNotEmpty()) {
            result.add(remaining.removeAt(0))
        }

        fun effectiveAuthor(p: PostItem): String =
            p.authorId.trim().ifBlank { "__anon_${p.postId}" }

        while (remaining.isNotEmpty()) {
            val prevImmediate = result.lastOrNull()?.let(::effectiveAuthor)
            val recentWindow = if (windowSize > 1 && result.isNotEmpty()) {
                result.takeLast(windowSize).map(::effectiveAuthor).toSet()
            } else {
                emptySet()
            }
            val prevType = result.lastOrNull()?.type?.trim()?.uppercase()

            val pickedIndex = remaining.indexOfFirst { candidate ->
                val author = effectiveAuthor(candidate)
                author !in recentWindow &&
                    author != prevImmediate &&
                    (prevType == null || candidate.type.trim().uppercase() != prevType)
            }.takeIf { it >= 0 }
                ?: remaining.indexOfFirst { candidate ->
                    val author = effectiveAuthor(candidate)
                    author !in recentWindow && author != prevImmediate
                }.takeIf { it >= 0 }
                ?: remaining.indexOfFirst { candidate ->
                    effectiveAuthor(candidate) != prevImmediate
                }.takeIf { it >= 0 }
                ?: 0

            result.add(remaining.removeAt(pickedIndex))
        }
        return result
    }

    internal fun seededUnitDouble(seed: Long, key: String): Double {
        var h = mix64(seed)
        for (ch in key) {
            h = mix64(h xor ch.code.toLong())
        }
        h = mix64(h xor key.length.toLong())
        // Convert top 53 bits to uniform double in [0.0, 1.0)
        val bits = (h ushr 11) and ((1L shl 53) - 1L)
        return bits.toDouble() / (1L shl 53).toDouble()
    }

    private fun mix64(zInput: Long): Long {
        var z = zInput + 0x9E3779B97F4A7C15UL.toLong()
        z = (z xor (z ushr 30)) * 0xBF58476D1CE4E5B9UL.toLong()
        z = (z xor (z ushr 27)) * 0x94D049BB133111EBUL.toLong()
        return z xor (z ushr 31)
    }
}
