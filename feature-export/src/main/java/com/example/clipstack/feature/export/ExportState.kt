package com.example.clipstack.feature.export

/** Lifecycle of a single export job. */
sealed class ExportState {
    data object Idle : ExportState()
    data class Exporting(val progress: Float) : ExportState()
    data class Done(val filePath: String) : ExportState()
    data class Error(val message: String) : ExportState()
}
