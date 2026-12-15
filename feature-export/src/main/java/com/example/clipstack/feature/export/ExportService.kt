package com.example.clipstack.feature.export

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
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.clipstack.data.SettingsRepository
import com.example.clipstack.core.export.TransformerExportTask
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File
import kotlin.coroutines.cancellation.CancellationException

/**
 * Runs a video export as a foreground service.
 *
 * Exports routinely take minutes, so running them in `viewModelScope` meant the
 * job died as soon as the user left the screen or backgrounded the app. Owning
 * the work here keeps it alive, and progress is published through
 * [ExportController] so the UI can reattach at any time.
 */
class ExportService : Service() {

    private val serviceScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var exportJob: Job? = null

    /** startId that owns the running job, so stopSelf never kills a newer start. */
    private var runningStartId: Int = -1

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            cancelExport(startId)
            return START_NOT_STICKY
        }

        // Track the newest start id: stopSelf(id) is a no-op unless the id
        // matches the most recent onStartCommand, so a duplicate start would
        // otherwise leave the service alive forever.
        runningStartId = startId

        // The service is started with startForegroundService(), so it must be
        // promoted promptly on every start path — including the ones that bail
        // out below — or the system raises a ForegroundServiceDidNotStartInTime
        // crash.
        if (!startForegroundCompat(buildNotification("Preparing export...", 0f, ongoing = true))) {
            // The platform refused the promotion (e.g. background start
            // restrictions). Surface it rather than running unprotected work.
            ExportController.publishError("Could not start export")
            stopSelf(startId)
            return START_NOT_STICKY
        }

        if (exportJob != null) {
            // A duplicate start for an export that is already running.
            return START_NOT_STICKY
        }

        val request = ExportController.consumeRequest()
        if (request == null) {
            // Nothing queued (e.g. the system restarted the service). Make sure
            // the UI is not left showing a progress bar for a job that will
            // never run.
            ExportController.clearIfStranded()
            stopForegroundCompat()
            stopSelf(startId)
            return START_NOT_STICKY
        }

        exportJob = serviceScope.launch {
            try {
                val task = TransformerExportTask(applicationContext, request.config, request.outputPath)
                task.execute { progress ->
                    ExportController.publishProgress(progress)
                    updateNotification(
                        buildNotification("Exporting video...", progress, ongoing = true)
                    )
                }
                ExportController.publishDone(request.outputPath)
                notifyTerminal("Export complete")
            } catch (cancellation: CancellationException) {
                File(request.outputPath).delete()
                throw cancellation
            } catch (error: Throwable) {
                Log.e(TAG, "Export failed", error)
                File(request.outputPath).delete()
                ExportController.publishError(error.message ?: "Export failed")
                notifyTerminal("Export failed")
            } finally {
                exportJob = null
                // Safety net: a cancelled job publishes no terminal state, and
                // the process-wide controller must never be stranded in
                // Exporting or every later export would be blocked.
                ExportController.clearIfStranded()
                stopForegroundCompat()
                stopSelf(runningStartId)
            }
        }

        return START_NOT_STICKY
    }

    private fun cancelExport(startId: Int) {
        runningStartId = startId
        val job = exportJob
        exportJob = null
        if (job == null) {
            // Cancel arrived after the job finished, or for a fresh service
            // instance whose predecessor is already gone. Clear the state so a
            // stranded progress bar cannot block future exports — but keep a
            // Done/Error result, which the user still needs.
            ExportController.clearIfStranded()
            stopForegroundCompat()
            stopSelf(startId)
            return
        }
        // Join on a scope that outlives this service's own teardown.
        CoroutineScope(Dispatchers.Main).launch {
            runCatching { job.cancelAndJoin() }
            ExportController.clearIfStranded()
            stopForegroundCompat()
            stopSelf(startId)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.coroutineContext[Job]?.cancel()
    }

    // region Notifications

    /** @return false if the platform refused to promote the service. */
    private fun startForegroundCompat(notification: Notification): Boolean = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            // mediaProcessing was introduced in API 35. Requesting it on API 34
            // throws InvalidForegroundServiceTypeException, because the value is
            // inlined at compile time and the platform does not know the type.
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
            )
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }.onFailure { Log.e(TAG, "startForeground rejected", it) }.isSuccess

    private fun stopForegroundCompat() {
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        runCatching {
            notificationManager().cancel(NOTIFICATION_ID)
            notificationManager().cancel(TERMINAL_NOTIFICATION_ID)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Video export",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Shows progress while a video is being exported"
            setShowBadge(false)
        }
        notificationManager().createNotificationChannel(channel)
    }

    private fun buildNotification(
        content: String,
        progress: Float,
        ongoing: Boolean
    ): Notification {
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle("Reelo")
            .setContentText(content)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOnlyAlertOnce(true)
            .setOngoing(ongoing)
            .setContentIntent(launchAppIntent())

        if (ongoing) {
            builder.setProgress(100, (progress * 100).toInt(), progress <= 0f)
            builder.addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                "Cancel",
                cancelIntent()
            )
        }
        return builder.build()
    }

    // The ongoing progress notification is required for a foreground service, but
    // the completion/failure alert honours the user's Notifications setting.
    private suspend fun notifyTerminal(text: String) {
        val enabled = runCatching {
            SettingsRepository(applicationContext).isNotificationsEnabled.first()
        }.getOrDefault(true)
        if (!enabled) return
        runCatching {
            notificationManager().notify(
                TERMINAL_NOTIFICATION_ID,
                buildNotification(text, 1f, ongoing = false)
            )
        }
    }

    private fun updateNotification(notification: Notification) {
        runCatching { notificationManager().notify(NOTIFICATION_ID, notification) }
    }

    private fun notificationManager() =
        getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    /** Reopens the app when the notification is tapped. */
    private fun launchAppIntent(): PendingIntent? {
        val launch = packageManager.getLaunchIntentForPackage(packageName)
            ?.apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP }
            ?: return null
        return PendingIntent.getActivity(
            this,
            0,
            launch,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private fun cancelIntent(): PendingIntent = PendingIntent.getService(
        this,
        1,
        Intent(this, ExportService::class.java).setAction(ACTION_CANCEL),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    // endregion

    companion object {
        private const val TAG = "ExportService"
        private const val CHANNEL_ID = "export_channel"
        private const val NOTIFICATION_ID = 2001
        private const val TERMINAL_NOTIFICATION_ID = 2002
        private const val ACTION_CANCEL = "com.example.clipstack.action.CANCEL_EXPORT"

        /** Starts an export for the request already staged in [ExportController]. */
        fun start(context: Context) {
            val intent = Intent(context, ExportService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun cancel(context: Context) {
            val intent = Intent(context, ExportService::class.java).setAction(ACTION_CANCEL)
            runCatching { context.startService(intent) }
        }
    }
}
