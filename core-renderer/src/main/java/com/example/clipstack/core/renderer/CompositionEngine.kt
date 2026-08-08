package com.example.clipstack.core.renderer

import android.content.Context
import android.media.MediaPlayer
import android.net.Uri
import android.opengl.GLES30
import android.opengl.Matrix
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.example.clipstack.domain.LayoutType
import com.example.clipstack.domain.editor.PlaybackObserver
import com.example.clipstack.domain.editor.PlaybackState
import com.example.clipstack.domain.Subtitle
import com.example.clipstack.domain.Timeline
import com.example.clipstack.domain.VideoClip
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

/**
 * Advanced engine that renders a multi-track timeline with custom layouts.
 */
class CompositionEngine(private val context: Context) : BaseRenderer(), PlaybackObserver {
    private val _playbackState = MutableStateFlow(PlaybackState())
    override val playbackState: StateFlow<PlaybackState> = _playbackState.asStateFlow()

    @Volatile
    private var timeline = Timeline()
    private var mainRenderer: ClipRenderer? = null
    private var gameplayRenderer: ClipRenderer? = null
    private val subtitleRenderer = SubtitleRenderer()

    @Volatile
    private var glReady = false


    private var audioPlayer: MediaPlayer? = null
    private var bgMusicPlayer: MediaPlayer? = null
    private var mainVideoUri: Uri? = null
    private var bgMusicUri: Uri? = null
    @Volatile private var bgMusicVolume = 0.5f
    private val mainHandler = Handler(Looper.getMainLooper())

    private val identityMatrix = FloatArray(16).apply { Matrix.setIdentityM(this, 0) }
    private val mainMatrix = FloatArray(16)
    private val gameplayMatrix = FloatArray(16)

    // Trim range as fractions [0..1] of the audio duration
    @Volatile private var mainTrimStartFrac = 0f
    @Volatile private var mainTrimEndFrac = 1f

    fun addSubtitle(subtitle: Subtitle) {
        updateTimeline(timeline.copy(subtitles = timeline.subtitles + subtitle))
    }

    fun clearSubtitles() {
        updateTimeline(timeline.copy(subtitles = emptyList()))
    }

    fun addSubtitle(
        text: String,
        startTimeMs: Long = 0,
        endTimeMs: Long = 100000,
        color: Int = android.graphics.Color.WHITE,
        fontSize: Float = 48f,
        positionX: Float = 0.5f,
        positionY: Float = 0.75f
    ) {
        val sub = Subtitle(
            id = UUID.randomUUID().toString(),
            text = text,
            startTimeMs = startTimeMs,
            endTimeMs = endTimeMs,
            color = color,
            fontSize = fontSize,
            positionX = positionX,
            positionY = positionY
        )
        addSubtitle(sub)
    }

    override fun loadVideo(uri: Uri) {
        mainVideoUri = uri
        _positionMs = 0L
        _isPlaying = false
        _audioStarted = false
        _playbackOriginNano = 0L
        pendingVideoSeekUs = 0L
        mainTrimStartFrac = 0f
        mainTrimEndFrac = 1f
        
        // Pre-extract duration so getDurationMs() is useful immediately
        val extractor = com.example.clipstack.core.media.VideoExtractor(context, uri)
        val durationUs = try {
            extractor.videoFormat?.getLong(android.media.MediaFormat.KEY_DURATION) ?: 0L
        } catch (_: Exception) { 0L }
        val durMs = durationUs / 1000L
        extractor.release()

        updateTimeline(timeline.copy(mainVideo = VideoClip(UUID.randomUUID().toString(), uri, durMs, 0, 0)))
        initAudioPlayer(uri)
        publishPlaybackState()
    }

    override fun reset() {
        mainHandler.post {
            audioPlayer?.release()
            audioPlayer = null
            bgMusicPlayer?.release()
            bgMusicPlayer = null
        }
        _positionMs = 0L
        _isPlaying = false
        _audioStarted = false
        _playbackOriginNano = 0L
        pendingVideoSeekUs = Long.MIN_VALUE
        mainTrimStartFrac = 0f
        mainTrimEndFrac = 1f
        mainVideoUri = null
        bgMusicUri = null
        aspectRatio = 9f to 16f
        
        timeline = Timeline()
        runOnGLThread {
            mainRenderer?.release()
            gameplayRenderer?.release()
            mainRenderer = null
            gameplayRenderer = null
            subtitleRenderer.clearCache()
            calculateMatrices()
            renderFrame()
        }
        publishPlaybackState()
    }

