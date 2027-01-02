package app.hito.kit.plugins

import app.hito.kit.library.Track

data class SearchedServices(
    val automatic: Boolean = false,
    private val chosen: Map<String, Boolean> = emptyMap()
) {
    fun isOn(id: String): Boolean = chosen[id] ?: automatic

    fun turning(id: String, on: Boolean): SearchedServices = copy(chosen = chosen + (id to on))

    companion object {
        fun ordered(connections: List<PluginConnection>): List<PluginConnection> =
            connections
                .filter { "search" in it.capabilities }
                .sortedBy { "sources" !in it.capabilities }
    }
}

class ShownSongs(library: List<Track>) {
    private val recordings = library.mapTo(mutableSetOf()) { it.id }
    private val songs = mutableSetOf<String>()

    fun unrepeated(
        results: List<PluginResult>,
        keeping: (PluginResult) -> Boolean = { false }
    ): List<PluginResult> = results.filter { result ->
        val repeated = result.recording?.id in recordings || result.song in songs
        if (repeated && !keeping(result)) return@filter false
        result.recording?.let { recordings.add(it.id) }
        result.song?.let { songs.add(it) }
        true
    }
}
