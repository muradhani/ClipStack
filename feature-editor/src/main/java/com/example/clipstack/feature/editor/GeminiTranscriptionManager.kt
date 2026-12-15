package com.example.clipstack.feature.editor

import android.content.Context
import android.net.Uri
import android.util.Log
import com.google.ai.client.generativeai.GenerativeModel
import com.google.ai.client.generativeai.type.BlockThreshold
import com.google.ai.client.generativeai.type.HarmCategory
import com.google.ai.client.generativeai.type.SafetySetting
import com.google.ai.client.generativeai.type.SerializationException
import com.google.ai.client.generativeai.type.content
import com.google.ai.client.generativeai.type.generationConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

private const val TAG = "GeminiTranscription"

/**
 * Injected at build time from `local.properties` (`GEMINI_API_KEY`) or the
 * `GEMINI_API_KEY` environment variable. Never hardcode a key here — the APK is
 * decompilable and any embedded key is effectively public.
 *
 * TODO: route transcription through a backend proxy so the key never ships in
 * the client at all. A build-time key is a stopgap, not a long-term answer.
 */
private val GEMINI_API_KEY: String = BuildConfig.GEMINI_API_KEY

/**
 * Returns canned segments instead of calling Gemini. Wired to a build config
 * field that is forced to `false` for release builds, so the stub can never
 * reach users.
 */
private val USE_STUB: Boolean = BuildConfig.USE_TRANSCRIPTION_STUB

class GeminiTranscriptionException(message: String, cause: Throwable? = null) : Exception(message, cause)

class GeminiTranscriptionManager(private val context: Context) {