    fun addGameplayVideo(uri: Uri) {
        updateTimeline(timeline.copy(gameplayVideo = VideoClip(UUID.randomUUID().toString(), uri, 0, 0, 0)))
        publishPlaybackState()
    }

    fun setLayout(layout: LayoutType) {
        updateTimeline(timeline.copy(layout = layout))
        publishPlaybackState()
    }

    override fun updateSubtitleTransform(deltaX: Float, deltaY: Float, scaleFactor: Float) {
        val currentMs = getCurrentPositionMs()
        
        synchronized(this) {
            val activeSubId = timeline.subtitles.find { 
                currentMs >= it.startTimeMs && currentMs < it.endTimeMs 
            }?.id ?: return

            val newSubtitles = timeline.subtitles.map { sub ->
                if (sub.id == activeSubId) {
                    sub.copy(
                        positionX = (sub.positionX + deltaX).coerceIn(0f, 1f),
                        positionY = (sub.positionY + deltaY).coerceIn(0f, 1f),
                        fontSize = (sub.fontSize * scaleFactor).coerceIn(12f, 250f),
                        widthFraction = (sub.widthFraction * scaleFactor).coerceIn(0.1f, 0.95f),
                        heightFraction = (sub.heightFraction * scaleFactor).coerceIn(0.05f, 0.5f)
                    )
                } else {
                    sub
                }
            }
            this.timeline = timeline.copy(subtitles = newSubtitles)
        }
        
        // Immediate redraw - skip heavy prepareRenderers() during real-time drag
        if (glReady) {
            runOnGLThread { renderFrame() }
        }
        publishPlaybackState()
    }

    override fun hitTestSubtitle(x: Float, y: Float): Boolean {
        // x, y are fractions 0..1 of the surface dimensions
        val currentMs = getCurrentPositionMs()
        
        // Find a subtitle that is active or near-active
        val activeSub = timeline.subtitles.find { 
            currentMs >= (it.startTimeMs - 500) && currentMs <= (it.endTimeMs + 500)
        } ?: return false
        
        // Use the fixed boundaries for hit testing
        val halfW = (activeSub.widthFraction / 2f) + 0.05f 
        val halfH = (activeSub.heightFraction / 2f) + 0.05f
        
        val dx = Math.abs(x - activeSub.positionX)
        val dy = Math.abs(y - activeSub.positionY)
        
        return dx < halfW && dy < halfH
    }

    override fun getActiveSubtitlePos(): Pair<Float, Float>? {
        val currentMs = getCurrentPositionMs()
        val activeSub = timeline.subtitles.find { 
            currentMs >= it.startTimeMs && currentMs < it.endTimeMs 
        } ?: return null
        return activeSub.positionX to activeSub.positionY
    }

    override fun getActiveSubtitleSize(): Pair<Float, Float>? {
        val currentMs = getCurrentPositionMs()
        val activeSub = timeline.subtitles.find { 
            currentMs >= it.startTimeMs && currentMs < it.endTimeMs 
        } ?: return null
        
        if (width <= 0 || height <= 0) return 0f to 0f
        
        val fontSizeFactor = activeSub.fontSize / 128f
        val strokePaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { 
            textSize = 128f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            style = android.graphics.Paint.Style.STROKE
            strokeWidth = 128f * 0.1f
            textAlign = android.graphics.Paint.Align.CENTER
            isSubpixelText = true
        }
        val bounds = android.graphics.Rect()
        strokePaint.getTextBounds(activeSub.text, 0, activeSub.text.length, bounds)
        
        var fw: Float = ((bounds.width().toFloat() + 4f) / width.toFloat()) * fontSizeFactor
        var fh: Float = ((bounds.height().toFloat() + 4f) / height.toFloat()) * fontSizeFactor
        
        // Apply shrink-to-fit constraints to the UI box size too
        if (fw > activeSub.widthFraction) {
            val ratio = activeSub.widthFraction / fw
            fw *= ratio
            fh *= ratio
        }
        if (fh > activeSub.heightFraction) {
            val ratio = activeSub.heightFraction / fh
            fw *= ratio
            fh *= ratio
        }

        return fw to fh
    }

