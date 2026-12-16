package sumicya.gself

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotSame
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class GboardTest {

    @Test
    fun rewritesQueryUsingASeparateArgumentArrayAndSelectionArray() {
        val originalSelectionArgs = arrayOf("query", "123")
        val original = listOf<Any?>(
            null, null, "title = ? AND timestamp >= ?", originalSelectionArgs,
            "timestamp DESC limit 5",
        )

        val forwarded = rewriteClipboardQueryArgs(original)!!

        assertEquals("timestamp DESC limit 10", forwarded[4])
        assertNotSame(original, forwarded)
        assertNotSame(originalSelectionArgs, forwarded[3])
        assertArrayEquals(arrayOf("query", Long.MIN_VALUE.toString()), forwarded[3] as Array<String>)
        assertArrayEquals(arrayOf("query", "123"), originalSelectionArgs)
        assertEquals("timestamp DESC limit 5", original[4])
    }

    @Test
    fun leavesUnmatchedQueriesUntouched() {
        val original = listOf<Any?>(null, null, "title = ?", arrayOf("query"), "timestamp ASC")
        assertNull(rewriteClipboardQueryArgs(original))
        assertEquals("timestamp ASC", original[4])
    }

    @Test
    fun skipsAnUnalignedSelectionArgumentButStillUpdatesLimit() {
        val original = listOf<Any?>(
            null, null, "title = ? AND timestamp >= ?", emptyArray<String>(),
            "timestamp DESC limit 5",
        )
        val forwarded = rewriteClipboardQueryArgs(original)!!
        assertEquals("timestamp DESC limit 10", forwarded[4])
        assertArrayEquals(emptyArray<String>(), forwarded[3] as Array<String>)
    }
}
