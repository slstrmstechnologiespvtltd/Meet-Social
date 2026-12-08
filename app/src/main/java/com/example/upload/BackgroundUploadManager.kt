package com.example.upload

import android.content.Context
import android.net.Uri
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.util.UUID

enum class UploadQueueStage(val label: String) {
    QUEUED("Queued"),
    PREPARING("Preparing media..."),
    UPLOADING("Uploading..."),
    PUBLISHING("Publishing..."),
    COMPLETED("Published"),
    FAILED("Upload failed"),
    CANCELLED("Cancelled")
}

data class UploadQueueTask(
    val taskId: String,
    val targetType: String, // POST, REEL
    val title: String,
    val thumbnailUri: String = "",
    val progressPercent: Int = 0,
    val stage: UploadQueueStage = UploadQueueStage.QUEUED,
    val errorMessage: String = "",
    val workRequestId: String = ""
)

@JsonClass(generateAdapter = true)
data class BackgroundUploadPayload(
    val taskId: String = "",
    val clientRequestId: String = "",
    val targetType: String = "POST", // POST or REEL
    val uid: String = "",
    val authorName: String = "",
    val authorUsername: String = "",
    val authorAvatarUrl: String = "",
    val authorVerified: Boolean = false,
    val authorBadgeType: String = "NONE",
    val text: String = "",
    val caption: String = "",
    val type: String = "TEXT",
    val audience: String = "PUBLIC",
    val mediaUris: List<String> = emptyList(),
    val mediaIsVideo: List<Boolean> = emptyList(),
    val textBold: Boolean = false,
    val feeling: String = "",
    val checkIn: String = "",
    val musicTitle: String = "",
    val bgHex: String = "",
    val pollOptions: List<String> = emptyList(),
    val taggedUids: List<String> = emptyList(),
    val mentionedUids: List<String> = emptyList(),
    val customAudienceUids: List<String> = emptyList(),
    val allowComments: Boolean = true,
    val allowSharing: Boolean = true,
    val scheduledAt: Long = 0L,
    val groupId: String = "",
    val pageId: String = "",
    val eventId: String = "",
    val businessId: String = ""
)

object BackgroundUploadManager {
    private const val PAYLOAD_DIR = "meet_upload_payloads"
    internal const val KEY_PAYLOAD_PATH = "payload_path"
    internal const val KEY_TASK_ID = "task_id"

    private val moshi: Moshi by lazy {
        Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    }
    private val payloadAdapter by lazy {
        moshi.adapter(BackgroundUploadPayload::class.java)
    }

    private val _tasks = MutableStateFlow<List<UploadQueueTask>>(emptyList())
    val tasks: StateFlow<List<UploadQueueTask>> = _tasks.asStateFlow()

    fun enqueuePostUpload(context: Context, payload: BackgroundUploadPayload): String {
        val taskId = payload.taskId.ifBlank { "task_${UUID.randomUUID()}" }
        val clientRequestId = payload.clientRequestId.ifBlank { "req_${UUID.randomUUID().toString().replace("-", "").take(16)}" }
        val normalized = payload.copy(
            taskId = taskId,
            clientRequestId = clientRequestId,
            targetType = "POST"
        )
        val label = normalized.text.ifBlank {
            when {
                normalized.mediaUris.size > 1 -> "Photo album (${normalized.mediaUris.size} items)"
                normalized.mediaIsVideo.firstOrNull() == true -> "Video post"
                normalized.mediaUris.isNotEmpty() -> "Photo post"
                else -> "Post"
            }
        }.take(48)
        enqueueInternal(
            context = context,
            payload = normalized,
            displayTitle = label,
            thumbnailUri = normalized.mediaUris.firstOrNull().orEmpty()
        )
        return taskId
    }

