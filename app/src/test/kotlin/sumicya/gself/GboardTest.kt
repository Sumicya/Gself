package sumicya.gself

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotSame
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

@Suppress("UNCHECKED_CAST")
class GboardTest {
    @Test
    fun rewritesQueryWithoutMutatingOriginalArguments() {
        val originalSelectionArgs = arrayOf("query", "123")
        val original = listOf<Any?>(
            null, null, "title = ? AND timestamp >= ?", originalSelectionArgs,
            "timestamp DESC limit 5",
        )
        val forwarded = rewriteClipboardQueryArgs(original)!!
        assertEquals("timestamp DESC", forwarded[4])
        assertNotSame(original, forwarded)
        assertNotSame(originalSelectionArgs, forwarded[3])
        assertArrayEquals(arrayOf("query", Long.MIN_VALUE.toString()), forwarded[3] as Array<String>)
        assertArrayEquals(arrayOf("query", "123"), originalSelectionArgs)
        assertEquals("timestamp DESC limit 5", original[4])
    }

    @Test
    fun removesExplicitLimitArgument() {
        val rewrite = rewriteClipboardQuery(null, null, "timestamp DESC", "5")
        assertTrue(rewrite.changed)
        assertNull(rewrite.limit)
    }

    @Test
    fun ignoresTimestampInsideBracketIdentifier() {
        assertNull(relaxTimestampLowerBound("[timestamp] >= ?", arrayOf("123")))
    }

    @Test
    fun doesNotStripLimitInsideBracketIdentifier() {
        assertEquals("timestamp DESC [LIMIT]", stripLimitClause("timestamp DESC [LIMIT]"))
    }

    @Test
    fun leavesUnmatchedQueriesUntouched() {
        val original = listOf<Any?>(null, null, "title = ?", arrayOf("query"), "timestamp ASC")
        assertNull(rewriteClipboardQueryArgs(original))
    }

    @Test
    fun removesClipboardLimitWhenTimestampArgumentIsMissing() {
        val original = listOf<Any?>(null, null, "timestamp >= ?", emptyArray<String>(), "timestamp DESC limit 5")
        val forwarded = rewriteClipboardQueryArgs(original)!!
        assertEquals("timestamp DESC", forwarded[4])
        assertEquals("timestamp DESC limit 5", original[4])
        assertArrayEquals(emptyArray<String>(), forwarded[3] as Array<String>)
    }

    @Test
    fun removesClipboardLimitWithoutChangingOtherQueryArguments() {
        val original = listOf<Any?>(null, null, "title = ?", arrayOf("query"), "timestamp DESC limit 5")
        val forwarded = rewriteClipboardQueryArgs(original)!!
        assertEquals("timestamp DESC", forwarded[4])
        assertArrayEquals(arrayOf("query"), forwarded[3] as Array<String>)
    }

    @Test
    fun ignoresQuestionMarksInsideSqlStringLiterals() {
        val sql = "title = '?' AND kind = ? AND timestamp >= ?"
        assertEquals(1, sqlPlaceholderCount(sql, sql.indexOf("timestamp >= ?")))
    }

    @Test
    fun findsTimestampPredicateOutsideQuotedText() {
        val sql = "title = 'timestamp >= ?' AND kind = ? AND timestamp >= ?"
        assertEquals(sql.lastIndexOf("timestamp >= ?"), sqlTokenIndexOutsideQuotes(sql, "timestamp >= ?"))
    }

    @Test
    fun ignoresTimestampPredicateInsideQuotedText() {
        val sql = "title = 'timestamp >= ?' AND kind = ?"
        assertEquals(-1, sqlTokenIndexOutsideQuotes(sql, "timestamp >= ?"))
    }

    @Test
    fun rewritesOnlyTheRealTimestampPlaceholderAfterQuotedText() {
        val sql = "title = 'timestamp >= ?' AND kind = ? AND timestamp >= ?"
        val originalArgs = arrayOf("kind", "123")
        val original = listOf<Any?>(null, null, sql, originalArgs, "timestamp DESC limit 5")
        val rewritten = rewriteClipboardQueryArgs(original)!!
        assertArrayEquals(arrayOf("kind", Long.MIN_VALUE.toString()), rewritten[3] as Array<String>)
        assertArrayEquals(arrayOf("kind", "123"), originalArgs)
    }
    @Test
    fun handlesEscapedSqlQuotesWhenCountingPlaceholders() {
        val sql = "title = 'it''s ?' AND kind = ? AND timestamp >= ?"
        assertEquals(1, sqlPlaceholderCount(sql, sql.indexOf("timestamp >= ?")))
    }