    // ─── Playback Control ─────────────────────────────────────────
    //
    // Position tracking uses wall-clock time, NOT audioPlayer.currentPosition.
    // MediaPlayer.currentPosition is notoriously unreliable after seekTo() on
    // many devices — it can return stale values for hundreds of milliseconds.
    // Wall-clock tracking is deterministic and never jumps to wrong positions.
    //
    // State model:
    //   _positionMs         – "where we are" when paused or seeking
    //   _isPlaying          – whether audio/video should be advancing
    //   _playbackOriginMs   – position at which current playback started
    //   _playbackOriginNano – System.nanoTime() when current playback started
    //   pendingVideoSeekUs  – pending seek for the video decoder (consumed by onDrawFrame)
    //   _audioStarted       – whether audio MediaPlayer.start() has been called

    @Volatile private var _positionMs = 0L
    @Volatile private var _isPlaying = false
    @Volatile private var _audioStarted = false
    @Volatile private var pendingVideoSeekUs = Long.MIN_VALUE
    @Volatile private var _playbackOriginMs = 0L
    @Volatile private var _playbackOriginNano = 0L

    override fun play() {
        // Resume from the current stored position
        val dur = getDurationMs()
        val trimStartMs = if (dur > 0) (mainTrimStartFrac * dur).toLong() else 0L
        val trimEndMs = if (dur > 0) (mainTrimEndFrac * dur).toLong() else dur

        var startPos = _positionMs
        if (dur > 0 && (startPos < trimStartMs || startPos >= trimEndMs - 100)) {
            startPos = trimStartMs
        }
        startPlaybackAt(startPos)
        // Force an immediate frame to show we started
        renderFrame()
    }

    override fun playFrom(positionMs: Long) {
        // Play from an explicit position (e.g. after scrubbing)
        startPlaybackAt(positionMs)
    }

    // Fallback: starts audio if OnSeekCompleteListener doesn't fire
    // (e.g., player already at the target position)
    private var audioStartRunnable: Runnable? = null

    private fun startPlaybackAt(positionMs: Long) {
        // Cancel any pending audio start from a previous call
        audioStartRunnable?.let { mainHandler.removeCallbacks(it) }

        _positionMs = positionMs
        _audioStarted = false
        _isPlaying = true
        pendingVideoSeekUs = positionMs * 1000L
        
        // Anchor wall-clock tracking immediately so visual playback starts
        // even if audio initialization is delayed or fails.
        _playbackOriginMs = positionMs
        _playbackOriginNano = System.nanoTime()
        publishPlaybackState()

        // Force a re-render immediately to update visual to the start position
        runOnGLThread { renderFrame() }

        val ap = audioPlayer ?: return

        // Shared logic: actually start the audio
        val doStart: () -> Unit = {
            if (_isPlaying && !_audioStarted) {
                try {
                    // Anchor wall-clock tracking to the INTENDED position.
                    _playbackOriginMs = positionMs
                    _playbackOriginNano = System.nanoTime()
                    
                    ap.start()
                    bgMusicPlayer?.seekTo(positionMs.toInt())
                    bgMusicPlayer?.start()
                } catch (_: Exception) {}
                _audioStarted = true
                publishPlaybackState()
            }
        }

        // Always seek audio player to be sure it's in sync, especially after trim changes.
        // The previous optimization check against currentPosition was unreliable.
        ap.setOnSeekCompleteListener { mp ->
            mp.setOnSeekCompleteListener(null)
            audioStartRunnable?.let { mainHandler.removeCallbacks(it) }
            doStart()
        }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            ap.seekTo(positionMs, MediaPlayer.SEEK_CLOSEST)
        } else {
            ap.seekTo(positionMs.toInt())
        }

