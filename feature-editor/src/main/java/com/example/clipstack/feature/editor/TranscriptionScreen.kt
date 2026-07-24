package com.example.clipstack.feature.editor

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.foundation.rememberScrollState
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
import com.example.clipstack.core.renderer.VideoEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipInputStream

private const val TAG = "TranscriptionScreen"

data class TranscriptSegment(
    val text: String,
    val startMs: Long,
    val endMs: Long,
)

/**
 * Extracts audio from video as mono 16-bit 16kHz PCM WAV for speech recognition.
 * Streams directly to disk (constant memory). Handles stereo→mono downmix
 * and resamples to 16kHz (required by Vosk small models).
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
        if (audioTrack < 0 || audioFormat == null) {
            Log.e(TAG, "No audio track found in video")
            return@withContext null
        }

        extractor.selectTrack(audioTrack)
        val mime = audioFormat.getString(MediaFormat.KEY_MIME)!!
        val srcRate = audioFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        val channels = audioFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        Log.d(TAG, "Audio: $mime, ${srcRate}Hz, ${channels}ch")

        val codec = MediaCodec.createDecoderByType(mime)
        codec.configure(audioFormat, null, null, 0)
        codec.start()

        // Decode to raw mono PCM temp file at source rate, then resample
        val rawPcm = File(context.cacheDir, "transcribe_raw.pcm")
        val rawOut = FileOutputStream(rawPcm)
        var totalMonoSamples = 0L

        val bufferInfo = MediaCodec.BufferInfo()
        var eos = false
        var isPcmFloat = false

        // Check initial output format
        try {
            val outFmt = codec.outputFormat
            if (outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                isPcmFloat = outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
            }
        } catch (_: Exception) {}

        while (!eos) {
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

            val outIdx = codec.dequeueOutputBuffer(bufferInfo, 10000)
            when {
                outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    val fmt = codec.outputFormat
                    try {
                        if (fmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                            isPcmFloat = fmt.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                        }
                    } catch (_: Exception) {}
                    Log.d(TAG, "Audio output format: $fmt, float=$isPcmFloat")
                }
                outIdx >= 0 -> {
                    if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) eos = true
                    if (bufferInfo.size > 0) {
                        val outBuf = codec.getOutputBuffer(outIdx)!!
                        // Position buffer to where valid data starts
                        outBuf.position(bufferInfo.offset)
                        outBuf.limit(bufferInfo.offset + bufferInfo.size)
                        outBuf.order(ByteOrder.LITTLE_ENDIAN)

                        if (isPcmFloat) {
                            val numFloats = bufferInfo.size / 4
                            val numFrames = numFloats / channels
                            val writeBuf = ByteBuffer.allocate(numFrames * 2).order(ByteOrder.LITTLE_ENDIAN)
                            val floatBuf = outBuf.asFloatBuffer()
                            for (f in 0 until numFrames) {
                                var sum = 0f
                                for (ch in 0 until channels) sum += floatBuf.get()
                                val mono = sum / channels
                                writeBuf.putShort((mono * 32767f).toInt().coerceIn(-32768, 32767).toShort())
                            }
                            rawOut.write(writeBuf.array())
                            totalMonoSamples += numFrames
                        } else {
                            val numShorts = bufferInfo.size / 2
                            val numFrames = numShorts / channels
                            val writeBuf = ByteBuffer.allocate(numFrames * 2).order(ByteOrder.LITTLE_ENDIAN)
                            val shortBuf = outBuf.asShortBuffer()
                            for (f in 0 until numFrames) {
                                if (channels >= 2) {
                                    var sum = 0
                                    for (ch in 0 until channels) sum += shortBuf.get()
                                    writeBuf.putShort((sum / channels).toShort())
                                } else {
                                    writeBuf.putShort(shortBuf.get())
                                }
                            }
                            rawOut.write(writeBuf.array())
                            totalMonoSamples += numFrames
                        }
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                }
            }
        }

        rawOut.close()
        codec.stop()
        codec.release()
        extractor.release()

        if (totalMonoSamples == 0L) {
            Log.e(TAG, "No audio samples decoded")
            rawPcm.delete()
            return@withContext null
        }

        Log.d(TAG, "Raw PCM: $totalMonoSamples mono samples at ${srcRate}Hz")

        // Resample from srcRate to 16kHz with averaging anti-alias filter
        val targetRate = 16000
        val outputFile = File(context.cacheDir, "transcribe_audio.wav")

        if (srcRate == targetRate) {
            // No resampling needed — just add WAV header
            val totalBytes = totalMonoSamples * 2
            val fos2 = FileOutputStream(outputFile)
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            header.put("RIFF".toByteArray())
            header.putInt((36 + totalBytes).toInt())
            header.put("WAVE".toByteArray())
            header.put("fmt ".toByteArray())
            header.putInt(16)
            header.putShort(1)
            header.putShort(1)
            header.putInt(targetRate)
            header.putInt(targetRate * 2)
            header.putShort(2)
            header.putShort(16)
            header.put("data".toByteArray())
            header.putInt(totalBytes.toInt())
            fos2.write(header.array())
            // Copy raw PCM
            val copyBuf = ByteArray(8192)
            val rawFis = FileInputStream(rawPcm)
            var n: Int
            while (rawFis.read(copyBuf).also { n = it } > 0) {
                fos2.write(copyBuf, 0, n)
            }
            rawFis.close()
            fos2.close()
        } else {
            // Downsample using block-averaging (simple anti-alias)
            val ratio = srcRate.toDouble() / targetRate
            val resampledCount = (totalMonoSamples / ratio).toLong()
            val totalBytes = resampledCount * 2

            val fos2 = FileOutputStream(outputFile)
            // Write WAV header
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            header.put("RIFF".toByteArray())
            header.putInt((36 + totalBytes).toInt())
            header.put("WAVE".toByteArray())
            header.put("fmt ".toByteArray())
            header.putInt(16)
            header.putShort(1)
            header.putShort(1)
            header.putInt(targetRate)
            header.putInt(targetRate * 2)
            header.putShort(2)
            header.putShort(16)
            header.put("data".toByteArray())
            header.putInt(totalBytes.toInt())
            fos2.write(header.array())

            // Read source PCM in chunks, average blocks of 'ratio' samples
            val rawIn = FileInputStream(rawPcm)
            val readBuf = ByteArray(8192)
            val writeBuf = ByteBuffer.allocate(8192).order(ByteOrder.LITTLE_ENDIAN)
            var srcSampleIdx = 0L
            var outSampleIdx = 0L
            var accumulator = 0.0
            var accumCount = 0
            var leftover = ByteArray(0)

            while (true) {
                val bytesRead = rawIn.read(readBuf)
                if (bytesRead <= 0 && leftover.isEmpty()) break

                // Combine leftover byte with new data
                val combined: ByteArray
                val combinedLen: Int
                if (leftover.isNotEmpty()) {
                    combinedLen = leftover.size + (if (bytesRead > 0) bytesRead else 0)
                    combined = ByteArray(combinedLen)
                    leftover.copyInto(combined, 0)
                    if (bytesRead > 0) readBuf.copyInto(combined, leftover.size, 0, bytesRead)
                    leftover = ByteArray(0)
                } else {
                    combined = readBuf
                    combinedLen = bytesRead
                }

                // Handle odd byte
                val usableBytes = combinedLen - (combinedLen % 2)
                if (combinedLen % 2 == 1) {
                    leftover = byteArrayOf(combined[combinedLen - 1])
                }

                val bb = ByteBuffer.wrap(combined, 0, usableBytes).order(ByteOrder.LITTLE_ENDIAN)
                val samplesAvailable = usableBytes / 2

                for (i in 0 until samplesAvailable) {
                    val sample = bb.short.toInt()
                    accumulator += sample
                    accumCount++
                    srcSampleIdx++

                    // Check if we've accumulated enough source samples for one output sample
                    val nextBoundary = ((outSampleIdx + 1) * ratio).toLong()
                    if (srcSampleIdx >= nextBoundary && outSampleIdx < resampledCount) {
                        val avg = (accumulator / accumCount).toInt().coerceIn(-32768, 32767).toShort()
                        writeBuf.putShort(avg)
                        outSampleIdx++
                        accumulator = 0.0
                        accumCount = 0

                        // Flush write buffer when full
                        if (writeBuf.position() >= writeBuf.capacity() - 2) {
                            fos2.write(writeBuf.array(), 0, writeBuf.position())
                            writeBuf.clear()
                        }
                    }
                }

                if (bytesRead <= 0) break
            }

            // Flush remaining samples
            if (accumCount > 0 && outSampleIdx < resampledCount) {
                val avg = (accumulator / accumCount).toInt().coerceIn(-32768, 32767).toShort()
                writeBuf.putShort(avg)
            }
            if (writeBuf.position() > 0) {
                fos2.write(writeBuf.array(), 0, writeBuf.position())
            }

            rawIn.close()
            fos2.close()
        }

        rawPcm.delete()

        Log.d(TAG, "WAV written: ${outputFile.length()} bytes at ${targetRate}Hz")
        outputFile
    } catch (e: Exception) {
        Log.e(TAG, "Audio extraction failed", e)
        null
    }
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
}

/**
 * Auto-detects the language by trying Arabic and English on the first 10s of audio.
 * Returns whichever model produces more recognized words.
 */
