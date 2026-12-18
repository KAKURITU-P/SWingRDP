// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.w2in.extensions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class SWingJsonTest {
    @Test
    fun parsesObjectsArraysAndScalars() {
        val value = SWingJson.parse(
            """{"a":1,"b":[true,false,null,"x"],"c":{"d":-2.5e2}}""",
        )
        assertEquals(1.0, value["a"])
        assertEquals(listOf(true, false, null, "x"), value["b"])
        assertEquals(mapOf("d" to -250.0), value["c"])
    }

    @Test
    fun decodesEscapesAndUnicode() {
        assertEquals("a\nb\t\"c\"", SWingJson.parse("""{"v":"a\nb\t\"c\""}""")["v"])
        assertEquals("\u3042", SWingJson.parse("""{"v":"\u3042"}""")["v"])
    }

    @Test
    fun rejectsDuplicateKeys() {
        assertThrows(SWingJson.Invalid::class.java) {
            SWingJson.parse("""{"a":1,"a":2}""")
        }
    }

    @Test
    fun rejectsTrailingDataAndInvalidRoot() {
        assertThrows(SWingJson.Invalid::class.java) { SWingJson.parse("""{"a":1} x""") }
        assertThrows(SWingJson.Invalid::class.java) { SWingJson.parse("[1]") }
    }

    @Test
    fun rejectsMalformedNumbersStringsAndDepth() {
        assertThrows(SWingJson.Invalid::class.java) { SWingJson.parse("""{"a":01}""") }
        assertThrows(SWingJson.Invalid::class.java) { SWingJson.parse("""{"a":"unterminated}""") }
        assertThrows(SWingJson.Invalid::class.java) { SWingJson.parse("""{"a":1,}""") }
        val deep = "[".repeat(40) + "]".repeat(40)
        assertThrows(SWingJson.Invalid::class.java) { SWingJson.parse(deep) }
    }
}
