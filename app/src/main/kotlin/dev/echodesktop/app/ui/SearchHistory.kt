package dev.echodesktop.app.ui

import dev.echodesktop.core.settings.KeyValueStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Most recent search queries, newest first, persisted in the application settings. */
class SearchHistory(private val store: KeyValueStore, private val max: Int = 30) {
    private val _items = MutableStateFlow(load())
    val items: StateFlow<List<String>> = _items

    private fun load(): List<String> = store.getString(KEY).orEmpty().split('\n').filter { it.isNotBlank() }.take(max)

    fun add(query: String) {
        val q = query.replace('\n', ' ').trim().take(500)
        if (q.isEmpty()) return
        val list = (listOf(q) + _items.value.filterNot { it.equals(q, ignoreCase = true) }).take(max)
        _items.value = list
        store.putString(KEY, list.joinToString("\n"))
    }

    fun remove(query: String) {
        val list = _items.value - query
        _items.value = list
        store.putString(KEY, list.joinToString("\n"))
    }

    fun clear() {
        _items.value = emptyList()
        store.remove(KEY)
    }

    companion object {
        const val KEY = "search_history"
    }
}
