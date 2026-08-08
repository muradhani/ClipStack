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
class CompositionEngine(private val context: Context) : BaseRenderer(), EditorEngine {
    private val _playbackState = MutableStateFlow(PlaybackState())
    override val playbackState: StateFlow<PlaybackState> = _playbackState.asStateFlow()

    private var timeline = Timeline()
    private var mainRenderer: ClipRenderer? = null
    private var gameplayRenderer: ClipRenderer? = null
    private val subtitleRenderer = SubtitleRenderer()

    @Volatile
    private var glReady = false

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

    override fun addSubtitle(text: String, color: Int, positionY: Float) {
        val sub = Subtitle(
            id = UUID.randomUUID().toString(),
            text = text,
            startTimeMs = 0,
            endTimeMs = 100000,
            color = color,
            positionY = positionY
        )
        updateTimeline(timeline.copy(subtitles = timeline.subtitles + sub))
        publishPlaybackState()
    }

    override fun loadVideo(uri: Uri) {
        mainVideoUri = uri
        updateTimeline(timeline.copy(mainVideo = VideoClip(UUID.randomUUID().toString(), uri, 0, 0, 0)))
        initAudioPlayer(uri)
        publishPlaybackState()
    }

    override fun addGameplayVideo(uri: Uri) {
        updateTimeline(timeline.copy(gameplayVideo = VideoClip(UUID.randomUUID().toString(), uri, 0, 0, 0)))
        publishPlaybackState()
    }

    override fun setLayout(layout: LayoutType) {
        updateTimeline(timeline.copy(layout = layout))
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
        // Start the wall-clock tracker — getCurrentPositionMs uses this
        _playbackOriginMs = positionMs
        _playbackOriginNano = System.nanoTime()
        publishPlaybackState()

        val ap = audioPlayer ?: return

        // Shared logic: actually start the audio
        val doStart: () -> Unit = {
            if (_isPlaying && !_audioStarted) {
                ap.start()
                bgMusicPlayer?.let { bgPlayer ->
                    bgPlayer.seekTo(positionMs.toInt())
                    bgPlayer.start()
                }
                _audioStarted = true
                publishPlaybackState()
            }
        }

        // Listener fires after seekTo completes → start audio
        ap.setOnSeekCompleteListener { mp ->
            mp.setOnSeekCompleteListener(null)
            doStart()
        }
        ap.seekTo(positionMs.toInt())
    }

    override fun pause() {
        if (_isPlaying && _playbackOriginNano > 0) {
            // Snapshot position from the wall-clock tracker
            val elapsed = (System.nanoTime() - _playbackOriginNano) / 1_000_000
            _positionMs = (_playbackOriginMs + elapsed).coerceAtMost(getDurationMs())
        }
        _isPlaying = false
        _audioStarted = false
        _playbackOriginNano = 0
        audioPlayer?.setOnSeekCompleteListener(null)
        audioPlayer?.pause()
        bgMusicPlayer?.pause()
        publishPlaybackState()
    }

    override fun seekTo(positionMs: Long) {
        _positionMs = positionMs
        pendingVideoSeekUs = positionMs * 1000L
        // Also seek audio player so it's in sync when playback resumes.
        // This is silent — the player is paused during scrubbing.
        if (!_isPlaying) {
            audioPlayer?.seekTo(positionMs.toInt())
        }
        publishPlaybackState()
    }

    override fun isPlaying(): Boolean = _isPlaying

    override fun getCurrentPositionMs(): Long {
        if (_isPlaying && _playbackOriginNano > 0) {
            val elapsed = (System.nanoTime() - _playbackOriginNano) / 1_000_000
            return (_playbackOriginMs + elapsed).coerceAtMost(getDurationMs())
        }
        return _positionMs
    }

    override fun getDurationMs(): Long {
        val duration = audioPlayer?.duration?.toLong() ?: 0L
        return duration.coerceAtLeast(0L)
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
                    _isPlaying = false
                    _playbackOriginNano = 0
                    publishPlaybackState()
                }
            }
            publishPlaybackState()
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
        if (_isPlaying && _playbackOriginNano > 0) {
            val dur = getDurationMs()
            if (dur > 0) {
                val trimEndMs = (mainTrimEndFrac * dur).toLong()
                if (currentMs >= trimEndMs) {
                    _isPlaying = false
                    _audioStarted = false
                    _playbackOriginNano = 0
                    _positionMs = trimEndMs
                    audioPlayer?.pause()
                    bgMusicPlayer?.pause()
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

    override fun getTimeline(): Timeline = timeline

    override fun getMainVideoUri(): Uri? = mainVideoUri

    override fun getTrimRange(): Pair<Float, Float> = mainTrimStartFrac to mainTrimEndFrac

    // ─── Aspect Ratio ────────────────────────────────────────────

    override fun setOutputAspectRatio(widthRatio: Float, heightRatio: Float) {
        outputAspectW = widthRatio
        outputAspectH = heightRatio
    }

    override fun getOutputAspectRatio(): Pair<Float, Float> = outputAspectW to outputAspectH

    // ─── Background Music ────────────────────────────────────────

    override fun setBackgroundMusic(uri: Uri) {
        bgMusicUri = uri
        mainHandler.post {
            bgMusicPlayer?.release()
            bgMusicPlayer = MediaPlayer().apply {
                setDataSource(context, uri)
                prepare()
                isLooping = true
                setVolume(bgMusicVolume, bgMusicVolume)
                if (_isPlaying) start()
            }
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
    }

    override fun getBackgroundMusicVolume(): Float = bgMusicVolume

    override fun getBackgroundMusicUri(): Uri? = bgMusicUri

    override fun hasBackgroundMusic(): Boolean = bgMusicUri != null

    private fun publishPlaybackState() {
        _playbackState.value = PlaybackState(
            isPlaying = _isPlaying,
            currentTimeMs = getCurrentPositionMs(),
            durationMs = getDurationMs(),
            hasGameplay = timeline.gameplayVideo != null,
            hasSubtitles = timeline.subtitles.isNotEmpty(),
        )
    }
}
