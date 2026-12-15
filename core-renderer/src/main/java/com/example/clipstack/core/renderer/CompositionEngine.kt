package com.example.clipstack.core.renderer

import android.content.Context
import android.net.Uri
import android.opengl.GLES30
import android.os.Handler
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.example.clipstack.domain.LayoutType
import com.example.clipstack.domain.editor.PlaybackDiagnostics
import com.example.clipstack.domain.editor.PlaybackDiagnosticsObserver
import com.example.clipstack.domain.editor.PlaybackObserver
import com.example.clipstack.domain.editor.PlaybackState
import com.example.clipstack.domain.editor.TrackType
import com.example.clipstack.domain.Subtitle
import com.example.clipstack.domain.Timeline
import com.example.clipstack.domain.VideoClip
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * Advanced engine that renders a multi-track timeline with custom layouts.
 */
class CompositionEngine(private val context: Context) : BaseRenderer(), EditorEngine, PlaybackObserver, PlaybackDiagnosticsObserver {
    private val _playbackState = MutableStateFlow(PlaybackState())
    override val playbackState: StateFlow<PlaybackState> = _playbackState.asStateFlow()
    private val _diagnosticsState = MutableStateFlow(PlaybackDiagnostics())
    override val diagnosticsState: StateFlow<PlaybackDiagnostics> = _diagnosticsState.asStateFlow()

    @Volatile
    private var timeline = Timeline()
    private var mainRenderer: ClipRenderer? = null
    private var gameplayRenderer: ClipRenderer? = null
    private val subtitleRenderer = SubtitleRenderer()
    
    @Volatile
    private var isPro = false

    @Volatile
    private var glReady = false
    private var lastPublishedPositionMs = -1L

    private val mainHandler = Handler(Looper.getMainLooper())
    private val compositionScope = CoroutineScope(Dispatchers.Default)
    private val layoutMatrixCalculator = LayoutMatrixCalculator()

    private val playbackManager = PlaybackManager(
        requestGlRender = { if (glReady) renderFrame() },
        flushDecoders = { positionUs ->
            compositionScope.launch {
                mainRenderer?.flushAndStartPlayback(positionUs)
                gameplayRenderer?.flushAndStartPlayback(positionUs)
            }
        },
    )

    private var bgMusicPlayer: ExoPlayer? = null
    private var mainVideoUri: Uri? = null
    private var bgMusicUri: Uri? = null
    @Volatile private var bgMusicVolume = 0.5f
    // Master volume of the main video. Kept here so it survives renderer
    // re-creation and is the same value the export uses.
    @Volatile private var mainVolume = 1f

    @Volatile private var gameplayRange = 0f to 1f
    @Volatile private var subtitleRange = 0f to 1f

    /** True once the aspect ratio was set explicitly, so loading a video no longer overrides it. */
    @Volatile private var aspectRatioChosen = false
    @Volatile private var gameplayDurationMs = 0L

    private val mainMatrix = FloatArray(16)
    private val gameplayMatrix = FloatArray(16)
    private var mainTexScale = floatArrayOf(1f, 1f)
    private var gameplayTexScale = floatArrayOf(1f, 1f)
    private val hiddenMatrix = FloatArray(16).also {
        android.opengl.Matrix.setIdentityM(it, 0)
        android.opengl.Matrix.scaleM(it, 0, 0f, 0f, 0f)
    }
    private var matricesDirty = true
    private var lastViewportWidth = -1
    private var lastViewportHeight = -1

    override fun addSubtitle(subtitle: Subtitle) {
        updateTimeline(requiresRendererPreparation = false, requiresAudioSync = false) {
            it.copy(subtitles = it.subtitles + subtitle)
        }
        publishPlaybackState()
    }

    override fun getSubtitles(): List<Subtitle> = timeline.subtitles

    override fun setSubtitles(subtitles: List<Subtitle>) {
        updateTimeline(requiresRendererPreparation = false, requiresAudioSync = false) {
            it.copy(subtitles = subtitles)
        }
        publishPlaybackState()
    }

    override fun clearSubtitles() {
        updateTimeline(requiresRendererPreparation = false, requiresAudioSync = false) {
            it.copy(subtitles = emptyList())
        }
        publishPlaybackState()
    }

