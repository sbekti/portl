package com.bekti.portl.diag

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LogTextTest {
    private fun line(index: Int) = LogLine("12:00:$index", 'I', "app", "message $index")

    @Test
    fun `an empty log copies as an empty string`() {
        assertEquals("", logClipboardText(emptyList()))
    }

    @Test
    fun `a small log is copied without a marker`() {
        assertEquals(line(1).toString() + "\n" + line(2), logClipboardText(listOf(line(1), line(2))))
    }

    @Test
    fun `a large log keeps the newest complete lines`() {
        val text = logClipboardText((1..100).map(::line), maxChars = 200)

        assertTrue(text.startsWith("[earlier lines omitted]\n"))
        assertTrue(text.endsWith("message 100"))
        assertFalse(text.contains("app: message 1\n"))
        assertTrue(text.length < 260)
    }

    @Test
    fun `saved lines read back, with stack traces kept in their entry`() {
        val saved = listOf(
            LogLine("2026-12-11 18:00:00.000", 'I', "vpn", "connected"),
            LogLine(
                "2026-12-11 18:00:01.500",
                'E',
                "app",
                "crash on thread main\njava.lang.IllegalStateException: boom\n\tat A.b(A.kt:1)"
            )
        )

        assertEquals(saved, parseLogLines(saved.joinToString("\n").lines()))
    }

    @Test
    fun `text before the first entry is ignored`() {
        assertEquals(emptyList<LogLine>(), parseLogLines(listOf("\tat orphan.frame(X.kt:1)")))
    }
}
