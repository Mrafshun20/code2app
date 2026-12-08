package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.GeneratedArtifact
import com.example.model.GitHubSettings
import com.example.model.OutputMode
import com.example.model.TargetPlatform
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

private val Context.zipForgeDataStore: DataStore<Preferences> by preferencesDataStore(name = "zipforge_prefs")

class SettingsRepository(private val context: Context) {

    private object Keys {
        val GITHUB_TOKEN = stringPreferencesKey("github_token")
        val GITHUB_OWNER = stringPreferencesKey("github_owner")
        val GITHUB_REPO = stringPreferencesKey("github_repo")
        val GITHUB_BRANCH = stringPreferencesKey("github_branch")
        val DARK_THEME = booleanPreferencesKey("dark_theme")
        val ARTIFACTS_JSON = stringPreferencesKey("artifacts_json")
    }

    val githubSettingsFlow: Flow<GitHubSettings> = context.zipForgeDataStore.data.map { prefs ->
        GitHubSettings(
            token = prefs[Keys.GITHUB_TOKEN].orEmpty(),
            owner = prefs[Keys.GITHUB_OWNER].orEmpty(),
            repo = prefs[Keys.GITHUB_REPO].orEmpty(),
            branch = prefs[Keys.GITHUB_BRANCH]?.ifBlank { "main" } ?: "main"
        )
    }

    val darkThemeFlow: Flow<Boolean> = context.zipForgeDataStore.data.map { prefs ->
        prefs[Keys.DARK_THEME] ?: true
    }

    val artifactsFlow: Flow<List<GeneratedArtifact>> = context.zipForgeDataStore.data.map { prefs ->
        parseArtifacts(prefs[Keys.ARTIFACTS_JSON]).filter { File(it.filePath).exists() }
    }

    suspend fun saveGitHubSettings(settings: GitHubSettings) {
        context.zipForgeDataStore.edit { prefs ->
            prefs[Keys.GITHUB_TOKEN] = settings.token.trim()
            prefs[Keys.GITHUB_OWNER] = settings.owner.trim()
            prefs[Keys.GITHUB_REPO] = settings.repo.trim()
            prefs[Keys.GITHUB_BRANCH] = settings.branch.trim().ifBlank { "main" }
        }
    }

    suspend fun setDarkTheme(enabled: Boolean) {
        context.zipForgeDataStore.edit { prefs ->
            prefs[Keys.DARK_THEME] = enabled
        }
    }

    suspend fun addArtifact(artifact: GeneratedArtifact) {
        context.zipForgeDataStore.edit { prefs ->
            val current = parseArtifacts(prefs[Keys.ARTIFACTS_JSON])
                .filter { it.id != artifact.id && File(it.filePath).exists() }
            val updated = listOf(artifact) + current
            prefs[Keys.ARTIFACTS_JSON] = serializeArtifacts(updated)
        }
    }

    suspend fun removeArtifact(artifact: GeneratedArtifact) {
        File(artifact.filePath).delete()
        artifact.previewDirPath?.let { File(it).deleteRecursively() }
        context.zipForgeDataStore.edit { prefs ->
            val updated = parseArtifacts(prefs[Keys.ARTIFACTS_JSON]).filter { it.id != artifact.id }
            prefs[Keys.ARTIFACTS_JSON] = serializeArtifacts(updated)
        }
    }

    private fun serializeArtifacts(list: List<GeneratedArtifact>): String {
        val array = JSONArray()
        list.forEach { item ->
            val obj = JSONObject().apply {
                put("id", item.id)
                put("title", item.title)
                put("fileName", item.fileName)
                put("filePath", item.filePath)
                put("sizeBytes", item.sizeBytes)
                put("targetPlatform", item.targetPlatform.name)
                put("outputMode", item.outputMode.name)
                put("createdAtMillis", item.createdAtMillis)
                put("summary", item.summary)
                put("previewDirPath", item.previewDirPath ?: "")
            }
            array.put(obj)
        }
        return array.toString()
    }

    private fun parseArtifacts(raw: String?): List<GeneratedArtifact> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    val platform = TargetPlatform.entries.firstOrNull {
                        it.name == obj.optString("targetPlatform")
                    } ?: TargetPlatform.IOS_WEB_APP
                    val mode = OutputMode.entries.firstOrNull {
                        it.name == obj.optString("outputMode")
                    } ?: OutputMode.LOCAL_PACKAGE
                    val previewPath = obj.optString("previewDirPath").takeIf { it.isNotBlank() }
                    add(
                        GeneratedArtifact(
                            id = obj.getString("id"),
                            title = obj.getString("title"),
                            fileName = obj.getString("fileName"),
                            filePath = obj.getString("filePath"),
                            sizeBytes = obj.getLong("sizeBytes"),
                            targetPlatform = platform,
                            outputMode = mode,
                            createdAtMillis = obj.getLong("createdAtMillis"),
                            summary = obj.getString("summary"),
                            previewDirPath = previewPath
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }
}