    @Test
    fun doesNotMatchTimestampPredicateInsideIdentifierSuffix() {
        val sql = "last_timestamp >= ? AND title = ?"
        assertEquals(-1, sqlTokenIndexOutsideQuotes(sql, "timestamp >= ?"))
    }
    @Test
    fun ignoresTimestampPredicateInsideSqlComments() {
        val blockComment = "title = ? /* timestamp >= ? */ AND kind = ?"
        val lineComment = "title = ? -- timestamp >= ?\nAND kind = ?"
        assertEquals(-1, sqlTokenIndexOutsideQuotes(blockComment, "timestamp >= ?"))
        assertEquals(-1, sqlTokenIndexOutsideQuotes(lineComment, "timestamp >= ?"))
    }

    @Test
    fun ignoresCommentPlaceholdersWhenCountingSelectionArguments() {
        val sql = "kind = ? /* ? timestamp >= ? */ AND title = ? -- ? timestamp >= ?\nAND timestamp >= ?"
        assertEquals(sql.lastIndexOf("timestamp >= ?"), sqlTokenIndexOutsideQuotes(sql, "timestamp >= ?"))
        assertEquals(2, sqlPlaceholderCount(sql, sql.lastIndexOf("timestamp >= ?")))
    }

    @Test
    fun rewritesRealPredicateAfterCommentsWithoutChangingOtherArguments() {
        val sql = "kind = ? /* timestamp >= ? */ AND title = ? AND timestamp >= ?"
        val originalArgs = arrayOf("kind", "title", "123")
        val original = listOf<Any?>(null, null, sql, originalArgs, "timestamp DESC limit 5")
        val rewritten = rewriteClipboardQueryArgs(original)!!
        assertArrayEquals(arrayOf("kind", "title", Long.MIN_VALUE.toString()), rewritten[3] as Array<String>)
        assertArrayEquals(arrayOf("kind", "title", "123"), originalArgs)
    }

    @Test
    fun countsOnlyPlaceholdersBeforeTheTimestampPredicate() {
        val sql = "kind = ? AND timestamp >= ? AND title = ?"
        assertEquals(1, sqlPlaceholderCount(sql, sql.indexOf("timestamp >= ?")))
    }

    @Test
    fun stripsAnyLimitClauseCaseInsensitively() {
        assertEquals("timestamp DESC", stripLimitClause("timestamp DESC LIMIT 20"))
        assertEquals("timestamp DESC", stripLimitClause("timestamp DESC limit 5 offset 10"))
        assertEquals("timestamp DESC", stripLimitClause("timestamp DESC LiMiT ?"))
    }

    @Test
    fun keepsSortOrderWithoutLimit() {
        assertEquals("timestamp ASC", stripLimitClause("timestamp ASC"))
        assertEquals("title, timestamp DESC", stripLimitClause("title, timestamp DESC"))
    }

    @Test
    fun doesNotStripLimitInsideQuotedText() {
        assertEquals("timestamp DESC, 'limit 5'", stripLimitClause("timestamp DESC, 'limit 5'"))
    }

    @Test
    fun relaxesGreaterThanAndBetweenTimestampBounds() {
        assertArrayEquals(
            arrayOf(Long.MIN_VALUE.toString()),
            relaxTimestampLowerBound("timestamp > ?", arrayOf("123")),
        )
        assertArrayEquals(
            arrayOf(Long.MIN_VALUE.toString(), "456"),
            relaxTimestampLowerBound("timestamp BETWEEN ? AND ?", arrayOf("123", "456")),
        )
    }

    @Test
    fun ignoresTimestampTextInsideQuotesWhenRelaxing() {
        assertNull(relaxTimestampLowerBound("title = 'timestamp >= ?'", arrayOf("x")))
        assertNull(relaxTimestampLowerBound("title = 'x' /* timestamp >= ? */", arrayOf("x")))
    }

    @Test
    fun rewritesUppercaseLimitAndGreaterThanBound() {
        val original = listOf<Any?>(null, null, "timestamp > ?", arrayOf("123"), "timestamp DESC LIMIT 50")
        val forwarded = rewriteClipboardQueryArgs(original)!!
        assertArrayEquals(arrayOf(Long.MIN_VALUE.toString()), forwarded[3] as Array<String>)
        assertEquals("timestamp DESC", forwarded[4])
    }

    @Test
    fun tokenizerSkipsQuotedAndCommentedText() {
        val tokens = tokenizeSql("a = '?' /* ? */ AND b = ?")
        assertEquals(1, tokens.count { it.kind == SqlTokenKind.PLACEHOLDER })
        assertEquals(listOf("a", "AND", "b"), tokens.filter { it.kind == SqlTokenKind.WORD }.map { it.text })
    }
}
