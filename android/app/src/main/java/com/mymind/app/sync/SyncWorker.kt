package com.mymind.app.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.mymind.app.core.GitHubGistClient
import com.mymind.app.core.LocalStore
import com.mymind.app.core.MyMindStorage
import com.mymind.app.core.OkHttpGitHubGistClient
import com.mymind.app.core.SyncCoordinator
import com.mymind.app.core.SyncStatus
import com.mymind.app.wallpaper.MyMindWallpaperService
import java.util.concurrent.TimeUnit

class SyncWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val tokenStore = EncryptedTokenStore(applicationContext)
        val localStore = MyMindStorage.localStore(applicationContext)
        return executeSync(
            tokenStore = tokenStore,
            localStore = localStore,
            gistClient = OkHttpGitHubGistClient(),
            runAttemptCount = runAttemptCount,
            onLocalDataChanged = { MyMindWallpaperService.requestRefresh(applicationContext) }
        )
    }

    companion object {
        const val UNIQUE_WORK_NAME = "mymind_periodic_sync"
        const val REPEAT_INTERVAL_HOURS = 6L
        private const val MAX_RETRY_ATTEMPTS = 3

        fun schedulePeriodicSync(context: Context) {
            val appContext = context.applicationContext ?: context
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val request = PeriodicWorkRequestBuilder<SyncWorker>(
                REPEAT_INTERVAL_HOURS,
                TimeUnit.HOURS
            )
                .setConstraints(constraints)
                .build()

            WorkManager.getInstance(appContext).enqueueUniquePeriodicWork(
                UNIQUE_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }

        internal suspend fun executeSync(
            tokenStore: SecretTokenStore,
            localStore: LocalStore,
            gistClient: GitHubGistClient,
            runAttemptCount: Int = 0,
            onLocalDataChanged: () -> Unit
        ): Result {
            val credentials = tokenStore.loadCredentials() ?: return Result.success()
            val coordinator = SyncCoordinator(store = localStore, client = gistClient)
            val outcome = coordinator.sync(token = credentials.token, gistId = credentials.gistId)

            val resolvedGistId = outcome.gistId
            if (!resolvedGistId.isNullOrBlank() &&
                resolvedGistId != credentials.gistId &&
                outcome.status !is SyncStatus.Error
            ) {
                runCatching {
                    tokenStore.saveCredentials(token = credentials.token, gistId = resolvedGistId)
                }
            }

            if (outcome.didChangeLocal) {
                onLocalDataChanged()
            }

            return when (val status = outcome.status) {
                is SyncStatus.Idle,
                SyncStatus.NotConfigured -> Result.success()

                SyncStatus.OfflineSavedLocally -> {
                    if (runAttemptCount >= MAX_RETRY_ATTEMPTS) Result.failure() else Result.retry()
                }

                SyncStatus.Syncing -> Result.retry()

                is SyncStatus.Error -> {
                    val isPermanentError = status.message.contains("expired", ignoreCase = true) ||
                        status.message.contains("not found", ignoreCase = true) ||
                        status.message.contains("corrupted", ignoreCase = true) ||
                        status.message.contains("schema", ignoreCase = true)
                    if (isPermanentError || runAttemptCount >= MAX_RETRY_ATTEMPTS) {
                        Result.failure()
                    } else {
                        Result.retry()
                    }
                }
            }
        }
    }
}
