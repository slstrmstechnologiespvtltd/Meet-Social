package com.example.core

import android.content.Context
import android.content.SharedPreferences
import com.example.BuildConfig
import com.example.model.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

object RuntimeConfigStore {
    private const val PREF_NAME = "meet_runtime_remote_config"
    private const val KEY_SUPA_URL = "supa_url"
    private const val KEY_SUPA_KEY = "supa_key"
    private const val KEY_SPLASH_JSON = "splash_json"
    private const val KEY_ONBOARDING_JSON = "onboarding_json"
    private const val KEY_ONBOARDING_SEEN = "onboarding_seen"

    @Volatile
    private var prefs: SharedPreferences? = null

    private val _supabaseConfig = MutableStateFlow(SupabasePublicConfig())
    val supabaseConfig: StateFlow<SupabasePublicConfig> = _supabaseConfig.asStateFlow()

    private val _splashConfig = MutableStateFlow(SplashConfig())
    val splashConfig: StateFlow<SplashConfig> = _splashConfig.asStateFlow()

    private val _onboardingConfig = MutableStateFlow(OnboardingConfig())
    val onboardingConfig: StateFlow<OnboardingConfig> = _onboardingConfig.asStateFlow()

    private val _shareConfig = MutableStateFlow(ShareUrlConfig())
    val shareConfig: StateFlow<ShareUrlConfig> = _shareConfig.asStateFlow()

    private const val KEY_SHARE_DOMAIN = "share_base_domain"
    private const val KEY_SHARE_ENABLED = "share_enabled"

    fun init(context: Context) {
        if (prefs != null) return
        synchronized(this) {
            if (prefs != null) return
            val sp = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            prefs = sp
            val url = sp.getString(KEY_SUPA_URL, "").orEmpty()
                .ifBlank { BuildConfig.SUPABASE_URL.trim().trim('"') }
            val key = sp.getString(KEY_SUPA_KEY, "").orEmpty()
                .ifBlank { BuildConfig.SUPABASE_ANON_KEY.trim().trim('"') }
            _supabaseConfig.value = SupabasePublicConfig(projectUrl = url, publishableKey = key)
            sp.getString(KEY_SPLASH_JSON, null)?.let { json ->
                runCatching { parseSplashJson(json) }.getOrNull()?.let { _splashConfig.value = it }
            }
            sp.getString(KEY_ONBOARDING_JSON, null)?.let { json ->
                runCatching { parseOnboardingJson(json) }.getOrNull()?.let { _onboardingConfig.value = it }
            }
            val savedDomain = sp.getString(KEY_SHARE_DOMAIN, "").orEmpty()
            val savedShareEnabled = sp.getBoolean(KEY_SHARE_ENABLED, true)
            if (savedDomain.isNotBlank()) {
                _shareConfig.value = ShareUrlConfig(
                    baseDomain = normalizeShareDomain(savedDomain),
                    sharingEnabled = savedShareEnabled
                )
            }
        }
    }

    fun updateShareConfig(cfg: ShareUrlConfig) {
        val cleanDomain = normalizeShareDomain(cfg.baseDomain)
        val normalized = cfg.copy(baseDomain = cleanDomain)
        _shareConfig.value = normalized
        prefs?.edit()?.apply {
            putString(KEY_SHARE_DOMAIN, cleanDomain)
            putBoolean(KEY_SHARE_ENABLED, cfg.sharingEnabled)
            apply()
        }
    }

    fun normalizeShareDomain(raw: String): String {
        val clean = raw.trim().trimEnd('/')
        if (clean.isBlank()) return "https://meetsocial.app"
        val withScheme = if (clean.startsWith("http://", true) || clean.startsWith("https://", true)) clean else "https://$clean"
        return withScheme.replace(Regex("^http://", RegexOption.IGNORE_CASE), "https://").trimEnd('/')
    }

    fun buildPostShareUrl(postId: String): String {
        val base = normalizeShareDomain(_shareConfig.value.baseDomain)
        val encoded = java.net.URLEncoder.encode(postId.trim(), "UTF-8").replace("+", "%20")
        return "$base/p/$encoded"
    }

    fun buildReelShareUrl(reelId: String): String {
        val base = normalizeShareDomain(_shareConfig.value.baseDomain)
        val encoded = java.net.URLEncoder.encode(reelId.trim(), "UTF-8").replace("+", "%20")
        return "$base/r/$encoded"
    }

    fun effectiveSupabaseUrl(): String {
        val remote = _supabaseConfig.value.projectUrl.trim().trim('"').trimEnd('/')
        return if (remote.startsWith("https://")) remote
        else BuildConfig.SUPABASE_URL.trim().trim('"').trimEnd('/')
    }

