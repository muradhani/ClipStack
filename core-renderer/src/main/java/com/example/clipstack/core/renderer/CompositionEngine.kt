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
import com.example.clipstack.domain.Subtitle
import com.example.clipstack.domain.Timeline
import com.example.clipstack.domain.VideoClip
import java.util.UUID

/**
 * Advanced engine that renders a multi-track timeline with custom layouts.
 */
class CompositionEngine(private val context: Context) : BaseRenderer() {

    private var timeline = Timeline()
    private var mainRenderer: ClipRenderer? = null
    private var gameplayRenderer: ClipRenderer? = null
    private val subtitleRenderer = SubtitleRenderer()

    @Volatile
    private var glReady = false

    @Volatile
    private var _isPlaying = false

    // Output aspect ratio as width/height fraction (e.g. 9f/16f for portrait)
    @Volatile
    private var outputAspectW = 9f
    @Volatile
    private var outputAspectH = 16f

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

    fun addSubtitle(text: String, color: Int = android.graphics.Color.WHITE, positionY: Float = 0.75f) {
        val sub = Subtitle(
            id = UUID.randomUUID().toString(),
            text = text,
            startTimeMs = 0,
            endTimeMs = 100000,
            color = color,
            positionY = positionY
        )
        updateTimeline(timeline.copy(subtitles = timeline.subtitles + sub))
    }

    override fun loadVideo(uri: Uri) {
        mainVideoUri = uri
        updateTimeline(timeline.copy(mainVideo = VideoClip(UUID.randomUUID().toString(), uri, 0, 0, 0)))
        initAudioPlayer(uri)
    }

    fun addGameplayVideo(uri: Uri) {
        updateTimeline(timeline.copy(gameplayVideo = VideoClip(UUID.randomUUID().toString(), uri, 0, 0, 0)))
    }

    fun setLayout(layout: LayoutType) {
        updateTimeline(timeline.copy(layout = layout))
    }

    // ─── Playback Control ─────────────────────────────────────────
    //
    // State model:
    //   _positionMs   – authoritative "where we are" (updated by seek, pause, play)
    //   _isPlaying    – whether audio/video should be advancing
    //   pendingVideoSeekUs – pending seek for the video decoder (consumed by onDrawFrame)
    //   _audioStarted – whether audio MediaPlayer.start() has been called after last seek
    //
    // Position source of truth:
    //   Paused / seeking: _positionMs (set by seekTo or pause)
    //   Playing:          audioPlayer.currentPosition once audio has started,
    //                     _positionMs while audio is still seeking

    @Volatile private var _positionMs = 0L
    @Volatile private var _audioStarted = false
    @Volatile private var pendingVideoSeekUs = Long.MIN_VALUE

    override fun play() {
        val dur = getDurationMs()
        val trimStartMs = if (dur > 0) (mainTrimStartFrac * dur).toLong() else 0L
        val trimEndMs = if (dur > 0) (mainTrimEndFrac * dur).toLong() else dur

        // Decide where to start: use current position unless it's outside the trim range
        var startPos = _positionMs
        if (dur > 0 && (startPos < trimStartMs || startPos >= trimEndMs - 100)) {
            startPos = trimStartMs
        }

        _positionMs = startPos
        _audioStarted = false
        _isPlaying = true

        // Tell the video decoder to seek (flushes EOS if needed)
        pendingVideoSeekUs = startPos * 1000L

        // Seek and start audio
        try {
            audioPlayer?.setOnSeekCompleteListener { mp ->
                mp.setOnSeekCompleteListener(null)
                if (_isPlaying) {
                    try { mp.start() } catch (_: Exception) {}
                    try {
                        bgMusicPlayer?.seekTo(startPos.toInt())
                        bgMusicPlayer?.start()
                    } catch (_: Exception) {}
                    _audioStarted = true
                }
            }
            audioPlayer?.seekTo(startPos.toInt())
        } catch (_: Exception) {
            // Fallback: start directly
            try { audioPlayer?.start() } catch (_: Exception) {}
            try { bgMusicPlayer?.seekTo(startPos.toInt()); bgMusicPlayer?.start() } catch (_: Exception) {}
            _audioStarted = true
        }
    }