    fun enqueueReelUpload(
        context: Context,
        uid: String,
        authorName: String,
        authorUsername: String,
        authorAvatarUrl: String,
        authorVerified: Boolean,
        authorBadgeType: String,
        videoUri: Uri,
        description: String,
        musicTitle: String
    ): String {
        val taskId = "reel_${UUID.randomUUID()}"
        val clientRequestId = "req_${UUID.randomUUID().toString().replace("-", "").take(16)}"
        val payload = BackgroundUploadPayload(
            taskId = taskId,
            clientRequestId = clientRequestId,
            targetType = "REEL",
            uid = uid,
            authorName = authorName,
            authorUsername = authorUsername,
            authorAvatarUrl = authorAvatarUrl,
            authorVerified = authorVerified,
            authorBadgeType = authorBadgeType,
            text = description.trim(),
            type = "VIDEO",
            mediaUris = listOf(videoUri.toString()),
            mediaIsVideo = listOf(true),
            musicTitle = musicTitle.ifBlank { "Original Audio" }
        )
        enqueueInternal(
            context = context,
            payload = payload,
            displayTitle = description.ifBlank { "Uploading Reel" }.take(48),
            thumbnailUri = videoUri.toString()
        )
        return taskId
    }

    private fun enqueueInternal(
        context: Context,
        payload: BackgroundUploadPayload,
        displayTitle: String,
        thumbnailUri: String
    ) {
        val appContext = context.applicationContext
        val dir = File(appContext.filesDir, PAYLOAD_DIR).apply { mkdirs() }
        val payloadFile = File(dir, "${payload.taskId}.json")
        payloadFile.writeText(payloadAdapter.toJson(payload))

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val input = Data.Builder()
            .putString(KEY_PAYLOAD_PATH, payloadFile.absolutePath)
            .putString(KEY_TASK_ID, payload.taskId)
            .build()

        val request = OneTimeWorkRequestBuilder<MediaUploadWorker>()
            .setConstraints(constraints)
            .setInputData(input)
            .addTag("meet_upload_${payload.taskId}")
            .build()

        _tasks.update { current ->
            val filtered = current.filterNot { it.taskId == payload.taskId }
            listOf(
                UploadQueueTask(
                    taskId = payload.taskId,
                    targetType = payload.targetType,
                    title = displayTitle,
                    thumbnailUri = thumbnailUri,
                    progressPercent = 2,
                    stage = UploadQueueStage.QUEUED,
                    workRequestId = request.id.toString()
                )
            ) + filtered
        }

        WorkManager.getInstance(appContext).enqueueUniqueWork(
            "meet_upload_${payload.taskId}",
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    fun retryUpload(context: Context, taskId: String) {
        val appContext = context.applicationContext
        val payloadFile = File(File(appContext.filesDir, PAYLOAD_DIR), "$taskId.json")
        if (!payloadFile.exists()) {
            updateTask(taskId, UploadQueueStage.FAILED, 0, "Original media draft no longer available")
            return
        }
        val payload = runCatching { payloadAdapter.fromJson(payloadFile.readText()) }.getOrNull() ?: return
        val existingTitle = _tasks.value.firstOrNull { it.taskId == taskId }?.title ?: "Retry upload"
        enqueueInternal(
            context = appContext,
            payload = payload,
            displayTitle = existingTitle,
            thumbnailUri = payload.mediaUris.firstOrNull().orEmpty()
        )
    }

    fun cancelUpload(context: Context, taskId: String) {
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork("meet_upload_$taskId")
        updateTask(taskId, UploadQueueStage.CANCELLED, 0)
    }

    fun dismissTask(taskId: String) {
        _tasks.update { list -> list.filterNot { it.taskId == taskId } }
    }

    internal fun readPayload(path: String): BackgroundUploadPayload? = runCatching {
        val file = File(path)
        if (!file.exists()) null else payloadAdapter.fromJson(file.readText())
    }.getOrNull()

    internal fun deletePayloadFile(path: String) {
        runCatching { File(path).delete() }
    }

    internal fun updateTask(
        taskId: String,
        stage: UploadQueueStage,
        progressPercent: Int,
        errorMessage: String = ""
    ) {
        _tasks.update { list ->
            list.map { item ->
                if (item.taskId == taskId) {
                    item.copy(
                        stage = stage,
                        progressPercent = progressPercent.coerceIn(0, 100),
                        errorMessage = errorMessage
                    )
                } else {
                    item
                }
            }
        }
    }
}
