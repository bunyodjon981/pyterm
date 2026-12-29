package com.example.core

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import com.example.service.BotRunnerService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.ConcurrentHashMap

class BackgroundJobRegistry(private val context: Context) {

    private val _jobs = MutableStateFlow<List<RunningJob>>(emptyList())
    val jobs: StateFlow<List<RunningJob>> = _jobs.asStateFlow()

    private val stopCallbacks = ConcurrentHashMap<String, () -> Unit>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var pendingStartRunnable: Runnable? = null

    fun registerJob(job: RunningJob, onStop: () -> Unit) {
        stopCallbacks[job.id] = onStop
        _jobs.update { current -> current.filterNot { it.id == job.id } + job }
        syncForegroundService()
    }

    fun updateJobUrl(jobId: String, url: String) {
        _jobs.update { list ->
            list.map { if (it.id == jobId) it.copy(detectedUrl = url, statusText = "Server faol: $url") else it }
        }
        syncForegroundService()
    }

    fun unregisterJob(jobId: String) {
        stopCallbacks.remove(jobId)
        _jobs.update { list -> list.filterNot { it.id == jobId } }
        syncForegroundService()
    }

    fun stopJob(jobId: String) {
        val cb = stopCallbacks.remove(jobId)
        cb?.invoke()
        _jobs.update { list -> list.filterNot { it.id == jobId } }
        syncForegroundService()
    }

    fun stopAllBackgroundJobs() {
        val bgIds = _jobs.value.filter { it.isBackgroundService }.map { it.id }
        bgIds.forEach { id ->
            stopCallbacks.remove(id)?.invoke()
        }
        _jobs.update { list -> list.filterNot { it.isBackgroundService } }
        syncForegroundService()
    }

    fun stopAllJobs() {
        val allIds = _jobs.value.map { it.id }
        allIds.forEach { id ->
            stopCallbacks.remove(id)?.invoke()
        }
        _jobs.value = emptyList()
        syncForegroundService()
    }

    private fun syncForegroundService() {
        val bgJobs = _jobs.value.filter { it.isBackgroundService }
        pendingStartRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingStartRunnable = null

        if (bgJobs.isNotEmpty()) {
            val primary = bgJobs.last()
            val title = if (bgJobs.size == 1) {
                "${primary.name} ishlamoqda"
            } else {
                "${bgJobs.size} ta Python jarayon faol"
            }
            val desc = primary.detectedUrl
                ?: "24/7 orqa fon rejimi • To‘xtatish uchun bosing"

            val startAction = Runnable {
                // Re-check right before starting so instant-exiting scripts never start FGS
                val stillActive = _jobs.value.any { it.isBackgroundService }
                if (!stillActive) return@Runnable
                val intent = Intent(context, BotRunnerService::class.java).apply {
                    action = BotRunnerService.ACTION_START_OR_UPDATE
                    putExtra(BotRunnerService.EXTRA_TITLE, title)
                    putExtra(BotRunnerService.EXTRA_TEXT, desc)
                }
                runCatching {
                    ContextCompat.startForegroundService(context, intent)
                }
            }

            if (BotRunnerService.isServiceRunning) {
                startAction.run()
            } else {
                pendingStartRunnable = startAction
                mainHandler.postDelayed(startAction, 400L)
            }
        } else {
            if (BotRunnerService.isServiceRunning) {
                val intent = Intent(context, BotRunnerService::class.java).apply {
                    action = BotRunnerService.ACTION_STOP_SERVICE
                }
                runCatching {
                    context.stopService(intent)
                }
            }
        }
    }
}
