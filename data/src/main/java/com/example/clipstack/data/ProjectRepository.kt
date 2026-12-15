package com.example.clipstack.data

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.clipstack.domain.LayoutType
import com.example.clipstack.domain.Subtitle
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.util.UUID

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "clipstack_projects")

/**
 * Persists project state so sessions survive app restarts.
 * Uses DataStore Preferences with JSON serialization.
 */
class ProjectRepository(private val context: Context) {

    private val RECENT_PROJECTS_KEY = stringPreferencesKey("recent_projects")

    data class SavedProject(
        val id: String,
        val name: String,
        val mainVideoUri: String?,
        val gameplayVideoUri: String?,
        val layout: String,
        val aspectRatioW: Float,
        val aspectRatioH: Float,
        val trimStart: Float,
        val trimEnd: Float,
        val gameplayStart: Float = 0f,
        val gameplayEnd: Float = 1f,
        val subtitleStart: Float = 0f,
        val subtitleEnd: Float = 1f,
        val bgMusicUri: String?,
        val bgMusicVolume: Float,
        val subtitles: List<Subtitle>,
        val createdAt: Long
    )

    val recentProjects: Flow<List<SavedProject>> = context.dataStore.data.map { prefs ->
        val json = prefs[RECENT_PROJECTS_KEY] ?: "[]"
        parseProjects(json)
    }

    suspend fun saveProject(project: SavedProject) {
        context.dataStore.edit { prefs ->
            val existing = parseProjects(prefs[RECENT_PROJECTS_KEY] ?: "[]").toMutableList()
            // Replace or prepend
            existing.removeAll { it.id == project.id }
            existing.add(0, project)
            // Keep max 20 recent projects
            val trimmed = existing.take(20)
            prefs[RECENT_PROJECTS_KEY] = serializeProjects(trimmed)
        }
    }

    suspend fun deleteProject(id: String) {
        context.dataStore.edit { prefs ->
            val existing = parseProjects(prefs[RECENT_PROJECTS_KEY] ?: "[]").toMutableList()
            existing.removeAll { it.id == id }
            prefs[RECENT_PROJECTS_KEY] = serializeProjects(existing)
        }
    }

    private fun parseProjects(json: String): List<SavedProject> {
        return try {
            val arr = JSONArray(json)
            (0 until arr.length()).mapNotNull { i ->
                try {
                    val obj = arr.getJSONObject(i)
                    SavedProject(
                        id = obj.getString("id"),
                        name = obj.optString("name", "Untitled"),
                        mainVideoUri = obj.optString("mainVideoUri", null),
                        gameplayVideoUri = obj.optString("gameplayVideoUri", null),
                        layout = obj.optString("layout", "FULL_SCREEN"),
                        aspectRatioW = obj.optDouble("aspectRatioW", 9.0).toFloat(),
                        aspectRatioH = obj.optDouble("aspectRatioH", 16.0).toFloat(),
                        trimStart = obj.optDouble("trimStart", 0.0).toFloat(),
                        trimEnd = obj.optDouble("trimEnd", 1.0).toFloat(),
                        gameplayStart = obj.optDouble("gameplayStart", 0.0).toFloat(),
                        gameplayEnd = obj.optDouble("gameplayEnd", 1.0).toFloat(),
                        subtitleStart = obj.optDouble("subtitleStart", 0.0).toFloat(),
                        subtitleEnd = obj.optDouble("subtitleEnd", 1.0).toFloat(),
                        bgMusicUri = obj.optString("bgMusicUri", null),
                        bgMusicVolume = obj.optDouble("bgMusicVolume", 0.5).toFloat(),
                        subtitles = parseSubtitles(obj.optJSONArray("subtitles")),
                        createdAt = obj.optLong("createdAt", 0L)
                    )
                } catch (error: JSONException) {
                    Log.w(TAG, "Skipping corrupt project entry at index $i", error)
                    null
                }
            }
        } catch (error: JSONException) {
            Log.e(TAG, "Failed to parse projects JSON, resetting", error)
            emptyList()
        }
    }