    private val model by lazy {
        GenerativeModel(
            modelName = "gemini-flash-latest",
            apiKey = GEMINI_API_KEY,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                temperature = 0.1f
            },
            safetySettings = listOf(
                SafetySetting(HarmCategory.HARASSMENT, BlockThreshold.NONE),
                SafetySetting(HarmCategory.HATE_SPEECH, BlockThreshold.NONE),
                SafetySetting(HarmCategory.SEXUALLY_EXPLICIT, BlockThreshold.NONE),
                SafetySetting(HarmCategory.DANGEROUS_CONTENT, BlockThreshold.NONE)
            ),
            systemInstruction = content {
                text("You are a professional transcriber. Transcribe the audio exactly as spoken into a JSON array. " +
                     "Detect the language automatically (e.g. Arabic, English). " +
                     "If Arabic, maintain the dialect (Ammiya). " +
                     "Each segment should be 3-7 words. Output ONLY the JSON array.")
            }
        )
    }

    suspend fun transcribe(
        audioData: List<ByteArray>,
        onProgress: (String, Float) -> Unit
    ): List<TranscriptSegment> = withContext(Dispatchers.IO) {
        if (USE_STUB) {
            onProgress("Using stubbed transcription...", 0.5f)
            return@withContext listOf(
                TranscriptSegment("بص يا باشا ده تجربة", 0, 2500),
                TranscriptSegment("this is a stubbed response", 2500, 5000),
                TranscriptSegment("للتأكد من عمل الواجهة", 5000, 8000)
            )
        }

        if (GEMINI_API_KEY.isBlank()) {
            Log.e(TAG, "No Gemini API key configured")
            throw GeminiTranscriptionException(
                "Automatic captions are unavailable because no transcription key is configured."
            )
        }

        val totalBytes = audioData.sumOf { it.size }
        Log.d(TAG, "Audio data collected: $totalBytes bytes")

        if (totalBytes < 1000) {
            Log.w(TAG, "Audio data too small: $totalBytes bytes")
            return@withContext emptyList()
        }

        onProgress("Preparing audio for Gemini...", 0.6f)
        val audioBytes = createWavPayload(audioData)

        Log.d(TAG, "Sending ${audioBytes.size} bytes to Gemini...")

        onProgress("Gemini is analyzing audio...", 0.8f)

        val prompt = """
            Transcribe the audio provided. 
            Detect the spoken language(s) automatically and transcribe in the language
            actually spoken. Do not translate. If the speaker switches languages,
            keep each part in its original language.
            
            Expected JSON format (timestamps in milliseconds from the start of the audio):
            [
              {"text": "first few words", "start_ms": 0, "end_ms": 1500},
              {"text": "next few words", "start_ms": 1500, "end_ms": 3000}
            ]
            
            Transcribe EVERY word spoken. Do not skip any part of the audio.
            If there is no speech, return an empty array: [].
        """.trimIndent()

        val response = try {
            model.generateContent(
                content {
                    blob("audio/wav", audioBytes)
                    text(prompt)
                }
            )
        } catch (error: SerializationException) {
            Log.e(TAG, "Gemini serialization failed", error)
            throw GeminiTranscriptionException("Gemini could not encode the transcription request.", error)
        } catch (error: IllegalArgumentException) {
            Log.e(TAG, "Gemini request rejected", error)
            throw GeminiTranscriptionException("Gemini rejected the transcription request.", error)
        } catch (error: IllegalStateException) {
            Log.e(TAG, "Gemini request failed", error)
            throw GeminiTranscriptionException("Gemini could not complete the transcription request.", error)
        }
        
        val jsonText = response.text?.trim()
        Log.d(TAG, "Gemini Raw Response: $jsonText")

        if (jsonText == null) {
            val blockReason = response.candidates.firstOrNull()?.finishReason
            val safetyRatings = response.candidates.firstOrNull()?.safetyRatings
            Log.w(TAG, "Gemini returned null text. Reason: $blockReason, Safety: $safetyRatings")
            throw GeminiTranscriptionException("Gemini did not return transcription text (reason: $blockReason).")
        }

        val startIndex = jsonText.indexOf("[")
        val endIndex = jsonText.lastIndexOf("]")
        val cleanedJson = if (startIndex != -1 && endIndex != -1) {
            jsonText.substring(startIndex, endIndex + 1)
        } else {
            jsonText
        }

        val segments = parseGeminiResponse(cleanedJson)
        Log.d(TAG, "Parsed ${segments.size} segments")
        segments
    }

    private fun createWavPayload(audioData: List<ByteArray>): ByteArray {
        val totalBytes = audioData.sumOf { it.size }
        val tempFile = File(context.cacheDir, "gemini_upload.wav")
        try {
            FileOutputStream(tempFile).use { fos ->
                val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
                header.put("RIFF".toByteArray())
                header.putInt(36 + totalBytes)
                header.put("WAVE".toByteArray())
                header.put("fmt ".toByteArray())
                header.putInt(16)
                header.putShort(1)
                header.putShort(1)
                header.putInt(16000)
                header.putInt(16000 * 2)
                header.putShort(2)
                header.putShort(16)
                header.put("data".toByteArray())
                header.putInt(totalBytes)
                fos.write(header.array())

                for (chunk in audioData) {
                    fos.write(chunk)
                }
            }
            return tempFile.readBytes()
        } catch (error: IOException) {
            Log.e(TAG, "Failed to prepare WAV payload", error)
            throw GeminiTranscriptionException("Failed to prepare audio for Gemini.", error)
        } finally {
            tempFile.delete()
        }
    }

    private fun parseGeminiResponse(json: String): List<TranscriptSegment> {
        val segments = mutableListOf<TranscriptSegment>()
        try {
            val array = JSONArray(json)
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                segments.add(
                    TranscriptSegment(
                        text = obj.getString("text"),
                        startMs = obj.getLong("start_ms"),
                        endMs = obj.getLong("end_ms")
                    )
                )
            }
        } catch (error: JSONException) {
            Log.e(TAG, "Failed to parse Gemini JSON: $json", error)
            throw GeminiTranscriptionException("Gemini returned invalid transcription data.", error)
        }
        return segments
    }
}
