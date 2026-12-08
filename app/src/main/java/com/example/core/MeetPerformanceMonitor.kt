package com.example.core

import android.content.Context
import android.os.Build
import android.os.SystemClock
import com.example.BuildConfig
import com.example.data.CrashReportRequest
import com.example.data.MeetBackendService
import com.example.data.TelemetryEventRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Sanitizes emails, bearer tokens, API keys, and phone numbers before sending telemetry or crash diagnostics.
 */
fun sanitizeDiagnosticText(raw: String): String {
    if (raw.isBlank()) return ""
    return raw
        .replace(Regex("Bearer\\s+[A-Za-z0-9._-]+", RegexOption.IGNORE_CASE), "Bearer [REDACTED]")
        .replace(Regex("sb_(publishable|secret)_[A-Za-z0-9_-]+"), "[REDACTED_KEY]")
        .replace(Regex("AIza[0-9A-Za-z_-]{20,}"), "[REDACTED_KEY]")
        .replace(Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}"), "[REDACTED_EMAIL]")
        .replace(Regex("\\+?[0-9][0-9\\-\\s]{7,}[0-9]"), "[REDACTED_PHONE]")
}

object MeetPerformanceMonitor {
    private const val PREF_NAME = "meet_perf_crash_store"
    private const val KEY_PENDING_SCREEN = "pending_crash_screen"
    private const val KEY_PENDING_TYPE = "pending_crash_type"
    private const val KEY_PENDING_MSG = "pending_crash_msg"
    private const val KEY_PENDING_STACK = "pending_crash_stack"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var installed = false

    @Volatile
    private var appLaunchElapsedMs: Long = SystemClock.elapsedRealtime()

    @Volatile
    private var coldStartReported = false

    @Volatile
    var currentScreenName: String = "Launch"

    @Volatile
    private var apiService: MeetBackendService? = null

    fun install(context: Context, backendService: MeetBackendService? = null) {
        val appContext = context.applicationContext
        if (backendService != null) {
            apiService = backendService
        }
        if (!installed) {
            installed = true
            appLaunchElapsedMs = SystemClock.elapsedRealtime()
            val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                runCatching {
                    val prefs = appContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                    prefs.edit()
                        .putString(KEY_PENDING_SCREEN, currentScreenName)
                        .putString(KEY_PENDING_TYPE, throwable::class.java.simpleName.ifBlank { "Throwable" })
                        .putString(KEY_PENDING_MSG, sanitizeDiagnosticText(throwable.message.orEmpty()).take(400))
                        .putString(KEY_PENDING_STACK, sanitizeDiagnosticText(throwable.stackTraceToString()).take(2400))
                        .apply()
                }
                previousHandler?.uncaughtException(thread, throwable)
            }
        }
        if (backendService != null) {
            flushPendingCrash(appContext, backendService)
        }
    }

    fun attachBackendService(context: Context, backendService: MeetBackendService?) {
        apiService = backendService
        if (backendService != null) {
            flushPendingCrash(context.applicationContext, backendService)
        }
    }

    fun markFirstScreenVisible(screen: String) {
        currentScreenName = screen
        if (!coldStartReported) {
            coldStartReported = true
            val elapsed = (SystemClock.elapsedRealtime() - appLaunchElapsedMs).coerceAtLeast(0L)
            recordEvent(
                category = "STARTUP",
                name = "cold_start_ms",
                durationMs = elapsed,
                success = true,
                detail = "screen=$screen"
            )
        }
    }

    fun recordEvent(
        category: String,
        name: String,
        durationMs: Long = 0L,
        success: Boolean = true,
        detail: String = ""
    ) {
        val service = apiService ?: return
        scope.launch {
            runCatching {
                service.recordTelemetryEvent(
                    TelemetryEventRequest(
                        category = category,
                        name = name,
                        durationMs = durationMs.coerceAtLeast(0L),
                        success = success,
                        detail = sanitizeDiagnosticText(detail).take(220),
                        appVersion = BuildConfig.VERSION_NAME
                    )
                )
            }
        }
    }

    fun recordNonFatal(screen: String, throwable: Throwable, contextMessage: String = "") {
        val service = apiService ?: return
        val combinedMsg = buildString {
            if (contextMessage.isNotBlank()) append(contextMessage).append(": ")
            append(throwable.message.orEmpty())
        }
        scope.launch {
            runCatching {
                service.reportClientCrash(
                    CrashReportRequest(
                        screen = screen,
                        exceptionType = throwable::class.java.simpleName.ifBlank { "Exception" },
                        message = sanitizeDiagnosticText(combinedMsg).take(400),
                        stackTrace = sanitizeDiagnosticText(throwable.stackTraceToString()).take(2000),
                        appVersion = BuildConfig.VERSION_NAME,
                        deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}"
                    )
                )
            }
        }
    }

    private fun flushPendingCrash(context: Context, service: MeetBackendService) {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val type = prefs.getString(KEY_PENDING_TYPE, null) ?: return
        val screen = prefs.getString(KEY_PENDING_SCREEN, "Unknown") ?: "Unknown"
        val msg = prefs.getString(KEY_PENDING_MSG, "") ?: ""
        val stack = prefs.getString(KEY_PENDING_STACK, "") ?: ""
        prefs.edit().clear().apply()
        scope.launch {
            runCatching {
                service.reportClientCrash(
                    CrashReportRequest(
                        screen = screen,
                        exceptionType = type,
                        message = msg,
                        stackTrace = stack,
                        appVersion = BuildConfig.VERSION_NAME,
                        deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}"
                    )
                )
            }
        }
    }
}
