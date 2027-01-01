package app.hito.kit.media

import app.hito.kit.api.QueryParam
import kotlin.math.ceil

enum class CoverSize(val value: String, val pixels: Int) {
    Small("small", 192),
    Medium("medium", 512),
    Large("large", 1200);

    fun query(path: List<String>): List<QueryParam> =
        if (ArtworkRetrieval.Subject.fromPath(path) == null) emptyList() else listOf(QueryParam("size", value))

    companion object {
        fun filling(points: Float?, density: Float): CoverSize {
            val wanted = points?.let { ceil(it * density).toInt() } ?: Int.MAX_VALUE
            return entries.firstOrNull { it.pixels >= wanted } ?: Large
        }
    }
}
