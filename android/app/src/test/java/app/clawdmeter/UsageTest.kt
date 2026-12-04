package app.clawdmeter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UsageTest {
    @Test
    fun parsesTheBridgeLine() {
        val u = Usage.parse("v1,42,1791945600,61,1792000000,1,0,1791940000\n")!!
        assertEquals(Usage(42, 1791945600, 61, 1792000000, true, false, 1791940000), u)
        assertTrue(u.working(1791940000 + 60))
        assertFalse(u.working(1791940000 + 31 * 60)) // stale "busy"
    }

    @Test
    fun rejectsAnythingElse() {
        for (s in listOf(null, "", "v2,1,2,3,4,5,6,7", "v1,1,2,3", "v1,a,2,3,4,5,6,7", "<html>")) assertNull(s, Usage.parse(s))
        assertEquals(-1, Usage.parse("v1,-1,0,-1,0,0,0,5")!!.session)
    }
}
