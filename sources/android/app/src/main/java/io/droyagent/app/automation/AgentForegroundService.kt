package io.droyagent.app.automation

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import io.droyagent.app.R
import java.util.UUID

/**
 * Foreground service hosting multi-step automation pipelines with:
 * - In-memory step passing to avoid Intent TransactionTooLargeException.
 * - SQLite WAL persistence per step via [PipelineStateStore] for crash-resume.
 * - Bounded PARTIAL_WAKE_LOCK released deterministically on finish/destroy.
 * - Live notification with explicit Stop action.
 */
class AgentForegroundService : Service() {
    private lateinit var orchestrator: AgentOrchestrator
    private lateinit var store: PipelineStateStore
    private var wakeLock: PowerManager.WakeLock? = null
    private var currentRunId: String? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        orchestrator = AgentOrchestrator(this)
        store = PipelineStateStore.getInstance(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == AutomationActions.ACTION_PIPELINE_STOP) {
            val id = currentRunId
            if (id != null) {
                store.updateStatus(id, PipelineStateStore.STATUS_STOPPED)
                emitDone(id, PipelineStateStore.STATUS_STOPPED, "")
            }
            shutdownService()
            return START_NOT_STICKY
        }

        val pending = pendingLaunch
        pendingLaunch = null
        if (pending == null || pending.steps.isEmpty()) {
            stopSelf()
            return START_NOT_STICKY
        }

        val runId = pending.runId
        currentRunId = runId
        startForegroundWithNotification(getString(R.string.native_pipeline_notif_starting))
        acquireBoundedWakeLock()

        if (pending.startIndex == 0) {
            store.createRun(runId, pending.title, pending.steps)
        } else {
            store.updateStatus(runId, PipelineStateStore.STATUS_RUNNING)
        }

        orchestrator.startPipeline(
            pipelineSteps = pending.steps,
            startIndex = pending.startIndex,
            initialPrevResult = pending.initialPrevResult,
            cb = object : AgentOrchestrator.Callback {
                override fun onStepStarted(stepIndex: Int, totalSteps: Int, description: String) {
                    updateNotification(getString(R.string.native_pipeline_notif_step, stepIndex + 1, totalSteps, description))
                }

                override fun onStepCompleted(stepIndex: Int, description: String, result: String) {
                    store.recordStepResult(runId, stepIndex, description, result)
                }

                override fun onPipelineFinished(finalResult: String) {
                    store.updateStatus(runId, PipelineStateStore.STATUS_COMPLETED, finalResult)
                    emitDone(runId, PipelineStateStore.STATUS_COMPLETED, finalResult)
                    shutdownService()
                }

                override fun onPipelineFailed(stepIndex: Int, reason: String) {
                    val msg = "Step ${stepIndex + 1} failed: $reason"
                    store.updateStatus(runId, PipelineStateStore.STATUS_FAILED, msg)
                    emitDone(runId, PipelineStateStore.STATUS_FAILED, msg)
                    shutdownService()
                }
            }
        )
        return START_NOT_STICKY
    }

    private fun startForegroundWithNotification(text: String) {
        val notification = buildNotification(text)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(text: String) {
        val mgr = getSystemService(NotificationManager::class.java) ?: return
        mgr.notify(NOTIFICATION_ID, buildNotification(text))
    }

    private fun buildNotification(content: String): Notification {
        val stopIntent = Intent(this, AgentForegroundService::class.java).apply {
            action = AutomationActions.ACTION_PIPELINE_STOP
        }
        val stopPending = PendingIntent.getService(
            this,
            0,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentTitle(getString(R.string.native_pipeline_title))
            .setContentText(content)
            .setStyle(NotificationCompat.BigTextStyle().bigText(content))
            .setOngoing(true)
            .addAction(android.R.drawable.ic_media_pause, getString(R.string.native_agent_stop_action), stopPending)
            .build()
    }

    private fun createNotificationChannel() {
        val mgr = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.native_pipeline_notif_channel),
            NotificationManager.IMPORTANCE_LOW
        )
        mgr.createNotificationChannel(channel)
    }

    private fun acquireBoundedWakeLock() {
        releaseWakeLock()
        val pm = getSystemService(PowerManager::class.java) ?: return
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "droy:pipeline_wakelock").apply {
            setReferenceCounted(false)
            acquire(MAX_WAKELOCK_MS)
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        wakeLock = null
    }

    private fun emitDone(runId: String, status: String, result: String) {
        sendBroadcast(Intent(AutomationActions.ACTION_PIPELINE_DONE).apply {
            setPackage(packageName)
            putExtra(AutomationActions.EXTRA_RUN_ID, runId)
            putExtra(AutomationActions.EXTRA_STATUS, status)
            putExtra(AutomationActions.EXTRA_RESULT, result)
        })
    }

    private fun shutdownService() {
        orchestrator.stopPipeline()
        releaseWakeLock()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        orchestrator.stopPipeline()
        releaseWakeLock()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private data class PendingLaunch(
        val runId: String,
        val title: String,
        val steps: List<PipelineStep>,
        val startIndex: Int,
        val initialPrevResult: String
    )

    companion object {
        private const val CHANNEL_ID = "droy_agent_pipeline"
        private const val NOTIFICATION_ID = 4107
        private const val MAX_WAKELOCK_MS = 10 * 60 * 1000L

        @Volatile private var pendingLaunch: PendingLaunch? = null

        fun start(context: Context, title: String, steps: List<PipelineStep>): String {
            val runId = "pipe_" + UUID.randomUUID().toString().take(8)
            pendingLaunch = PendingLaunch(runId, title, steps, 0, "")
            val intent = Intent(context, AgentForegroundService::class.java)
            context.startForegroundService(intent)
            return runId
        }

        fun resume(context: Context, record: PipelineRunRecord): Boolean {
            val steps = PipelineStep.listFromJson(record.stepsJson)
            if (steps.isEmpty()) return false
            val completedCount = record.stepResults.size
            if (completedCount >= steps.size) return false
            val lastOutput = record.stepResults.lastOrNull()?.result.orEmpty()
            pendingLaunch = PendingLaunch(record.runId, record.title, steps, completedCount, lastOutput)
            val intent = Intent(context, AgentForegroundService::class.java)
            context.startForegroundService(intent)
            return true
        }

        fun stop(context: Context) {
            val intent = Intent(context, AgentForegroundService::class.java).apply {
                action = AutomationActions.ACTION_PIPELINE_STOP
            }
            context.startService(intent)
        }
    }
}
