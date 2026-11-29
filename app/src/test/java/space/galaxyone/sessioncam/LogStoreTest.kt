package space.galaxyone.sessioncam

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LogStoreTest {
    @get:Rule val folder = TemporaryFolder()

    private fun file() = folder.root.resolve("log.txt")

    @Test fun linesSurviveANewStore() {
        LogStore(file(), 10).apply { add("one"); add("two") }
        assertEquals(listOf("one", "two"), LogStore(file(), 10).lines.value)
    }

    @Test fun keepsOnlyTheNewestAndBoundsTheFile() {
        val store = LogStore(file(), 3)
        for (i in 1..20) {
            store.add("line $i")
            assertTrue(file().readLines().size < 6)
        }
        assertEquals(listOf("line 18", "line 19", "line 20"), store.lines.value)
        assertEquals(store.lines.value, LogStore(file(), 3).lines.value)
    }

    @Test fun aLineBreakStaysOneEntry() {
        LogStore(file(), 10).add("first\nsecond")
        assertEquals(listOf("first second"), LogStore(file(), 10).lines.value)
    }

    @Test fun anUnwritableFileStillShowsTheLine() {
        val store = LogStore(folder.newFolder("taken"), 10)
        store.add("shown")
        assertEquals(listOf("shown"), store.lines.value)
    }
}
