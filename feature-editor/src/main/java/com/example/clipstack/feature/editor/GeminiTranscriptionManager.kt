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
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

private const val TAG = "GeminiTranscription"
private const val GEMINI_API_KEY = "AQ.Ab8RN6J-0YW3vs_YL2eJAvSorcmLjmge3ATqQD_egP1HwKAFUg"
private const val USE_STUB = true // Set to true for testing without API limits

class GeminiTranscriptionManager(private val context: Context) {

    private val model = GenerativeModel(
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

    suspend fun transcribe(
        audioData: List<ByteArray>,
        onProgress: (String, Float) -> Unit
    ): List<TranscriptSegment> = withContext(Dispatchers.IO) {
        if (USE_STUB) {
            onProgress("Using stubbed transcription...", 0.5f)
            kotlinx.coroutines.delay(1500)
            return@withContext listOf(
                TranscriptSegment("بص يا باشا ده تجربة", 0, 2500),
                TranscriptSegment("this is a stubbed response", 2500, 5000),
                TranscriptSegment("للتأكد من عمل الواجهة", 5000, 8000)
            )
        }
        try {
            val totalBytes = audioData.sumOf { it.size }
            Log.d(TAG, "Audio data collected: $totalBytes bytes")

            if (totalBytes < 1000) {
                Log.w(TAG, "Audio data too small: $totalBytes bytes")
                return@withContext emptyList()
            }

            onProgress("Preparing audio for Gemini...", 0.6f)
            
            val tempWav = createTempWavFile(audioData)
            val audioBytes = tempWav.readBytes()
            tempWav.delete()

            Log.d(TAG, "Sending ${audioBytes.size} bytes to Gemini...")

            onProgress("Gemini is analyzing audio...", 0.8f)

            val prompt = """
                Transcribe the audio provided. 
                Spoken language: Arabic (Egyptian dialect) and English.
                
                Expected JSON format:
                [
                  {"text": "بص يا باشا", "start_ms": 0, "end_ms": 1500},
                  {"text": "this is amazing", "start_ms": 1500, "end_ms": 3000}
                ]
                
                Transcribe EVERY word spoken. Do not skip any part of the audio.
            """.trimIndent()

            val response = model.generateContent(
                content {
                    blob("audio/wav", audioBytes)
                    text(prompt)
                }
            )
            
            val jsonText = response.text?.trim()
            Log.d(TAG, "Gemini Raw Response: $jsonText")

            if (jsonText == null) {
                val blockReason = response.candidates.firstOrNull()?.finishReason
                val safetyRatings = response.candidates.firstOrNull()?.safetyRatings
                Log.w(TAG, "Gemini returned null text. Reason: $blockReason, Safety: $safetyRatings")
                throw Exception("AI blocked the content or failed to generate text (Reason: $blockReason)")
            }

            // Extract JSON array more robustly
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
        } catch (e: Exception) {
            Log.e(TAG, "Gemini transcription failed", e)
            throw e
        }
    }

    private fun createTempWavFile(audioData: List<ByteArray>): File {
        val totalBytes = audioData.sumOf { it.size }
        val tempFile = File(context.cacheDir, "gemini_upload.wav")
        FileOutputStream(tempFile).use { fos ->
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            header.put("RIFF".toByteArray())
            header.putInt(36 + totalBytes)
            header.put("WAVE".toByteArray())
            header.put("fmt ".toByteArray())
            header.putInt(16)
            header.putShort(1) // PCM
            header.putShort(1) // Mono
            header.putInt(16000) // Sample rate
            header.putInt(16000 * 2) // Byte rate
            header.putShort(2) // Block align
            header.putShort(16) // Bits per sample
            header.put("data".toByteArray())
            header.putInt(totalBytes)
            fos.write(header.array())
            
            for (chunk in audioData) {
                fos.write(chunk)
            }
        }
        return tempFile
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
        } catch (e: Exception) {
            Log.e(TAG, "Failed to parse Gemini JSON: $json", e)
            throw Exception("Failed to parse transcription results")
        }
        return segments
    }
}