    /**
     * Reads persisted subtitles. Entries written by older builds were bare text
     * strings, so those are still accepted and restored with the same defaults
     * the old restore path applied.
     */
    private fun parseSubtitles(array: JSONArray?): List<Subtitle> {
        if (array == null) return emptyList()
        val defaults = Subtitle(id = "", text = "", startTimeMs = 0L, endTimeMs = 0L)
        return (0 until array.length()).mapNotNull { i ->
            val obj = array.optJSONObject(i)
            if (obj == null) {
                // Legacy format: a plain text string with no timing or styling.
                // Mirror the old `EditorEngine.addSubtitle(text = ...)` defaults
                // so restored captions stay visible instead of collapsing to a
                // zero-length (never rendered) range.
                array.optString(i).takeIf { it.isNotEmpty() }?.let { text ->
                    defaults.copy(
                        id = UUID.randomUUID().toString(),
                        text = text,
                        startTimeMs = LEGACY_SUBTITLE_START_MS,
                        endTimeMs = LEGACY_SUBTITLE_END_MS,
                        positionY = LEGACY_SUBTITLE_POSITION_Y
                    )
                }
            } else {
                Subtitle(
                    id = obj.optString("id", UUID.randomUUID().toString()),
                    text = obj.optString("text", ""),
                    startTimeMs = obj.optLong("startTimeMs", 0L),
                    endTimeMs = obj.optLong("endTimeMs", 0L),
                    color = obj.optInt("color", defaults.color),
                    strokeColor = obj.optInt("strokeColor", defaults.strokeColor),
                    shadowColor = obj.optInt("shadowColor", defaults.shadowColor),
                    fontSize = obj.optDouble("fontSize", defaults.fontSize.toDouble()).toFloat(),
                    positionX = obj.optDouble("positionX", defaults.positionX.toDouble()).toFloat(),
                    positionY = obj.optDouble("positionY", defaults.positionY.toDouble()).toFloat(),
                    widthFraction = obj.optDouble("widthFraction", defaults.widthFraction.toDouble()).toFloat(),
                    heightFraction = obj.optDouble("heightFraction", defaults.heightFraction.toDouble()).toFloat()
                )
            }
        }
    }

    private fun serializeSubtitles(subtitles: List<Subtitle>): JSONArray {
        val array = JSONArray()
        subtitles.forEach { sub ->
            array.put(JSONObject().apply {
                put("id", sub.id)
                put("text", sub.text)
                put("startTimeMs", sub.startTimeMs)
                put("endTimeMs", sub.endTimeMs)
                put("color", sub.color)
                put("strokeColor", sub.strokeColor)
                put("shadowColor", sub.shadowColor)
                put("fontSize", sub.fontSize.toDouble())
                put("positionX", sub.positionX.toDouble())
                put("positionY", sub.positionY.toDouble())
                put("widthFraction", sub.widthFraction.toDouble())
                put("heightFraction", sub.heightFraction.toDouble())
            })
        }
        return array
    }

    private fun serializeProjects(projects: List<SavedProject>): String {
        val arr = JSONArray()
        projects.forEach { p ->
            arr.put(JSONObject().apply {
                put("id", p.id)
                put("name", p.name)
                put("mainVideoUri", p.mainVideoUri ?: JSONObject.NULL)
                put("gameplayVideoUri", p.gameplayVideoUri ?: JSONObject.NULL)
                put("layout", p.layout)
                put("aspectRatioW", p.aspectRatioW.toDouble())
                put("aspectRatioH", p.aspectRatioH.toDouble())
                put("trimStart", p.trimStart.toDouble())
                put("trimEnd", p.trimEnd.toDouble())
                put("gameplayStart", p.gameplayStart.toDouble())
                put("gameplayEnd", p.gameplayEnd.toDouble())
                put("subtitleStart", p.subtitleStart.toDouble())
                put("subtitleEnd", p.subtitleEnd.toDouble())
                put("bgMusicUri", p.bgMusicUri ?: JSONObject.NULL)
                put("bgMusicVolume", p.bgMusicVolume.toDouble())
                put("subtitles", serializeSubtitles(p.subtitles))
                put("createdAt", p.createdAt)
            })
        }
        return arr.toString()
    }

    companion object {
        private const val TAG = "ProjectRepository"

        // Defaults previously applied by EditorEngine.addSubtitle(text = ...),
        // used when restoring projects saved before subtitles carried timing.
        private const val LEGACY_SUBTITLE_START_MS = 0L
        private const val LEGACY_SUBTITLE_END_MS = 100_000L
        private const val LEGACY_SUBTITLE_POSITION_Y = 0.75f
    }
}
