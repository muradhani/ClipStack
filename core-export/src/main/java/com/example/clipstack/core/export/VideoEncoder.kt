package com.example.clipstack.core.export

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.util.Log
import android.view.Surface

/**
 * Manages MediaCodec for video encoding.
 * When [useHardwareAcceleration] is true (default), picks the platform's preferred
 * hardware encoder. When false, explicitly selects a software encoder as fallback.
 */
class VideoEncoder(
    private val width: Int,
    private val height: Int,
    private val bitRate: Int = 10_000_000,
    private val frameRate: Int = 60,
    private val iFrameInterval: Int = 1,
    private val useHardwareAcceleration: Boolean = true
) {
    private var encoder: MediaCodec? = null
    private var inputSurface: Surface? = null
    
    private val TIMEOUT_US = 10000L
    private var muxer: Muxer? = null
    private var videoTrackIndex = -1

    fun prepare(muxer: Muxer) {
        this.muxer = muxer
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
            setInteger(MediaFormat.KEY_FRAME_RATE, frameRate)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, iFrameInterval)
        }

        encoder = if (useHardwareAcceleration) {
            MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        } else {
            findSoftwareEncoder()?.let { name ->
                Log.d(TAG, "Using software encoder: $name")
                MediaCodec.createByCodecName(name)
            } ?: run {
                Log.w(TAG, "No software encoder found, falling back to default")
                MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            }
        }

        encoder?.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        inputSurface = encoder?.createInputSurface()
        encoder?.start()
    }

    private fun findSoftwareEncoder(): String? {
        val codecList = MediaCodecList(MediaCodecList.ALL_CODECS)
        return codecList.codecInfos.firstOrNull { info ->
            info.isEncoder &&
                info.supportedTypes.any { it.equals(MediaFormat.MIMETYPE_VIDEO_AVC, ignoreCase = true) } &&
                isSoftwareCodec(info)
        }?.name
    }

    private fun isSoftwareCodec(info: MediaCodecInfo): Boolean {
        return if (android.os.Build.VERSION.SDK_INT >= 29) {
            !info.isHardwareAccelerated
        } else {
            // Heuristic: Google's software codecs have these prefixes
            val name = info.name.lowercase()
            name.startsWith("omx.google.") || name.startsWith("c2.android.")
        }
    }

    fun getInputSurface(): Surface {
        return inputSurface ?: throw IllegalStateException("Encoder not prepared")
    }

    /**
     * Drains encoded packets from the encoder and sends them to the muxer.
     */
    fun drain(endOfStream: Boolean) {
        if (endOfStream) {
            encoder?.signalEndOfInputStream()
        }

        val info = MediaCodec.BufferInfo()
        while (true) {
            val outputIndex = encoder?.dequeueOutputBuffer(info, TIMEOUT_US) ?: -1
            if (outputIndex == MediaCodec.INFO_TRY_AGAIN_LATER) {
                if (!endOfStream) break
            } else if (outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                val newFormat = encoder!!.outputFormat
                videoTrackIndex = muxer?.addTrack(newFormat) ?: -1
                muxer?.start()
            } else if (outputIndex >= 0) {
                val outputBuffer = encoder!!.getOutputBuffer(outputIndex)!!
                
                if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                    info.size = 0
                }

                if (info.size != 0) {
                    outputBuffer.position(info.offset)
                    outputBuffer.limit(info.offset + info.size)
                    muxer?.writeSampleData(videoTrackIndex, outputBuffer, info)
                }

                encoder?.releaseOutputBuffer(outputIndex, false)

                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                    break
                }
            }
        }
    }

    fun release() {
        encoder?.stop()
        encoder?.release()
        encoder = null
        inputSurface?.release()
        inputSurface = null
    }

    companion object {
        private const val TAG = "VideoEncoder"
    }
}