    override fun pause() {
        _isPlaying = false
        // Capture position BEFORE pausing audio, while currentPosition is still valid
        if (_audioStarted) {
            val audioPos = try { audioPlayer?.currentPosition?.toLong() } catch (_: Exception) { null }
            if (audioPos != null && audioPos > 0) {
                _positionMs = audioPos
            }
        }
        _audioStarted = false
        try { audioPlayer?.pause() } catch (_: Exception) {}
        try { bgMusicPlayer?.pause() } catch (_: Exception) {}
    }

    override fun seekTo(positionMs: Long) {
        _positionMs = positionMs
        pendingVideoSeekUs = positionMs * 1000L
        // Audio player is NOT seeked during scrubbing — rapid seeks put
        // MediaPlayer in an unreliable state. Audio is seeked in play().
    }

    override fun isPlaying(): Boolean = _isPlaying

    override fun getCurrentPositionMs(): Long {
        // During active playback with audio started, use audio player as source of truth
        if (_isPlaying && _audioStarted) {
            return try {
                val pos = audioPlayer?.currentPosition?.toLong() ?: _positionMs
                if (pos >= 0) pos else _positionMs
            } catch (_: Exception) { _positionMs }
        }
        // Otherwise (paused, seeking, or audio not yet started), use stored position
        return _positionMs
    }

    override fun getDurationMs(): Long = try {
        val d = audioPlayer?.duration?.toLong() ?: 0L
        if (d < 0) 0L else d
    } catch (e: Exception) { 0L }

