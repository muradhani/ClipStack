package com.example.clipstack.feature.editor

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.channels.SendChannel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipInputStream

private const val TAG = "TranscriptionManager"

class TranscriptionException(message: String, cause: Throwable? = null) : Exception(message, cause)

data class TranscriptSegment(
    val text: String,
    val startMs: Long,
    val endMs: Long,
)

sealed class TranscriptionState {
    object Idle : TranscriptionState()
    data class Processing(val status: String, val progress: Float) : TranscriptionState()
    data class Success(val segments: List<TranscriptSegment>) : TranscriptionState()
    data class Error(val message: String) : TranscriptionState()
}

enum class TranscriptLanguage(val label: String, val modelDir: String, val modelUrl: String) {
    AUTO("Auto-detect", "", ""),
    ARABIC("العربية (Arabic)", "vosk-model-ar-mgb2-0.4",
        "https://alphacephei.com/vosk/models/vosk-model-ar-mgb2-0.4.zip"),
    ENGLISH("English", "vosk-model-en-us-0.22-lgraph",
        "https://alphacephei.com/vosk/models/vosk-model-en-us-0.22-lgraph.zip"),
    FRENCH("Français", "vosk-model-small-fr-0.22",
        "https://alphacephei.com/vosk/models/vosk-model-small-fr-0.22.zip"),
    SPANISH("Español", "vosk-model-small-es-0.42",
        "https://alphacephei.com/vosk/models/vosk-model-small-es-0.42.zip"),
    MULTILINGUAL("Multilingual (EN, AR, ...)", "vosk-model-multilingual-20-q4",
        "https://alphacephei.com/vosk/models/vosk-model-multilingual-20-q4.zip"),
    AI_GEMINI("AI Gemini (Highest Accuracy)", "", ""),
    
    // Small models for fast detection
    DETECTION_EN("Detection EN", "vosk-model-small-en-us-0.15", "https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip"),
    DETECTION_AR("Detection AR", "vosk-model-small-ar-0.3", "https://alphacephei.com/vosk/models/vosk-model-small-ar-0.3.zip")
}

/**
 * Checks if the Vosk model for a language is fully downloaded and extracted.
 */
fun isModelDownloaded(context: Context, language: TranscriptLanguage): Boolean {
    if (language == TranscriptLanguage.AUTO) return false
    if (language == TranscriptLanguage.AI_GEMINI) return true
    val modelDir = File(context.filesDir, language.modelDir)
    val successMarker = File(modelDir, ".success")
    return modelDir.exists() && modelDir.isDirectory && successMarker.exists()
}

class TranscriptionManager(private val context: Context) {

    private val _state = MutableStateFlow<TranscriptionState>(TranscriptionState.Idle)
    val state: StateFlow<TranscriptionState> = _state.asStateFlow()

    private val geminiManager = GeminiTranscriptionManager(context)

    fun reset() {
        _state.value = TranscriptionState.Idle
    }

    private fun updateStatus(status: String, progress: Float) {
        _state.update { TranscriptionState.Processing(status, progress) }
    }

    suspend fun startTranscription(videoUri: Uri, language: TranscriptLanguage) = coroutineScope {
        if (language == TranscriptLanguage.AI_GEMINI) {
            startGeminiTranscription(videoUri)
            return@coroutineScope
        }

        val finalLanguage = if (language == TranscriptLanguage.AUTO) {
            updateStatus("Detecting language...", 0.1f)
            detectLanguage(context, videoUri) { p ->
                updateStatus("Detecting language...", 0.1f + p * 0.4f)
            }
        } else {
            language
        }

        updateStatus("Initializing speech model...", 0.5f)
        val segments = mutableListOf<TranscriptSegment>()
        val audioChannel = Channel<ByteArray>(capacity = 10)

        launch(Dispatchers.IO) {
            try {
                streamAudioFromVideo(context, videoUri, audioChannel)
            } finally {
                audioChannel.close()
            }
        }

        transcribeWithVosk(
            context = context,
            audioChannel = audioChannel,
            language = finalLanguage,
            durationUs = resolveAudioDurationUs(videoUri),
            onSegment = { seg ->
                segments.add(seg)
            },
            onProgress = { p ->
                val totalProgress = 0.5f + p * 0.5f
                val status = if (p > 0.7f) "Analyzing speech..." else "Processing audio..."
                updateStatus(status, totalProgress)
            },
            onError = { err ->
                _state.value = TranscriptionState.Error(err)
            }
        )

        if (_state.value !is TranscriptionState.Error) {
            _state.value = TranscriptionState.Success(segments)
        }
    }

