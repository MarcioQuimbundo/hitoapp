package app.hito.kit.playback

import kotlin.math.pow

object VolumeLevelling {
    private fun key(account: String): String = "app.hito.level-volume.$account"

    fun enabled(store: KeyValueStore, account: String): Boolean =
        store.getString(key(account)) == "on"

    fun setEnabled(on: Boolean, store: KeyValueStore, account: String) {
        if (on) store.putString(key(account), "on") else store.remove(key(account))
    }

    fun clearPreference(store: KeyValueStore, account: String) {
        store.remove(key(account))
    }

    fun volume(gainDb: Double?): Float {
        if (gainDb == null || !gainDb.isFinite() || gainDb >= 0) return 1f
        return 10.0.pow(gainDb / 20).toFloat()
    }
}