    override fun setMainTrimFraction(start: Float, end: Float) {
        mainTrimStartFrac = start.coerceIn(0f, 1f)
        mainTrimEndFrac = end.coerceIn(0f, 1f).coerceAtLeast(mainTrimStartFrac + 0.01f)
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
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to init audio player", e)
            }
        }
    }

    // ─── Timeline & Rendering ────────────────────────────────────

    private fun updateTimeline(newTimeline: Timeline) {
        this.timeline = newTimeline
        if (glReady) {
            runOnGLThread { prepareRenderers() }
        }
    }

    private fun prepareRenderers() {
        timeline.mainVideo?.let { clip ->
            if (mainRenderer == null) {
                mainRenderer = ClipRenderer(context, clip)
                mainRenderer?.prepare()
            }
        } ?: run {
            mainRenderer?.release()
            mainRenderer = null
        }

        timeline.gameplayVideo?.let { clip ->
            if (gameplayRenderer == null) {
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
        GLES30.glViewport(0, 0, width, height)
    }

    override fun onDrawFrame() {
        GLES30.glClearColor(0f, 0f, 0f, 1.0f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)

        calculateMatrices()

        // Process pending video seek (coalesces multiple scrub events into one per frame)
        val seekTarget = pendingVideoSeekUs
        if (seekTarget != Long.MIN_VALUE) {
            pendingVideoSeekUs = Long.MIN_VALUE
            mainRenderer?.seekTo(seekTarget)
            gameplayRenderer?.seekTo(seekTarget)
        }

        val currentMs = getCurrentPositionMs()

        // Auto-stop at trim end
        if (_isPlaying && _audioStarted) {
            val dur = getDurationMs()
            if (dur > 0) {
                val trimEndMs = (mainTrimEndFrac * dur).toLong()
                if (currentMs >= trimEndMs) {
                    _isPlaying = false
                    _audioStarted = false
                    _positionMs = trimEndMs
                    try { audioPlayer?.pause() } catch (_: Exception) {}
                    try { bgMusicPlayer?.pause() } catch (_: Exception) {}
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
        subtitleRenderer.render(timeline.subtitles, width, height)
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    private fun calculateMatrices() {
        Matrix.setIdentityM(mainMatrix, 0)
        Matrix.setIdentityM(gameplayMatrix, 0)

        when (timeline.layout) {
            LayoutType.FULL_SCREEN -> { /* main full */ }
            LayoutType.TOP_BOTTOM -> {
                Matrix.translateM(mainMatrix, 0, 0f, 0.5f, 0f)
                Matrix.scaleM(mainMatrix, 0, 1f, 0.5f, 1f)
                Matrix.translateM(gameplayMatrix, 0, 0f, -0.5f, 0f)
                Matrix.scaleM(gameplayMatrix, 0, 1f, 0.5f, 1f)
            }
            LayoutType.LEFT_RIGHT -> {
                Matrix.translateM(mainMatrix, 0, -0.5f, 0f, 0f)
                Matrix.scaleM(mainMatrix, 0, 0.5f, 1f, 1f)
                Matrix.translateM(gameplayMatrix, 0, 0.5f, 0f, 0f)
                Matrix.scaleM(gameplayMatrix, 0, 0.5f, 1f, 1f)
            }
            LayoutType.PICTURE_IN_PICTURE -> {
                Matrix.translateM(gameplayMatrix, 0, 0.6f, -0.6f, 0f)
                Matrix.scaleM(gameplayMatrix, 0, 0.3f, 0.3f, 1f)
            }
        }

        // Aspect-ratio correction: fit video inside its region without stretching
        if (width > 0 && height > 0) {
            val viewAspect = width.toFloat() / height
            val mainRegionAspect = when (timeline.layout) {
                LayoutType.TOP_BOTTOM -> viewAspect * 2f      // full width × half height
                LayoutType.LEFT_RIGHT -> viewAspect / 2f      // half width × full height
                else -> viewAspect
            }
            val gameRegionAspect = when (timeline.layout) {
                LayoutType.TOP_BOTTOM -> viewAspect * 2f
                LayoutType.LEFT_RIGHT -> viewAspect / 2f
                LayoutType.PICTURE_IN_PICTURE -> viewAspect   // PIP is scaled uniformly
                else -> viewAspect
            }

            mainRenderer?.let { applyAspectFit(mainMatrix, it.videoWidth, it.videoHeight, mainRegionAspect) }
            gameplayRenderer?.let { applyAspectFit(gameplayMatrix, it.videoWidth, it.videoHeight, gameRegionAspect) }
        }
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
        mainRenderer?.release()
        gameplayRenderer?.release()
        subtitleRenderer.release()
        mainRenderer = null
        gameplayRenderer = null
    }

    override fun release() {
        mainHandler.post {
            audioPlayer?.release()
            audioPlayer = null
            bgMusicPlayer?.release()
            bgMusicPlayer = null
        }
        super.release()
    }

    companion object {
        private const val TAG = "CompositionEngine"
    }

    // ─── Export Accessors ────────────────────────────────────────

    fun getTimeline(): Timeline = timeline

    fun getMainVideoUri(): Uri? = mainVideoUri

    fun getTrimRange(): Pair<Float, Float> = mainTrimStartFrac to mainTrimEndFrac

    // ─── Aspect Ratio ────────────────────────────────────────────

    fun setOutputAspectRatio(widthRatio: Float, heightRatio: Float) {
        outputAspectW = widthRatio
        outputAspectH = heightRatio
    }

    fun getOutputAspectRatio(): Pair<Float, Float> = outputAspectW to outputAspectH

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
        }
    }

    fun setBackgroundMusicVolume(volume: Float) {
        bgMusicVolume = volume.coerceIn(0f, 1f)
        try { bgMusicPlayer?.setVolume(bgMusicVolume, bgMusicVolume) } catch (_: Exception) {}
    }

    fun getBackgroundMusicVolume(): Float = bgMusicVolume

    fun getBackgroundMusicUri(): Uri? = bgMusicUri

    fun hasBackgroundMusic(): Boolean = bgMusicUri != null
}