    fun effectiveSupabaseKey(): String {
        val remote = _supabaseConfig.value.publishableKey.trim().trim('"')
        return if (remote.isNotBlank() && !remote.startsWith("YOUR_")) remote
        else BuildConfig.SUPABASE_ANON_KEY.trim().trim('"')
    }

    fun updateSupabaseConfig(cfg: SupabasePublicConfig) {
        val cleanUrl = cfg.projectUrl.trim().trim('"').trimEnd('/')
        val cleanKey = cfg.publishableKey.trim().trim('"')
        if (cleanUrl.startsWith("https://") && cleanKey.isNotBlank()) {
            _supabaseConfig.value = cfg.copy(projectUrl = cleanUrl, publishableKey = cleanKey)
            prefs?.edit()?.apply {
                putString(KEY_SUPA_URL, cleanUrl)
                putString(KEY_SUPA_KEY, cleanKey)
                apply()
            }
        }
    }

    fun updateSplashConfig(cfg: SplashConfig) {
        _splashConfig.value = cfg
        val json = JSONObject().apply {
            put("enabled", cfg.enabled)
            put("animationEnabled", cfg.animationEnabled)
            put("appName", cfg.appName)
            put("tagline", cfg.tagline)
            put("logoUrl", cfg.logoUrl)
            put("backgroundHex", cfg.backgroundHex)
            put("gradientEndHex", cfg.gradientEndHex)
            put("backgroundImageUrl", cfg.backgroundImageUrl)
            put("animationType", cfg.animationType)
            put("animationSpeed", cfg.animationSpeed.toDouble())
            put("showLoadingIndicator", cfg.showLoadingIndicator)
            put("minDurationMs", cfg.minDurationMs)
        }.toString()
        prefs?.edit()?.putString(KEY_SPLASH_JSON, json)?.apply()
    }

    fun updateOnboardingConfig(cfg: OnboardingConfig) {
        val normalized = if (cfg.slides.isEmpty()) cfg.copy(slides = defaultOnboardingSlides()) else cfg
        _onboardingConfig.value = normalized
        val arr = JSONArray()
        normalized.slides.sortedBy { it.order }.forEach { s ->
            arr.put(JSONObject().apply {
                put("id", s.id)
                put("order", s.order)
                put("title", s.title)
                put("description", s.description)
                put("imageUrl", s.imageUrl)
                put("animationType", s.animationType)
                put("accentHex", s.accentHex)
                put("iconKey", s.iconKey)
            })
        }
        val root = JSONObject().apply {
            put("enabled", normalized.enabled)
            put("slides", arr)
        }.toString()
        prefs?.edit()?.putString(KEY_ONBOARDING_JSON, root)?.apply()
    }

    fun hasSeenOnboarding(): Boolean = prefs?.getBoolean(KEY_ONBOARDING_SEEN, false) ?: false

    fun markOnboardingSeen(seen: Boolean = true) {
        prefs?.edit()?.putBoolean(KEY_ONBOARDING_SEEN, seen)?.apply()
    }

    private fun parseSplashJson(raw: String): SplashConfig {
        val j = JSONObject(raw)
        return SplashConfig(
            enabled = j.optBoolean("enabled", true),
            animationEnabled = j.optBoolean("animationEnabled", true),
            appName = j.optString("appName", "Meet Social Media"),
            tagline = j.optString("tagline", "Connect. Share. Inspire."),
            logoUrl = j.optString("logoUrl", ""),
            backgroundHex = j.optString("backgroundHex", "#0A192F"),
            gradientEndHex = j.optString("gradientEndHex", "#0866FF"),
            backgroundImageUrl = j.optString("backgroundImageUrl", ""),
            animationType = j.optString("animationType", "ZOOM"),
            animationSpeed = j.optDouble("animationSpeed", 1.0).toFloat(),
            showLoadingIndicator = j.optBoolean("showLoadingIndicator", true),
            minDurationMs = j.optLong("minDurationMs", 1600L)
        )
    }

    private fun parseOnboardingJson(raw: String): OnboardingConfig {
        val j = JSONObject(raw)
        val arr = j.optJSONArray("slides") ?: JSONArray()
        val slides = mutableListOf<OnboardingSlide>()
        for (i in 0 until arr.length()) {
            val s = arr.optJSONObject(i) ?: continue
            slides.add(
                OnboardingSlide(
                    id = s.optString("id", "slide_${i + 1}"),
                    order = s.optInt("order", i + 1),
                    title = s.optString("title", ""),
                    description = s.optString("description", ""),
                    imageUrl = s.optString("imageUrl", ""),
                    animationType = s.optString("animationType", "SLIDE_SCALE"),
                    accentHex = s.optString("accentHex", "#0866FF"),
                    iconKey = s.optString("iconKey", "WELCOME")
                )
            )
        }
        return OnboardingConfig(
            enabled = j.optBoolean("enabled", true),
            slides = if (slides.isEmpty()) defaultOnboardingSlides() else slides
        )
    }
}
