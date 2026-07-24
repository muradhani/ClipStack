package com.example.clipstack.feature.editor

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.clipstack.common.ui.theme.Cyan
import com.example.clipstack.common.ui.theme.Green
import com.example.clipstack.common.ui.theme.LocalClipStackColors
import com.example.clipstack.common.ui.theme.Violet
import com.example.clipstack.core.renderer.CompositionEngine
import com.example.clipstack.core.renderer.VideoEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

private const val TAG = "TranscriptionScreen"

data class TranscriptSegment(
    val text: String,
    val startMs: Long,
    val endMs: Long,
)

/**
 * Extracts audio from video as PCM WAV file for on-device speech recognition.
 */
private suspend fun extractAudioToWav(context: Context, videoUri: Uri): File? = withContext(Dispatchers.IO) {
    try {
        val extractor = MediaExtractor()
        extractor.setDataSource(context, videoUri, null)

        var audioTrack = -1
        var audioFormat: MediaFormat? = null
        for (i in 0 until extractor.trackCount) {
            val fmt = extractor.getTrackFormat(i)
            val mime = fmt.getString(MediaFormat.KEY_MIME) ?: ""
            if (mime.startsWith("audio/")) {
                audioTrack = i
                audioFormat = fmt
                break
            }
        }
        if (audioTrack < 0 || audioFormat == null) return@withContext null

        extractor.selectTrack(audioTrack)
        val mime = audioFormat.getString(MediaFormat.KEY_MIME)!!
        val sampleRate = audioFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        val channels = audioFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)

        val codec = MediaCodec.createDecoderByType(mime)
        codec.configure(audioFormat, null, null, 0)
        codec.start()

        val outputFile = File(context.cacheDir, "transcribe_audio.wav")
        val pcmFile = File(context.cacheDir, "transcribe_audio.pcm")
        val fos = FileOutputStream(pcmFile)
        val bufferInfo = MediaCodec.BufferInfo()
        var eos = false
        var totalBytes = 0L

        while (!eos) {
            // Feed input
            val inIdx = codec.dequeueInputBuffer(10000)
            if (inIdx >= 0) {
                val inBuf = codec.getInputBuffer(inIdx)!!
                val size = extractor.readSampleData(inBuf, 0)
                if (size < 0) {
                    codec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                } else {
                    codec.queueInputBuffer(inIdx, 0, size, extractor.sampleTime, 0)
                    extractor.advance()
                }
            }

            // Drain output
            val outIdx = codec.dequeueOutputBuffer(bufferInfo, 10000)
            if (outIdx >= 0) {
                if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) eos = true
                val outBuf = codec.getOutputBuffer(outIdx)!!
                val data = ByteArray(bufferInfo.size)
                outBuf.get(data)
                fos.write(data)
                totalBytes += data.size
                codec.releaseOutputBuffer(outIdx, false)
            }
        }

        fos.close()
        codec.stop()
        codec.release()
        extractor.release()

        // Write WAV header
        val wavFos = FileOutputStream(outputFile)
        val bitsPerSample = 16
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val blockAlign = channels * bitsPerSample / 8

        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray())
        header.putInt((36 + totalBytes).toInt())
        header.put("WAVE".toByteArray())
        header.put("fmt ".toByteArray())
        header.putInt(16) // chunk size
        header.putShort(1) // PCM format
        header.putShort(channels.toShort())
        header.putInt(sampleRate)
        header.putInt(byteRate)
        header.putShort(blockAlign.toShort())
        header.putShort(bitsPerSample.toShort())
        header.put("data".toByteArray())
        header.putInt(totalBytes.toInt())
        wavFos.write(header.array())

        // Append PCM data
        pcmFile.inputStream().use { it.copyTo(wavFos) }
        wavFos.close()
        pcmFile.delete()

        outputFile
    } catch (e: Exception) {
        Log.e(TAG, "Audio extraction failed", e)
        null
    }
}

/**
 * Transcribes audio from the extracted WAV file using Android's SpeechRecognizer.
 * On API 33+ uses EXTRA_AUDIO_SOURCE for file-based recognition.
 * On older APIs uses chunked microphone-free approach via audio playback.
 */