    override fun addSubtitle(
        text: String,
        startTimeMs: Long,
        endTimeMs: Long,
        color: Int,
        fontSize: Float,
        positionX: Float,
        positionY: Float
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
        if (mainVideoUri == uri && timeline.mainVideo != null) return
        
        mainVideoUri = uri
        playbackManager.reset()
        
        // The duration is filled in off the main thread: opening the file header
        // can block on slow or remote storage. Until then the renderer's own
        // duration (available once prepared) is what getDurationMs() reports.
        synchronized(this) {
            timeline = timeline.copy(mainVideo = VideoClip("main_video_${uri.hashCode()}", uri, 0L, 0, 0))
        }
        compositionScope.launch { resolveMainDuration(uri) }

        // Force preparation if gl is already ready
        if (glReady) {
            runOnGLThread {
                prepareRenderers()
                renderFrame()
            }
        }
    }

    private fun resolveMainDuration(uri: Uri) {
        val extractor = com.example.clipstack.core.media.VideoExtractor(context, uri)
        var displayAspect = 0f
        val durMs = try {
            val format = extractor.videoFormat
            if (format != null &&
                format.containsKey(android.media.MediaFormat.KEY_WIDTH) &&
                format.containsKey(android.media.MediaFormat.KEY_HEIGHT)
            ) {
                val w = format.getInteger(android.media.MediaFormat.KEY_WIDTH)
                val h = format.getInteger(android.media.MediaFormat.KEY_HEIGHT)
                val rotation = if (format.containsKey(android.media.MediaFormat.KEY_ROTATION)) {
                    format.getInteger(android.media.MediaFormat.KEY_ROTATION)
                } else {
                    0
                }
                if (w > 0 && h > 0) {
                    displayAspect = if (rotation == 90 || rotation == 270) h.toFloat() / w else w.toFloat() / h
                }
            }
            format
                ?.takeIf { it.containsKey(android.media.MediaFormat.KEY_DURATION) }
                ?.getLong(android.media.MediaFormat.KEY_DURATION)
                ?.div(1000L)
                ?: 10000L
        } finally {
            extractor.release()
        }
        synchronized(this) {
            val main = timeline.mainVideo ?: return
            if (main.uri != uri) return
            timeline = timeline.copy(mainVideo = main.copy(durationMs = durMs, endTimeMs = durMs))
        }
        playbackManager.setDuration(getDurationMs())
        // The canvas follows the first video unless the user (or a restored project)
        // already picked an aspect ratio; otherwise a landscape clip would be shrunk
        // into a 9:16 frame.
        if (displayAspect > 0f && !aspectRatioChosen) {
            val (w, h) = nearestAspectPreset(displayAspect)
            applyAspectRatio(w, h)
        }
        publishPlaybackState()
    }

    override fun reset() {
        mainHandler.post {
            bgMusicPlayer?.release()
            bgMusicPlayer = null
        }
        playbackManager.reset()
        mainVideoUri = null
        bgMusicUri = null
        mainVolume = 1f
        bgMusicVolume = 0.5f
        gameplayRange = 0f to 1f
        subtitleRange = 0f to 1f
        aspectRatio = 9f to 16f
        aspectRatioChosen = false
        matricesDirty = true
        lastViewportWidth = -1
        lastViewportHeight = -1
        
        synchronized(this) { timeline = Timeline() }
        gameplayDurationMs = 0L
        runOnGLThreadAsync {
            mainRenderer?.release()
            gameplayRenderer?.release()
            mainRenderer = null
            gameplayRenderer = null
            subtitleRenderer.clearCache()
            calculateMatrices()
            renderFrame()
        }
    }

    override fun addGameplayVideo(uri: Uri) {
        if (timeline.gameplayVideo?.uri == uri) return
        updateTimeline(requiresRendererPreparation = true, requiresAudioSync = false) {
            it.copy(gameplayVideo = VideoClip("gameplay_video_${uri.hashCode()}", uri, 0, 0, 0))
        }
        gameplayDurationMs = 0L
        publishPlaybackState()
        compositionScope.launch { resolveGameplayDuration(uri) }
    }

    private fun resolveGameplayDuration(uri: Uri) {
        val extractor = com.example.clipstack.core.media.VideoExtractor(context, uri)
        val durMs = try {
            extractor.videoFormat
                ?.takeIf { it.containsKey(android.media.MediaFormat.KEY_DURATION) }
                ?.getLong(android.media.MediaFormat.KEY_DURATION)
                ?.div(1000L)
                ?: 0L
        } finally {
            extractor.release()
        }
        if (timeline.gameplayVideo?.uri == uri) {
            gameplayDurationMs = durMs
            publishPlaybackState()
        }
    }

