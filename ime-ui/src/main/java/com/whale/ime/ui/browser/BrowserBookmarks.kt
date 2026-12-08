package com.whale.ime.ui.browser

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

internal data class Bookmark(val url: String, val title: String)
internal enum class BookmarkField(val hint: String) { SEARCH("搜索收藏"), TITLE("收藏名称"), URL("收藏网址") }

internal class BrowserBookmarks(context: Context) {
    private val prefs = context.getSharedPreferences("ime_browser_bookmarks", Context.MODE_PRIVATE)
    var entries by mutableStateOf(load())
        private set

    fun save(url: String, title: String, replacing: Bookmark? = null): Boolean {
        val valid = explicitBrowserLink(url.trim()) ?: return false
        val entry = Bookmark(valid, title.trim().take(100).ifEmpty { valid })
        write(listOf(entry) + entries.filterNot { it.url == valid || it == replacing })
        return true
    }

    fun delete(entry: Bookmark) = write(entries - entry)

    private fun write(items: List<Bookmark>) {
        entries = items
        val json = JSONArray()
        items.forEach { json.put(JSONObject().put("url", it.url).put("title", it.title)) }
        prefs.edit().putString("entries", json.toString()).apply()
    }

    private fun load(): List<Bookmark> = runCatching {
        val json = JSONArray(prefs.getString("entries", "[]"))
        List(json.length()) { json.getJSONObject(it) }.mapNotNull {
            explicitBrowserLink(it.optString("url"))?.let { url -> Bookmark(url, it.optString("title", url)) }
        }
    }.getOrDefault(emptyList())
}
