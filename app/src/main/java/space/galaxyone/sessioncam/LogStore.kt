package space.galaxyone.sessioncam

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.IOException

/**
 * The newest [limit] log lines, kept in [file] so they outlast the app.
 * New lines are appended; the file is rewritten once it holds twice the limit.
 */
class LogStore(private val file: File, private val limit: Int) {

    private var stored = 0
    private val _lines = MutableStateFlow(load())
    /** Oldest first. */
    val lines: StateFlow<List<String>> = _lines.asStateFlow()

    private fun load(): List<String> = try {
        val all = if (file.exists()) file.readLines() else emptyList()
        stored = all.size
        all.takeLast(limit)
    } catch (e: IOException) {
        emptyList()
    }

    @Synchronized
    fun add(line: String) {
        val one = line.replace('\n', ' ').replace('\r', ' ')
        val next = (_lines.value + one).takeLast(limit)
        _lines.value = next
        try {
            if (stored + 1 >= limit * 2) {
                file.writeText(next.joinToString("") { "$it\n" })
                stored = next.size
            } else {
                file.appendText("$one\n")
                stored++
            }
        } catch (e: IOException) {
            // Logging must not stop the app; the line is still shown on screen.
        }
    }
}
