package com.example.clipstack.feature.editor

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Binder
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class TranscriptionService : Service() {

    private val binder = LocalBinder()
    private val serviceScope = CoroutineScope(Dispatchers.Main + Job())
    private lateinit var transcriptionManager: TranscriptionManager
    
    private val channelId = "transcription_channel"
    private val notificationId = 1001

    inner class LocalBinder : Binder() {
        fun getService(): TranscriptionService = this@TranscriptionService
    }

    override fun onCreate() {
        super.onCreate()
        transcriptionManager = TranscriptionManager(this)
        createNotificationChannel()
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val videoUri = intent?.getParcelableExtra<Uri>("video_uri")
        val language = intent?.getSerializableExtra("language") as? TranscriptLanguage
        
        if (videoUri != null && language != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    notificationId, 
                    createNotification("Starting transcription...", 0f),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                )
            } else {
                startForeground(notificationId, createNotification("Starting transcription...", 0f))
            }
            
            serviceScope.launch {
                transcriptionManager.state.collect { state ->
                    when (state) {
                        is TranscriptionState.Processing -> {
                            updateNotification(state.status, state.progress)
                        }
                        is TranscriptionState.Success -> {
                            stopForeground(STOP_FOREGROUND_DETACH)
                            stopSelf()
                        }
                        is TranscriptionState.Error -> {
                            updateNotification("Error: ${state.message}", 0f, true)
                            stopForeground(STOP_FOREGROUND_DETACH)
                            stopSelf()
                        }
                        else -> {}
                    }
                }
            }

            serviceScope.launch {
                transcriptionManager.startTranscription(videoUri, language)
            }
        }
        
        return START_NOT_STICKY
    }

    fun getTranscriptionState(): StateFlow<TranscriptionState> = transcriptionManager.state

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val name = "Transcription Service"
            val descriptionText = "Shows progress of AI subtitle generation"
            val importance = NotificationManager.IMPORTANCE_LOW
            val channel = NotificationChannel(channelId, name, importance).apply {
                description = descriptionText
            }
            val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            notificationManager.createNotificationChannel(channel)
        }
    }

    private fun createNotification(content: String, progress: Float, isError: Boolean = false): Notification {
        // In a real app, this would point to the MainActivity
        val pendingIntent = PendingIntent.getActivity(
            this, 0, Intent(), 
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val builder = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.stat_sys_download) // Use a better icon in production
            .setContentTitle("Generating Subtitles")
            .setContentText(content)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setContentIntent(pendingIntent)

        if (!isError) {
            builder.setProgress(100, (progress * 100).toInt(), false)
        }

        return builder.build()
    }

    private fun updateNotification(content: String, progress: Float, isError: Boolean = false) {
        val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.notify(notificationId, createNotification(content, progress, isError))
    }

    companion object {
        fun start(context: Context, videoUri: Uri, language: TranscriptLanguage) {
            val intent = Intent(context, TranscriptionService::class.java).apply {
                putExtra("video_uri", videoUri)
                putExtra("language", language)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }
}