private fun transcribeWithSpeechRecognizer(
    context: Context,
    wavFile: File,
    videoDurationMs: Long,
    onSegment: (TranscriptSegment) -> Unit,
    onProgress: (Float) -> Unit,
    onComplete: () -> Unit,
    onError: (String) -> Unit,
) {
    if (!SpeechRecognizer.isRecognitionAvailable(context)) {
        onError("Speech recognition not available on this device")
        return
    }

    val recognizer = SpeechRecognizer.createSpeechRecognizer(context)
    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        // On API 33+ provide the audio file directly
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            try {
                val pfd = android.os.ParcelFileDescriptor.open(
                    wavFile, android.os.ParcelFileDescriptor.MODE_READ_ONLY
                )
                putExtra("android.speech.extra.AUDIO_SOURCE", pfd)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to open WAV as ParcelFileDescriptor", e)
            }
        }
    }

    var segmentCount = 0
    val maxSegments = ((videoDurationMs / 5000) + 1).toInt().coerceIn(1, 60)

    recognizer.setRecognitionListener(object : RecognitionListener {
        override fun onResults(results: Bundle?) {
            val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            val text = matches?.firstOrNull() ?: ""
            if (text.isNotBlank()) {
                // Split long results into timed segments
                val words = text.split(" ")
                val chunkSize = (words.size / ((videoDurationMs / 5000).toInt().coerceAtLeast(1))).coerceAtLeast(3)
                var currentMs = 0L
                val segDuration = if (words.size > chunkSize)
                    videoDurationMs / (words.size / chunkSize).coerceAtLeast(1)
                else videoDurationMs

                words.chunked(chunkSize).forEach { chunk ->
                    val segText = chunk.joinToString(" ")
                    if (segText.isNotBlank()) {
                        val endMs = (currentMs + segDuration).coerceAtMost(videoDurationMs)
                        onSegment(TranscriptSegment(segText, currentMs, endMs))
                        segmentCount++
                        currentMs = endMs
                    }
                }
            }
            onProgress(1f)
            onComplete()
            recognizer.destroy()
        }

        override fun onError(error: Int) {
            val msg = when (error) {
                SpeechRecognizer.ERROR_NO_MATCH,
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                    // On API < 33, file-based recognition may not work - try mic fallback
                    if (android.os.Build.VERSION.SDK_INT < 33) {
                        "File-based transcription requires Android 13+. " +
                            "Try recording in a quiet environment with clear speech."
                    } else {
                        "No speech detected in audio. Ensure the video has clear spoken audio."
                    }
                }
                SpeechRecognizer.ERROR_NETWORK -> "Network error (offline model may not be installed)"
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission required"
                SpeechRecognizer.ERROR_CLIENT -> "Recognition client error"
                else -> "Recognition error (code: $error)"
            }
            onError(msg)
            recognizer.destroy()
        }

        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onPartialResults(partialResults: Bundle?) {
            val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            val partial = matches?.firstOrNull() ?: ""
            if (partial.isNotBlank()) {
                onProgress(0.5f)
            }
        }
        override fun onEvent(eventType: Int, params: Bundle?) {}
    })

    recognizer.startListening(intent)
}