private suspend fun detectLanguage(
    context: Context,
    wavFile: File,
    sampleRate: Int,
    onProgress: (Float) -> Unit,
): TranscriptLanguage = withContext(Dispatchers.IO) {
    val candidates = listOf(TranscriptLanguage.ARABIC, TranscriptLanguage.ENGLISH)
    var bestLang = TranscriptLanguage.ARABIC
    var bestWordCount = 0

    // Read first ~10 seconds of audio for detection
    val bytesPerSec = sampleRate * 2 // 16-bit mono
    val sampleBytes = (bytesPerSec * 10).toLong().coerceAtMost(wavFile.length() - 44)

    for ((idx, lang) in candidates.withIndex()) {
        val progressBase = idx.toFloat() / candidates.size * 0.6f
        onProgress(progressBase)

        val modelDir = ensureVoskModel(context, lang) { p ->
            onProgress(progressBase + p * (0.6f / candidates.size))
        } ?: continue

        try {
            val model = Model(modelDir.absolutePath)
            val recognizer = Recognizer(model, sampleRate.toFloat())

            val fis = FileInputStream(wavFile)
            fis.skip(44)
            val buffer = ByteArray(4096)
            var bytesRead = 0L
            var len: Int

            while (fis.read(buffer).also { len = it } != -1 && bytesRead < sampleBytes) {
                recognizer.acceptWaveForm(buffer, len)
                bytesRead += len
            }
            fis.close()

            val result = recognizer.finalResult
            val obj = JSONObject(result)
            val text = obj.optString("text", "")
            val wordCount = text.split(" ").count { it.isNotBlank() }

            recognizer.close()
            model.close()

            if (wordCount > bestWordCount) {
                bestWordCount = wordCount
                bestLang = lang
            }
        } catch (e: Exception) {
            Log.w(TAG, "Detection failed for ${lang.label}", e)
        }
    }

    onProgress(0.65f)
    bestLang
}

