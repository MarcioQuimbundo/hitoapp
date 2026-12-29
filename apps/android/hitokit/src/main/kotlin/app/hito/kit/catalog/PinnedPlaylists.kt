package app.hito.kit.catalog

import app.hito.kit.playback.KeyValueStore

data class PinnedPlaylists(val ids: List<String> = emptyList()) {
    operator fun contains(playlist: String): Boolean = playlist in ids

    fun setting(playlist: String, pinned: Boolean): PinnedPlaylists {
        val others = ids - playlist
        return PinnedPlaylists(if (pinned) others + playlist else others)
    }

    fun ordered(playlists: List<Playlist>): List<Playlist> {
        val pinned = ids.mapNotNull { id -> playlists.firstOrNull { it.id == id } }
        return pinned + playlists.filterNot { it.id in ids }
    }

    fun save(store: KeyValueStore, account: String) {
        store.putString(key(account), ids.joinToString(SEPARATOR))
    }

    companion object {
        private const val SEPARATOR = "\n"

        private fun key(account: String): String = "app.hito.pinned-playlists.$account"

        fun load(store: KeyValueStore, account: String): PinnedPlaylists =
            PinnedPlaylists(store.getString(key(account)).orEmpty().split(SEPARATOR).filter { it.isNotEmpty() })

        fun clear(store: KeyValueStore, account: String) {
            store.remove(key(account))
        }
    }
}
