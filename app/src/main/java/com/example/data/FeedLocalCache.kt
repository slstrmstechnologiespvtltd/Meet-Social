package com.example.data

import android.content.Context
import com.example.core.PostExposure
import com.example.core.deduplicatePosts
import com.example.model.PostItem
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory

@JsonClass(generateAdapter = true)
data class StoredPostExposureDto(
    val postId: String = "",
    val viewCount: Int = 1,
    val lastSeenAt: Long = 0L
)

/**
 * Persistent local JSON cache for instant cold-start feed rendering and per-user post exposure
 * history (to avoid repeating the same posts at the top across refreshes and sessions).
 */
class FeedLocalCache(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("meet_feed_cache", Context.MODE_PRIVATE)
    private val moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    private val listType = Types.newParameterizedType(List::class.java, PostItem::class.java)
    private val adapter = moshi.adapter<List<PostItem>>(listType)
    private val exposureListType = Types.newParameterizedType(List::class.java, StoredPostExposureDto::class.java)
    private val exposureAdapter = moshi.adapter<List<StoredPostExposureDto>>(exposureListType)

    fun loadCachedPosts(): List<PostItem> {
        val raw = prefs.getString(KEY_POSTS_JSON, null) ?: return emptyList()
        return runCatching { deduplicatePosts(adapter.fromJson(raw).orEmpty()) }.getOrDefault(emptyList())
    }

    fun saveCachedPosts(posts: List<PostItem>) {
        if (posts.isEmpty()) return
        replaceCachedPosts(posts)
    }

    fun replaceCachedPosts(posts: List<PostItem>) {
        if (posts.isEmpty()) {
            clear()
            return
        }
        val subset = deduplicatePosts(posts).take(MAX_CACHED_POSTS)
        runCatching {
            prefs.edit().putString(KEY_POSTS_JSON, adapter.toJson(subset)).apply()
        }
    }

    fun clear() {
        prefs.edit().remove(KEY_POSTS_JSON).apply()
    }

    @Synchronized
    fun loadSeenHistory(uid: String): Map<String, PostExposure> {
        if (uid.isBlank()) return emptyMap()
        val raw = prefs.getString("${KEY_EXPOSURE_PREFIX}$uid", null) ?: return emptyMap()
        return runCatching {
            exposureAdapter.fromJson(raw).orEmpty()
                .filter { it.postId.isNotBlank() }
                .associate { it.postId to PostExposure(viewCount = it.viewCount.coerceAtLeast(1), lastSeenAt = it.lastSeenAt) }
        }.getOrDefault(emptyMap())
    }

    @Synchronized
    fun recordSeenPosts(uid: String, postIds: Collection<String>, nowMs: Long = System.currentTimeMillis()): Map<String, PostExposure> {
        if (uid.isBlank()) return emptyMap()
        val current = loadSeenHistory(uid).toMutableMap()
        var changed = false
        for (rawId in postIds) {
            val id = rawId.trim()
            if (id.isEmpty()) continue
            val prev = current[id]
            current[id] = PostExposure(
                viewCount = (prev?.viewCount ?: 0) + 1,
                lastSeenAt = nowMs
            )
            changed = true
        }
        if (!changed) return current
        val trimmed = current.entries
            .sortedByDescending { it.value.lastSeenAt }
            .take(MAX_EXPOSURE_ENTRIES)
        val dtos = trimmed.map { (id, exp) ->
            StoredPostExposureDto(postId = id, viewCount = exp.viewCount, lastSeenAt = exp.lastSeenAt)
        }
        runCatching {
            prefs.edit().putString("${KEY_EXPOSURE_PREFIX}$uid", exposureAdapter.toJson(dtos)).apply()
        }
        return trimmed.associate { it.key to it.value }
    }

    fun loadLastTopPostIds(uid: String): Set<String> {
        if (uid.isBlank()) return emptySet()
        return prefs.getStringSet("${KEY_LAST_TOP_PREFIX}$uid", null)?.toSet().orEmpty()
    }

    fun saveLastTopPostIds(uid: String, topIds: Set<String>) {
        if (uid.isBlank()) return
        val capped = topIds.filter { it.isNotBlank() }.take(MAX_TOP_IDS).toSet()
        prefs.edit().putStringSet("${KEY_LAST_TOP_PREFIX}$uid", capped).apply()
    }

    companion object {
        private const val KEY_POSTS_JSON = "cached_feed_posts_v1"
        private const val KEY_EXPOSURE_PREFIX = "seen_exposure_v1_"
        private const val KEY_LAST_TOP_PREFIX = "last_top_ids_v1_"
        private const val MAX_CACHED_POSTS = 40
        private const val MAX_EXPOSURE_ENTRIES = 300
        private const val MAX_TOP_IDS = 12
    }
}

/**
 * Merges cached and freshly synced posts without duplicates, prioritizing newer fresh items.
 */
fun mergeRankedPosts(cached: List<PostItem>, fresh: List<PostItem>): List<PostItem> {
    if (fresh.isEmpty()) return deduplicatePosts(cached)
    val byId = LinkedHashMap<String, PostItem>()
    fresh.forEach { item ->
        if (item.postId.isNotBlank()) byId[item.postId] = item
    }
    cached.forEach { item ->
        if (item.postId.isNotBlank() && !byId.containsKey(item.postId)) {
            byId[item.postId] = item
        }
    }
    return deduplicatePosts(byId.values.sortedByDescending { it.createdAt })
}
