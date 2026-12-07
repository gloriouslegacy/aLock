package app.alock.setup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RunIdTest {

    @Test
    fun `받은 실행 ID 는 4자리 16진수만 이어 쓰고 아니면 새로 만듦`() {
        assertEquals("3f2a", runIdOrNew("3f2a"))
        for (value in listOf(null, "", "3f2", "3f2a0", "3F2A", "zzzz", "3f2a\n")) {
            val run = runIdOrNew(value)
            assertNotEquals(value, run)
            assertTrue(run, run.matches(Regex("[0-9a-f]{4}")))
        }
    }
}
