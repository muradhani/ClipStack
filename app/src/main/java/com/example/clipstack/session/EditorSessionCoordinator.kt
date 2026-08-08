package com.example.clipstack.session

import android.net.Uri
import com.example.clipstack.core.renderer.EditorEngine
import com.example.clipstack.core.renderer.VideoEngine
import com.example.clipstack.data.ProjectRepository
import com.example.clipstack.domain.LayoutType
import com.example.clipstack.domain.Timeline
import java.util.UUID

class EditorSessionCoordinator(
    private val videoEngine: VideoEngine,
    private val editorEngine: EditorEngine,
) {
    data class EditorSessionState(
        val projectId: String = UUID.randomUUID().toString(),
        val currentVideoUri: Uri? = null,
        val aspectRatio: Float = 9f / 16f,
        val videoFileName: String = "Project.mp4",
        val isPickingGameplay: Boolean = false,
        val isLoadingProject: Boolean = false,
    )

    data class RestoredProject(
        val state: EditorSessionState,
        val openEditor: Boolean,
    )

    data class PersistedProjectDraft(
        val projectId: String,
        val currentTimeMs: Long,
        val durationMs: Long,
    )

    fun startNewProject(state: EditorSessionState): EditorSessionState =
        state.copy(
            projectId = UUID.randomUUID().toString(),
            isPickingGameplay = false,
            currentVideoUri = null,
            videoFileName = "Project.mp4",
            aspectRatio = 9f / 16f,
        )

    fun beginGameplayPicker(state: EditorSessionState): EditorSessionState =
        state.copy(isPickingGameplay = true)

    fun restoreProject(
        project: ProjectRepository.SavedProject,
        resolveFileName: (Uri) -> String,
    ): RestoredProject {
        val mainUri = project.mainVideoUri?.let(Uri::parse)

        mainUri?.let { uri ->
            videoEngine.loadVideo(uri)
        }
        project.gameplayVideoUri?.let { uri ->
            editorEngine.addGameplayVideo(Uri.parse(uri))
        }
        project.bgMusicUri?.let { uri ->
            editorEngine.setBackgroundMusic(Uri.parse(uri))
            editorEngine.setBackgroundMusicVolume(project.bgMusicVolume)
        }
        project.subtitles.forEach { text ->
            editorEngine.addSubtitle(text)
        }

        val layout = runCatching { LayoutType.valueOf(project.layout) }
            .getOrDefault(LayoutType.FULL_SCREEN)
        editorEngine.setLayout(layout)
        editorEngine.setOutputAspectRatio(project.aspectRatioW, project.aspectRatioH)
        videoEngine.setMainTrimFraction(project.trimStart, project.trimEnd)

        return RestoredProject(
            state = EditorSessionState(
                projectId = project.id,
                currentVideoUri = mainUri,
                aspectRatio = project.aspectRatioW / project.aspectRatioH,
                videoFileName = mainUri?.let(resolveFileName) ?: "Project.mp4",
                isPickingGameplay = false,
                isLoadingProject = false,
            ),
            openEditor = mainUri != null,
        )
    }

    fun onMainMediaSelected(
        state: EditorSessionState,
        uri: Uri,
        resolveFileName: (Uri) -> String,
    ): EditorSessionState {
        videoEngine.loadVideo(uri)
        editorEngine.setLayout(LayoutType.FULL_SCREEN)
        return state.copy(
            currentVideoUri = uri,
            videoFileName = resolveFileName(uri),
            isPickingGameplay = false,
        )
    }

    fun onGameplayMediaSelected(state: EditorSessionState, uri: Uri): EditorSessionState {
        editorEngine.addGameplayVideo(uri)
        return state.copy(isPickingGameplay = false)
    }

    fun applyLayout(state: EditorSessionState, layout: LayoutType): EditorSessionState {
        editorEngine.setLayout(layout)
        return state
    }

    fun applyAspectRatio(state: EditorSessionState, width: Float, height: Float): EditorSessionState {
        editorEngine.setOutputAspectRatio(width, height)
        return state.copy(aspectRatio = width / height)
    }

    fun addSubtitle(text: String, color: Int? = null, positionY: Float? = null) {
        if (color != null && positionY != null) {
            editorEngine.addSubtitle(text, color, positionY)
        } else {
            editorEngine.addSubtitle(text)
        }
    }

    fun setBackgroundMusic(uri: Uri) {
        editorEngine.setBackgroundMusic(uri)
    }

    fun removeBackgroundMusic() {
        editorEngine.removeBackgroundMusic()
    }

    fun hasBackgroundMusic(): Boolean = editorEngine.hasBackgroundMusic()

    fun getBackgroundMusicVolume(): Float = editorEngine.getBackgroundMusicVolume()

    fun setBackgroundMusicVolume(volume: Float) {
        editorEngine.setBackgroundMusicVolume(volume)
    }

    fun buildSavePayload(state: EditorSessionState): ProjectRepository.SavedProject? {
        val mainUri = editorEngine.getMainVideoUri() ?: return null
        val timeline = editorEngine.getTimeline()
        val (trimStart, trimEnd) = editorEngine.getTrimRange()
        val (aspectW, aspectH) = editorEngine.getOutputAspectRatio()

        return ProjectRepository.SavedProject(
            id = state.projectId,
            name = "Project",
            mainVideoUri = mainUri.toString(),
            gameplayVideoUri = timeline.gameplayVideo?.uri?.toString(),
            layout = timeline.layout.name,
            aspectRatioW = aspectW,
            aspectRatioH = aspectH,
            trimStart = trimStart,
            trimEnd = trimEnd,
            bgMusicUri = editorEngine.getBackgroundMusicUri()?.toString(),
            bgMusicVolume = editorEngine.getBackgroundMusicVolume(),
            subtitles = timeline.subtitles.map { it.text },
            createdAt = System.currentTimeMillis(),
        )
    }

    fun currentTimeline(): Timeline = editorEngine.getTimeline()

    fun currentTrimRange(): Pair<Float, Float> = editorEngine.getTrimRange()
}
