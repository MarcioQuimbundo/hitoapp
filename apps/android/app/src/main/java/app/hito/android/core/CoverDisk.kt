package app.hito.android.core

import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import okhttp3.Cache

class CoverDisk(private val root: File, account: String) {
    private val folder = File(root, folderName(account))

    val cache: Cache = opened.getOrPut(folder.absolutePath) { Cache(folder, BUDGET_BYTES) }

    fun clearOtherAccounts() {
        for (other in root.listFiles().orEmpty()) {
            if (other.name == folder.name) continue
            val cache = opened[other.absolutePath]
            if (cache == null) other.deleteRecursively() else evict(cache)
        }
    }

    fun clear() = evict(cache)

    private fun evict(cache: Cache) {
        try {
            cache.evictAll()
        } catch (_: IOException) {
            HitoLogger.error("artwork", "covers.disk_not_cleared")
        }
    }

    companion object {
        private const val BUDGET_BYTES = 150L * 1024 * 1024
        private val opened = ConcurrentHashMap<String, Cache>()

        private fun folderName(account: String): String =
            MessageDigest.getInstance("SHA-256")
                .digest(account.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
    }
}
