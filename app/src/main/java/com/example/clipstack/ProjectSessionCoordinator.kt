package com.example.clipstack

import android.content.ContentResolver
import android.net.Uri
import com.example.clipstack.core.renderer.EditorEngine
import com.example.clipstack.data.ProjectRepository
import com.example.clipstack.domain.LayoutType
import com.example.clipstack.domain.editor.TrackType

class ProjectSessionCoordinator(
    private val editorEngine: EditorEngine,
    private val projectRepository: ProjectRepository,
    private val contentResolver: ContentResolver,
) {
    data class RestoredProject(
        val videoUri: Uri?,
        val videoFileName: String,
    )

    fun restoreProject(project: ProjectRepository.SavedProject): RestoredProject {
        editorEngine.reset()

        var restoredVideoUri: Uri? = null
        var restoredFileName = "Project.mp4"

        project.mainVideoUri?.let { uriValue ->
            val parsedUri = Uri.parse(uriValue)
            restoredVideoUri = parsedUri
            restoredFileName = resolveFileName(parsedUri)
            editorEngine.loadVideo(parsedUri)
        }

        project.gameplayVideoUri?.let { editorEngine.addGameplayVideo(Uri.parse(it)) }
        editorEngine.setLayout(project.layout.toLayoutTypeOrDefault())
        editorEngine.setOutputAspectRatio(project.aspectRatioW, project.aspectRatioH)
        editorEngine.setMainTrimFraction(project.trimStart, project.trimEnd)
        editorEngine.setTrackRangeFraction(TrackType.GAME, project.gameplayStart, project.gameplayEnd)
        editorEngine.setTrackRangeFraction(TrackType.SUB, project.subtitleStart, project.subtitleEnd)
        project.bgMusicUri?.let {
            editorEngine.setBackgroundMusic(Uri.parse(it))
            editorEngine.setBackgroundMusicVolume(project.bgMusicVolume)
        }
        project.subtitles.forEach { editorEngine.addSubtitle(it) }

        return RestoredProject(
            videoUri = restoredVideoUri,
            videoFileName = restoredFileName,
        )
    }

    fun buildSavedProject(projectId: String, createdAt: Long): ProjectRepository.SavedProject? {
        val mainUri = editorEngine.getMainVideoUri() ?: return null
        val timeline = editorEngine.getTimeline()
        val (trimStart, trimEnd) = editorEngine.getMainTrimRange()
        val (aspectRatioW, aspectRatioH) = editorEngine.getOutputAspectRatio()
        val (gameplayStart, gameplayEnd) = editorEngine.getTrackRangeFraction(TrackType.GAME)
        val (subtitleStart, subtitleEnd) = editorEngine.getTrackRangeFraction(TrackType.SUB)

        return ProjectRepository.SavedProject(
            id = projectId,
            name = projectName(mainUri),
            mainVideoUri = mainUri.toString(),
            gameplayVideoUri = timeline.gameplayVideo?.uri?.toString(),
            layout = timeline.layout.name,
            aspectRatioW = aspectRatioW,
            aspectRatioH = aspectRatioH,
            trimStart = trimStart,
            trimEnd = trimEnd,
            gameplayStart = gameplayStart,
            gameplayEnd = gameplayEnd,
            subtitleStart = subtitleStart,
            subtitleEnd = subtitleEnd,
            bgMusicUri = editorEngine.getBackgroundMusicUri()?.toString(),
            bgMusicVolume = editorEngine.getBackgroundMusicVolume(),
            subtitles = timeline.subtitles,
            createdAt = createdAt,
        )
    }

    private fun resolveFileName(uri: Uri): String {
        val fallback = uri.lastPathSegment ?: "Project.mp4"
        val cursor = contentResolver.query(
            uri,
            arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null,
        ) ?: return fallback

        cursor.use {
            return if (it.moveToFirst()) {
                it.getString(0) ?: fallback
            } else {
                fallback
            }
        }
    }

    private fun projectName(mainUri: Uri): String {
        val fileName = runCatching { resolveFileName(mainUri) }.getOrNull().orEmpty()
        return fileName.substringBeforeLast('.').ifBlank { "Project" }
    }

    private fun String.toLayoutTypeOrDefault(): LayoutType =
        LayoutType.entries.firstOrNull { it.name == this } ?: LayoutType.FULL_SCREEN
}