    override fun swapVideos() {
        val main = timeline.mainVideo ?: return
        val gameplay = timeline.gameplayVideo ?: return
        playbackManager.reset()
        mainVideoUri = gameplay.uri
        gameplayRange = 0f to 1f
        gameplayDurationMs = 0L
        updateTimeline(requiresRendererPreparation = true, requiresAudioSync = false) {
            it.copy(
                mainVideo = VideoClip("main_video_${gameplay.uri.hashCode()}", gameplay.uri, 0L, 0, 0),
                gameplayVideo = VideoClip("gameplay_video_${main.uri.hashCode()}", main.uri, 0, 0, 0),
            )
        }
        publishPlaybackState()
        compositionScope.launch {
            resolveMainDuration(gameplay.uri)
            resolveGameplayDuration(main.uri)
        }
    }

    override fun setLayout(layout: LayoutType) {
        updateTimeline(requiresRendererPreparation = false, requiresAudioSync = false) {
            it.copy(layout = layout)
        }
        publishPlaybackState()
    }

    override fun updateSubtitleTransform(deltaX: Float, deltaY: Float, scaleFactor: Float) {
        synchronized(this) {
            val subs = timeline.subtitles
            // One shared factor, limited by the tightest bound, so the font and the
            // box keep their proportions instead of clamping independently.
            var lo = 0f
            var hi = Float.MAX_VALUE
            for (s in subs) {
                lo = maxOf(lo, 12f / s.fontSize, 0.1f / s.widthFraction, 0.05f / s.heightFraction)
                hi = minOf(hi, 250f / s.fontSize, 0.95f / s.widthFraction, 0.5f / s.heightFraction)
            }
            val factor = if (scaleFactor >= 1f) {
                scaleFactor.coerceAtMost(hi.coerceAtLeast(1f))
            } else {
                scaleFactor.coerceAtLeast(lo.coerceAtMost(1f))
            }
            timeline = timeline.copy(subtitles = subs.map { sub ->
                sub.copy(
                    positionX = (sub.positionX + deltaX).coerceIn(0f, 1f),
                    positionY = (sub.positionY + deltaY).coerceIn(0f, 1f),
                    fontSize = sub.fontSize * factor,
                    widthFraction = sub.widthFraction * factor,
                    heightFraction = sub.heightFraction * factor,
                )
            })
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
        
        val fontSizeFactor = SubtitleRenderer.sizeFactor(activeSub.fontSize, height)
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
    // All state is owned by PlaybackManager. CompositionEngine just delegates.

    override fun play() {
        playbackManager.setDuration(getDurationMs())
        playbackManager.play()
        val startMs = playbackManager.getCurrentPositionMs()
        mainHandler.post { startMusicAt(startMs) }
        publishPlaybackState()
    }

    override fun playFrom(positionMs: Long) {
        playbackManager.setDuration(getDurationMs())
        playbackManager.playFrom(positionMs)
        mainHandler.post {
            bgMusicPlayer?.seekTo(musicPositionFor(positionMs))
            bgMusicPlayer?.play()
        }
        publishPlaybackState()
    }

    override fun pause() {
        playbackManager.pause(getCurrentPositionMs())
        mainHandler.post {
            bgMusicPlayer?.pause()
        }
        publishPlaybackState()
    }

    override fun seekTo(positionMs: Long, videoOnly: Boolean) {
        playbackManager.seekTo(positionMs, videoOnly)
        if (!videoOnly) {
            mainHandler.post {
                bgMusicPlayer?.seekTo(musicPositionFor(positionMs))
            }
        }
        publishPlaybackState()
    }

    override fun seekPreviewTo(positionMs: Long) {
        playbackManager.setDuration(getDurationMs())
        playbackManager.seekPreviewTo(positionMs)
        mainHandler.post {
            bgMusicPlayer?.pause()
        }
        publishPlaybackState()
    }

    override fun scrubStart() {
        playbackManager.setDuration(getDurationMs())
        playbackManager.scrubStart(isPlaying(), getCurrentPositionMs())
        mainHandler.post {
            bgMusicPlayer?.pause()
        }
    }

    override fun scrubMove(positionMs: Long) {
        playbackManager.setDuration(getDurationMs())
        playbackManager.scrubMove(positionMs)
    }

    override fun scrubEnd(positionMs: Long) {
        playbackManager.setDuration(getDurationMs())
        playbackManager.scrubEnd(positionMs)
        if (playbackManager.isPlaying()) {
            mainHandler.post {
                bgMusicPlayer?.seekTo(musicPositionFor(positionMs))
                bgMusicPlayer?.play()
            }
        }
    }

    override fun enterTrimMode() {
        playbackManager.setDuration(getDurationMs())
        playbackManager.enterTrimMode(getCurrentPositionMs())
        mainHandler.post {
            bgMusicPlayer?.pause()
        }
        publishPlaybackState()
    }

    override fun updateTrimPreview(start: Float, end: Float, anchorToStart: Boolean) {
        playbackManager.setDuration(getDurationMs())
        playbackManager.updateTrimDraft(start, end, anchorToStart)
        publishPlaybackState()
    }

    override fun applyTrimPreview() {
        playbackManager.setDuration(getDurationMs())
        playbackManager.applyTrim()
        publishPlaybackState()
    }

    override fun exitTrimMode() {
        playbackManager.setDuration(getDurationMs())
        playbackManager.exitTrimMode()
        publishPlaybackState()
    }

    override fun isPlaying(): Boolean = playbackManager.isPlaying()

    override fun getCurrentPositionMs(): Long {
        val mainPos = mainRenderer?.getCurrentPositionMs() ?: 0L
        if (mainPos > 0) return mainPos
        return playbackManager.getCurrentPositionMs()
    }

    override fun getDurationMs(): Long {
        val mainDur = mainRenderer?.getDurationMs() ?: 0L
        if (mainDur > 0) return mainDur
        val timelineDur = timeline.mainVideo?.durationMs ?: 0L
        if (timelineDur > 0) return timelineDur
        return 0L
    }

    override fun setTrackRangeFraction(track: TrackType, start: Float, end: Float) {
        val range = start.coerceIn(0f, 1f) to end.coerceIn(0f, 1f)
        when (track) {
            TrackType.GAME -> gameplayRange = range
            TrackType.SUB -> subtitleRange = range
            TrackType.MAIN -> return
        }
        if (glReady) runOnGLThread { renderFrame() }
    }

    override fun getTrackRangeFraction(track: TrackType): Pair<Float, Float> = when (track) {
        TrackType.GAME -> gameplayRange
        TrackType.SUB -> subtitleRange
        TrackType.MAIN -> getMainTrimRange()
    }

    // The export starts the music with the trimmed video and loops it, so the
    // preview positions it relative to the trim start and wraps it likewise.
    private fun musicPositionFor(sourcePositionMs: Long): Long {
        val trimStartMs = (getMainTrimRange().first * getDurationMs()).toLong()
        val relative = (sourcePositionMs - trimStartMs).coerceAtLeast(0L)
        val musicDuration = bgMusicPlayer?.duration ?: C.TIME_UNSET
        return if (musicDuration > 0) relative % musicDuration else relative
    }

    // Resumes the music, re-aligning it only when it has drifted from the video
    // (e.g. play restarted from the trim start). Must run on the main thread.
    private fun startMusicAt(sourcePositionMs: Long) {
        val player = bgMusicPlayer ?: return
        val target = musicPositionFor(sourcePositionMs)
        if (Math.abs(player.currentPosition - target) > 300L) player.seekTo(target)
        player.play()
    }

    private fun isWithin(range: Pair<Float, Float>, positionMs: Long): Boolean {
        val duration = getDurationMs()
        if (duration <= 0) return true
        val frac = positionMs.toFloat() / duration
        return frac >= range.first && frac < range.second
    }

    override fun setMainTrimFraction(start: Float, end: Float) {
        playbackManager.setCommittedTrim(start, end)
    }

    override fun hasGameplayVideo(): Boolean = timeline.gameplayVideo != null
    override fun hasSubtitles(): Boolean = timeline.subtitles.isNotEmpty()

    override fun setVolume(volume: Float) {
        val vol = volume.coerceIn(0f, 1f)
        mainVolume = vol
        runOnGLThread {
            mainRenderer?.setVolume(vol)
        }
    }

    override fun getVolume(): Float = mainVolume

    // ─── Timeline & Rendering ────────────────────────────────────

    private inline fun updateTimeline(
        requiresRendererPreparation: Boolean,
        requiresAudioSync: Boolean,
        transform: (Timeline) -> Timeline,
    ) {
        synchronized(this) { timeline = transform(timeline) }
        matricesDirty = true
        if (glReady) {
            runOnGLThread { 
                if (requiresRendererPreparation) {
                    prepareRenderers()
                }
                renderFrame()
            }
        }
        if (requiresAudioSync) {
            syncPlaybackWithAudio()
        }
    }

    private fun prepareRenderers() {
        mainRenderer = prepareRenderer(mainRenderer, timeline.mainVideo, true)
        mainRenderer?.setVolume(mainVolume)
        gameplayRenderer = prepareRenderer(gameplayRenderer, timeline.gameplayVideo, false)
    }

    private fun prepareRenderer(
        current: ClipRenderer?,
        clip: VideoClip?,
        isMaster: Boolean
    ): ClipRenderer? {
        if (clip == null) {
            current?.cleanup()
            return null
        }
        if (current != null && current.clip.id == clip.id && current.clip.uri == clip.uri) {
            return current
        }
        current?.cleanup()
        return ClipRenderer(context, clip).apply {
            if (!isMaster) loopOriginMs = { (gameplayRange.first * getDurationMs()).toLong() }
            prepare(isMaster)
        }
    }

    override fun onSurfaceCreated() {
        glReady = true
        subtitleRenderer.setup()
        prepareRenderers()
        playbackManager.onSurfaceAttached(getCurrentPositionMs())
    }

    override fun onSurfaceChanged(width: Int, height: Int) {
        // Dimensions are already updated in BaseRenderer.
        // We sync here to ensure GL state matches.
        runOnGLThread {
            GLES30.glViewport(0, 0, width, height)
            lastViewportWidth = width
            lastViewportHeight = height
            matricesDirty = true
            calculateMatrices()
            renderFrame()
        }
        // Ensure A/V sync is restored after surface recreation
        syncPlaybackWithAudio()
    }

    override fun onDrawFrame() {
        GLES30.glClearColor(0f, 0f, 0f, 1.0f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)

        if (width > 0 && height > 0 && (width != lastViewportWidth || height != lastViewportHeight)) {
            GLES30.glViewport(0, 0, width, height)
            lastViewportWidth = width
            lastViewportHeight = height
            matricesDirty = true
        }

        if (matricesDirty) {
            calculateMatrices()
            matricesDirty = false
        }

        // Render based on current intent
        val intent = playbackManager.renderIntent.value
        val currentMs = getCurrentPositionMs()

        // Let PlaybackManager handle trim boundaries and looping
        playbackManager.setDuration(getDurationMs())
        playbackManager.onFrameTick(currentMs)

        // Sync published state for UI (time slider)
        if (playbackManager.isPlaying()) {
            val now = System.currentTimeMillis()
            if (now - lastPublishedPositionMs > 50) { // ~20fps
                lastPublishedPositionMs = now
                publishPlaybackState()
            }
        }

        mainRenderer?.render(mainMatrix, intent, mainTexScale[0], mainTexScale[1])
        // Still rendered when out of range (keeps the decoder in sync) but collapsed.
        gameplayRenderer?.render(
            if (isWithin(gameplayRange, currentMs)) gameplayMatrix else hiddenMatrix,
            intent,
            gameplayTexScale[0],
            gameplayTexScale[1],
        )

        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        
        if (width > 0 && height > 0) {
            val subsVisible = isWithin(subtitleRange, currentMs)
            val activeSubtitles = if (!subsVisible) emptyList() else synchronized(this) {
                timeline.subtitles.filter { sub ->
                    currentMs >= sub.startTimeMs && currentMs < sub.endTimeMs
                }
            }
            subtitleRenderer.render(activeSubtitles, width, height)
        }
        
        // Watermark for free users
        if (!isPro && width > 0 && height > 0) {
            val watermark = listOf(
                Subtitle(
                    id = "watermark",
                    text = "Made with Reelo",
                    startTimeMs = 0,
                    endTimeMs = Long.MAX_VALUE,
                    color = android.graphics.Color.argb(160, 255, 255, 255),
                    strokeColor = android.graphics.Color.TRANSPARENT,
                    fontSize = 40f,
                    positionX = 0.5f,
                    positionY = 0.90f,
                    widthFraction = 0.8f,
                    heightFraction = 0.06f
                )
            )
            subtitleRenderer.render(watermark, width, height)
        }
        
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    private fun calculateMatrices() {
        val (aspectWidth, aspectHeight) = aspectRatio
        val matrices = layoutMatrixCalculator.calculate(
            LayoutMatrixSpec(
                width = width,
                height = height,
                aspectRatioWidth = aspectWidth,
                aspectRatioHeight = aspectHeight,
                layoutType = timeline.layout,
                mainVideoWidth = mainRenderer?.videoWidth,
                mainVideoHeight = mainRenderer?.videoHeight,
                gameplayVideoWidth = gameplayRenderer?.videoWidth,
                gameplayVideoHeight = gameplayRenderer?.videoHeight,
            )
        )
        System.arraycopy(matrices.mainMatrix, 0, mainMatrix, 0, mainMatrix.size)
        System.arraycopy(matrices.gameplayMatrix, 0, gameplayMatrix, 0, gameplayMatrix.size)
        mainTexScale = matrices.mainTexScale
        gameplayTexScale = matrices.gameplayTexScale
        if (timeline.layout == LayoutType.FULL_SCREEN) {
            // The exporter leaves gameplay out of FULL_SCREEN. The renderer is still
            // drawn (to stay in sync) but collapsed, so it can't cover the main video.
            android.opengl.Matrix.scaleM(gameplayMatrix, 0, 0f, 0f, 0f)
        }
    }

    override fun onSurfaceDestroyed() {
        glReady = false
    }

    override fun release() {
        mainHandler.post {
            bgMusicPlayer?.release()
            bgMusicPlayer = null
        }
        runOnGLThreadAsync {
            mainRenderer?.release()
            gameplayRenderer?.release()
            subtitleRenderer.release()
            mainRenderer = null
            gameplayRenderer = null
        }
        super.release()
    }

    // ─── Export Accessors ────────────────────────────────────────

    override fun getTimeline(): Timeline = timeline

    override fun getMainVideoUri(): Uri? = mainVideoUri

    override fun setProStatus(isPro: Boolean) {
        this.isPro = isPro
    }

    override fun getMainTrimRange(): Pair<Float, Float> {
        return playbackManager.getCommittedTrim()
    }

    // ─── Aspect Ratio ────────────────────────────────────────────

    override fun setOutputAspectRatio(width: Float, height: Float) {
        aspectRatioChosen = true
        applyAspectRatio(width, height)
    }

    private fun applyAspectRatio(width: Float, height: Float) {
        super.setOutputAspectRatio(width, height)
        matricesDirty = true
        // Recalculate matrices on next frame and force a re-render
        runOnGLThread { 
            calculateMatrices()
            renderFrame() // Force immediate redraw while paused
        }
    }

    override fun syncPlaybackWithAudio() {
        // ExoPlayer handles its own sync
    }

    // ─── Background Music ────────────────────────────────────────

    override fun setBackgroundMusic(uri: Uri) {
        bgMusicUri = uri
        val sourcePositionMs = getCurrentPositionMs()
        mainHandler.post {
            bgMusicPlayer?.release()
            bgMusicPlayer = ExoPlayer.Builder(context).build().apply {
                val trimStartMs = (getMainTrimRange().first * getDurationMs()).toLong()
                setMediaItem(
                    MediaItem.fromUri(uri),
                    (sourcePositionMs - trimStartMs).coerceAtLeast(0L),
                )
                repeatMode = Player.REPEAT_MODE_ALL
                volume = bgMusicVolume
                prepare()
                if (playbackManager.isPlaying()) play()
            }
        }
    }

    override fun removeBackgroundMusic() {
        bgMusicUri = null
        mainHandler.post {
            bgMusicPlayer?.release()
            bgMusicPlayer = null
        }
    }

    override fun setBackgroundMusicVolume(volume: Float) {
        bgMusicVolume = volume.coerceIn(0f, 1f)
        mainHandler.post {
            bgMusicPlayer?.volume = bgMusicVolume
        }
    }

    override fun getBackgroundMusicVolume(): Float = bgMusicVolume

    override fun getBackgroundMusicUri(): Uri? = bgMusicUri

    override fun hasBackgroundMusic(): Boolean = bgMusicUri != null

    private fun publishPlaybackState() {
        val (aspectW, aspectH) = getOutputAspectRatio()
        val trim = playbackManager.getTrimRange()
        _playbackState.value = PlaybackState(
            isPlaying = playbackManager.isPlaying(),
            currentTimeMs = getCurrentPositionMs(),
            durationMs = getDurationMs(),
            hasGameplay = hasGameplayVideo(),
            gameplayUri = timeline.gameplayVideo?.uri?.toString(),
            gameplayDurationMs = gameplayDurationMs,
            hasSubtitles = hasSubtitles(),
            aspectRatio = if (aspectH != 0f) aspectW / aspectH else 9f / 16f,
            mainTrimStart = trim.first,
            mainTrimEnd = trim.second,
            trimActiveHandle = if (playbackManager.isInTrimMode()) "START" else null,
            isTrimLooping = playbackManager.isPlaying() && playbackManager.isInTrimMode(),
        )
    }
}