        // Fallback: if listener doesn't fire within 250ms, start anyway.
        val fallback = Runnable { doStart() }
        audioStartRunnable = fallback
        mainHandler.postDelayed(fallback, 300)
    }

    override fun pause() {
        audioStartRunnable?.let { mainHandler.removeCallbacks(it) }
        if (_isPlaying && _playbackOriginNano > 0) {
            // Snapshot position from the wall-clock tracker
            val elapsed = (System.nanoTime() - _playbackOriginNano) / 1_000_000
            _positionMs = (_playbackOriginMs + elapsed).coerceAtMost(getDurationMs())
        }
        _isPlaying = false
        _audioStarted = false
        _playbackOriginNano = 0
        try { audioPlayer?.setOnSeekCompleteListener(null) } catch (_: Exception) {}
        try { audioPlayer?.pause() } catch (_: Exception) {}
        try { bgMusicPlayer?.pause() } catch (_: Exception) {}
        publishPlaybackState()
    }

    override fun seekTo(positionMs: Long, videoOnly: Boolean) {
        _positionMs = positionMs
        pendingVideoSeekUs = positionMs * 1000L
        
        if (_isPlaying) {
            // Re-anchor wall-clock to the new seek position immediately
            _playbackOriginMs = positionMs
            _playbackOriginNano = System.nanoTime()
        }

        // Also seek audio player so it's in sync when playback resumes.
        // This is silent — the player is paused during scrubbing.
        if (!videoOnly) {
            try { audioPlayer?.seekTo(positionMs.toInt()) } catch (_: Exception) {}
        }
        publishPlaybackState()
    }

    override fun isPlaying(): Boolean = _isPlaying

    override fun getCurrentPositionMs(): Long {
        val dur = getDurationMs()
        val pos = if (_isPlaying && _playbackOriginNano > 0) {
            val elapsed = (System.nanoTime() - _playbackOriginNano) / 1_000_000
            _playbackOriginMs + elapsed
        } else {
            _positionMs
        }
        
        // Clamp to file duration, but NOT trim range yet (so UI can see full seek bar)
        return if (dur > 0) pos.coerceIn(0L, dur) else pos
    }

    override fun getDurationMs(): Long {
        // Primary source: Audio player
        val apDur = try {
            val d = audioPlayer?.duration?.toLong() ?: 0L
            if (d < 0) 0L else d
        } catch (e: Exception) { 0L }
        
        if (apDur > 0) return apDur
        
        // Secondary source: Main video metadata
        val mainDur = timeline.mainVideo?.durationMs ?: 0L
        if (mainDur > 0) return mainDur
        
        return 0L
    }

    override fun setMainTrimFraction(start: Float, end: Float) {
        mainTrimStartFrac = start.coerceIn(0f, 1f)
        mainTrimEndFrac = end.coerceIn(0f, 1f).coerceAtLeast(mainTrimStartFrac + 0.01f)
        publishPlaybackState()
    }

    override fun hasGameplayVideo(): Boolean = timeline.gameplayVideo != null
    override fun hasSubtitles(): Boolean = timeline.subtitles.isNotEmpty()

    override fun setVolume(volume: Float) {
        val vol = volume.coerceIn(0f, 1f)
        try { audioPlayer?.setVolume(vol, vol) } catch (_: Exception) {}
    }

    // ─── Audio ───────────────────────────────────────────────────

    private fun initAudioPlayer(uri: Uri) {
        mainHandler.post {
            try {
                audioPlayer?.release()
                audioPlayer = MediaPlayer().apply {
                    setDataSource(context, uri)
                    prepare()
                    setOnCompletionListener {
                        _isPlaying = false
                        _playbackOriginNano = 0
                        publishPlaybackState()
                    }
                }
                publishPlaybackState()
            } catch (e: Exception) {
                Log.e(TAG, "Failed to init audio player", e)
            }
        }
    }

    // ─── Timeline & Rendering ────────────────────────────────────

    private fun updateTimeline(newTimeline: Timeline) {
        this.timeline = newTimeline
        if (glReady) {
            runOnGLThread { 
                prepareRenderers()
                renderFrame() // Ensure preview updates immediately
            }
        }
        // Also trigger a frame sync to ensure decoders are up to date
        // and any UI based on getCurrentPositionMs is refreshed.
        syncPlaybackWithAudio()
    }

    private fun prepareRenderers() {
        timeline.mainVideo?.let { clip ->
            if (mainRenderer == null || mainRenderer?.clip?.id != clip.id) {
                mainRenderer?.release()
                mainRenderer = ClipRenderer(context, clip)
                mainRenderer?.prepare()
            }
        } ?: run {
            mainRenderer?.release()
            mainRenderer = null
        }

        timeline.gameplayVideo?.let { clip ->
            if (gameplayRenderer == null || gameplayRenderer?.clip?.id != clip.id) {
                gameplayRenderer?.release()
                gameplayRenderer = ClipRenderer(context, clip)
                gameplayRenderer?.prepare()
            }
        } ?: run {
            gameplayRenderer?.release()
            gameplayRenderer = null
        }
    }

    override fun onSurfaceCreated() {
        glReady = true
        subtitleRenderer.setup()
        prepareRenderers()
    }

    override fun onSurfaceChanged(width: Int, height: Int) {
        // Dimensions are already updated in BaseRenderer.
        // We sync here to ensure GL state matches.
        runOnGLThread {
            GLES30.glViewport(0, 0, width, height)
            calculateMatrices()
            renderFrame()
        }
        // Ensure A/V sync is restored after surface recreation
        syncPlaybackWithAudio()
    }

    private var frameSyncCount = 0

    override fun onDrawFrame() {
        GLES30.glClearColor(0f, 0f, 0f, 1.0f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)

        // Always sync viewport with current surface dimensions to prevent resize lag
        if (width > 0 && height > 0) {
            GLES30.glViewport(0, 0, width, height)
        }

        // Force matrix recalculation every frame to stay perfectly synced with UI resizes
        calculateMatrices()

        // Periodic A/V sync check (every 30 frames) to prevent drift
        if (_isPlaying && ++frameSyncCount % 30 == 0) {
            syncPlaybackWithAudio()
        }

        // Process pending video seek (coalesces multiple scrub events into one per frame)
        val seekTarget = pendingVideoSeekUs
        if (seekTarget != Long.MIN_VALUE) {
            pendingVideoSeekUs = Long.MIN_VALUE
            mainRenderer?.seekTo(seekTarget)
            gameplayRenderer?.seekTo(seekTarget)
        }

        val currentMs = getCurrentPositionMs()

        // Auto-stop at trim end
        if (_isPlaying && _playbackOriginNano > 0) {
            val dur = getDurationMs()
            if (dur > 100) { // Only stop if we have a valid duration
                val trimEndMs = (mainTrimEndFrac * dur).toLong()
                val trimStartMs = (mainTrimStartFrac * dur).toLong()
                
                // If we drifted past the end OR the start (e.g. after a reverse seek)
                // Use a larger buffer (800ms) for start-drift to avoid false positives
                if (currentMs >= trimEndMs || (currentMs < trimStartMs - 1200 && _isPlaying)) {
                    _isPlaying = false
                    _audioStarted = false
                    _playbackOriginNano = 0
                    _positionMs = if (currentMs >= trimEndMs) trimEndMs else trimStartMs
                    
                    try { 
                        audioPlayer?.pause()
                        audioPlayer?.seekTo(_positionMs.toInt()) 
                    } catch (_: Exception) {}
                    try { bgMusicPlayer?.pause() } catch (_: Exception) {}
                    publishPlaybackState()
                }
            }
        }

        // Feed decoder the current time
        val targetUs = if (seekTarget != Long.MIN_VALUE) seekTarget
            else currentMs * 1000L

        mainRenderer?.render(mainMatrix, targetUs)
        gameplayRenderer?.render(gameplayMatrix, targetUs)

        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        
        // Only render subtitles that are active at the current time
        if (width > 0 && height > 0) {
            val activeSubtitles = synchronized(this) {
                timeline.subtitles.filter { sub ->
                    currentMs >= sub.startTimeMs && currentMs < sub.endTimeMs
                }
            }
            subtitleRenderer.render(activeSubtitles, width, height)
        }
        
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    private fun calculateMatrices() {
        if (width <= 0 || height <= 0) return

        // 1. Calculate the Project-to-Surface "Composition Matrix"
        //    This fits our Virtual Canvas (e.g. 16:9) into the Physical Surface (e.g. 9:16).
        //    This ensures the video always has the correct shape during resizes.
        val compositionMatrix = FloatArray(16)
        Matrix.setIdentityM(compositionMatrix, 0)
        
        val viewAspect = width.toFloat() / height
        val (aw, ah) = aspectRatio
        val projectAspect = aw / ah
        
        if (projectAspect > viewAspect) {
            // Virtual canvas wider than surface -> Letterbox (shrink height)
            Matrix.scaleM(compositionMatrix, 0, 1f, viewAspect / projectAspect, 1f)
        } else if (projectAspect < viewAspect) {
            // Virtual canvas taller than surface -> Pillarbox (shrink width)
            Matrix.scaleM(compositionMatrix, 0, projectAspect / viewAspect, 1f, 1f)
        }

        // 2. Initialize Layout Matrices (on a virtual 1:1 square canvas)
        val mainLayoutMatrix = FloatArray(16).apply { Matrix.setIdentityM(this, 0) }
        val gameLayoutMatrix = FloatArray(16).apply { Matrix.setIdentityM(this, 0) }

        when (timeline.layout) {
            LayoutType.FULL_SCREEN -> { /* identity */ }
            LayoutType.TOP_BOTTOM -> {
                Matrix.translateM(mainLayoutMatrix, 0, 0f, 0.5f, 0f)
                Matrix.scaleM(mainLayoutMatrix, 0, 1f, 0.5f, 1f)
                Matrix.translateM(gameLayoutMatrix, 0, 0f, -0.5f, 0f)
                Matrix.scaleM(gameLayoutMatrix, 0, 1f, 0.5f, 1f)
            }
            LayoutType.LEFT_RIGHT -> {
                Matrix.translateM(mainLayoutMatrix, 0, -0.5f, 0f, 0f)
                Matrix.scaleM(mainLayoutMatrix, 0, 0.5f, 1f, 1f)
                Matrix.translateM(gameLayoutMatrix, 0, 0.5f, 0f, 0f)
                Matrix.scaleM(gameLayoutMatrix, 0, 0.5f, 1f, 1f)
            }
            LayoutType.PICTURE_IN_PICTURE -> {
                Matrix.translateM(gameLayoutMatrix, 0, 0.6f, -0.6f, 0f)
                Matrix.scaleM(gameLayoutMatrix, 0, 0.3f, 0.3f, 1f)
            }
        }

        // 3. Aspect-fit videos inside their layout regions (relative to PROJECT ASPECT)
        val mainRegionAspect = when (timeline.layout) {
            LayoutType.TOP_BOTTOM -> projectAspect * 2f
            LayoutType.LEFT_RIGHT -> projectAspect / 2f
            else -> projectAspect
        }
        val gameRegionAspect = when (timeline.layout) {
            LayoutType.TOP_BOTTOM -> projectAspect * 2f
            LayoutType.LEFT_RIGHT -> projectAspect / 2f
            LayoutType.PICTURE_IN_PICTURE -> projectAspect
            else -> projectAspect
        }

        mainRenderer?.let { applyAspectFit(mainLayoutMatrix, it.videoWidth, it.videoHeight, mainRegionAspect) }
        gameplayRenderer?.let { applyAspectFit(gameLayoutMatrix, it.videoWidth, it.videoHeight, gameRegionAspect) }

        // 4. Combine: FinalMatrix = Composition * Layout
        Matrix.multiplyMM(mainMatrix, 0, compositionMatrix, 0, mainLayoutMatrix, 0)
        Matrix.multiplyMM(gameplayMatrix, 0, compositionMatrix, 0, gameLayoutMatrix, 0)
    }

    /** Scales the model matrix so the video fits inside its region without stretching. */
    private fun applyAspectFit(matrix: FloatArray, videoW: Int, videoH: Int, regionAspect: Float) {
        if (videoW <= 0 || videoH <= 0) return
        val videoAspect = videoW.toFloat() / videoH
        if (videoAspect > regionAspect) {
            // Video wider than region → letterbox (shrink height)
            Matrix.scaleM(matrix, 0, 1f, regionAspect / videoAspect, 1f)
        } else if (videoAspect < regionAspect) {
            // Video taller than region → pillarbox (shrink width)
            Matrix.scaleM(matrix, 0, videoAspect / regionAspect, 1f, 1f)
        }
    }

    override fun onSurfaceDestroyed() {
        glReady = false
        // DO NOT release renderers here!
        // We want them to persist across surface changes (resizes, navigation)
        // so that decoders don't restart and cause a black screen.
    }

    override fun release() {
        mainHandler.post {
            audioPlayer?.release()
            audioPlayer = null
            bgMusicPlayer?.release()
            bgMusicPlayer = null
        }
        runOnGLThread {
            mainRenderer?.release()
            gameplayRenderer?.release()
            subtitleRenderer.release()
            mainRenderer = null
            gameplayRenderer = null
        }
        super.release()
    }

    companion object {
        private const val TAG = "CompositionEngine"
    }

    // ─── Export Accessors ────────────────────────────────────────

    fun getTimeline(): Timeline = timeline

    fun getMainVideoUri(): Uri? = mainVideoUri

    override fun getMainTrimRange(): Pair<Float, Float> = mainTrimStartFrac to mainTrimEndFrac

    // ─── Aspect Ratio ────────────────────────────────────────────

    override fun setOutputAspectRatio(width: Float, height: Float) {
        super.setOutputAspectRatio(width, height)
        // Recalculate matrices on next frame and force a re-render
        runOnGLThread { 
            calculateMatrices()
            renderFrame() // Force immediate redraw while paused
        }
    }

    override fun syncPlaybackWithAudio() {
        val ap = audioPlayer ?: return
        
        if (_isPlaying && _playbackOriginNano > 0) {
            val audioPos = try { ap.currentPosition.toLong() } catch (_: Exception) { return }
            
            // Re-anchor wall-clock ONLY if the drift is significant (> 300ms).
            // This prevents the UI slider from "jittering" or jumping back/forth
            // due to MediaPlayer's inaccurate currentPosition reporting.
            val elapsed = (System.nanoTime() - _playbackOriginNano) / 1_000_000
            val expectedPos = _playbackOriginMs + elapsed
            
            if (Math.abs(audioPos - expectedPos) > 300) {
                _playbackOriginMs = audioPos
                _playbackOriginNano = System.nanoTime()
                pendingVideoSeekUs = audioPos * 1000L
            }
        } else if (!_isPlaying) {
            // While paused, refresh the frame if needed (e.g. after aspect ratio change)
            val audioPos = try { ap.currentPosition.toLong() } catch (_: Exception) { _positionMs }
            pendingVideoSeekUs = audioPos * 1000L
            runOnGLThread { renderFrame() }
        }
    }

    // ─── Background Music ────────────────────────────────────────

    fun setBackgroundMusic(uri: Uri) {
        bgMusicUri = uri
        mainHandler.post {
            try {
                bgMusicPlayer?.release()
                bgMusicPlayer = MediaPlayer().apply {
                    setDataSource(context, uri)
                    prepare()
                    isLooping = true
                    setVolume(bgMusicVolume, bgMusicVolume)
                    // Sync with main playback state
                    if (_isPlaying) start()
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to init background music", e)
            }
        }
    }

    fun removeBackgroundMusic() {
        bgMusicUri = null
        mainHandler.post {
            bgMusicPlayer?.release()
            bgMusicPlayer = null
            publishPlaybackState()
        }
    }

    fun setBackgroundMusicVolume(volume: Float) {
        bgMusicVolume = volume.coerceIn(0f, 1f)
        try { bgMusicPlayer?.setVolume(bgMusicVolume, bgMusicVolume) } catch (_: Exception) {}
        publishPlaybackState()
    }

    fun getBackgroundMusicVolume(): Float = bgMusicVolume

    fun getBackgroundMusicUri(): Uri? = bgMusicUri

    private fun publishPlaybackState() {
        val (aspectW, aspectH) = getOutputAspectRatio()
        _playbackState.value = PlaybackState(
            isPlaying = _isPlaying,
            currentTimeMs = getCurrentPositionMs(),
            durationMs = getDurationMs(),
            hasGameplay = hasGameplayVideo(),
            hasSubtitles = hasSubtitles(),
            aspectRatio = if (aspectH != 0f) aspectW / aspectH else 9f / 16f,
        )
    }

    fun hasBackgroundMusic(): Boolean = bgMusicUri != null
}
