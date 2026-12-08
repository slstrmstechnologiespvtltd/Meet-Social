package com.example.upload

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.core.FirebaseProvider
import com.example.core.MeetPerformanceMonitor
import com.example.data.BackendApiClient
import com.example.data.SocialRepository
import com.example.data.SupabaseStorageRepository
import com.example.data.UploadProgressState
import com.example.model.PostItem
import com.example.model.ReelItem
import com.example.ui.components.extractHashtags
import com.example.ui.components.extractMentions
import kotlinx.coroutines.CancellationException

class MediaUploadWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val taskId = inputData.getString(BackgroundUploadManager.KEY_TASK_ID).orEmpty()
        val payloadPath = inputData.getString(BackgroundUploadManager.KEY_PAYLOAD_PATH).orEmpty()
        if (taskId.isBlank() || payloadPath.isBlank()) {
            return Result.failure()
        }

        val payload = BackgroundUploadManager.readPayload(payloadPath)
        if (payload == null) {
            BackgroundUploadManager.updateTask(taskId, UploadQueueStage.FAILED, 0, "Upload payload missing")
            return Result.failure()
        }

        val startedMs = SystemClock.elapsedRealtime()
        val auth = FirebaseProvider.authOrNull(applicationContext)
        val backendApi = BackendApiClient.createService(auth)
        val storage = SupabaseStorageRepository(applicationContext)
        val repository = SocialRepository(applicationContext)

        return try {
            BackgroundUploadManager.updateTask(taskId, UploadQueueStage.PREPARING, 8)
            val totalMedia = payload.mediaUris.size
            val uploadedUrls = mutableListOf<String>()
            val uploadedTypes = mutableListOf<String>()

            for ((index, rawUri) in payload.mediaUris.withIndex()) {
                if (isStopped) {
                    BackgroundUploadManager.updateTask(taskId, UploadQueueStage.CANCELLED, 0)
                    return Result.failure()
                }
                val isVideo = payload.mediaIsVideo.getOrNull(index) == true
                val bucket = when {
                    payload.targetType == "REEL" -> "reels-videos"
                    isVideo -> "posts-videos"
                    else -> "posts-images"
                }
                val uri = Uri.parse(rawUri)
                var uploadedUrl = ""
                var uploadErr: String? = null

                storage.uploadMedia(
                    bucket = bucket,
                    uid = payload.uid,
                    uri = uri,
                    isVideo = isVideo,
                    backendApi = backendApi
                ).collect { state ->
                    when (state) {
                        is UploadProgressState.Uploading -> {
                            val itemFraction = state.percent / 100f
                            val overall = 10 + (((index + itemFraction) / totalMedia.coerceAtLeast(1)) * 75f).toInt()
                            BackgroundUploadManager.updateTask(taskId, UploadQueueStage.UPLOADING, overall)
                        }
                        is UploadProgressState.Success -> {
                            uploadedUrl = state.publicUrl
                        }
                        is UploadProgressState.Error -> {
                            uploadErr = state.message
                        }
                    }
                }

                if (!uploadErr.isNullOrBlank() || uploadedUrl.isBlank()) {
                    val errText = uploadErr ?: "Media upload failed"
                    BackgroundUploadManager.updateTask(taskId, UploadQueueStage.FAILED, 0, errText)
                    MeetPerformanceMonitor.recordEvent(
                        category = "UPLOAD",
                        name = "${payload.targetType.lowercase()}_upload_ms",
                        durationMs = SystemClock.elapsedRealtime() - startedMs,
                        success = false,
                        detail = errText
                    )
                    return Result.failure()
                }

                uploadedUrls.add(uploadedUrl)
                uploadedTypes.add(if (isVideo) "VIDEO" else "IMAGE")
            }

            BackgroundUploadManager.updateTask(taskId, UploadQueueStage.PUBLISHING, 90)
            val hashtags = extractHashtags(payload.text)
            val mentionHandles = extractMentions(payload.text)
            val resolvedMentions = (payload.mentionedUids + repository.resolveUsernamesToUids(mentionHandles)).distinct()

            val publishResult: kotlin.Result<Unit> = if (payload.targetType == "REEL") {
                val videoUrl = uploadedUrls.firstOrNull().orEmpty()
                if (videoUrl.isBlank()) {
                    kotlin.Result.failure(IllegalStateException("Reel video upload returned empty URL"))
                } else {
                    repository.publishReel(
                        ReelItem(
                            authorId = payload.uid,
                            authorName = payload.authorName,
                            authorUsername = payload.authorUsername,
                            authorAvatarUrl = payload.authorAvatarUrl,
                            authorVerified = payload.authorVerified,
                            authorBadgeType = payload.authorBadgeType,
                            videoUrl = videoUrl,
                            description = payload.text,
                            musicTitle = payload.musicTitle.ifBlank { "Original Audio" },
                            hashtags = hashtags
                        )
                    )
                }
            } else {
                val resolvedType = when {
                    uploadedTypes.contains("VIDEO") -> "VIDEO"
                    uploadedUrls.size > 1 -> "MULTI_IMAGE"
                    uploadedUrls.size == 1 -> "IMAGE"
                    else -> payload.type
                }
                repository.createPost(
                    PostItem(
                        authorId = payload.uid,
                        authorName = payload.authorName,
                        authorUsername = payload.authorUsername,
                        authorAvatarUrl = payload.authorAvatarUrl,
                        authorVerified = payload.authorVerified,
                        authorBadgeType = payload.authorBadgeType,
                        type = resolvedType,
                        text = payload.text,
                        caption = payload.caption,
                        mediaUrls = uploadedUrls,
                        mediaTypes = uploadedTypes,
                        backgroundColorHex = payload.bgHex,
                        textBold = payload.textBold,
                        feelingActivity = payload.feeling,
                        checkInLocation = payload.checkIn,
                        musicTitle = payload.musicTitle,
                        pollOptions = payload.pollOptions,
                        taggedUids = payload.taggedUids,
                        mentionedUids = resolvedMentions,
                        hashtags = hashtags,
                        audience = payload.audience,
                        customAudienceUids = payload.customAudienceUids,
                        allowComments = payload.allowComments,
                        allowSharing = payload.allowSharing,
                        scheduledAt = payload.scheduledAt,
                        groupId = payload.groupId,
                        pageId = payload.pageId,
                        eventId = payload.eventId,
                        businessId = payload.businessId,
                        clientRequestId = payload.clientRequestId
                    ),
                    backendApi = backendApi
                ).map { }
            }

            if (publishResult.isSuccess) {
                BackgroundUploadManager.updateTask(taskId, UploadQueueStage.COMPLETED, 100)
                BackgroundUploadManager.deletePayloadFile(payloadPath)
                MeetPerformanceMonitor.recordEvent(
                    category = "UPLOAD",
                    name = "${payload.targetType.lowercase()}_upload_ms",
                    durationMs = SystemClock.elapsedRealtime() - startedMs,
                    success = true,
                    detail = "mediaCount=$totalMedia"
                )
                Result.success()
            } else {
                val err = publishResult.exceptionOrNull()?.localizedMessage ?: "Failed to publish"
                BackgroundUploadManager.updateTask(taskId, UploadQueueStage.FAILED, 0, err)
                Result.failure()
            }
        } catch (ce: CancellationException) {
            BackgroundUploadManager.updateTask(taskId, UploadQueueStage.CANCELLED, 0)
            throw ce
        } catch (t: Throwable) {
            val err = t.localizedMessage ?: "Background upload failed"
            BackgroundUploadManager.updateTask(taskId, UploadQueueStage.FAILED, 0, err)
            MeetPerformanceMonitor.recordNonFatal("MediaUploadWorker", t, "taskId=$taskId")
            Result.failure()
        }
    }
}
