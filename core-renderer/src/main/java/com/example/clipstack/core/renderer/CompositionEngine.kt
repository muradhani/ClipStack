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
import com.example.clipstack.domain.editor.PreviewMode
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

    private val mainHandler = Handler(Looper.getMainLooper())
    private val compositionScope = CoroutineScope(Dispatchers.Default)
    private val playbackClock = PlaybackClock()
    private val trimPlaybackPolicy = TrimPlaybackPolicy()
    private val trimSessionController = TrimSessionController()
    private val playbackTransitionReducer = PlaybackTransitionReducer()
    private val audioPlaybackCoordinator = AudioPlaybackCoordinator(mainHandler)
    private val renderFrameCoordinator = RenderFrameCoordinator()
    private val layoutMatrixCalculator = LayoutMatrixCalculator()
    private val rendererPreparationCoordinator = RendererPreparationCoordinator(context)
    private var previewFrameState = PreviewFrameState()
    private var runtimeState = PlaybackRuntimeState()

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
        playbackClock.reset()
        pendingVideoSeekUs = 0L
        previewFrameState = PreviewFrameState()
        runtimeState = PlaybackRuntimeState()
        trimSessionController.reset()
        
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
        publishPlaybackState()
    }

    override fun reset() {
        mainHandler.post {
            audioPlayer?.release()
            audioPlayer = null
            bgMusicPlayer?.release()
            bgMusicPlayer = null
        }
        playbackClock.reset()
        pendingVideoSeekUs = Long.MIN_VALUE
        previewFrameState = PreviewFrameState()
        runtimeState = PlaybackRuntimeState()
        trimSessionController.reset()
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
        publishPlaybackState()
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
    // Position tracking uses wall-clock time, NOT audioPlayer.currentPosition.
    // MediaPlayer.currentPosition is notoriously unreliable after seekTo() on
    // many devices — it can return stale values for hundreds of milliseconds.
    // Wall-clock tracking is deterministic and never jumps to wrong positions.
    //
    // State model:
    //   runtimeState        – reducer-owned playback/preview/trim/surface state
    //   pendingVideoSeekUs  – pending seek for the video decoder (consumed by onDrawFrame)

    @Volatile private var pendingVideoSeekUs = Long.MIN_VALUE

    override fun play() {
        val dur = getDurationMs()
        val trimSnapshot = trimSessionController.snapshot()
        val shouldLoopTrim = runtimeState.trimModeActive && trimSnapshot.isInTrimMode
        val startPos = if (shouldLoopTrim) {
            val current = getCurrentPositionMs()
            val trimWindow = trimPlaybackPolicy.resolveWindow(
                durationMs = dur,
                trimStartFrac = trimSnapshot.draftStartFrac,
                trimEndFrac = trimSnapshot.draftEndFrac,
            )
            val endExclusive = (trimWindow.endMs - 1L).coerceAtLeast(trimWindow.startMs)
            current.coerceIn(trimWindow.startMs, endExclusive)
        } else {
            trimPlaybackPolicy.resolveResumePosition(
            currentPositionMs = playbackClock.storedPositionMs(),
            durationMs = dur,
                trimStartFrac = trimSnapshot.committedStartFrac,
                trimEndFrac = trimSnapshot.committedEndFrac,
            )
        }
        startPlaybackAt(startPos)
        renderFrame()
    }

    override fun playFrom(positionMs: Long) {
        // Play from an explicit position (e.g. after scrubbing)
        startPlaybackAt(positionMs)
    }

    private fun startPlaybackAt(positionMs: Long) {
        runtimeState = playbackTransitionReducer.reduce(
            runtimeState.copy(
                trimModeActive = runtimeState.trimModeActive || trimSessionController.snapshot().isInTrimMode,
            ),
            PlaybackRuntimeEvent.Play(positionMs),
        )
        // Don't set pendingVideoSeekUs yet - let the audio callback handle the flush
        // Don't anchor the clock yet - wait for audio to be ready
        playbackClock.reset(positionMs)
        publishPlaybackState()

        // Force a re-render immediately to update visual to the start position
        // This render will use the paused frame at current position
        runOnGLThread { renderFrame() }

        audioPlaybackCoordinator.startPlayback(
            player = audioPlayer,
            backgroundPlayer = bgMusicPlayer,
            positionMs = positionMs,
        ) {
            if (runtimeState.isPlaying && !runtimeState.audioStarted) {
                // Flush decoder and start playback from the beginning to clear preview session backlog
                // Launch suspend functions on coroutine scope
                compositionScope.launch {
                    mainRenderer?.flushAndStartPlayback(positionMs * 1000L)
                    gameplayRenderer?.flushAndStartPlayback(positionMs * 1000L)
                }
                // Now anchor the clock once audio is ready to ensure proper sync
                playbackClock.anchor(positionMs)
                runtimeState = playbackTransitionReducer.reduce(runtimeState, PlaybackRuntimeEvent.AudioStarted)
                publishPlaybackState()
            }
        }
    }

    override fun pause() {
        if (runtimeState.isPlaying) playbackClock.pause(getDurationMs())
        runtimeState = playbackTransitionReducer.reduce(runtimeState, PlaybackRuntimeEvent.Pause(getCurrentPositionMs()))
        audioPlaybackCoordinator.pause(audioPlayer, bgMusicPlayer)
        publishPlaybackState()
        if (glReady) {
            runOnGLThread { renderFrame() }
        }
    }

    override fun seekTo(positionMs: Long, videoOnly: Boolean) {
        pendingVideoSeekUs = positionMs * 1000L
        playbackClock.seekTo(positionMs, isPlaying = runtimeState.isPlaying)
        runtimeState = playbackTransitionReducer.reduce(
            runtimeState,
            PlaybackRuntimeEvent.Seek(positionMs, runtimeState.isPlaying),
        )

        // Also seek audio player so it's in sync when playback resumes.
        // This is silent — the player is paused during scrubbing.
        if (!videoOnly) {
            audioPlayer?.seekTo(positionMs.toInt())
        }
        publishPlaybackState()
        if (glReady) {
            runOnGLThread { renderFrame() }
        }
    }

    override fun seekPreviewTo(positionMs: Long) {
        audioPlaybackCoordinator.pause(audioPlayer, bgMusicPlayer)
        pendingVideoSeekUs = positionMs * 1000L
        playbackClock.seekTo(positionMs, isPlaying = false)
        runtimeState = playbackTransitionReducer.reduce(
            runtimeState,
            PlaybackRuntimeEvent.Scrub(positionMs, runtimeState.anchorToStart),
        )
        publishPlaybackState()
        if (glReady) {
            runOnGLThread { renderFrame() }
        }
    }

    override fun enterTrimMode() {
        val wasPlaying = runtimeState.isPlaying
        if (wasPlaying) {
            audioPlaybackCoordinator.pause(audioPlayer, bgMusicPlayer)
            playbackClock.pause(getDurationMs())
        }
        trimSessionController.enterTrimMode()
        runtimeState = playbackTransitionReducer.reduce(
            runtimeState,
            PlaybackRuntimeEvent.EnterTrim(getCurrentPositionMs()),
        )
        publishPlaybackState()
    }

    override fun updateTrimPreview(start: Float, end: Float, anchorToStart: Boolean) {
        trimSessionController.updateDraft(start, end, anchorToStart)
        val snapshot = trimSessionController.snapshot()
        val anchorFraction = if (anchorToStart) snapshot.draftStartFrac else snapshot.draftEndFrac
        runtimeState = runtimeState.copy(trimModeActive = true, anchorToStart = anchorToStart)
        seekPreviewTo((anchorFraction * getDurationMs()).toLong())
        publishPlaybackState()
    }

    override fun applyTrimPreview() {
        trimSessionController.applyDraft()
        val committedWindow = trimSessionController.committedWindow(getDurationMs())
        runtimeState = playbackTransitionReducer.reduce(
            runtimeState,
            PlaybackRuntimeEvent.ApplyTrim(committedWindow.startMs),
        )
        seekTo(committedWindow.startMs, videoOnly = false)
        publishPlaybackState()
    }

    override fun exitTrimMode() {
        trimSessionController.cancelDraft()
        runtimeState = playbackTransitionReducer.reduce(runtimeState, PlaybackRuntimeEvent.ExitTrim)
        seekTo(getCurrentPositionMs(), videoOnly = false)
        publishPlaybackState()
    }

    override fun isPlaying(): Boolean = runtimeState.isPlaying

    override fun getCurrentPositionMs(): Long {
        return playbackClock.currentPositionMs(
            durationMs = getDurationMs(),
            isPlaying = runtimeState.isPlaying,
        )
    }

    override fun getDurationMs(): Long {
        // Primary source: Audio player
        val apDur = (audioPlayer?.duration?.toLong() ?: 0L).coerceAtLeast(0L)
        if (apDur > 0) return apDur
        
        // Secondary source: Main video metadata
        val mainDur = timeline.mainVideo?.durationMs ?: 0L
        if (mainDur > 0) return mainDur
        
        return 0L
    }

    override fun setMainTrimFraction(start: Float, end: Float) {
        trimSessionController.setCommittedFractions(start, end)
        publishPlaybackState()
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
                    runtimeState = playbackTransitionReducer.reduce(
                        runtimeState,
                        PlaybackRuntimeEvent.StopAt(getCurrentPositionMs()),
                    )
                    playbackClock.pause(getDurationMs())
                    publishPlaybackState()
                }
            }
            publishPlaybackState()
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
                renderFrame() // Ensure preview updates immediately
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
        // Wire playback clock so decoders can pace frames against audio.
        // Returns Long.MAX_VALUE when not playing OR not anchored so pacing is skipped.
        // Only provide clock when audio is actually running to prevent premature drift.
        val clockProvider: () -> Long = {
            if (runtimeState.isPlaying && playbackClock.isAnchored()) {
                getCurrentPositionMs() * 1000L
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
        pendingVideoSeekUs = getCurrentPositionMs() * 1000L
        runtimeState = playbackTransitionReducer.reduce(
            runtimeState,
            PlaybackRuntimeEvent.SurfaceAttached(getCurrentPositionMs()),
        )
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

    private var frameSyncCount = 0
    private var lastPublishedPositionMs = Long.MIN_VALUE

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

        // Periodic A/V sync check (every 30 frames) to prevent drift
        if (runtimeState.isPlaying && ++frameSyncCount % 30 == 0) {
            syncPlaybackWithAudio()
        }

        // Process pending video seek (coalesces multiple scrub events into one per frame)
        val seekDecision = renderFrameCoordinator.consumePendingSeek(pendingVideoSeekUs)
        pendingVideoSeekUs = seekDecision.remainingSeekUs
        if (seekDecision.consumedSeekUs != Long.MIN_VALUE) {
            // Skip decoder seekTo for Scrubbing state — renderPreview handles its own seek
            if (runtimeState.engineState !is PlaybackEngineState.Scrubbing) {
                runOnGLThreadAsync {
                    mainRenderer?.seekTo(seekDecision.consumedSeekUs)
                    gameplayRenderer?.seekTo(seekDecision.consumedSeekUs)
                }
            }
            runtimeState = runtimeState.copy(requestedPositionMs = seekDecision.consumedSeekUs / 1000L)
        }

        val currentMs = getCurrentPositionMs()
        if (runtimeState.isPlaying && currentMs != lastPublishedPositionMs) {
            lastPublishedPositionMs = currentMs
            publishPlaybackState()
        }

        // Auto-stop at trim end
        if (runtimeState.isPlaying && playbackClock.isAnchored()) {
            val trimSnapshot = trimSessionController.snapshot()
            val stopDecision = trimPlaybackPolicy.evaluateStop(
                currentPositionMs = currentMs,
                durationMs = getDurationMs(),
                trimStartFrac = trimSnapshot.draftStartFrac,
                trimEndFrac = trimSnapshot.draftEndFrac,
                loopWhenBoundaryReached = runtimeState.trimModeActive && trimSnapshot.isInTrimMode,
            )
            when (stopDecision.action) {
                TrimBoundaryAction.NONE -> Unit
                TrimBoundaryAction.LOOP_TO_START -> {
                    val loopStartMs = stopDecision.targetPositionMs
                    pendingVideoSeekUs = loopStartMs * 1000L
                    playbackClock.anchor(loopStartMs)
                    runtimeState = playbackTransitionReducer.reduce(
                        runtimeState,
                        PlaybackRuntimeEvent.TrimLoopRestart(loopStartMs),
                    )
                    audioPlayer?.seekTo(loopStartMs.toInt())
                    bgMusicPlayer?.pause()
                    lastPublishedPositionMs = loopStartMs
                    publishPlaybackState()
                    runOnGLThreadAsync {
                        mainRenderer?.seekTo(loopStartMs * 1000L)
                        gameplayRenderer?.seekTo(loopStartMs * 1000L)
                    }
                    return
                }
                TrimBoundaryAction.PAUSE_AT_END -> {
                    playbackClock.seekTo(stopDecision.targetPositionMs, isPlaying = false)
                    audioPlayer?.pause()
                    audioPlayer?.seekTo(stopDecision.targetPositionMs.toInt())
                    bgMusicPlayer?.pause()
                    lastPublishedPositionMs = stopDecision.targetPositionMs
                    runtimeState = playbackTransitionReducer.reduce(
                        runtimeState,
                        PlaybackRuntimeEvent.StopAt(stopDecision.targetPositionMs),
                    )
                    publishPlaybackState()
                }
            }
        }

        // Feed decoder the current time
        val targetUs = renderFrameCoordinator.resolveTargetTimeUs(
            consumedSeekUs = seekDecision.consumedSeekUs,
            currentPositionMs = currentMs,
        )

        val engineState = runtimeState.engineState
        val mainFrame: PresentedFrame? = when (engineState) {
            is PlaybackEngineState.SurfaceDetached -> null
            is PlaybackEngineState.Scrubbing -> mainRenderer?.renderPreview(
                mainMatrix,
                targetUs,
                engineState.previewRequestVersion,
                engineState.anchorToStart,
            )
            is PlaybackEngineState.PausedFrame -> mainRenderer?.renderPausedFrame(mainMatrix, targetUs)
            is PlaybackEngineState.Playing -> mainRenderer?.render(mainMatrix)
        }
        val gameplayFrame: PresentedFrame? = when (engineState) {
            is PlaybackEngineState.SurfaceDetached -> null
            is PlaybackEngineState.Scrubbing -> gameplayRenderer?.renderPreview(
                gameplayMatrix,
                targetUs,
                engineState.previewRequestVersion,
                engineState.anchorToStart,
            )
            is PlaybackEngineState.PausedFrame -> gameplayRenderer?.renderPausedFrame(gameplayMatrix, targetUs)
            is PlaybackEngineState.Playing -> gameplayRenderer?.render(gameplayMatrix)
        }
        val resolvedFrameUs = maxOf(
            mainFrame?.ptsUs ?: Long.MIN_VALUE,
            gameplayFrame?.ptsUs ?: Long.MIN_VALUE,
        )
        val resolvedPresentedTimestampNs = maxOf(
            mainFrame?.timestampNs ?: Long.MIN_VALUE,
            gameplayFrame?.timestampNs ?: Long.MIN_VALUE,
        )
        val hasNewPresentedFrame = (mainFrame?.isNewFrame == true) || (gameplayFrame?.isNewFrame == true)
        if ((resolvedFrameUs != Long.MIN_VALUE && hasNewPresentedFrame) || resolvedPresentedTimestampNs != Long.MIN_VALUE) {
            previewFrameState = previewFrameState.copy(
                lastResolvedFrameUs = resolvedFrameUs,
                lastPresentedTimestampNs = resolvedPresentedTimestampNs,
                mode = when (engineState) {
                    is PlaybackEngineState.SurfaceDetached -> PreviewMode.PAUSED
                    is PlaybackEngineState.Playing -> PreviewMode.PLAYING
                    is PlaybackEngineState.Scrubbing -> PreviewMode.SCRUBBING
                    is PlaybackEngineState.PausedFrame -> PreviewMode.PAUSED
                },
            )
        } else if (engineState !is PlaybackEngineState.Scrubbing) {
            previewFrameState = previewFrameState.copy(
                lastPresentedTimestampNs = Long.MIN_VALUE,
                mode = if (engineState is PlaybackEngineState.Playing) PreviewMode.PLAYING else PreviewMode.PAUSED
            )
        }

        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        
        // Only render subtitles that are active at the current time
        if (width > 0 && height > 0) {
            val activeSubtitles = synchronized(this) {
                renderFrameCoordinator.activeSubtitles(timeline.subtitles, currentMs)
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
        runtimeState = playbackTransitionReducer.reduce(
            runtimeState,
            PlaybackRuntimeEvent.SurfaceDetached(getCurrentPositionMs()),
        )
        // DO NOT release renderers here!
        // We want them to persist across surface changes (resizes, navigation)
        // so that decoders don't restart and cause a black screen.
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
        val snapshot = trimSessionController.snapshot()
        return snapshot.committedStartFrac to snapshot.committedEndFrac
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
        audioPlaybackCoordinator.syncPlayback(
            player = audioPlayer,
            isPlaying = runtimeState.isPlaying && playbackClock.isAnchored(),
            expectedPositionMs = playbackClock.currentPositionMs(getDurationMs(), isPlaying = true),
            onDriftDetected = { audioPos ->
                playbackClock.anchor(audioPos)
                pendingVideoSeekUs = audioPos * 1000L
            },
            onPausedRefresh = { audioPos ->
                pendingVideoSeekUs = audioPos * 1000L
                runOnGLThread { renderFrame() }
            },
        )
    }

    // ─── Background Music ────────────────────────────────────────

    override fun setBackgroundMusic(uri: Uri) {
        bgMusicUri = uri
        mainHandler.post {
            bgMusicPlayer = audioPlaybackCoordinator.createBackgroundMusicPlayer(
                existingPlayer = bgMusicPlayer,
                dataSourceSetup = { setDataSource(context, uri) },
                volume = bgMusicVolume,
                startImmediately = runtimeState.isPlaying,
            )
            publishPlaybackState()
        }
    }

    override fun removeBackgroundMusic() {
        bgMusicUri = null
        mainHandler.post {
            bgMusicPlayer?.release()
            bgMusicPlayer = null
            publishPlaybackState()
        }
    }

    override fun setBackgroundMusicVolume(volume: Float) {
        bgMusicVolume = volume.coerceIn(0f, 1f)
        bgMusicPlayer?.setVolume(bgMusicVolume, bgMusicVolume)
        publishPlaybackState()
    }

    override fun getBackgroundMusicVolume(): Float = bgMusicVolume

    override fun getBackgroundMusicUri(): Uri? = bgMusicUri

    private fun publishPlaybackState() {
        val trimSnapshot = trimSessionController.snapshot()
        _diagnosticsState.value = PlaybackStatePublisher.diagnostics(
            runtimeState = runtimeState,
            previewFrameState = previewFrameState,
        )
        val (aspectW, aspectH) = getOutputAspectRatio()
        _playbackState.value = PlaybackStatePublisher.playback(
            runtimeState = runtimeState,
            trimSnapshot = trimSnapshot,
            currentPositionMs = getCurrentPositionMs(),
            durationMs = getDurationMs(),
            hasGameplay = hasGameplayVideo(),
            hasSubtitles = hasSubtitles(),
            aspectRatio = if (aspectH != 0f) aspectW / aspectH else 9f / 16f,
        )
        lastPublishedPositionMs = _playbackState.value.currentTimeMs
    }

    override fun hasBackgroundMusic(): Boolean = bgMusicUri != null
}
