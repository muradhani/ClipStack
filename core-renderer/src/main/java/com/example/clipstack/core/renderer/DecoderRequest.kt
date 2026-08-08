package com.example.clipstack.core.renderer

internal sealed interface DecoderRequest {
    data object Idle : DecoderRequest
    data class PlaybackSession(
        val sessionId: Long,
        val targetTimeUs: Long,
        val generation: Long,
    ) : DecoderRequest
    data class PreviewSession(
        val sessionId: Long,
        val targetTimeUs: Long,
        val requestVersion: Long,
        val generation: Long,
        val seekMode: Int,
    ) : DecoderRequest
    data class HoldFrameSession(
        val sessionId: Long,
        val targetTimeUs: Long,
        val generation: Long,
    ) : DecoderRequest
}