    private fun resolveAudioDurationUs(videoUri: Uri): Long {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(context, videoUri, null)
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                if (format.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                    return format.getLong(MediaFormat.KEY_DURATION)
                }
            }
            -1L
        } catch (error: IllegalArgumentException) {
            Log.w(TAG, "Could not resolve audio duration", error)
            -1L
        } catch (error: IllegalStateException) {
            Log.w(TAG, "Could not resolve audio duration", error)
            -1L
        } finally {
            extractor.release()
        }
    }

    private suspend fun streamAudioFromVideo(
        context: Context,
        videoUri: Uri,
        channel: SendChannel<ByteArray>,
        maxDurationUs: Long = -1
    ) = withContext(Dispatchers.IO) {
        val targetRate = 16000
        var extractor: MediaExtractor? = null
        var codec: MediaCodec? = null
        try {
            extractor = MediaExtractor()
            extractor.setDataSource(context, videoUri, null)

            var audioTrack = -1
            var trackFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                if (fmt.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                    audioTrack = i
                    trackFormat = fmt
                    break
                }
            }
            if (audioTrack < 0 || trackFormat == null) return@withContext

            extractor.selectTrack(audioTrack)
            val mime = trackFormat.getString(MediaFormat.KEY_MIME)!!
            val codecList = MediaCodecList(MediaCodecList.ALL_CODECS)
            val codecName = codecList.findDecoderForFormat(trackFormat)
            codec = if (codecName != null) MediaCodec.createByCodecName(codecName) else MediaCodec.createDecoderByType(mime)
            codec.configure(trackFormat, null, null, 0)
            codec.start()

            val bufferInfo = MediaCodec.BufferInfo()
            var inputEos = false
            var outputEos = false
            
            // These will be updated from the actual codec output format
            var currentRate = trackFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var currentChannels = trackFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var isPcmFloat = false
            var ratio = currentRate.toDouble() / targetRate

            var srcFrameIdx = 0L
            var outFrameIdx = 0L
            var accumulator = 0.0
            var accumCount = 0
            val writeBuf = ByteBuffer.allocate(8192).order(ByteOrder.LITTLE_ENDIAN)
            var totalBytesSent = 0

            suspend fun processFrame(avgSample: Int) {
                accumulator += avgSample
                accumCount++
                srcFrameIdx++
                
                val nextBoundary = ((outFrameIdx + 1) * ratio).toLong()
                if (srcFrameIdx >= nextBoundary) {
                    val finalSample = if (accumCount > 0) (accumulator / accumCount).toInt().coerceIn(-32768, 32767).toShort() else 0.toShort()
                    writeBuf.putShort(finalSample)
                    outFrameIdx++
                    accumulator = 0.0
                    accumCount = 0
                    
                    if (writeBuf.position() >= writeBuf.capacity()) {
                        val chunk = writeBuf.array().copyOf()
                        channel.send(chunk)
                        totalBytesSent += chunk.size
                        writeBuf.clear()
                    }
                }
            }

            while (!outputEos) {
                if (!inputEos) {
                    val inIdx = codec.dequeueInputBuffer(10000)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)!!
                        val size = extractor.readSampleData(inBuf, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputEos = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(bufferInfo, 10000)
                if (outIdx >= 0) {
                    if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputEos = true
                    
                    if (bufferInfo.size > 0) {
                        val outBuf = codec.getOutputBuffer(outIdx)!!
                        outBuf.position(bufferInfo.offset)
                        outBuf.limit(bufferInfo.offset + bufferInfo.size)

                        if (isPcmFloat) {
                            val floatBuf = outBuf.asFloatBuffer()
                            while (floatBuf.hasRemaining()) {
                                var sum = 0f
                                var actualChannels = 0
                                for (ch in 0 until currentChannels) {
                                    if (floatBuf.hasRemaining()) {
                                        sum += floatBuf.get()
                                        actualChannels++
                                    }
                                }
                                if (actualChannels > 0) {
                                    processFrame((sum / actualChannels * 32767f).toInt())
                                }
                            }
                        } else {
                            val shortBuf = outBuf.asShortBuffer()
                            while (shortBuf.hasRemaining()) {
                                var sum = 0
                                var actualChannels = 0
                                for (ch in 0 until currentChannels) {
                                    if (shortBuf.hasRemaining()) {
                                        sum += shortBuf.get()
                                        actualChannels++
                                    }
                                }
                                if (actualChannels > 0) {
                                    processFrame(sum / actualChannels)
                                }
                            }
                        }
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                } else if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val newFormat = codec.outputFormat
                    currentRate = newFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    currentChannels = newFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    isPcmFloat = newFormat.containsKey(MediaFormat.KEY_PCM_ENCODING) && 
                                 newFormat.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                    ratio = currentRate.toDouble() / targetRate
                    Log.d(TAG, "Decoder format updated: ${currentRate}Hz, ${currentChannels}ch, float: $isPcmFloat")
                }
            }

            if (writeBuf.position() > 0) {
                channel.send(writeBuf.array().copyOfRange(0, writeBuf.position()))
                totalBytesSent += writeBuf.position()
            }
            Log.d(TAG, "Audio extraction complete. Sent $totalBytesSent bytes (~${totalBytesSent / 32000}s at 16kHz)")
        } catch (error: IllegalArgumentException) {
            Log.e(TAG, "Audio extraction failed", error)
        } catch (error: IllegalStateException) {
            Log.e(TAG, "Audio extraction failed", error)
        } finally {
            codec?.runCatching { stop() }
            codec?.release()
            extractor?.release()
        }
    }

    private suspend fun startGeminiTranscription(videoUri: Uri) = coroutineScope {
        try {
            Log.d(TAG, "Starting Gemini transcription for $videoUri")
            updateStatus("Preparing extraction...", 0.05f)

            val durationUs = resolveAudioDurationUs(videoUri)

            Log.d(TAG, "Video duration: ${durationUs / 1_000_000f}s")
            updateStatus("Extracting audio...", 0.1f)

            val audioData = mutableListOf<ByteArray>()
            val audioChannel = Channel<ByteArray>(capacity = 50)

            val extractionJob = launch(Dispatchers.IO) {
                try {
                    streamAudioFromVideo(context, videoUri, audioChannel)
                } finally {
                    audioChannel.close()
                    Log.d(TAG, "Audio channel closed")
                }
            }

            withContext(Dispatchers.Default) {
                var lastLogTime = 0L
                for (chunk in audioChannel) {
                    audioData.add(chunk)
                    
                    val now = System.currentTimeMillis()
                    if (now - lastLogTime > 200) { // Update UI every 200ms
                        if (durationUs > 0) {
                            val secondsExtracted = (audioData.sumOf { it.size.toLong() } / (16000 * 2)).toFloat()
                            val totalSeconds = durationUs / 1_000_000f
                            val progress = (secondsExtracted / totalSeconds).coerceIn(0f, 1f)
                            updateStatus("Extracting audio... (${secondsExtracted.toInt()}s)", 0.1f + progress * 0.4f)
                        } else {
                            updateStatus("Extracting audio...", 0.1f + (audioData.size % 100) * 0.001f)
                        }
                        lastLogTime = now
                    }
                }
            }
            extractionJob.join()

            if (audioData.isEmpty()) {
                Log.e(TAG, "No audio data extracted")
                _state.value = TranscriptionState.Error("No audio track found in this video.")
                return@coroutineScope
            }

            Log.d(TAG, "Starting Gemini API call with ${audioData.size} chunks")
            val segments = geminiManager.transcribe(audioData) { status, progress ->
                updateStatus(status, progress)
            }

            Log.d(TAG, "Transcription finished: ${segments.size} segments")
            _state.value = TranscriptionState.Success(segments)
        } catch (error: GeminiTranscriptionException) {
            Log.e(TAG, "Gemini transcription failed", error)
            _state.value = TranscriptionState.Error(error.message ?: "Gemini transcription failed.")
        }
    }

    private suspend fun detectLanguage(
        context: Context,
        videoUri: Uri,
        onProgress: (Float) -> Unit,
    ): TranscriptLanguage = withContext(Dispatchers.IO) {
        val candidates = listOf(
            TranscriptLanguage.DETECTION_EN to TranscriptLanguage.ENGLISH,
            TranscriptLanguage.DETECTION_AR to TranscriptLanguage.ARABIC
        )
        var bestLang = TranscriptLanguage.ENGLISH
        var bestWordCount = 0

        for ((idx, pair) in candidates.withIndex()) {
            val (detLang, finalLang) = pair
            val progressBase = idx.toFloat() / candidates.size
            onProgress(progressBase)
            val modelDir = ensureVoskModel(context, detLang) { p ->
                onProgress(progressBase + p * (1f / candidates.size))
            } ?: continue
            try {
                val model = Model(modelDir.absolutePath)
                val recognizer = Recognizer(model, 16000f)
                val detectionChannel = Channel<ByteArray>(20)
                
                launch {
                    streamAudioFromVideo(context, videoUri, detectionChannel, maxDurationUs = 5_000_000)
                    detectionChannel.close()
                }

                var totalText = ""
                for (buffer in detectionChannel) {
                    if (recognizer.acceptWaveForm(buffer, buffer.size)) {
                        totalText += JSONObject(recognizer.result).optString("text", "") + " "
                    }
                }
                totalText += JSONObject(recognizer.finalResult).optString("text", "")
                
                val wordCount = totalText.split(" ").count { it.isNotBlank() }
                recognizer.close()
                model.close()
                if (wordCount > bestWordCount) {
                    bestWordCount = wordCount
                    bestLang = finalLang
                }
            } catch (error: IOException) {
                Log.w(TAG, "Detection failed for ${detLang.label}", error)
            } catch (error: IllegalArgumentException) {
                Log.w(TAG, "Detection failed for ${detLang.label}", error)
            } catch (error: IllegalStateException) {
                Log.w(TAG, "Detection failed for ${detLang.label}", error)
            }
        }
        bestLang
    }

    private suspend fun ensureVoskModel(
        context: Context,
        language: TranscriptLanguage,
        onProgress: (Float) -> Unit
    ): File? = withContext(Dispatchers.IO) {
        val modelDir = File(context.filesDir, language.modelDir)
        val successMarker = File(modelDir, ".success")
        if (modelDir.exists() && modelDir.isDirectory && successMarker.exists()) return@withContext modelDir
        if (modelDir.exists()) modelDir.deleteRecursively()
        try {
            onProgress(0.05f)
            val url = URL(language.modelUrl)
            val conn = url.openConnection()
            conn.connectTimeout = 15000
            conn.readTimeout = 60000
            val totalSize = conn.contentLength.toLong()
            val input = BufferedInputStream(conn.getInputStream())
            val zipFile = File(context.cacheDir, "vosk_${language.modelDir}.zip")
            FileOutputStream(zipFile).use { fos ->
                val buffer = ByteArray(8192)
                var bytesRead: Long = 0
                var len: Int
                while (input.read(buffer).also { len = it } != -1) {
                    fos.write(buffer, 0, len)
                    bytesRead += len
                    if (totalSize > 0) onProgress(0.05f + (bytesRead.toFloat() / totalSize) * 0.6f)
                }
            }
            input.close()
            onProgress(0.65f)
            modelDir.mkdirs()
            ZipInputStream(FileInputStream(zipFile)).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    val name = entry.name
                    val relativePath = if (name.contains("/")) name.substringAfter("/") else name
                    if (relativePath.isNotEmpty()) {
                        val outFile = File(modelDir, relativePath)
                        if (entry.isDirectory) outFile.mkdirs()
                        else {
                            outFile.parentFile?.mkdirs()
                            FileOutputStream(outFile).use { zis.copyTo(it) }
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
            successMarker.createNewFile()
            zipFile.delete()
            onProgress(0.7f)
            modelDir
        } catch (error: IOException) {
            Log.e(TAG, "Failed to download Vosk model", error)
            if (modelDir.exists()) modelDir.deleteRecursively()
            null
        } catch (error: IllegalArgumentException) {
            Log.e(TAG, "Failed to download Vosk model", error)
            if (modelDir.exists()) modelDir.deleteRecursively()
            null
        } catch (error: IllegalStateException) {
            Log.e(TAG, "Failed to download Vosk model", error)
            if (modelDir.exists()) modelDir.deleteRecursively()
            null
        }
    }

    private suspend fun transcribeWithVosk(
        context: Context,
        audioChannel: ReceiveChannel<ByteArray>,
        language: TranscriptLanguage,
        durationUs: Long,
        onSegment: (TranscriptSegment) -> Unit,
        onProgress: (Float) -> Unit,
        onError: (String) -> Unit,
    ) = withContext(Dispatchers.IO) {
        try {
            val modelDir = ensureVoskModel(context, language) { p -> onProgress(p) }
            if (modelDir == null || !modelDir.exists()) {
                onError("Failed to download speech model. Check internet connection.")
                return@withContext
            }
            val model = Model(modelDir.absolutePath)
            val recognizer = Recognizer(model, 16000f)
            recognizer.setWords(true)

            var bytesProcessed = 0L
            val totalBytes = if (durationUs > 0) (durationUs / 1_000_000.0 * 16000 * 2).toLong() else -1L

            for (buffer in audioChannel) {
                if (recognizer.acceptWaveForm(buffer, buffer.size)) {
                    parseVoskResult(recognizer.result, onSegment)
                }
                bytesProcessed += buffer.size
                if (totalBytes > 0) {
                    onProgress(0.75f + (bytesProcessed.toFloat() / totalBytes).coerceIn(0f, 1f) * 0.2f)
                }
            }

            parseVoskResult(recognizer.finalResult, onSegment)
            recognizer.close()
            model.close()
        } catch (error: IOException) {
            Log.e(TAG, "Vosk transcription failed", error)
            onError("Transcription failed: ${error.message}")
        } catch (error: IllegalArgumentException) {
            Log.e(TAG, "Vosk transcription failed", error)
            onError("Transcription failed: ${error.message}")
        } catch (error: IllegalStateException) {
            Log.e(TAG, "Vosk transcription failed", error)
            onError("Transcription failed: ${error.message}")
        }
    }

    private fun parseVoskResult(json: String, onSegment: (TranscriptSegment) -> Unit) {
        try {
            val obj = JSONObject(json)
            val text = obj.optString("text", "")
            if (text.isBlank()) return
            val resultArray = obj.optJSONArray("result")
            if (resultArray != null && resultArray.length() > 0) {
                var segStartMs = -1L
                var segEndMs = 0L
                val segWords = mutableListOf<String>()
                for (i in 0 until resultArray.length()) {
                    val word = resultArray.getJSONObject(i)
                    val wordText = word.getString("word")
                    val startSec = word.getDouble("start")
                    val endSec = word.getDouble("end")
                    val startMs = (startSec * 1000).toLong()
                    val endMs = (endSec * 1000).toLong()
                    if (segStartMs < 0) segStartMs = startMs
                    segWords.add(wordText)
                    segEndMs = endMs
                    if (endMs - segStartMs >= 5000 || i == resultArray.length() - 1) {
                        onSegment(TranscriptSegment(segWords.joinToString(" "), segStartMs, segEndMs))
                        segWords.clear()
                        segStartMs = -1L
                    }
                }
            } else {
                // If word-level timing is missing, use a fallback duration based on text length
                // 150ms per word is a reasonable estimate for subtitles.
                val estimatedDuration = (text.split(" ").size * 150L).coerceAtLeast(1000L)
                onSegment(TranscriptSegment(text, 0, estimatedDuration))
            }
        } catch (error: org.json.JSONException) {
            Log.w(TAG, "Failed to parse Vosk result", error)
        }
    }
}