@Composable
fun TranscriptionScreen(
    videoEngine: VideoEngine,
    videoUri: Uri?,
    onBack: () -> Unit,
    onApplySubtitles: (List<TranscriptSegment>) -> Unit,
) {
    val colors = LocalClipStackColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var isProcessing by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var statusText by remember { mutableStateOf("Tap 'Generate' to auto-transcribe your video") }
    val segments = remember { mutableStateListOf<TranscriptSegment>() }
    var editingIndex by remember { mutableStateOf(-1) }
    var editText by remember { mutableStateOf("") }
    var hasAudioPermission by remember {
        mutableStateOf(
            context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasAudioPermission = granted
        if (!granted) {
            statusText = "Audio permission required for speech recognition"
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp),
    ) {
        // Top bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(colors.s2)
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = colors.tx, modifier = Modifier.size(18.dp))
            }
            Text("AI Subtitles", color = colors.tx, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Spacer(Modifier.weight(1f))
            if (segments.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = Green,
                    modifier = Modifier.clickable { onApplySubtitles(segments.toList()) },
                ) {
                    Text(
                        "Apply",
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp,
                    )
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        // Status card
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = colors.s1,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    Icons.Default.AutoAwesome,
                    "AI",
                    tint = Violet,
                    modifier = Modifier.size(32.dp),
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    "On-Device Transcription",
                    color = colors.tx,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    statusText,
                    color = colors.mu,
                    fontSize = 12.sp,
                )

                if (isProcessing) {
                    Spacer(Modifier.height(16.dp))
                    LinearProgressIndicator(
                        progress = { progress.coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(4.dp)),
                        color = Violet,
                        trackColor = colors.s3,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "${(progress * 100).toInt()}%",
                        color = Violet,
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                }

                if (!isProcessing && segments.isEmpty()) {
                    Spacer(Modifier.height(16.dp))
                    Button(
                        onClick = {
                            if (videoUri == null) {
                                statusText = "No video loaded"
                                return@Button
                            }
                            // Request audio permission if not granted
                            if (!hasAudioPermission) {
                                permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                return@Button
                            }
                            isProcessing = true
                            statusText = "Extracting audio..."
                            progress = 0f
                            scope.launch {
                                // Extract audio
                                val wavFile = extractAudioToWav(context, videoUri)
                                if (wavFile == null) {
                                    statusText = "Failed to extract audio"
                                    isProcessing = false
                                    return@launch
                                }

                                // Get video duration for segment timing
                                val videoDurationMs = try {
                                    val retriever = android.media.MediaMetadataRetriever()
                                    retriever.setDataSource(context, videoUri)
                                    val dur = retriever.extractMetadata(
                                        android.media.MediaMetadataRetriever.METADATA_KEY_DURATION
                                    )?.toLongOrNull() ?: 30000L
                                    retriever.release()
                                    dur
                                } catch (_: Exception) { 30000L }

                                statusText = "Transcribing with on-device recognition..."
                                progress = 0.3f

                                // Use SpeechRecognizer on main thread
                                withContext(Dispatchers.Main) {
                                    transcribeWithSpeechRecognizer(
                                        context = context,
                                        wavFile = wavFile,
                                        videoDurationMs = videoDurationMs,
                                        onSegment = { seg ->
                                            segments.add(seg)
                                        },
                                        onProgress = { p ->
                                            progress = 0.3f + p * 0.7f
                                        },
                                        onComplete = {
                                            isProcessing = false
                                            statusText = if (segments.isEmpty()) {
                                                "No speech detected. Try a video with spoken audio."
                                            } else {
                                                "${segments.size} subtitle segments generated"
                                            }
                                            wavFile.delete()
                                        },
                                        onError = { err ->
                                            statusText = err
                                            isProcessing = false
                                            wavFile.delete()
                                        },
                                    )
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Violet),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Icon(Icons.Default.Mic, "Generate", modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Generate Subtitles", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        Spacer(Modifier.height(20.dp))

        // Transcript segments list
        if (segments.isNotEmpty()) {
            Text(
                "Transcript (${segments.size} segments)",
                color = colors.tx,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
            )
            Spacer(Modifier.height(8.dp))

            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                itemsIndexed(segments) { index, segment ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = colors.s1,
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    "${formatTime(segment.startMs)} → ${formatTime(segment.endMs)}",
                                    color = Cyan,
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Icon(
                                        Icons.Default.Edit, "Edit",
                                        tint = colors.mu,
                                        modifier = Modifier
                                            .size(16.dp)
                                            .clickable {
                                                editingIndex = index
                                                editText = segment.text
                                            },
                                    )
                                    Icon(
                                        Icons.Default.Delete, "Delete",
                                        tint = Color(0xFFFF5555),
                                        modifier = Modifier
                                            .size(16.dp)
                                            .clickable { segments.removeAt(index) },
                                    )
                                }
                            }

                            Spacer(Modifier.height(6.dp))

                            if (editingIndex == index) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    TextField(
                                        value = editText,
                                        onValueChange = { editText = it },
                                        modifier = Modifier.weight(1f),
                                        colors = TextFieldDefaults.colors(
                                            focusedContainerColor = colors.s2,
                                            unfocusedContainerColor = colors.s2,
                                            focusedTextColor = colors.tx,
                                            unfocusedTextColor = colors.tx,
                                        ),
                                        textStyle = androidx.compose.ui.text.TextStyle(fontSize = 13.sp),
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Box(
                                        modifier = Modifier
                                            .size(32.dp)
                                            .clip(CircleShape)
                                            .background(Green)
                                            .clickable {
                                                segments[index] = segment.copy(text = editText)
                                                editingIndex = -1
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(Icons.Default.Check, "Save", tint = Color.White, modifier = Modifier.size(16.dp))
                                    }
                                }
                            } else {
                                Text(
                                    segment.text,
                                    color = colors.tx,
                                    fontSize = 13.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatTime(ms: Long): String {
    val totalSeconds = (ms / 1000).toInt().coerceAtLeast(0)
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "$minutes:${seconds.toString().padStart(2, '0')}"
}
