package com.example.media

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.ConcurrentHashMap

@OptIn(UnstableApi::class)
object MeetMediaPlayerPool {
    private const val MAX_CACHE_BYTES: Long = 160L * 1024L * 1024L // 160 MB LRU video cache
    private const val PRELOAD_CHUNK_BYTES: Long = 512L * 1024L // Preload initial 512 KB

    @Volatile
    private var simpleCache: SimpleCache? = null

    private val preloadScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val preloadedUrls = ConcurrentHashMap.newKeySet<String>()

    @Synchronized
    fun obtainCache(context: Context): SimpleCache {
        simpleCache?.let { return it }
        val appContext = context.applicationContext
        val cacheDir = File(appContext.cacheDir, "meet_video_cache").apply { mkdirs() }
        val evictor = LeastRecentlyUsedCacheEvictor(MAX_CACHE_BYTES)
        val dbProvider = StandaloneDatabaseProvider(appContext)
        return SimpleCache(cacheDir, evictor, dbProvider).also { simpleCache = it }
    }

    private fun buildCacheDataSourceFactory(context: Context): CacheDataSource.Factory {
        val appContext = context.applicationContext
        val httpFactory = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(12_000)
            .setReadTimeoutMs(15_000)
        val upstreamFactory = DefaultDataSource.Factory(appContext, httpFactory)
        return CacheDataSource.Factory()
            .setCache(obtainCache(appContext))
            .setUpstreamDataSourceFactory(upstreamFactory)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    fun buildPlayer(context: Context): ExoPlayer {
        val appContext = context.applicationContext
        val mediaSourceFactory = DefaultMediaSourceFactory(buildCacheDataSourceFactory(appContext))
        return ExoPlayer.Builder(appContext)
            .setMediaSourceFactory(mediaSourceFactory)
            .build()
    }

    fun preloadMedia(context: Context, url: String) {
        val clean = url.trim()
        if (clean.isBlank() || (!clean.startsWith("http://") && !clean.startsWith("https://"))) return
        if (!preloadedUrls.add(clean)) return
        val appContext = context.applicationContext
        preloadScope.launch {
            runCatching {
                val dataSource = buildCacheDataSourceFactory(appContext).createDataSource()
                val spec = DataSpec.Builder()
                    .setUri(Uri.parse(clean))
                    .setPosition(0)
                    .setLength(PRELOAD_CHUNK_BYTES)
                    .build()
                CacheWriter(dataSource, spec, null, null).cache()
            }
        }
    }
}
