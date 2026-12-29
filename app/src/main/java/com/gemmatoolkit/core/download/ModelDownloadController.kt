package com.gemmatoolkit.core.download

import android.content.Context
import android.net.ConnectivityManager
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.gemmatoolkit.core.model.DownloadState
import com.gemmatoolkit.core.model.ModelSpec
import com.gemmatoolkit.core.model.ToolkitPrefs
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ModelDownloadController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val prefs: ToolkitPrefs
) {
    private val workManager = WorkManager.getInstance(context)

    fun isMeteredConnection(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        return cm.isActiveNetworkMetered
    }

    fun startDownload(spec: ModelSpec, allowMobileData: Boolean) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(
                if (allowMobileData) NetworkType.CONNECTED else NetworkType.UNMETERED
            )
            .build()

        val request = OneTimeWorkRequestBuilder<ModelDownloadWorker>()
            .setConstraints(constraints)
            .setInputData(workDataOf(ModelDownloadWorker.KEY_MODEL_ID to spec.id))
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS)
            .build()

        workManager.enqueueUniqueWork(
            ModelDownloadWorker.uniqueWorkName(spec),
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    fun cancelDownload(spec: ModelSpec) {
        workManager.cancelUniqueWork(ModelDownloadWorker.uniqueWorkName(spec))
    }

    fun deleteModel(spec: ModelSpec) {
        cancelDownload(spec)
        prefs.modelFile(spec).delete()
        prefs.partialFile(spec).delete()
        prefs.verifiedMarker(spec).delete()
        prefs.clearSavedBackend(spec)
    }

    fun observeState(spec: ModelSpec): Flow<DownloadState> {
        return workManager
            .getWorkInfosForUniqueWorkFlow(ModelDownloadWorker.uniqueWorkName(spec))
            .map { infos -> mapToState(spec, infos.firstOrNull()) }
    }

    private fun mapToState(spec: ModelSpec, info: WorkInfo?): DownloadState {
        if (prefs.isModelVerifiedReady(spec)) {
            return DownloadState.Ready(prefs.modelFile(spec), spec)
        }

        val partBytes = prefs.partialFile(spec).let { if (it.exists()) it.length() else 0L }

        if (info == null) {
            return DownloadState.Idle(partBytes, spec.exactBytes)
        }

        return when (info.state) {
            WorkInfo.State.ENQUEUED -> {
                val waitingForWifi = info.constraints.requiredNetworkType == NetworkType.UNMETERED &&
                    isMeteredConnection()
                if (waitingForWifi) DownloadState.WaitingForWifi(partBytes, spec.exactBytes)
                else DownloadState.Downloading(partBytes, spec.exactBytes)
            }

            WorkInfo.State.RUNNING -> {
                val stage = info.progress.getString(ModelDownloadWorker.KEY_STAGE)
                if (stage == ModelDownloadWorker.STAGE_VERIFYING) {
                    DownloadState.Verifying(spec.exactBytes)
                } else {
                    val downloaded = info.progress.getLong(ModelDownloadWorker.KEY_BYTES_DOWNLOADED, partBytes)
                    val total = info.progress.getLong(ModelDownloadWorker.KEY_TOTAL_BYTES, spec.exactBytes)
                    val speed = info.progress.getDouble(ModelDownloadWorker.KEY_SPEED_BPS, 0.0)
                    val eta = info.progress.getLong(ModelDownloadWorker.KEY_ETA_SECONDS, -1L)
                        .takeIf { it > 0L }
                    DownloadState.Downloading(downloaded, total, speed, eta)
                }
            }

            WorkInfo.State.SUCCEEDED -> {
                if (prefs.isModelVerifiedReady(spec)) {
                    DownloadState.Ready(prefs.modelFile(spec), spec)
                } else {
                    DownloadState.Idle(partBytes, spec.exactBytes)
                }
            }

            WorkInfo.State.FAILED -> {
                val msg = info.outputData.getString(ModelDownloadWorker.KEY_ERROR)
                    ?: "Download failed. Tap Download to retry."
                DownloadState.Failed(msg, partBytes, spec.exactBytes)
            }

            WorkInfo.State.CANCELLED -> DownloadState.Idle(partBytes, spec.exactBytes)
            WorkInfo.State.BLOCKED -> DownloadState.WaitingForWifi(partBytes, spec.exactBytes)
        }
    }
}
