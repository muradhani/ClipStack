package com.example.clipstack.core.renderer

import android.content.Context
import android.media.MediaPlayer
import android.net.Uri
import android.opengl.GLES30
import android.os.Handler
import android.os.Looper
import com.example.clipstack.domain.LayoutType
import com.example.clipstack.domain.editor.PlaybackDiagnostics
import com.example.clipstack.domain.editor.PlaybackDiagnosticsObserver
import com.example.clipstack.domain.editor.PlaybackObserver
import com.example.clipstack.domain.editor.PlaybackState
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
    private var glReady = false
    private var lastPublishedPositionMs = -1L
    private var framesSinceLastPublish = 0

    private val mainHandler = Handler(Looper.getMainLooper())
    private val compositionScope = CoroutineScope(Dispatchers.Default)
    private val audioPlaybackCoordinator = AudioPlaybackCoordinator(mainHandler)
    private val layoutMatrixCalculator = LayoutMatrixCalculator()
    private val rendererPreparationCoordinator = RendererPreparationCoordinator(context)

    private val playbackManager = PlaybackManager(
        clock = PlaybackClock(),
        audio = audioPlaybackCoordinator,
        mainHandler = mainHandler,
        requestGlRender = { if (glReady) renderFrame() },
        flushDecoders = { positionUs ->
            compositionScope.launch {
                mainRenderer?.flushAndStartPlayback(positionUs)
                gameplayRenderer?.flushAndStartPlayback(positionUs)
            }
        },
    )

    private var audioPlayer: MediaPlayer? = null
    private var bgMusicPlayer: MediaPlayer? = null
    private var mainVideoUri: Uri? = null
    private var bgMusicUri: Uri? = null
    @Volatile private var bgMusicVolume = 0.5f

    private val mainMatrix = FloatArray(16)
    private val gameplayMatrix = FloatArray(16)
    private var matricesDirty = true
    private var lastViewportWidth = -1
    private var lastViewportHeight = -1

    override fun addSubtitle(subtitle: Subtitle) {
        updateTimeline(
            newTimeline = timeline.copy(subtitles = timeline.subtitles + subtitle),
            requiresRendererPreparation = false,
            requiresAudioSync = false,
        )
    }

    override fun clearSubtitles() {
        updateTimeline(
            newTimeline = timeline.copy(subtitles = emptyList()),
            requiresRendererPreparation = false,
            requiresAudioSync = false,
        )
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
        mainVideoUri = uri
        playbackManager.reset()
        
        // Pre-extract duration so getDurationMs() is useful immediately
        val extractor = com.example.clipstack.core.media.VideoExtractor(context, uri)
        val durationUs = extractor.videoFormat
            ?.takeIf { it.containsKey(android.media.MediaFormat.KEY_DURATION) }
            ?.getLong(android.media.MediaFormat.KEY_DURATION)
            ?: 0L
        val durMs = durationUs / 1000L
        extractor.release()

        updateTimeline(
            newTimeline = timeline.copy(mainVideo = VideoClip(UUID.randomUUID().toString(), uri, durMs, 0, 0)),
            requiresRendererPreparation = true,
            requiresAudioSync = false,
        )
        initAudioPlayer(uri)
    }

    override fun reset() {
        mainHandler.post {
            audioPlayer?.release()
            audioPlayer = null
            bgMusicPlayer?.release()
            bgMusicPlayer = null
        }
        playbackManager.reset()
        mainVideoUri = null
        bgMusicUri = null
        aspectRatio = 9f to 16f
        matricesDirty = true
        lastViewportWidth = -1
        lastViewportHeight = -1
        
        timeline = Timeline()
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
        updateTimeline(
            newTimeline = timeline.copy(gameplayVideo = VideoClip(UUID.randomUUID().toString(), uri, 0, 0, 0)),
            requiresRendererPreparation = true,
            requiresAudioSync = false,
        )
        publishPlaybackState()
    }

    override fun setLayout(layout: LayoutType) {
        updateTimeline(
            newTimeline = timeline.copy(layout = layout),
            requiresRendererPreparation = false,
            requiresAudioSync = false,
        )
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
    // All state is owned by PlaybackManager. CompositionEngine just delegates.

    override fun play() {
        playbackManager.setDuration(getDurationMs())
        playbackManager.play(audioPlayer, bgMusicPlayer)
    }

    override fun playFrom(positionMs: Long) {
        playbackManager.setDuration(getDurationMs())
        playbackManager.playFrom(positionMs, audioPlayer, bgMusicPlayer)
    }

    override fun pause() {
        playbackManager.setDuration(getDurationMs())
        playbackManager.pause(audioPlayer, bgMusicPlayer)
    }

    override fun seekTo(positionMs: Long, videoOnly: Boolean) {
        playbackManager.setDuration(getDurationMs())
        playbackManager.seekTo(positionMs, audioPlayer, videoOnly)
    }

    override fun seekPreviewTo(positionMs: Long) {
        playbackManager.setDuration(getDurationMs())
        playbackManager.seekPreviewTo(positionMs, audioPlayer, bgMusicPlayer)
    }

    override fun enterTrimMode() {
        playbackManager.setDuration(getDurationMs())
        playbackManager.enterTrimMode(audioPlayer, bgMusicPlayer)
    }

    override fun updateTrimPreview(start: Float, end: Float, anchorToStart: Boolean) {
        playbackManager.setDuration(getDurationMs())
        playbackManager.updateTrimDraft(start, end, anchorToStart)
    }

    override fun applyTrimPreview() {
        playbackManager.setDuration(getDurationMs())
        playbackManager.applyTrim(audioPlayer)
    }

    override fun exitTrimMode() {
        playbackManager.setDuration(getDurationMs())
        playbackManager.exitTrimMode(audioPlayer)
    }

    override fun isPlaying(): Boolean = playbackManager.isPlaying()

    override fun getCurrentPositionMs(): Long {
        playbackManager.setDuration(getDurationMs())
        return playbackManager.getCurrentPositionMs()
    }

    override fun getDurationMs(): Long {
        val apDur = (audioPlayer?.duration?.toLong() ?: 0L).coerceAtLeast(0L)
        if (apDur > 0) return apDur
        val mainDur = timeline.mainVideo?.durationMs ?: 0L
        if (mainDur > 0) return mainDur
        return 0L
    }

    override fun setMainTrimFraction(start: Float, end: Float) {
        playbackManager.setCommittedTrim(start, end)
    }

    override fun hasGameplayVideo(): Boolean = timeline.gameplayVideo != null
    override fun hasSubtitles(): Boolean = timeline.subtitles.isNotEmpty()

    override fun setVolume(volume: Float) {
        val vol = volume.coerceIn(0f, 1f)
        audioPlayer?.setVolume(vol, vol)
    }

    // ─── Audio ───────────────────────────────────────────────────

    private fun initAudioPlayer(uri: Uri) {
        mainHandler.post {
            audioPlayer?.release()
            audioPlayer = MediaPlayer().apply {
                setDataSource(context, uri)
                prepare()
                setOnCompletionListener {
                    playbackManager.pause(audioPlayer, bgMusicPlayer)
                }
            }
            playbackManager.setDuration(getDurationMs())
        }
    }

    // ─── Timeline & Rendering ────────────────────────────────────

    private fun updateTimeline(
        newTimeline: Timeline,
        requiresRendererPreparation: Boolean,
        requiresAudioSync: Boolean,
    ) {
        this.timeline = newTimeline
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
        val preparedRenderers = rendererPreparationCoordinator.prepare(
            timeline = timeline,
            currentMainRenderer = mainRenderer,
            currentGameplayRenderer = gameplayRenderer,
        )
        mainRenderer = preparedRenderers.mainRenderer
        gameplayRenderer = preparedRenderers.gameplayRenderer
        val clockProvider: () -> Long = {
            if (playbackManager.isPlaying()) {
                playbackManager.getCurrentPositionMs() * 1000L
            } else {
                Long.MAX_VALUE
            }
        }
        mainRenderer?.playbackClockUs = clockProvider
        gameplayRenderer?.playbackClockUs = clockProvider
    }

    override fun onSurfaceCreated() {
        glReady = true
        subtitleRenderer.setup()
        prepareRenderers()
        playbackManager.onSurfaceAttached()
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

        // Let PlaybackManager handle trim boundaries, looping, and A/V sync
        playbackManager.setDuration(getDurationMs())
        playbackManager.onFrameTick(audioPlayer, bgMusicPlayer)

        // Sync published state for UI (time slider) — throttle to ~20fps to avoid
        // flooding main thread with Compose recompositions that delay Choreographer
        if (playbackManager.isPlaying()) {
            framesSinceLastPublish++
            if (framesSinceLastPublish >= 3) {
                framesSinceLastPublish = 0
                publishPlaybackState()
            }
        }

        // Render based on current intent
        val intent = playbackManager.renderIntent.value
        val currentMs = playbackManager.getCurrentPositionMs()

        val mainFrame: PresentedFrame? = when (intent) {
            RenderIntent.PlayForward -> mainRenderer?.render(mainMatrix)
            is RenderIntent.ShowFrame -> mainRenderer?.renderPausedFrame(mainMatrix, intent.positionUs)
            is RenderIntent.ShowPreview -> mainRenderer?.renderPreview(
                mainMatrix, intent.positionUs, intent.requestVersion, intent.anchorToStart,
            )
        }
        val gameplayFrame: PresentedFrame? = when (intent) {
            RenderIntent.PlayForward -> gameplayRenderer?.render(gameplayMatrix)
            is RenderIntent.ShowFrame -> gameplayRenderer?.renderPausedFrame(gameplayMatrix, intent.positionUs)
            is RenderIntent.ShowPreview -> gameplayRenderer?.renderPreview(
                gameplayMatrix, intent.positionUs, intent.requestVersion, intent.anchorToStart,
            )
        }

        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        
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
    }

    override fun onSurfaceDestroyed() {
        glReady = false
        playbackManager.onSurfaceDetached()
    }

    override fun release() {
        mainHandler.post {
            audioPlaybackCoordinator.cancelPendingStart(audioPlayer)
            audioPlayer?.release()
            audioPlayer = null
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

    override fun getMainTrimRange(): Pair<Float, Float> {
        return playbackManager.getCommittedTrim()
    }

    // ─── Aspect Ratio ────────────────────────────────────────────

    override fun setOutputAspectRatio(width: Float, height: Float) {
        super.setOutputAspectRatio(width, height)
        matricesDirty = true
        // Recalculate matrices on next frame and force a re-render
        runOnGLThread { 
            calculateMatrices()
            renderFrame() // Force immediate redraw while paused
        }
    }

    override fun syncPlaybackWithAudio() {
        playbackManager.syncWithAudio(audioPlayer)
    }

    // ─── Background Music ────────────────────────────────────────

    override fun setBackgroundMusic(uri: Uri) {
        bgMusicUri = uri
        mainHandler.post {
            bgMusicPlayer = audioPlaybackCoordinator.createBackgroundMusicPlayer(
                existingPlayer = bgMusicPlayer,
                dataSourceSetup = { setDataSource(context, uri) },
                volume = bgMusicVolume,
                startImmediately = playbackManager.isPlaying(),
            )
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
        bgMusicPlayer?.setVolume(bgMusicVolume, bgMusicVolume)
    }

    override fun getBackgroundMusicVolume(): Float = bgMusicVolume

    override fun getBackgroundMusicUri(): Uri? = bgMusicUri

    override fun hasBackgroundMusic(): Boolean = bgMusicUri != null

    private fun publishPlaybackState() {
        val (aspectW, aspectH) = getOutputAspectRatio()
        val trim = playbackManager.getCommittedTrim()
        _playbackState.value = PlaybackState(
            isPlaying = playbackManager.isPlaying(),
            currentTimeMs = playbackManager.getCurrentPositionMs(),
            durationMs = getDurationMs(),
            hasGameplay = hasGameplayVideo(),
            hasSubtitles = hasSubtitles(),
            aspectRatio = if (aspectH != 0f) aspectW / aspectH else 9f / 16f,
            mainTrimStart = trim.first,
            mainTrimEnd = trim.second,
            trimActiveHandle = if (playbackManager.isInTrimMode()) "START" else null,
            isTrimLooping = playbackManager.isPlaying() && playbackManager.isInTrimMode(),
        )
    }
}
