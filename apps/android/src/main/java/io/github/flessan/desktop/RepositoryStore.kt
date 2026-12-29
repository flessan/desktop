package io.github.flessan.desktop

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Private, atomic repository metadata store. It never contains account credentials. */
class RepositoryStore(context: Context) {
    private val preferences = context.getSharedPreferences("flessan.repositories.v1", Context.MODE_PRIVATE)

    fun load(): List<RepositoryItem> = try {
        val array = JSONArray(preferences.getString("repositories", "[]") ?: "[]")
        (0 until array.length()).mapNotNull { index ->
            val item = array.getJSONObject(index)
            val path = item.getString("path")
            RepositoryItem(
                id = item.optString("id", File(path).canonicalPath),
                path = path,
                name = item.optString("name", File(path).name),
                branch = item.optString("branch").takeIf { it.isNotBlank() },
                remoteUrl = item.optString("remoteUrl").takeIf { it.isNotBlank() },
                lastOpened = item.optLong("lastOpened"),
            )
        }.sortedByDescending { it.lastOpened }
    } catch (_: Exception) {
        emptyList()
    }

    fun save(repositories: List<RepositoryItem>, selectedId: String? = null) {
        val array = JSONArray()
        repositories.forEach { repository ->
            array.put(JSONObject()
                .put("id", repository.id)
                .put("path", repository.path)
                .put("name", repository.name)
                .put("branch", repository.branch ?: JSONObject.NULL)
                .put("remoteUrl", repository.remoteUrl ?: JSONObject.NULL)
                .put("lastOpened", repository.lastOpened))
        }
        val editor = preferences.edit().putString("repositories", array.toString())
        selectedId?.let { editor.putString("selectedId", it) }
        if (!editor.commit()) error("Could not save repositories")
    }

    fun selectedId(): String? = preferences.getString("selectedId", null)

    fun clearSelection() {
        preferences.edit().remove("selectedId").commit()
    }
}
