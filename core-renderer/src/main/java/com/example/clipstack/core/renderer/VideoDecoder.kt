package com.example.clipstack.core.renderer

import android.media.MediaCodec
import android.media.MediaFormat
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface
import com.example.clipstack.core.media.VideoExtractor

/**
 * Manages MediaCodec to decode video frames into a provided Surface.
 */
class VideoDecoder(
    private val extractor: VideoExtractor,
    private val outputSurface: Surface
) {
    private var decoder: MediaCodec? = null
    private val TIMEOUT_US = 10000L // 10ms - gives codec time to produce frames
    private var isEos = false

    /** Actual output dimensions (updated when output format changes). */
    var outputWidth = 0
        private set
    var outputHeight = 0
        private set

    fun start() {
        val format = extractor.videoFormat ?: throw IllegalStateException("No video track found")
        val mime = format.getString(MediaFormat.KEY_MIME) ?: throw IllegalStateException("No mime type")
        
        decoder = MediaCodec.createDecoderByType(mime)
        decoder?.configure(format, outputSurface, null, 0)
        decoder?.start()
    }

    /**
     * Decodes one frame. Returns the presentation timestamp in microseconds if a frame was rendered, 
     * -1 if no frame was available, or -2 if EOS reached.
     */
    fun decodeFrame(): Long {
        if (isEos) return -2L

        val decoder = decoder ?: return -1L
        
        // Input loop
        val inputIndex = decoder.dequeueInputBuffer(TIMEOUT_US)
        if (inputIndex >= 0) {
            val inputBuffer = decoder.getInputBuffer(inputIndex)!!
            val sampleSize = extractor.readSampleData(inputBuffer, 0)
            
            if (sampleSize < 0) {
                decoder.queueInputBuffer(inputIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                isEos = true
            } else {
                decoder.queueInputBuffer(inputIndex, 0, sampleSize, extractor.getSampleTime(), 0)
                extractor.advance()
            }
        }

        // Output loop
        val info = MediaCodec.BufferInfo()
        val outputIndex = decoder.dequeueOutputBuffer(info, TIMEOUT_US)
        
        when (outputIndex) {
            MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                val fmt = decoder.outputFormat
                outputWidth = try { fmt.getInteger(MediaFormat.KEY_WIDTH) } catch (_: Exception) { 0 }
                outputHeight = try { fmt.getInteger(MediaFormat.KEY_HEIGHT) } catch (_: Exception) { 0 }
                Log.d("VideoDecoder", "Output format changed: $fmt")
            }
            MediaCodec.INFO_TRY_AGAIN_LATER -> {
                return -1L
            }
            else -> {
                if (outputIndex >= 0) {
                    val isEosFrame = (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                    if (isEosFrame) isEos = true

                    val doRender = info.size != 0
                    decoder.releaseOutputBuffer(outputIndex, doRender)
                    return if (doRender) info.presentationTimeUs else -1L
                }
            }
        }
        
        return -1L
    }

    fun seekTo(positionUs: Long) {
        isEos = false
        extractor.seekTo(positionUs, android.media.MediaExtractor.SEEK_TO_CLOSEST_SYNC)
        decoder?.flush()
    }

    fun release() {
        decoder?.stop()
        decoder?.release()
        decoder = null
    }
}
