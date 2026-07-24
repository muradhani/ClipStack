package com.example.clipstack.core.export

import android.media.MediaCodec
import android.media.MediaFormat
import android.media.MediaMuxer
import java.nio.ByteBuffer

/**
 * Wraps MediaMuxer to handle MP4 container generation.
 */
class Muxer(outputPath: String) {

    private val muxer = MediaMuxer(outputPath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    private var isStarted = false

    fun addTrack(format: MediaFormat): Int {
        return muxer.addTrack(format)
    }

    fun start() {
        if (!isStarted) {
            muxer.start()
            isStarted = true
        }
    }

    fun writeSampleData(trackIndex: Int, byteBuffer: ByteBuffer, bufferInfo: MediaCodec.BufferInfo) {
        if (isStarted) {
            muxer.writeSampleData(trackIndex, byteBuffer, bufferInfo)
        }
    }

    fun release() {
        if (isStarted) {
            try {
                muxer.stop()
            } catch (e: Exception) {
                // Ignore
            }
        }
        muxer.release()
    }
}
