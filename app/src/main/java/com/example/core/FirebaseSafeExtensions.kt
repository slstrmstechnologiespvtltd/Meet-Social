package com.example.core

import android.util.Log
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.MutableData
import kotlinx.coroutines.CancellationException

/**
 * Deserializes a Realtime Database DataSnapshot without throwing DatabaseException on malformed nodes.
 */
inline fun <reified T> DataSnapshot.safeGetValue(tag: String = "FirebaseSafe"): T? {
    return try {
        if (!exists()) null else getValue(T::class.java)
    } catch (e: CancellationException) {
        throw e
    } catch (t: Throwable) {
        Log.w(tag, "Skipped malformed RTDB node key=$key for ${T::class.java.simpleName}: ${t.message}")
        null
    }
}

/**
 * Deserializes a Realtime Database MutableData safely inside transactions.
 */
inline fun <reified T> MutableData.safeGetValue(tag: String = "FirebaseSafe"): T? {
    return try {
        getValue(T::class.java)
    } catch (t: Throwable) {
        Log.w(tag, "Skipped malformed MutableData key=$key for ${T::class.java.simpleName}: ${t.message}")
        null
    }
}
