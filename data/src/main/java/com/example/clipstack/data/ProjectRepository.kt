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
        val bgMusicUri: String?,
        val bgMusicVolume: Float,
        val subtitles: List<String>,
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
                        bgMusicUri = obj.optString("bgMusicUri", null),
                        bgMusicVolume = obj.optDouble("bgMusicVolume", 0.5).toFloat(),
                        subtitles = run {
                            val subs = obj.optJSONArray("subtitles") ?: JSONArray()
                            (0 until subs.length()).map { subs.getString(it) }
                        },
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
                put("bgMusicUri", p.bgMusicUri ?: JSONObject.NULL)
                put("bgMusicVolume", p.bgMusicVolume.toDouble())
                put("subtitles", JSONArray(p.subtitles))
                put("createdAt", p.createdAt)
            })
        }
        return arr.toString()
    }

    companion object {
        private const val TAG = "ProjectRepository"
    }
}
