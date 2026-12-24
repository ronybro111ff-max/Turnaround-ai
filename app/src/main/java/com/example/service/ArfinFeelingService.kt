package com.example.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.BatteryManager
import android.os.IBinder
import android.util.Log
import com.example.ai.ArfinEmotionEngine
import com.example.core.ArfinRuntimeContainer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Calendar

/**
 * Automatic background Feeling / Emotion Service for ARFIN AI.
 * Continuously adjusts ARFIN's mood based on time of day, battery level,
 * recent conversation activity, and natural emotional cooling/recovery.
 * Runs cleanly without intrusive foreground notification spam.
 */
class ArfinFeelingService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var tickJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        startFeelingLoop()
        return START_STICKY
    }

    private fun startFeelingLoop() {
        if (tickJob?.isActive == true) return
        _isRunning.value = true
        val runtime = ArfinRuntimeContainer.getInstance(applicationContext)
        runtime.startAutoFeelingLoop()

        // Keep service lightweight & mirror runtime state without duplicate ticking
        tickJob = serviceScope.launch {
            runtime.latestSettings.collect { settings ->
                if (!settings.autoFeelingServiceEnabled) {
                    _lastAutoNote.value = "Manual mood mode"
                } else {
                    val profile = ArfinEmotionEngine.profileForMood(
                        settings.emotionMood,
                        settings.emotionScore,
                        settings.emotionReason
                    )
                    _lastAutoNote.value = "${profile.emoji} ${profile.bengaliLabel} (${profile.score})"
                }
            }
        }
    }

    override fun onDestroy() {
        tickJob?.cancel()
        serviceScope.cancel()
        _isRunning.value = false
        super.onDestroy()
    }

    companion object {
        private const val TAG = "ArfinFeelingService"
        private const val TICK_INTERVAL_MS = 60_000L
        const val ACTION_STOP = "com.example.action.STOP_FEELING_SERVICE"

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        private val _lastAutoNote = MutableStateFlow("Auto active")
        val lastAutoNote: StateFlow<String> = _lastAutoNote.asStateFlow()

        fun start(context: Context) {
            runCatching {
                context.startService(Intent(context, ArfinFeelingService::class.java))
            }.onFailure {
                // On strict background start limits, ArfinRuntimeContainer's in-process loop still keeps running.
                Log.w(TAG, "Service start deferred; in-process auto loop active: ${it.message}")
            }
        }

        fun stop(context: Context) {
            runCatching {
                context.startService(Intent(context, ArfinFeelingService::class.java).setAction(ACTION_STOP))
            }
        }
    }
}
