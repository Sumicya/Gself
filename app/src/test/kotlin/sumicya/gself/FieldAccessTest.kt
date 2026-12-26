package sumicya.gself

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class FieldAccessTest {
    private open class Base {
        open val baseInt = 7
        val baseText = "base"
    }

    private open class Child : Base() {
        val childInt = 11
    }

    private class Shadow : Child() {
        override val baseInt = 9
    }

    @Test
    fun readsInheritedAndOwnIntFields() {
        assertEquals(7, FieldAccess.intValue(Child(), "baseInt"))
        assertEquals(11, FieldAccess.intValue(Child(), "childInt"))
    }

    @Test
    fun usesTheRuntimeClassNotTheDeclaredType() {
        val base: Base = Child()
        assertEquals(11, FieldAccess.intValue(base, "childInt"))
    }

    @Test
    fun refusesToReadANonIntFieldAsInt() {
        assertNull(FieldAccess.intValue(Child(), "baseText"))
        assertEquals("base", FieldAccess.value(Child(), "baseText"))
    }

    @Test
    fun keepsMissingFieldsNullAcrossRepeatedLookups() {
        assertNull(FieldAccess.value(Child(), "missing"))
        assertNull(FieldAccess.value(Child(), "missing"))
        assertNull(FieldAccess.intValue(Child(), "missing"))
    }

    @Test
    fun letsASubclassFieldShadowTheInheritedOne() {
        assertEquals(9, FieldAccess.intValue(Shadow(), "baseInt"))
    }
}