/**
 * Downloads and extracts the Vosk model if not already present.
 */
private suspend fun ensureVoskModel(
    context: Context,
    language: TranscriptLanguage,
    onProgress: (Float) -> Unit
): File? = withContext(Dispatchers.IO) {
    val modelDir = File(context.filesDir, language.modelDir)
    if (modelDir.exists() && modelDir.isDirectory && modelDir.listFiles()?.isNotEmpty() == true) {
        return@withContext modelDir
    }

    try {
        onProgress(0.05f)
        val url = URL(language.modelUrl)
        val conn = url.openConnection()
        conn.connectTimeout = 15000
        conn.readTimeout = 60000
        val totalSize = conn.contentLength.toLong()
        val input = BufferedInputStream(conn.getInputStream())
        val zipFile = File(context.cacheDir, "vosk-model.zip")
        
        // Download
        FileOutputStream(zipFile).use { fos ->
            val buffer = ByteArray(8192)
            var bytesRead: Long = 0
            var len: Int
            while (input.read(buffer).also { len = it } != -1) {
                fos.write(buffer, 0, len)
                bytesRead += len
                if (totalSize > 0) {
                    onProgress(0.05f + (bytesRead.toFloat() / totalSize) * 0.6f)
                }
            }
        }
        input.close()
        onProgress(0.65f)

        // Extract zip
        modelDir.mkdirs()
        ZipInputStream(FileInputStream(zipFile)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                // Strip the top-level directory from the zip
                val name = entry.name
                val relativePath = if (name.contains("/")) {
                    name.substringAfter("/")
                } else name
                
                if (relativePath.isNotEmpty()) {
                    val outFile = File(modelDir, relativePath)
                    if (entry.isDirectory) {
                        outFile.mkdirs()
                    } else {
                        outFile.parentFile?.mkdirs()
                        FileOutputStream(outFile).use { fos ->
                            zis.copyTo(fos)
                        }
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        zipFile.delete()
        onProgress(0.7f)
        modelDir
    } catch (e: Exception) {
        Log.e(TAG, "Failed to download Vosk model", e)
        null
    }
}

/**
 * Transcribes audio from the WAV file using Vosk (on-device, no microphone).
 * Reads PCM data directly from the file and feeds it to the Vosk recognizer.
 */
private suspend fun transcribeWithVosk(
    context: Context,
    wavFile: File,
    sampleRate: Int,
    language: TranscriptLanguage,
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

        onProgress(0.75f)
        val model = Model(modelDir.absolutePath)
        val recognizer = Recognizer(model, sampleRate.toFloat())
        recognizer.setWords(true)

        // Skip WAV header (44 bytes)
        val fis = FileInputStream(wavFile)
        fis.skip(44)

        val buffer = ByteArray(4096)
        val fileSize = wavFile.length() - 44
        var bytesProcessed = 0L
        var len: Int

        while (fis.read(buffer).also { len = it } != -1) {
            recognizer.acceptWaveForm(buffer, len)
            bytesProcessed += len
            onProgress(0.75f + (bytesProcessed.toFloat() / fileSize) * 0.2f)
        }
        fis.close()

        // Get final result
        val resultJson = recognizer.finalResult
        onProgress(0.98f)

        // Parse Vosk JSON result to extract words with timestamps
        parseVoskResult(resultJson, onSegment)

        recognizer.close()
        model.close()
        onProgress(1f)
    } catch (e: Exception) {
        Log.e(TAG, "Vosk transcription failed", e)
        onError("Transcription failed: ${e.message}")
    }
}

/**
 * Parses Vosk JSON result and groups words into timed segments.
 */
private fun parseVoskResult(json: String, onSegment: (TranscriptSegment) -> Unit) {
    try {
        val obj = JSONObject(json)
        val text = obj.optString("text", "")
        if (text.isBlank()) return

        // Try to parse word-level timestamps
        val resultArray = obj.optJSONArray("result")
        if (resultArray != null && resultArray.length() > 0) {
            // Group words into ~5-second segments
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

                // Create a segment roughly every 5 seconds or at punctuation
                if (endMs - segStartMs >= 5000 || i == resultArray.length() - 1) {
                    onSegment(TranscriptSegment(
                        text = segWords.joinToString(" "),
                        startMs = segStartMs,
                        endMs = segEndMs
                    ))
                    segWords.clear()
                    segStartMs = -1L
                }
            }
        } else {
            // No word timestamps - create a single segment
            onSegment(TranscriptSegment(text = text, startMs = 0, endMs = 0))
        }
    } catch (e: Exception) {
        Log.w(TAG, "Failed to parse Vosk result", e)
    }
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
    var statusText by remember { mutableStateOf("Select language and tap 'Generate'") }
    val segments = remember { mutableStateListOf<TranscriptSegment>() }
    var editingIndex by remember { mutableStateOf(-1) }
    var editText by remember { mutableStateOf("") }
    var selectedLanguage by remember { mutableStateOf(TranscriptLanguage.AUTO) }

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

                    // Language selector
                    Text("Language", color = colors.mu, fontSize = 12.sp)
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TranscriptLanguage.entries.forEach { lang ->
                            val isSelected = selectedLanguage == lang
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (isSelected) Violet else colors.s2,
                                modifier = Modifier.clickable { selectedLanguage = lang },
                            ) {
                                Text(
                                    lang.label,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    color = if (isSelected) Color.White else colors.mu,
                                    fontSize = 12.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                    maxLines = 1,
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    Button(
                        onClick = {
                            if (videoUri == null) {
                                statusText = "No video loaded"
                                return@Button
                            }
                            isProcessing = true
                            statusText = "Extracting audio from video..."
                            progress = 0f
                            scope.launch {
                                // Extract audio to WAV
                                val wavFile = extractAudioToWav(context, videoUri)
                                if (wavFile == null) {
                                    statusText = "Failed to extract audio"
                                    isProcessing = false
                                    return@launch
                                }

                                // Read sample rate from WAV header
                                val sampleRate = readWavSampleRate(wavFile)

                                // Determine language (auto-detect or manual)
                                val language = if (selectedLanguage == TranscriptLanguage.AUTO) {
                                    statusText = "Detecting language..."
                                    val detected = detectLanguage(context, wavFile, sampleRate) { p ->
                                        progress = p * 0.5f
                                    }
                                    statusText = "Detected: ${detected.label}"
                                    detected
                                } else {
                                    statusText = "Downloading ${selectedLanguage.label} model..."
                                    selectedLanguage
                                }
                                
                                // Transcribe using Vosk (file-based, no microphone)
                                transcribeWithVosk(
                                    context = context,
                                    wavFile = wavFile,
                                    sampleRate = sampleRate,
                                    language = language,
                                    onSegment = { seg ->
                                        segments.add(seg)
                                    },
                                    onProgress = { p ->
                                        progress = p
                                        if (p > 0.7f) {
                                            statusText = "Recognizing speech..."
                                        }
                                    },
                                    onError = { err ->
                                        statusText = err
                                        isProcessing = false
                                        wavFile.delete()
                                    },
                                )

                                // Done
                                isProcessing = false
                                statusText = if (segments.isEmpty()) {
                                    "No speech detected. Try a video with clear spoken audio."
                                } else {
                                    "${segments.size} subtitle segments generated"
                                }
                                wavFile.delete()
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

/** Reads sample rate from WAV file header (bytes 24-27). */
private fun readWavSampleRate(wavFile: File): Int {
    return try {
        val fis = FileInputStream(wavFile)
        val header = ByteArray(44)
        fis.read(header)
        fis.close()
        ByteBuffer.wrap(header, 24, 4).order(ByteOrder.LITTLE_ENDIAN).int
    } catch (_: Exception) {
        16000 // Default fallback
    }
}
