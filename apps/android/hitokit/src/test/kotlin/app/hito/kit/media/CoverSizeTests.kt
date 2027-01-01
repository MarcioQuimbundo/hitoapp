package app.hito.kit.media

import app.hito.kit.api.QueryParam
import org.junit.Assert.assertEquals
import org.junit.Test

class CoverSizeTests {
    @Test
    fun aCoverIsAskedForInTheSmallestSizeThatFillsItsPlace() {
        assertEquals(CoverSize.Small, CoverSize.filling(44f, 3f))
        assertEquals(CoverSize.Small, CoverSize.filling(64f, 3f))
        assertEquals(CoverSize.Medium, CoverSize.filling(65f, 3f))
        assertEquals(CoverSize.Large, CoverSize.filling(248f, 3f))
        assertEquals(CoverSize.Large, CoverSize.filling(null, 3f))
        assertEquals(CoverSize.Large, CoverSize.filling(2000f, 3f))
    }

    @Test
    fun onlyLibraryCoversNameASize() {
        assertEquals(
            listOf(QueryParam("size", "small")),
            CoverSize.Small.query(listOf("api", "v1", "releases", "a1", "artwork"))
        )
        assertEquals(
            emptyList<QueryParam>(),
            CoverSize.Small.query(listOf("api", "v1", "plugins", "p1", "recording-artwork"))
        )
    }
}
