package com.example.clipstack.feature.export

import com.example.clipstack.domain.ExportConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Process-wide state for the current export.
 *
 * Export progress has to outlive the [ExportViewModel] — a job started from the
 * export screen keeps running while the user navigates away or backgrounds the
 * app, and the work itself is owned by [ExportService]. Keeping the state here
 * lets the service publish progress and any newly created ViewModel pick up an
 * export that is already in flight.
 *
 * The [ExportConfig] is handed over through [pendingRequest] rather than an
 * Intent extra because it holds non-Parcelable domain types.
 */
object ExportController {

    data class Request(
        val config: ExportConfig,
        val outputPath: String
    )

    private val _state = MutableStateFlow<ExportState>(ExportState.Idle)
    val state: StateFlow<ExportState> = _state.asStateFlow()

    @Volatile
    private var pendingRequest: Request? = null

    val isExporting: Boolean
        get() = _state.value is ExportState.Exporting

    /**
     * Claims the export slot synchronously, before any async setup work.
     *
     * Building an [ExportConfig] involves suspending DataStore reads, so without
     * an immediate claim a double tap could launch two setup coroutines and end
     * up running two encoders (or dropping one another's request).
     *
     * @return false if an export is already in flight.
     */
    fun beginSetup(): Boolean {
        synchronized(this) {
            if (isExporting) return false
            _state.value = ExportState.Exporting(0f)
            return true
        }
    }

    /** Stages a request for [ExportService] to pick up. */
    fun submit(request: Request) {
        pendingRequest = request
        _state.value = ExportState.Exporting(0f)
    }

    /** Consumed once by the service; returns null if there is nothing queued. */
    fun consumeRequest(): Request? = pendingRequest.also { pendingRequest = null }

    fun publishProgress(progress: Float) {
        _state.value = ExportState.Exporting(progress.coerceIn(0f, 1f))
    }

    fun publishDone(filePath: String) {
        _state.value = ExportState.Done(filePath)
    }

    fun publishError(message: String) {
        // Drop any request that never reached the service, so a later start
        // cannot pick up a stale config.
        pendingRequest = null
        _state.value = ExportState.Error(message)
    }

    /**
     * Returns to [ExportState.Idle]. Ignored while an export is running so that
     * leaving the export screen cannot discard an in-flight job's state.
     */
    fun reset() {
        if (isExporting) return
        pendingRequest = null
        _state.value = ExportState.Idle
    }

    /**
     * Clears a stranded [ExportState.Exporting]. A terminal `Done`/`Error` is
     * left alone — it is by definition not stranded, and the user still needs it
     * to save or share the finished file.
     */
    fun clearIfStranded() {
        if (!isExporting) return
        pendingRequest = null
        _state.value = ExportState.Idle
    }
}
