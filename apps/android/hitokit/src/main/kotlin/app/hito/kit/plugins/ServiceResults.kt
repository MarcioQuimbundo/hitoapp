package app.hito.kit.plugins

import app.hito.kit.library.Track

data class ServiceResults(
    private val saved: Map<Key, Track> = emptyMap(),
    private val notes: Map<Key, String> = emptyMap(),
    private val chosen: Key? = null
) {
    data class Key(val plugin: String, val result: String)

    sealed interface Play {
        data object Add : Play
        data class Start(val track: Track) : Play
        data object Toggle : Play
    }

    fun track(key: Key): Track? = saved[key]

    fun note(key: Key): String? = notes[key]

    fun isCurrent(key: Key, playing: String?): Boolean =
        playing != null && saved[key]?.id == playing

    fun play(key: Key, playing: String?): Play {
        if (isCurrent(key, playing)) return Play.Toggle
        val track = saved[key]
        return if (track != null && track.available) Play.Start(track) else Play.Add
    }

    fun choosing(key: Key): ServiceResults = copy(chosen = key, notes = notes - key)

    fun isChosen(key: Key): Boolean = chosen == key

    fun saving(track: Track, key: Key): ServiceResults =
        copy(saved = saved + (key to track), notes = notes - key)

    fun explaining(note: String, key: Key): ServiceResults =
        copy(notes = notes + (key to note))
}
