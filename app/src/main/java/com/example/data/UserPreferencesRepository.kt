package com.example.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.meetDataStore by preferencesDataStore(name = "meet_social_prefs")

class UserPreferencesRepository(private val context: Context) {
    private val keyDarkMode = booleanPreferencesKey("dark_mode_enabled")
    private val keyPersonalizedAds = booleanPreferencesKey("consent_personalized_ads")
    private val keySearchHistory = stringPreferencesKey("search_history_csv")

    val darkModeFlow: Flow<Boolean> = context.meetDataStore.data.map { prefs ->
        prefs[keyDarkMode] ?: false
    }

    val personalizedAdsFlow: Flow<Boolean> = context.meetDataStore.data.map { prefs ->
        prefs[keyPersonalizedAds] ?: false
    }

    val searchHistoryFlow: Flow<List<String>> = context.meetDataStore.data.map { prefs ->
        prefs[keySearchHistory]
            ?.split("|")
            ?.filter { it.isNotBlank() }
            ?: emptyList()
    }

    suspend fun setDarkMode(enabled: Boolean) {
        context.meetDataStore.edit { it[keyDarkMode] = enabled }
    }

    suspend fun setPersonalizedAdsConsent(enabled: Boolean) {
        context.meetDataStore.edit { it[keyPersonalizedAds] = enabled }
    }

    suspend fun addSearchQuery(query: String) {
        val clean = query.trim().replace("|", "")
        if (clean.isBlank()) return
        context.meetDataStore.edit { prefs ->
            val current = prefs[keySearchHistory]?.split("|")?.filter { it.isNotBlank() } ?: emptyList()
            val updated = (listOf(clean) + current.filterNot { it.equals(clean, ignoreCase = true) }).take(10)
            prefs[keySearchHistory] = updated.joinToString("|")
        }
    }

    suspend fun clearSearchHistory() {
        context.meetDataStore.edit { it.remove(keySearchHistory) }
    }
}
