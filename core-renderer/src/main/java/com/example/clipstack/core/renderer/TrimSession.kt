package com.example.clipstack.core.renderer

internal enum class TrimHandle {
    START,
    END,
}

internal data class TrimSession(
    val draftStartFrac: Float,
    val draftEndFrac: Float,
    val activeHandle: TrimHandle,
)
