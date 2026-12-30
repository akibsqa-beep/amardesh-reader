package com.amardesh.reader

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

class BookmarkStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getAll(): List<Bookmark> {
        val raw = prefs.getString(KEY_BOOKMARKS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    add(
                        Bookmark(
                            id = obj.getString("id"),
                            name = obj.getString("name"),
                            url = obj.getString("url")
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun add(name: String, url: String) {
        val current = getAll().toMutableList()
        current.add(0, Bookmark(UUID.randomUUID().toString(), name.trim(), url))
        save(current)
    }

    fun remove(id: String) {
        save(getAll().filterNot { it.id == id })
    }

    private fun save(list: List<Bookmark>) {
        val arr = JSONArray()
        for (item in list) {
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("name", item.name)
                    put("url", item.url)
                }
            )
        }
        prefs.edit().putString(KEY_BOOKMARKS, arr.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "amardesh_bookmarks"
        private const val KEY_BOOKMARKS = "bookmarks_json"
    }
}
