package vn.foursync.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import vn.foursync.sync.Folder
import vn.foursync.sync.Group

/** Server address, API key and folder groups, in the app's private storage. */
class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    val url: String get() = prefs.getString("url", "").orEmpty()
    val apiKey: String get() = prefs.getString("key", "").orEmpty()
    val serverVersion: String get() = prefs.getString("version", "").orEmpty()
    val hasServer: Boolean get() = url.isNotEmpty() && apiKey.isNotEmpty()

    fun saveServer(url: String, apiKey: String, version: String) {
        prefs.edit().putString("url", url).putString("key", apiKey).putString("version", version).apply()
    }

    fun client() = ImmichClient(url, apiKey)

    var lastResult: String
        get() = prefs.getString("last", "").orEmpty()
        set(value) = prefs.edit().putString("last", value).apply()

    var groups: List<Group>
        get() = JSONArray(prefs.getString("groups", "[]")).objects().map(::readGroup)
        private set(value) = prefs.edit().putString("groups", JSONArray(value.map(::writeGroup)).toString()).apply()

    fun saveGroup(group: Group) {
        val all = groups
        groups = if (all.any { it.id == group.id }) all.map { if (it.id == group.id) group else it } else all + group
    }

    fun removeGroup(id: String) {
        groups = groups.filter { it.id != id }
    }

    private fun writeGroup(group: Group) = JSONObject()
        .put("id", group.id)
        .put("albumId", group.albumId)
        .put("albumName", group.albumName)
        .put("deleteAfter", group.deleteAfter)
        .put("folders", JSONArray(group.folders.map {
            JSONObject().put("id", it.id).put("name", it.name).put("path", it.path)
        }))

    private fun readGroup(o: JSONObject) = Group(
        id = o.getString("id"),
        albumId = o.getString("albumId"),
        albumName = o.getString("albumName"),
        folders = o.getJSONArray("folders").objects()
            .map { Folder(it.getString("id"), it.getString("name"), it.getString("path")) },
        deleteAfter = o.getBoolean("deleteAfter"),
    )
}
