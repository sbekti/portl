package com.bekti.portl.diag

import android.util.Log
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class LogLine(val time: String, val level: Char, val source: String, val message: String) {
    override fun toString() = "$time $level $source: $message"
}

/**
 * The in-memory and on-disk log. It holds metadata only: no packet contents, public keys,
 * tunnel domains, resolver addresses, or full dnstt argv. Writing never blocks; dropped lines
 * are fine.
 */
object TunnelLog {
    private const val TAG = "Portl"
    private const val MAX_LINES = 1_000
    private const val MAX_FILE_BYTES = 1_000_000L
    private const val QUEUED_LINES = 4_096
    private const val MAX_LINE_CHARS = 8_192
    private val time = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")

    private val mutableLines = MutableStateFlow<List<LogLine>>(emptyList())
    val lines: StateFlow<List<LogLine>> = mutableLines.asStateFlow()

    private val queue = Channel<Pair<Long, LogLine>>(QUEUED_LINES, BufferOverflow.DROP_OLDEST)
    private val files = Mutex()

    @Volatile
    private var folder: File? = null

    /** Bumped by [clear] so lines written before the clear are dropped, not resurrected. */
    @Volatile
    private var generation = 0L

    /**
     * Starts writing `portl.log` in [folder], which rotates to `portl.1.log`. Lines from
     * earlier runs are loaded first, so a crash or restart does not empty the log.
     */
    fun start(folder: File) {
        if (this.folder != null) return
        folder.mkdirs()
        this.folder = folder
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            files.withLock {
                val earlier = runCatching {
                    parseLogLines(
                        listOf(rotated(folder), current(folder)).filter {
                            it.exists()
                        }.flatMap { it.readLines() }
                    )
                }.getOrDefault(emptyList())
                mutableLines.update { (earlier + it).takeLast(MAX_LINES) }
            }
            for ((writtenAt, line) in queue) {
                files.withLock {
                    if (writtenAt == generation) {
                        mutableLines.update { (it + line).takeLast(MAX_LINES) }
                        try {
                            append(folder, line)
                        } catch (_: Exception) {
                            // Best effort: the line is still in the in-memory buffer.
                        }
                    }
                }
            }
        }
    }

    fun write(level: Char, source: String, message: String, error: Throwable? = null) {
        if (folder == null) return
        val line = line(level, source, message, error)
        if (level == 'I') Log.i(TAG, line.toString()) else Log.w(TAG, line.toString())
        queue.trySend(generation to line)
    }

    /** Writes [error] at once, as the process is about to end. */
    fun crash(thread: Thread, error: Throwable) {
        val folder = folder ?: return
        val line = line('E', "app", "crash on thread ${thread.name}", error)
        Log.e(TAG, line.toString())
        runBlocking { files.withLock { runCatching { append(folder, line) } } }
    }

    suspend fun clear() = withContext(Dispatchers.IO) {
        files.withLock {
            generation++
            mutableLines.value = emptyList()
            folder?.let {
                current(it).delete()
                rotated(it).delete()
            }
        }
    }

    private fun line(level: Char, source: String, message: String, error: Throwable?): LogLine {
        val full = message + (error?.let { "\n" + it.stackTraceToString().trimEnd() } ?: "")
        val text = if (full.length <= MAX_LINE_CHARS) {
            full
        } else {
            full.take(MAX_LINE_CHARS) + "\n[truncated ${full.length - MAX_LINE_CHARS} characters]"
        }
        return LogLine(LocalDateTime.now().format(time), level, source, text)
    }

    private fun append(folder: File, line: LogLine) {
        val file = current(folder)
        if (file.length() > MAX_FILE_BYTES) file.renameTo(rotated(folder).also { it.delete() })
        file.appendText(line.toString() + "\n")
    }

    private fun current(folder: File) = File(folder, "portl.log")

    private fun rotated(folder: File) = File(folder, "portl.1.log")
}

private val logLinePattern = Regex("""(\d{4}-\d\d-\d\d \d\d:\d\d:\d\d\.\d{3}) ([A-Z]) (\S+): (.*)""")

/** Reads lines in [LogLine.toString] form. Lines that do not start an entry, such as stack frames, continue the previous one. */
internal fun parseLogLines(text: List<String>): List<LogLine> {
    val lines = mutableListOf<LogLine>()
    for (raw in text) {
        val match = logLinePattern.matchEntire(raw)
        when {
            match != null -> {
                val (time, level, source, message) = match.destructured
                lines += LogLine(time, level.single(), source, message)
            }

            lines.isNotEmpty() -> lines[lines.lastIndex] =
                lines.last().let { it.copy(message = it.message + "\n" + raw) }
        }
    }
    return lines
}

/**
 * The log text for the clipboard. A large buffer is trimmed from the start so the binder
 * transaction stays small and the newest lines survive.
 */
internal fun logClipboardText(lines: List<LogLine>, maxChars: Int = 100_000): String {
    if (lines.isEmpty()) return ""
    val text = lines.joinToString("\n") { it.toString() }
    if (text.length <= maxChars) return text
    val start = text.length - maxChars
    val cut = text.indexOf('\n', start).let { if (it < 0) start else it + 1 }
    return "[earlier lines omitted]\n" + text.substring(cut)
}

/** Writes events from one [source], such as `vpn` or `dnstt`, to [TunnelLog]. */
class Logger(private val source: String) {
    fun info(message: String) = TunnelLog.write('I', source, message)

    fun warn(message: String, error: Throwable? = null) = TunnelLog.write('W', source, message, error)
}
