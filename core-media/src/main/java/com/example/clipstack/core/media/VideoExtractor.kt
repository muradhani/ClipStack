package com.example.clipstack.core.media

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.util.Log

/**
 * Wraps MediaExtractor to simplify video track extraction.
 */
class VideoExtractor(private val context: Context, private val uri: Uri) {

    private val extractor = MediaExtractor()
    var videoTrackIndex: Int = -1
        private set
    var videoFormat: MediaFormat? = null
        private set

    init {
        try {
            extractor.setDataSource(context, uri, null)
            findVideoTrack()
        } catch (e: Exception) {
            Log.e("VideoExtractor", "Error setting data source: ${e.message}")
        }
    }

    private fun findVideoTrack() {
        val trackCount = extractor.trackCount
        for (i in 0 until trackCount) {
            val format = extractor.getTrackFormat(i)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: ""
            if (mime.startsWith("video/")) {
                videoTrackIndex = i
                videoFormat = format
                extractor.selectTrack(i)
                break
            }
        }
    }

    fun readSampleData(buffer: java.nio.ByteBuffer, offset: Int): Int {
        return extractor.readSampleData(buffer, offset)
    }

    fun advance(): Boolean {
        return extractor.advance()
    }

    fun getSampleTime(): Long {
        return extractor.sampleTime
    }

    fun seekTo(timeUs: Long, mode: Int) {
        extractor.seekTo(timeUs, mode)
    }

    fun release() {
        extractor.release()
    }
}
